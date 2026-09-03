package im.hikaru.ruoyi.client.feature.member.data

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.refresh.KeyedRefreshCoordinator
import im.hikaru.ruoyi.client.core.refresh.RefreshAttempt
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInConfigDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInRecordDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInSummaryDao
import im.hikaru.ruoyi.client.feature.member.data.local.toDomain
import im.hikaru.ruoyi.client.feature.member.data.local.toEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberSignInRemoteGateway
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInConfig
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInRepository
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInSummary
import im.hikaru.ruoyi.client.feature.member.domain.MemberSignInWriteOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.minutes

class MemberSignInRepositoryImpl(
    private val configDao: MemberSignInConfigDao,
    private val recordDao: MemberSignInRecordDao,
    private val summaryDao: MemberSignInSummaryDao,
    private val remote: MemberSignInRemoteGateway,
    private val tenantState: AppTenantState,
    private val sessionManager: AppSessionManager,
) : MemberSignInRepository {
    private val refreshCoordinator = KeyedRefreshCoordinator<SignInRefreshKey>()
    private val cacheDuration = 5.minutes

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeConfigs(): Flow<List<MemberSignInConfig>> = tenantState.tenantId
        .flatMapLatest { tenantId ->
            if (tenantId == null) flowOf(emptyList()) else configDao.observeAll(tenantId)
        }
        .map { items -> items.map { it.toDomain() } }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeSummary(): Flow<MemberSignInSummary?> = combine(
        tenantState.tenantId,
        sessionManager.session,
    ) { tenantId, session ->
        if (tenantId == null || !session.isAuthenticated) {
            null
        } else {
            session.user?.id?.let { userId -> SignInUserKey(tenantId, userId) }
        }
    }.flatMapLatest { key ->
        if (key == null) {
            flowOf(null)
        } else {
            summaryDao.observe(key.tenantId, key.userId).map { it?.toDomain() }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeRecords(): Flow<List<MemberSignInRecord>> = combine(
        tenantState.tenantId,
        sessionManager.session,
    ) { tenantId, session ->
        if (tenantId == null || !session.isAuthenticated) {
            null
        } else {
            session.user?.id?.let { userId -> SignInUserKey(tenantId, userId) }
        }
    }.flatMapLatest { key ->
        if (key == null) {
            flowOf(emptyList())
        } else {
            recordDao.observeAll(key.tenantId, key.userId).map { items ->
                items.map { it.toDomain() }
            }
        }
    }

    override suspend fun signIn(): MemberSignInWriteOutcome {
        val key = currentUserKey()
            ?: return MemberSignInWriteOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )

        // Check local cache first
        if (summaryDao.get(key.tenantId, key.userId)?.todaySignIn == true) {
            return MemberSignInWriteOutcome.AlreadySigned
        }

        return try {
            // Call server directly and wait for result
            val summaryResponse = remote.createSignIn()
            val summaryEntity = summaryResponse.toEntity(key.tenantId, key.userId)

            // Cache the confirmed result
            summaryDao.upsert(summaryEntity)

            MemberSignInWriteOutcome.Success(summaryEntity.toDomain())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            val error = failure.toDataError()
            // Server rejected, possibly already signed
            if (error is DataError.Remote && error == DataError.Remote.CONFLICT) {
                MemberSignInWriteOutcome.AlreadySigned
            } else {
                MemberSignInWriteOutcome.Failed(error)
            }
        }
    }

    override suspend fun refresh(
        pageNo: Int,
        pageSize: Int,
        force: Boolean,
    ): MemberSignInRefreshOutcome {
        val tenantId = tenantState.tenantId.value
            ?: return MemberSignInRefreshOutcome.Failed(
                DataError.Validation(ValidationReason.TENANT_REQUIRED),
            )
        val session = sessionManager.current()
        val userKey = if (session.isAuthenticated) {
            session.user?.id?.let { SignInUserKey(tenantId, it) }
        } else {
            null
        }
        val normalizedPageNo = pageNo.coerceAtLeast(1)
        val normalizedPageSize = pageSize.coerceIn(1, 200)
        val refreshKey = SignInRefreshKey(
            tenantId = tenantId,
            userId = userKey?.userId,
            pageNo = normalizedPageNo,
            pageSize = normalizedPageSize,
        )
        try {
            val attempt = refreshCoordinator.run(
                key = refreshKey,
                force = force,
                ttlMillis = cacheDuration.inWholeMilliseconds,
                operation = {
                    val errors = mutableListOf<DataError>()
                    var totalRecords = 0L
                    try {
                        val configEntities = remote.signInConfigs().mapNotNull { it.toEntity(tenantId) }
                        configDao.replaceAll(tenantId, configEntities)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (failure: Exception) {
                        errors += failure.toDataError()
                    }

                    if (userKey != null) {
                        try {
                            summaryDao.upsert(remote.signInSummary().toEntity(userKey.tenantId, userKey.userId))
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (failure: Exception) {
                            errors += failure.toDataError()
                        }

                        try {
                            val page = remote.signInRecordPage(normalizedPageNo, normalizedPageSize)
                            val entities = page.list.map { it.toEntity(userKey.tenantId, userKey.userId) }
                            if (normalizedPageNo == 1) {
                                recordDao.replaceAll(userKey.tenantId, userKey.userId, entities)
                            } else {
                                recordDao.upsertAll(entities)
                            }
                            totalRecords = page.total ?: entities.size.toLong()
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (failure: Exception) {
                            errors += failure.toDataError()
                        }
                    }

                    if (errors.isEmpty()) {
                        totalRecords
                    } else {
                        throw im.hikaru.ruoyi.client.core.error.DataException(errors.first())
                    }
                },
            )
            return when (attempt) {
                RefreshAttempt.Skipped -> MemberSignInRefreshOutcome.Skipped
                is RefreshAttempt.Updated -> MemberSignInRefreshOutcome.Updated(attempt.value)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return MemberSignInRefreshOutcome.Failed(failure.toDataError())
        }
    }

    private fun currentUserKey(): SignInUserKey? {
        val tenantId = tenantState.tenantId.value ?: return null
        val session = sessionManager.current()
        return session.user?.id
            ?.takeIf { session.isAuthenticated }
            ?.let { userId -> SignInUserKey(tenantId, userId) }
    }
}

private data class SignInUserKey(val tenantId: Long, val userId: Long)

private data class SignInRefreshKey(
    val tenantId: Long,
    val userId: Long?,
    val pageNo: Int,
    val pageSize: Int,
)
