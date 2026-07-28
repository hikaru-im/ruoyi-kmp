package im.hikaru.ruoyi.client.core.sync

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

fun interface SyncScheduler {
    fun requestSync()
}

class SyncRequestBus : SyncScheduler {
    private val mutableRequests = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 1,
    )

    val requests: SharedFlow<Unit> = mutableRequests.asSharedFlow()

    override fun requestSync() {
        mutableRequests.tryEmit(Unit)
    }
}
