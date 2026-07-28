package im.hikaru.ruoyi.client.feature.member.data

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.refresh.KeyedRefreshCoordinator
import im.hikaru.ruoyi.client.core.refresh.RefreshAttempt
import im.hikaru.ruoyi.client.core.session.AppSessionManager
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.feature.member.data.local.MemberPointRecordDao
import im.hikaru.ruoyi.client.feature.member.data.local.toDomain
import im.hikaru.ruoyi.client.feature.member.data.local.toEntity
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberBenefitsRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.domain.MemberPageRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRecord
import im.hikaru.ruoyi.client.feature.member.domain.MemberPointRepository
import im.hikaru.ruoyi.contracts.app.member.MemberPointRecordQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.minutes

class MemberPointRepositoryImpl(
    private val dao: MemberPointRecordDao,
    private val remote: MemberBenefitsRemoteDataSource,
    private val tenantState: AppTenantState,
    private val sessionManager: AppSessionManager,
) : MemberPointRepository {
    private val refreshCoordinator = KeyedRefreshCoordinator<PointPageKey>()
    private val cacheDuration = 5.minutes

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeRecords(): Flow<List<MemberPointRecord>> = combine(
        tenantState.tenantId,
        sessionManager.session,
    ) { tenantId, session ->
        if (tenantId == null || !session.isAuthenticated) {
            null
        } else {
            session.user?.id?.let { userId -> PointUserKey(tenantId, userId) }
        }
    }.flatMapLatest { key ->
        if (key == null) {
            flowOf(emptyList())
        } else {
            dao.observeAll(key.tenantId, key.userId).map { items ->
                items.map { it.toDomain() }
            }
        }
    }

    override suspend fun refreshPage(
        pageNo: Int,
        pageSize: Int,
        addStatus: Boolean?,
        force: Boolean,
    ): MemberPageRefreshOutcome {
        val userKey = currentUserKey()
            ?: return MemberPageRefreshOutcome.Failed(
                DataError.Validation(ValidationReason.AUTHENTICATION_REQUIRED),
            )
        val normalizedQuery = MemberPointRecordQuery(
            pageNo = pageNo.coerceAtLeast(1),
            pageSize = pageSize.coerceIn(1, 200),
            addStatus = addStatus,
        )
        val cacheKey = PointPageKey(userKey, normalizedQuery)

        try {
            return when (val attempt = refreshCoordinator.run(
                key = cacheKey,
                force = force,
                ttlMillis = cacheDuration.inWholeMilliseconds,
            ) {
                val page = remote.pointPage(normalizedQuery)
                val entities = page.list.mapNotNull { it.toEntity(userKey.tenantId, userKey.userId) }
                if (normalizedQuery.pageNo == 1) {
                    dao.replaceAll(userKey.tenantId, userKey.userId, entities)
                } else {
                    dao.upsertAll(entities)
                }
                page.total ?: entities.size.toLong()
            }) {
                RefreshAttempt.Skipped -> MemberPageRefreshOutcome.Skipped
                is RefreshAttempt.Updated -> MemberPageRefreshOutcome.Updated(
                    pageNo = normalizedQuery.pageNo,
                    total = attempt.value,
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return MemberPageRefreshOutcome.Failed(failure.toDataError())
        }
    }

    private fun currentUserKey(): PointUserKey? {
        val tenantId = tenantState.tenantId.value ?: return null
        val session = sessionManager.current()
        if (!session.isAuthenticated) return null
        val userId = session.user?.id ?: return null
        return PointUserKey(tenantId, userId)
    }
}

private data class PointUserKey(val tenantId: Long, val userId: Long)

private data class PointPageKey(
    val user: PointUserKey,
    val query: MemberPointRecordQuery,
)
