package im.hikaru.ruoyi.client.feature.member.data

import androidx.room3.withWriteTransaction
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.DataException
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.refresh.KeyedRefreshCoordinator
import im.hikaru.ruoyi.client.core.refresh.RefreshAttempt
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.session.AppUser
import im.hikaru.ruoyi.client.core.sync.AppClock
import im.hikaru.ruoyi.client.core.sync.LocalWriteTransaction
import im.hikaru.ruoyi.client.core.sync.NewOutboxCommand
import im.hikaru.ruoyi.client.core.sync.OutboxScope
import im.hikaru.ruoyi.client.core.sync.SyncConflict
import im.hikaru.ruoyi.client.core.sync.SyncConflictRepository
import im.hikaru.ruoyi.client.core.sync.SyncConflictResolutionOutcome
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileEntity
import im.hikaru.ruoyi.client.feature.member.data.local.toDomain
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberProfileRemoteGateway
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfile
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileConflict
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileRejectedUpdate
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberProfileUpdate
import im.hikaru.ruoyi.client.feature.member.domain.ProfileConflictResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.ProfileRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.ProfileRejectedResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.ProfileWriteOutcome
import im.hikaru.ruoyi.contracts.app.member.MemberProfileResponse
import im.hikaru.ruoyi.contracts.app.member.MemberProfileSyncContract
import im.hikaru.ruoyi.contracts.app.member.MemberProfileUpdateRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.minutes

