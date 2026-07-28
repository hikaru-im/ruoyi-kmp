package im.hikaru.ruoyi.app

import im.hikaru.ruoyi.contracts.sync.SYNC_PUSH_CURSOR_KEY
import im.hikaru.ruoyi.contracts.sync.SYNC_PUSH_RESOURCE_KEY
import im.hikaru.ruoyi.contracts.sync.SYNC_PUSH_TYPE_KEY
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class RuoYiFirebaseMessagingService : FirebaseMessagingService() {
    override fun onRegistered(installationId: String) {
        super.onRegistered(installationId)
        applicationInstance()?.updateSystemPushToken(installationId)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        applicationInstance()?.handleSystemPush(
            type = data[SYNC_PUSH_TYPE_KEY],
            resource = data[SYNC_PUSH_RESOURCE_KEY],
            cursor = data[SYNC_PUSH_CURSOR_KEY],
        )
    }

    override fun onDeletedMessages() {
        super.onDeletedMessages()
        AndroidSyncWorkScheduler.scheduleImmediate(this)
    }

    private fun applicationInstance(): RuoYiApplication? = application as? RuoYiApplication
}
