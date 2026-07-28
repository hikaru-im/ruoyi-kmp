package im.hikaru.ruoyi.client.feature.member.data

import androidx.room3.withWriteTransaction
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.refresh.KeyedRefreshCoordinator
import im.hikaru.ruoyi.client.core.refresh.RefreshAttempt
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.sync.AppClock
import im.hikaru.ruoyi.client.core.sync.LocalWriteTransaction
import im.hikaru.ruoyi.client.core.sync.NewOutboxCommand
import im.hikaru.ruoyi.client.core.sync.OutboxScope
import im.hikaru.ruoyi.client.core.sync.OutboxStatus
import im.hikaru.ruoyi.client.core.sync.SyncConflict
import im.hikaru.ruoyi.client.core.sync.SyncConflictRepository
import im.hikaru.ruoyi.client.core.sync.SyncConflictResolutionOutcome
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressEntity
import im.hikaru.ruoyi.client.feature.member.data.local.toDomain
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberAddressRemoteGateway
import im.hikaru.ruoyi.client.feature.member.domain.AddressRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressRejectedResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressConflictResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressWriteOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddress
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflict
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflictOperation
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRejectedUpdate
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRejectedOperation
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRepository
import im.hikaru.ruoyi.client.feature.member.domain.NewMemberAddress
import im.hikaru.ruoyi.contracts.app.member.MemberAddressCreateRequest
import im.hikaru.ruoyi.contracts.app.member.MemberAddressResponse
import im.hikaru.ruoyi.contracts.app.member.MemberAddressSyncContract
import im.hikaru.ruoyi.contracts.app.member.MemberAddressUpdateRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.minutes