class MemberProfileRepositoryImpl(
    private val dao: MemberProfileDao,
    private val remote: MemberProfileRemoteGateway,
    private val tenantState: AppTenantState,
    private val sessionManager: AppSessionManager,
    private val localWriteTransaction: LocalWriteTransaction,
    private val database: AppDatabase,
    private val outboxDao: OutboxCommandDao,
    private val conflictRepository: SyncConflictRepository,
    private val clock: AppClock,
) : MemberProfileRepository {
    private val refreshCoordinator = KeyedRefreshCoordinator<ProfileKey>()
    private val cacheDuration = 5.minutes
    private val json = Json { ignoreUnknownKeys = true }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeProfile(): Flow<MemberProfile?> = observeProfileKey()
        .flatMapLatest { key ->
            if (key == null) flowOf(null)
            else dao.observe(key.tenantId, key.userId).map { it?.toDomain() }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeConflicts(): Flow<List<MemberProfileConflict>> = observeProfileKey()
        .flatMapLatest { key ->
            if (key == null) {
                flowOf(emptyList())
            } else {
                conflictRepository.observeUnresolved(OutboxScope(key.tenantId, key.userId))
                    .map { conflicts -> conflicts.mapNotNull(::toMemberProfileConflict) }
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeRejectedUpdates(): Flow<List<MemberProfileRejectedUpdate>> = observeProfileKey()
        .flatMapLatest { key ->
            if (key == null) {
                flowOf(emptyList())
            } else {
                outboxDao.observeRejected(key.tenantId, key.userId)
                    .map { commands -> commands.mapNotNull(::toMemberProfileRejectedUpdate) }
            }
        }

    private fun observeProfileKey(): Flow<ProfileKey?> = combine(
        tenantState.tenantId,
        sessionManager.session,
    ) { tenantId, session ->
        if (tenantId == null || !session.isAuthenticated) {
            null
        } else {
            session.user?.id?.let { userId -> ProfileKey(tenantId, userId) }
        }
    }

    override suspend fun refreshIfStale(force: Boolean): ProfileRefreshOutcome {
        val key = currentKey()
            ?: return ProfileRefreshOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )

        try {
            return when (refreshCoordinator.run(
                key = key,
                force = force,
                ttlMillis = cacheDuration.inWholeMilliseconds,
            ) {
                val response = remote.fetchProfile()
                val remoteProfile = response.toEntity(key)
                val effective = database.withWriteTransaction {
                    val current = dao.get(key.tenantId, key.userId)
                    val hasActiveUpdate = outboxDao.countActiveForAggregate(
                        tenantId = key.tenantId,
                        userId = key.userId,
                        aggregateType = MEMBER_PROFILE_AGGREGATE,
                        aggregateId = key.userId.toString(),
                    ) > 0
                    val merged = if (hasActiveUpdate && current != null) {
                        remoteProfile.copy(
                            nickname = current.nickname,
                            avatar = current.avatar,
                            email = current.email,
                            sex = current.sex,
                            profileVersion = current.profileVersion,
                        )
                    } else {
                        remoteProfile
                    }
                    dao.upsert(merged)
                    merged
                }
                updateSession(effective)
            }) {
                RefreshAttempt.Skipped -> ProfileRefreshOutcome.Skipped
                is RefreshAttempt.Updated -> ProfileRefreshOutcome.Updated
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return ProfileRefreshOutcome.Failed(failure.toDataError())
        }
    }

    override suspend fun queueUpdate(profile: MemberProfileUpdate): ProfileWriteOutcome {
        val key = currentKey()
            ?: return ProfileWriteOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        val current = dao.get(key.tenantId, key.userId)
            ?: return ProfileWriteOutcome.Failed(DataError.Local.NOT_FOUND)
        val request = profile.toRequest()

        return try {
            localWriteTransaction.commitLatest(
                scope = OutboxScope(key.tenantId, key.userId),
                command = NewOutboxCommand(
                    aggregateType = MEMBER_PROFILE_AGGREGATE,
                    aggregateId = key.userId.toString(),
                    operation = OPERATION_UPDATE,
                    payload = Json.encodeToString(request),
                    baseVersion = current.profileVersion,
                ),
            ) {
                dao.upsert(
                    current.copy(
                        nickname = profile.nickname,
                        avatar = profile.avatar,
                        email = profile.email,
                        sex = profile.sex,
                    ),
                )
                outboxDao.markRejectedResolvedForAggregate(
                    tenantId = key.tenantId,
                    userId = key.userId,
                    aggregateType = MEMBER_PROFILE_AGGREGATE,
                    aggregateId = key.userId.toString(),
                    updatedAt = clock.nowMillis(),
                )
            }
            updateSession(
                current.copy(
                    nickname = profile.nickname,
                    avatar = profile.avatar,
                    email = profile.email,
                    sex = profile.sex,
                ),
            )
            ProfileWriteOutcome.Queued
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            ProfileWriteOutcome.Failed(failure.toDataError())
        }
    }

    override suspend fun resolveConflict(
        commandId: String,
        resolution: MemberProfileConflictResolution,
    ): ProfileConflictResolutionOutcome {
        val key = currentKey()
            ?: return ProfileConflictResolutionOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        val scope = OutboxScope(key.tenantId, key.userId)
        val outcome = when (resolution) {
            MemberProfileConflictResolution.KeepLocal -> conflictRepository.keepLocal(scope, commandId)
            MemberProfileConflictResolution.UseServer -> conflictRepository.useServer(scope, commandId)
        }
        return when (outcome) {
            is SyncConflictResolutionOutcome.Resolved -> ProfileConflictResolutionOutcome.Resolved
            SyncConflictResolutionOutcome.NotFound ->
                ProfileConflictResolutionOutcome.Failed(DataError.Local.NOT_FOUND)
            is SyncConflictResolutionOutcome.Failed ->
                ProfileConflictResolutionOutcome.Failed(outcome.error)
        }
    }

    override suspend fun discardRejectedUpdate(commandId: String): ProfileRejectedResolutionOutcome {
        val key = currentKey()
            ?: return ProfileRejectedResolutionOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        val rejected = outboxDao.getRejected(key.tenantId, key.userId, commandId)
            ?.takeIf(::isProfileUpdate)
            ?: return ProfileRejectedResolutionOutcome.Failed(DataError.Local.NOT_FOUND)

        return try {
            val remoteProfile = remote.fetchProfile().toEntity(key)
            val resolved = database.withWriteTransaction {
                val current = outboxDao.getRejected(key.tenantId, key.userId, rejected.commandId)
                    ?.takeIf(::isProfileUpdate)
                    ?: return@withWriteTransaction false
                dao.upsert(remoteProfile)
                check(outboxDao.markRejectedResolved(
                    tenantId = key.tenantId,
                    userId = key.userId,
                    commandId = current.commandId,
                    updatedAt = clock.nowMillis(),
                ) == 1) { "The rejected profile update was resolved concurrently" }
                true
            }
            if (resolved) {
                updateSession(remoteProfile)
                ProfileRejectedResolutionOutcome.Resolved
            } else {
                ProfileRejectedResolutionOutcome.Failed(DataError.Local.NOT_FOUND)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            ProfileRejectedResolutionOutcome.Failed(failure.toDataError())
        }
    }

    private fun toMemberProfileConflict(conflict: SyncConflict): MemberProfileConflict? {
        if (
            conflict.aggregateType != MEMBER_PROFILE_AGGREGATE ||
            conflict.operation != OPERATION_UPDATE ||
            conflict.aggregateId?.toLongOrNull() != conflict.userId
        ) {
            return null
        }
        val local = decodeUpdate(conflict.localPayload) ?: return null
        val server = conflict.serverPayload?.let(::decodeProfileResponse)
        if (server != null && (server.id != conflict.userId || server.profileVersion != conflict.serverVersion)) {
            return null
        }
        return MemberProfileConflict(
            commandId = conflict.commandId,
            localProfile = local,
            serverProfile = server?.toUpdate(),
            serverVersion = conflict.serverVersion,
        )
    }

    private fun toMemberProfileRejectedUpdate(command: OutboxCommandEntity): MemberProfileRejectedUpdate? {
        if (!isProfileUpdate(command)) return null
        return MemberProfileRejectedUpdate(
            commandId = command.commandId,
            localProfile = decodeUpdate(command.payload) ?: return null,
            reasonCode = command.lastError ?: "COMMAND_REJECTED",
        )
    }

    private fun isProfileUpdate(command: OutboxCommandEntity): Boolean =
        command.aggregateType == MEMBER_PROFILE_AGGREGATE &&
            command.operation == OPERATION_UPDATE &&
            command.aggregateId?.toLongOrNull() == command.userId

    private fun decodeUpdate(payload: String): MemberProfileUpdate? = try {
        json.decodeFromString<MemberProfileUpdateRequest>(payload).toUpdate()
    } catch (_: SerializationException) {
        null
    }

    private fun decodeProfileResponse(payload: String): MemberProfileResponse? = try {
        json.decodeFromString(payload)
    } catch (_: SerializationException) {
        null
    }

    private fun MemberProfileResponse.toEntity(key: ProfileKey): MemberProfileEntity {
        if (id != null && id != key.userId) invalidResponse()
        val version = profileVersion?.takeIf { it > 0 } ?: invalidResponse()
        return MemberProfileEntity(
            tenantId = key.tenantId,
            userId = key.userId,
            nickname = nickname,
            avatar = avatar,
            profileVersion = version,
            mobile = mobile,
            email = email,
            sex = sex,
            point = point ?: 0,
            experience = experience ?: 0,
            brokerageEnabled = brokerageEnabled ?: false,
            levelId = level?.id,
            levelName = level?.name,
            levelValue = level?.level,
            levelIcon = level?.icon,
        )
    }

    private fun updateSession(profile: MemberProfileEntity) {
        val session = sessionManager.current()
        if (!session.isAuthenticated || session.user?.id != profile.userId) return
        sessionManager.updateUser(
            AppUser(
                id = profile.userId,
                nickname = profile.nickname,
                avatar = profile.avatar,
                mobile = profile.mobile,
            ),
        )
    }

    private fun currentKey(): ProfileKey? {
        val tenantId = tenantState.tenantId.value ?: return null
        val session = sessionManager.current()
        val userId = session.user?.id ?: return null
        if (!session.isAuthenticated) return null
        return ProfileKey(tenantId, userId)
    }

    private fun invalidResponse(): Nothing = throw DataException(
        DataError.Validation(ValidationReason.INVALID_RESPONSE),
        "Invalid member profile response",
    )

    private companion object {
        const val MEMBER_PROFILE_AGGREGATE = MemberProfileSyncContract.RESOURCE
        const val OPERATION_UPDATE = MemberProfileSyncContract.UPDATE
    }
}

private data class ProfileKey(
    val tenantId: Long,
    val userId: Long,
)

private fun MemberProfileUpdate.toRequest(): MemberProfileUpdateRequest = MemberProfileUpdateRequest(
    nickname = nickname,
    avatar = avatar,
    email = email,
    sex = sex,
)

private fun MemberProfileUpdateRequest.toUpdate(): MemberProfileUpdate = MemberProfileUpdate(
    nickname = nickname,
    avatar = avatar,
    email = email,
    sex = sex,
)

private fun MemberProfileResponse.toUpdate(): MemberProfileUpdate = MemberProfileUpdate(
    nickname = nickname,
    avatar = avatar,
    email = email,
    sex = sex,
)
