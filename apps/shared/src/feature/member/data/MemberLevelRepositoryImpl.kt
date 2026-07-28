package im.hikaru.ruoyi.client.feature.member.data

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.core.refresh.KeyedRefreshCoordinator
import im.hikaru.ruoyi.client.core.refresh.RefreshAttempt
import im.hikaru.ruoyi.client.feature.member.data.local.MemberLevelDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberLevelEntity
import im.hikaru.ruoyi.client.feature.member.data.local.toDomain
import im.hikaru.ruoyi.client.feature.member.data.remote.MemberLevelRemoteDataSource
import im.hikaru.ruoyi.client.feature.member.domain.MemberLevel
import im.hikaru.ruoyi.client.feature.member.domain.MemberLevelRepository
import im.hikaru.ruoyi.client.feature.member.domain.RefreshOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.minutes

class MemberLevelRepositoryImpl(
    private val dao: MemberLevelDao,
    private val remote: MemberLevelRemoteDataSource,
    private val tenantState: AppTenantState,
) : MemberLevelRepository {
    private val refreshCoordinator = KeyedRefreshCoordinator<Long>()
    private val cacheDuration = 15.minutes

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeLevels(): Flow<List<MemberLevel>> =
        tenantState.tenantId
            .flatMapLatest { tenantId ->
                if (tenantId == null) flowOf(emptyList<MemberLevelEntity>()) else dao.observeAll(tenantId)
            }
            .map { entities -> entities.map(MemberLevelEntity::toDomain) }

    override suspend fun refreshIfStale(force: Boolean): RefreshOutcome {
        val tenantId = tenantState.tenantId.value
            ?: return RefreshOutcome.Failed(DataError.Validation(ValidationReason.TENANT_REQUIRED))

        try {
            return when (refreshCoordinator.run(
                key = tenantId,
                force = force,
                ttlMillis = cacheDuration.inWholeMilliseconds,
            ) {
                val entities = remote.fetchLevels(tenantId).mapNotNull { response ->
                    val level = response.level ?: return@mapNotNull null
                    MemberLevelEntity(
                        tenantId = tenantId,
                        level = level,
                        name = response.name.orEmpty(),
                        experience = response.experience ?: 0,
                        discountPercent = response.discountPercent ?: 100,
                        icon = response.icon,
                        backgroundUrl = response.backgroundUrl,
                    )
                }
                dao.replaceAll(tenantId, entities)
            }) {
                RefreshAttempt.Skipped -> RefreshOutcome.Skipped
                is RefreshAttempt.Updated -> RefreshOutcome.Updated
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return RefreshOutcome.Failed(failure.toDataError())
        }
    }
}
