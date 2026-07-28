package im.hikaru.ruoyi.client.feature.system.data

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason
import im.hikaru.ruoyi.client.core.error.toDataError
import im.hikaru.ruoyi.client.core.refresh.KeyedRefreshCoordinator
import im.hikaru.ruoyi.client.core.refresh.RefreshAttempt
import im.hikaru.ruoyi.client.core.session.AppTenantState
import im.hikaru.ruoyi.client.feature.system.data.local.AppAreaDao
import im.hikaru.ruoyi.client.feature.system.data.local.AppDictDataDao
import im.hikaru.ruoyi.client.feature.system.data.local.flatten
import im.hikaru.ruoyi.client.feature.system.data.local.toDomain
import im.hikaru.ruoyi.client.feature.system.data.local.toEntity
import im.hikaru.ruoyi.client.feature.system.domain.AppAreaNode
import im.hikaru.ruoyi.client.feature.system.domain.AppAreaRepository
import im.hikaru.ruoyi.client.feature.system.domain.AppDataRefreshOutcome
import im.hikaru.ruoyi.client.feature.system.domain.AppDictData
import im.hikaru.ruoyi.client.feature.system.domain.AppDictRepository
import im.hikaru.ruoyi.client.feature.system.domain.AppTenantRepository
import im.hikaru.ruoyi.client.feature.system.domain.TenantEnsureResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlin.time.Duration.Companion.hours

class AppAreaRepositoryImpl(
    private val dao: AppAreaDao,
    private val remote: AppSystemRemoteDataSource,
) : AppAreaRepository {
    private val refreshCoordinator = KeyedRefreshCoordinator<Unit>()
    private val cacheDuration = 24.hours

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeTree(): Flow<List<AppAreaNode>> = dao.observeAll().map { rows ->
        val byParent = rows.groupBy { it.parentId }
        fun build(parentId: Int?): List<AppAreaNode> = byParent[parentId]
            .orEmpty()
            .sortedBy { it.areaId }
            .map { row ->
                AppAreaNode(
                    id = row.areaId,
                    name = row.name,
                    children = build(row.areaId),
                )
            }
        build(null)
    }

    override suspend fun refreshIfStale(force: Boolean): AppDataRefreshOutcome {
        try {
            return when (refreshCoordinator.run(
                key = Unit,
                force = force,
                ttlMillis = cacheDuration.inWholeMilliseconds,
            ) {
                val rows = buildList {
                    remote.areaTree().forEach { it.flatten(output = this) }
                }
                dao.replaceAll(rows)
            }) {
                RefreshAttempt.Skipped -> AppDataRefreshOutcome.Skipped
                is RefreshAttempt.Updated -> AppDataRefreshOutcome.Updated
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return AppDataRefreshOutcome.Failed(failure.toDataError())
        }
    }
}

class AppDictRepositoryImpl(
    private val dao: AppDictDataDao,
    private val remote: AppSystemRemoteDataSource,
    private val tenantState: AppTenantState,
    private val tenantRepository: AppTenantRepository,
) : AppDictRepository {
    private val refreshCoordinator = KeyedRefreshCoordinator<DictKey>()
    private val cacheDuration = 24.hours

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeType(type: String): Flow<List<AppDictData>> = tenantState.tenantId
        .flatMapLatest { tenantId ->
            if (tenantId == null) flowOf(emptyList()) else dao.observeType(tenantId, type)
        }
        .map { rows -> rows.map { it.toDomain() } }

    override suspend fun refreshType(type: String, force: Boolean): AppDataRefreshOutcome =
        refreshTypeInternal(type, force)

    private suspend fun refreshTypeInternal(type: String, force: Boolean): AppDataRefreshOutcome {
        val tenantId = ensureTenantId()
            ?: return AppDataRefreshOutcome.Failed(DataError.Validation(ValidationReason.TENANT_REQUIRED))
        val key = DictKey(tenantId, type)
        try {
            return when (refreshCoordinator.run(
                key = key,
                force = force,
                ttlMillis = cacheDuration.inWholeMilliseconds,
            ) {
                val rows = remote.dictData(type).mapNotNull { it.toEntity(tenantId, type) }
                dao.replaceType(tenantId, type, rows)
            }) {
                RefreshAttempt.Skipped -> AppDataRefreshOutcome.Skipped
                is RefreshAttempt.Updated -> AppDataRefreshOutcome.Updated
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return AppDataRefreshOutcome.Failed(failure.toDataError())
        }
    }

    private suspend fun ensureTenantId(): Long? {
        tenantState.tenantId.value?.let { return it }
        return when (tenantRepository.ensureTenant()) {
            TenantEnsureResult.Selected -> tenantState.tenantId.value
            is TenantEnsureResult.Failed -> null
        }
    }
}

private data class DictKey(val tenantId: Long, val type: String)