class MemberAddressRepositoryImpl(
    private val dao: MemberAddressDao,
    private val remote: MemberAddressRemoteGateway,
    private val tenantState: AppTenantState,
    private val sessionManager: AppSessionManager,
    private val localWriteTransaction: LocalWriteTransaction,
    private val database: AppDatabase,
    private val outboxDao: OutboxCommandDao,
    private val conflictRepository: SyncConflictRepository,
    private val clock: AppClock,
) : MemberAddressRepository {
    private val refreshCoordinator = KeyedRefreshCoordinator<AddressKey>()
    private val cacheDuration = 5.minutes

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeAddresses(): Flow<List<MemberAddress>> = observeAddressKey()
        .flatMapLatest { key ->
            if (key == null) {
                flowOf(emptyList())
            } else {
                dao.observeAll(key.tenantId, key.userId)
                    .map { items -> items.map(MemberAddressEntity::toDomain) }
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeConflicts(): Flow<List<MemberAddressConflict>> = observeAddressKey()
        .flatMapLatest { key ->
            if (key == null) {
                flowOf(emptyList())
            } else {
                conflictRepository.observeUnresolved(OutboxScope(key.tenantId, key.userId))
                    .map { conflicts -> conflicts.mapNotNull(::toMemberAddressConflict) }
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeRejectedUpdates(): Flow<List<MemberAddressRejectedUpdate>> = observeAddressKey()
        .flatMapLatest { key ->
            if (key == null) {
                flowOf(emptyList())
            } else {
                outboxDao.observeRejected(key.tenantId, key.userId)
                    .map { commands -> commands.mapNotNull(::toMemberAddressRejectedUpdate) }
            }
        }

    private fun observeAddressKey(): Flow<AddressKey?> = combine(
        tenantState.tenantId,
        sessionManager.session,
    ) { tenantId, session ->
        if (tenantId == null || !session.isAuthenticated) {
            null
        } else {
            session.user?.id?.let { userId -> AddressKey(tenantId, userId) }
        }
    }

    override suspend fun refreshIfStale(force: Boolean): AddressRefreshOutcome {
        val key = currentKey()
            ?: return AddressRefreshOutcome.Failed(DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED))

        try {
            return when (refreshCoordinator.run(
                key = key,
                force = force,
                ttlMillis = cacheDuration.inWholeMilliseconds,
            ) {
                val entities = remote.list().mapNotNull { it.toEntity(key) }
                replaceRemoteSnapshot(key, entities)
            }) {
                RefreshAttempt.Skipped -> AddressRefreshOutcome.Skipped
                is RefreshAttempt.Updated -> AddressRefreshOutcome.Updated
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return AddressRefreshOutcome.Failed(failure.toDataError())
        }
    }

    private suspend fun replaceRemoteSnapshot(
        key: AddressKey,
        remoteItems: List<MemberAddressEntity>,
    ) {
        database.withWriteTransaction {
            replaceRemoteSnapshotInTransaction(key, remoteItems)
        }
    }

    private suspend fun replaceRemoteSnapshotInTransaction(
        key: AddressKey,
        remoteItems: List<MemberAddressEntity>,
    ) {
        val protectedIds = outboxDao.findActiveAggregateIds(
            tenantId = key.tenantId,
            userId = key.userId,
            aggregateType = MEMBER_ADDRESS_AGGREGATE,
        ).mapNotNull(String::toLongOrNull).toSet()
        val preservedItems = dao.getAllIncludingDeleted(key.tenantId, key.userId)
            .filter { it.addressId in protectedIds }
        val preserveLocalDefault = preservedItems.any { it.defaultStatus && !it.deleted }
        val mergedItems = remoteItems
            .asSequence()
            .filterNot { it.addressId in protectedIds }
            .map { item ->
                if (preserveLocalDefault && item.defaultStatus) {
                    item.copy(defaultStatus = false)
                } else {
                    item
                }
            }
            .plus(preservedItems.asSequence())
            .toList()

        dao.deleteAll(key.tenantId, key.userId)
        dao.upsertAll(mergedItems)
    }

    override suspend fun queueCreate(address: NewMemberAddress): AddressWriteOutcome {
        val key = currentKey()
            ?: return AddressWriteOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        val request = MemberAddressCreateRequest(
            name = address.name,
            mobile = address.mobile,
            areaId = address.areaId,
            detailAddress = address.detailAddress,
            defaultStatus = address.defaultStatus,
        )

        return try {
            localWriteTransaction.commitPrepared(
                scope = OutboxScope(key.tenantId, key.userId),
                prepare = {
                    val minimum = dao.minTemporaryId(key.tenantId, key.userId)
                    check(minimum != Long.MIN_VALUE) { "Temporary address id space is exhausted" }
                    val temporaryId = minimum?.minus(1) ?: -1L
                    NewOutboxCommand(
                        aggregateType = MEMBER_ADDRESS_AGGREGATE,
                        aggregateId = temporaryId.toString(),
                        operation = OPERATION_CREATE,
                        payload = Json.encodeToString(request),
                        baseVersion = null,
                    )
                },
            ) { _, command ->
                val temporaryId = checkNotNull(command.aggregateId?.toLongOrNull())
                if (address.defaultStatus) {
                    dao.clearOtherDefaults(key.tenantId, key.userId, temporaryId)
                }
                dao.upsert(
                    MemberAddressEntity(
                        tenantId = key.tenantId,
                        userId = key.userId,
                        addressId = temporaryId,
                        name = address.name,
                        mobile = address.mobile,
                        areaId = address.areaId,
                        areaName = address.areaName,
                        detailAddress = address.detailAddress,
                        defaultStatus = address.defaultStatus,
                        version = 0,
                    ),
                )
            }
            AddressWriteOutcome.Queued
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            AddressWriteOutcome.Failed(failure.toDataError())
        }
    }

    override suspend fun queueUpdate(address: MemberAddress): AddressWriteOutcome {
        val key = currentKey()
            ?: return AddressWriteOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        val current = dao.get(key.tenantId, key.userId, address.id)
            ?: return AddressWriteOutcome.Failed(DataError.Local.NOT_FOUND)
        val name = address.name
            ?: return AddressWriteOutcome.Failed(DataError.Validation(ValidationReason.INVALID_ARGUMENT))
        val mobile = address.mobile
            ?: return AddressWriteOutcome.Failed(DataError.Validation(ValidationReason.INVALID_ARGUMENT))
        val areaId = address.areaId
            ?: return AddressWriteOutcome.Failed(DataError.Validation(ValidationReason.INVALID_ARGUMENT))
        val detailAddress = address.detailAddress
            ?: return AddressWriteOutcome.Failed(DataError.Validation(ValidationReason.INVALID_ARGUMENT))
        val isTemporary = address.id < 0
        val operation: String
        val payload: String
        val baseVersion: Long?
        if (isTemporary) {
            operation = OPERATION_CREATE
            payload = Json.encodeToString(
                MemberAddressCreateRequest(
                    name = name,
                    mobile = mobile,
                    areaId = areaId,
                    detailAddress = detailAddress,
                    defaultStatus = address.defaultStatus,
                ),
            )
            baseVersion = null
        } else {
            operation = OPERATION_UPDATE
            payload = Json.encodeToString(
                MemberAddressUpdateRequest(
                    id = address.id,
                    name = name,
                    mobile = mobile,
                    areaId = areaId,
                    detailAddress = detailAddress,
                    defaultStatus = address.defaultStatus,
                ),
            )
            baseVersion = current.version
        }

        return try {
            localWriteTransaction.commitLatest(
                scope = OutboxScope(key.tenantId, key.userId),
                command = NewOutboxCommand(
                    aggregateType = MEMBER_ADDRESS_AGGREGATE,
                    aggregateId = address.id.toString(),
                    operation = operation,
                    payload = payload,
                    baseVersion = baseVersion,
                ),
            ) {
                if (address.defaultStatus) {
                    dao.clearOtherDefaults(key.tenantId, key.userId, address.id)
                }
                dao.upsert(
                    current.copy(
                        name = name,
                        mobile = mobile,
                        areaId = areaId,
                        areaName = address.areaName,
                        detailAddress = detailAddress,
                        defaultStatus = address.defaultStatus,
                    ),
                )
                outboxDao.markRejectedResolvedForAggregate(
                    tenantId = key.tenantId,
                    userId = key.userId,
                    aggregateType = MEMBER_ADDRESS_AGGREGATE,
                    aggregateId = address.id.toString(),
                    updatedAt = clock.nowMillis(),
                )
            }
            AddressWriteOutcome.Queued
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            AddressWriteOutcome.Failed(failure.toDataError())
        }
    }

    override suspend fun queueDelete(addressId: Long): AddressWriteOutcome {
        val key = currentKey()
            ?: return AddressWriteOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        val current = dao.get(key.tenantId, key.userId, addressId)
            ?: return AddressWriteOutcome.Failed(DataError.Local.NOT_FOUND)

        return try {
            if (addressId < 0) {
                database.withWriteTransaction {
                    val command = outboxDao.findActiveForAggregate(
                        tenantId = key.tenantId,
                        userId = key.userId,
                        aggregateType = MEMBER_ADDRESS_AGGREGATE,
                        aggregateId = addressId.toString(),
                    )
                    check(
                        command != null &&
                            command.operation == OPERATION_CREATE &&
                            command.status == OutboxStatus.Pending.storageValue,
                    ) { "A temporary address can only be discarded before its create command starts" }
                    dao.delete(key.tenantId, key.userId, addressId)
                    check(outboxDao.markPendingResolved(command.commandId, clock.nowMillis()) == 1) {
                        "The temporary address create command was claimed concurrently"
                    }
                }
            } else {
                localWriteTransaction.commitLatest(
                    scope = OutboxScope(key.tenantId, key.userId),
                    command = NewOutboxCommand(
                        aggregateType = MEMBER_ADDRESS_AGGREGATE,
                        aggregateId = addressId.toString(),
                        operation = OPERATION_DELETE,
                        payload = EMPTY_JSON_OBJECT,
                        baseVersion = current.version,
                    ),
                    allowOperationReplacement = true,
                ) {
                    check(dao.markDeleted(key.tenantId, key.userId, addressId) == 1) {
                        "The address was deleted concurrently"
                    }
                }
            }
            AddressWriteOutcome.Queued
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            AddressWriteOutcome.Failed(failure.toDataError())
        }
    }

    override suspend fun resolveConflict(
        commandId: String,
        resolution: MemberAddressConflictResolution,
    ): AddressConflictResolutionOutcome {
        val key = currentKey()
            ?: return AddressConflictResolutionOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        val scope = OutboxScope(key.tenantId, key.userId)
        val outcome = when (resolution) {
            MemberAddressConflictResolution.KeepLocal -> conflictRepository.keepLocal(scope, commandId)
            MemberAddressConflictResolution.UseServer -> conflictRepository.useServer(scope, commandId)
        }
        return when (outcome) {
            is SyncConflictResolutionOutcome.Resolved -> AddressConflictResolutionOutcome.Resolved
            SyncConflictResolutionOutcome.NotFound -> AddressConflictResolutionOutcome.Failed(DataError.Local.NOT_FOUND)
            is SyncConflictResolutionOutcome.Failed -> AddressConflictResolutionOutcome.Failed(outcome.error)
        }
    }

    override suspend fun discardRejectedUpdate(commandId: String): AddressRejectedResolutionOutcome {
        val key = currentKey()
            ?: return AddressRejectedResolutionOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        val rejected = outboxDao.getRejected(key.tenantId, key.userId, commandId)
            ?: return AddressRejectedResolutionOutcome.Failed(DataError.Local.NOT_FOUND)
        val addressId = rejected.aggregateId?.toLongOrNull()
            ?.takeIf {
                rejected.aggregateType == MEMBER_ADDRESS_AGGREGATE &&
                    rejected.operation in MEMBER_ADDRESS_OPERATIONS
            }
            ?: return AddressRejectedResolutionOutcome.Failed(
                DataError.Validation(ValidationReason.INVALID_ARGUMENT),
            )

        return try {
            if (rejected.operation == OPERATION_CREATE) {
                val resolved = database.withWriteTransaction {
                    val current = outboxDao.getRejected(key.tenantId, key.userId, commandId)
                        ?: return@withWriteTransaction false
                    if (
                        current.aggregateType != MEMBER_ADDRESS_AGGREGATE ||
                        current.operation != OPERATION_CREATE ||
                        current.aggregateId?.toLongOrNull() != addressId
                    ) {
                        return@withWriteTransaction false
                    }
                    dao.delete(key.tenantId, key.userId, addressId)
                    check(outboxDao.markRejectedResolved(
                        tenantId = key.tenantId,
                        userId = key.userId,
                        commandId = commandId,
                        updatedAt = clock.nowMillis(),
                    ) == 1) { "The rejected address create was resolved concurrently" }
                    true
                }
                return if (resolved) {
                    AddressRejectedResolutionOutcome.Resolved
                } else {
                    AddressRejectedResolutionOutcome.Failed(DataError.Local.NOT_FOUND)
                }
            }
            val remoteItems = remote.list().mapNotNull { it.toEntity(key) }
            database.withWriteTransaction {
                val current = outboxDao.getRejected(key.tenantId, key.userId, commandId)
                    ?: return@withWriteTransaction false
                if (
                    current.aggregateType != MEMBER_ADDRESS_AGGREGATE ||
                    current.operation !in setOf(OPERATION_UPDATE, OPERATION_DELETE) ||
                    current.aggregateId?.toLongOrNull() != addressId
                ) {
                    return@withWriteTransaction false
                }
                replaceRemoteSnapshotInTransaction(key, remoteItems)
                check(outboxDao.markRejectedResolved(
                    tenantId = key.tenantId,
                    userId = key.userId,
                    commandId = commandId,
                    updatedAt = clock.nowMillis(),
                ) == 1) { "The rejected address command was resolved concurrently" }
                true
            }.let { resolved ->
                if (resolved) {
                    AddressRejectedResolutionOutcome.Resolved
                } else {
                    AddressRejectedResolutionOutcome.Failed(DataError.Local.NOT_FOUND)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            AddressRejectedResolutionOutcome.Failed(failure.toDataError())
        }
    }

    private fun toMemberAddressConflict(conflict: SyncConflict): MemberAddressConflict? {
        if (
            conflict.aggregateType != MEMBER_ADDRESS_AGGREGATE ||
            conflict.operation !in setOf(OPERATION_UPDATE, OPERATION_DELETE)
        ) return null
        val addressId = conflict.aggregateId?.toLongOrNull() ?: return null
        val local = if (conflict.operation == OPERATION_UPDATE) {
            runCatching { Json.decodeFromString<MemberAddressUpdateRequest>(conflict.localPayload) }
                .getOrNull()
                ?.takeIf { it.id == addressId }
                ?.let { request ->
                    MemberAddress(
                        id = request.id,
                        name = request.name,
                        mobile = request.mobile,
                        areaId = request.areaId,
                        areaName = null,
                        detailAddress = request.detailAddress,
                        defaultStatus = request.defaultStatus,
                        version = conflict.baseVersion ?: 1,
                    )
                }
        } else {
            null
        }
        val server = conflict.serverPayload
            ?.let { payload ->
                runCatching { Json.decodeFromString<MemberAddressResponse>(payload) }.getOrNull()
            }
            ?.takeIf { response -> response.id != null && response.version != null && response.id == addressId }
            ?.let { response ->
                MemberAddress(
                    id = requireNotNull(response.id),
                    name = response.name,
                    mobile = response.mobile,
                    areaId = response.areaId,
                    areaName = response.areaName,
                    detailAddress = response.detailAddress,
                    defaultStatus = response.defaultStatus ?: false,
                    version = requireNotNull(response.version),
                )
            }
        return MemberAddressConflict(
            commandId = conflict.commandId,
            addressId = addressId,
            localAddress = local,
            serverAddress = server,
            serverVersion = conflict.serverVersion,
            operation = if (conflict.operation == OPERATION_DELETE) {
                MemberAddressConflictOperation.Delete
            } else {
                MemberAddressConflictOperation.Update
            },
        )
    }

    private fun toMemberAddressRejectedUpdate(
        command: OutboxCommandEntity,
    ): MemberAddressRejectedUpdate? {
        if (
            command.aggregateType != MEMBER_ADDRESS_AGGREGATE ||
            command.operation !in MEMBER_ADDRESS_OPERATIONS
        ) return null
        val addressId = command.aggregateId?.toLongOrNull() ?: return null
        val local = when (command.operation) {
            OPERATION_CREATE -> runCatching {
                Json.decodeFromString<MemberAddressCreateRequest>(command.payload)
            }.getOrNull()?.let { request ->
                MemberAddress(
                    id = addressId,
                    name = request.name,
                    mobile = request.mobile,
                    areaId = request.areaId,
                    areaName = null,
                    detailAddress = request.detailAddress,
                    defaultStatus = request.defaultStatus,
                    version = 0,
                )
            }
            OPERATION_UPDATE -> runCatching {
                Json.decodeFromString<MemberAddressUpdateRequest>(command.payload)
            }.getOrNull()
                ?.takeIf { it.id == addressId }
                ?.let { request ->
                    MemberAddress(
                        id = request.id,
                        name = request.name,
                        mobile = request.mobile,
                        areaId = request.areaId,
                        areaName = null,
                        detailAddress = request.detailAddress,
                        defaultStatus = request.defaultStatus,
                        version = command.baseVersion ?: 1,
                    )
                }
            OPERATION_DELETE -> null
            else -> return null
        }
        return MemberAddressRejectedUpdate(
            commandId = command.commandId,
            addressId = addressId,
            localAddress = local,
            reasonCode = command.lastError ?: "COMMAND_REJECTED",
            operation = when (command.operation) {
                OPERATION_CREATE -> MemberAddressRejectedOperation.Create
                OPERATION_DELETE -> MemberAddressRejectedOperation.Delete
                else -> MemberAddressRejectedOperation.Update
            },
        )
    }

    private fun MemberAddressResponse.toEntity(key: AddressKey): MemberAddressEntity? {
        val id = id ?: return null
        return MemberAddressEntity(
            tenantId = key.tenantId,
            userId = key.userId,
            addressId = id,
            name = name,
            mobile = mobile,
            areaId = areaId,
            areaName = areaName,
            detailAddress = detailAddress,
            defaultStatus = defaultStatus ?: false,
            version = version ?: 1,
        )
    }

    private fun currentKey(): AddressKey? {
        val tenantId = tenantState.tenantId.value ?: return null
        val userId = sessionManager.current().user?.id ?: return null
        if (!sessionManager.current().isAuthenticated) return null
        return AddressKey(tenantId, userId)
    }
}

private data class AddressKey(
    val tenantId: Long,
    val userId: Long,
)

private const val MEMBER_ADDRESS_AGGREGATE = MemberAddressSyncContract.RESOURCE
private const val OPERATION_CREATE = MemberAddressSyncContract.CREATE
private const val OPERATION_UPDATE = MemberAddressSyncContract.UPDATE
private const val OPERATION_DELETE = MemberAddressSyncContract.DELETE
private const val EMPTY_JSON_OBJECT = "{}"
private val MEMBER_ADDRESS_OPERATIONS = MemberAddressSyncContract.OPERATIONS
