package im.hikaru.ruoyi.client.core.sync

import im.hikaru.ruoyi.contracts.sync.SyncChangeNotification
import kotlinx.coroutines.flow.Flow

interface SyncWakeupMonitor {
    val notifications: Flow<SyncChangeNotification>
}
