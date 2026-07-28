package im.hikaru.ruoyi.app

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import im.hikaru.ruoyi.client.di.initializeAndroidKoin
import im.hikaru.ruoyi.client.core.sync.ScheduledSyncRunner
import im.hikaru.ruoyi.client.core.sync.SystemPushCoordinator
import im.hikaru.ruoyi.contracts.sync.SyncPushPlatform
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class RuoYiApplication : Application(), Configuration.Provider {
    private lateinit var syncRunner: ScheduledSyncRunner
    private lateinit var systemPushCoordinator: SystemPushCoordinator
    private val syncWorkerFactory = AndroidSyncWorkerFactory { syncRunner }

    override val workManagerConfiguration: Configuration =
        createWorkManagerConfiguration(syncWorkerFactory)

    override fun onCreate() {
        super.onCreate()
        val runtime = initializeAndroidKoin(
            context = this,
            onSystemPushWakeup = { AndroidSyncWorkScheduler.scheduleImmediate(this) },
        )
        syncRunner = runtime.scheduledSyncRunner
        systemPushCoordinator = runtime.systemPushCoordinator
        AndroidSyncWorkScheduler.schedule(this)
        initializeFirebaseMessaging()
    }

    fun updateSystemPushToken(token: String) {
        systemPushCoordinator.updateDeviceToken(SyncPushPlatform.ANDROID, token)
    }

    fun handleSystemPush(type: String?, resource: String?, cursor: String?): Boolean =
        systemPushCoordinator.handleNotification(type, resource, cursor)

    private fun initializeFirebaseMessaging() {
        val firebaseApp = FirebaseApp.initializeApp(this)
            ?: loadFirebaseClientOptions()?.let { options ->
                FirebaseApp.initializeApp(this, options.toFirebaseOptions())
            }
            ?: return
        FirebaseMessaging.getInstance().register().addOnFailureListener { failure ->
            Log.w(TAG, "Unable to register this installation with Firebase Messaging", failure)
        }
    }

    private fun loadFirebaseClientOptions(): FirebaseClientOptions? {
        val stream = javaClass.classLoader?.getResourceAsStream(FIREBASE_CONFIG_RESOURCE) ?: return null
        return runCatching {
            stream.bufferedReader().use { reader ->
                parseFirebaseClientOptions(reader.readText(), packageName)
            }
        }.onFailure { failure ->
            Log.w(TAG, "Unable to read $FIREBASE_CONFIG_RESOURCE", failure)
        }.getOrNull()
    }

    private companion object {
        const val TAG = "RuoYiApplication"
        const val FIREBASE_CONFIG_RESOURCE = "google-services.json"
    }
}

internal data class FirebaseClientOptions(
    val applicationId: String,
    val apiKey: String,
    val senderId: String,
    val projectId: String,
    val storageBucket: String?,
) {
    fun toFirebaseOptions(): FirebaseOptions = FirebaseOptions.Builder()
        .setApplicationId(applicationId)
        .setApiKey(apiKey)
        .setGcmSenderId(senderId)
        .setProjectId(projectId)
        .apply { storageBucket?.let(::setStorageBucket) }
        .build()
}

internal fun parseFirebaseClientOptions(content: String, packageName: String): FirebaseClientOptions {
    val root = Json.parseToJsonElement(content).jsonObject
    val project = requireNotNull(root["project_info"]?.jsonObject) { "Missing project_info" }
    val client = root["client"]?.jsonArray
        ?.asSequence()
        ?.map { it.jsonObject }
        ?.firstOrNull { candidate ->
            candidate["client_info"]?.jsonObject
                ?.get("android_client_info")?.jsonObject
                ?.get("package_name")?.jsonPrimitive?.content == packageName
        }
        ?: error("No Firebase client is configured for $packageName")
    val clientInfo = requireNotNull(client["client_info"]?.jsonObject) { "Missing client_info" }
    val apiKey = client["api_key"]?.jsonArray
        ?.firstOrNull()?.jsonObject
        ?.get("current_key")?.jsonPrimitive?.content

    return FirebaseClientOptions(
        applicationId = clientInfo.requiredString("mobilesdk_app_id"),
        apiKey = requireNotNull(apiKey?.takeIf(String::isNotBlank)) { "Missing api_key.current_key" },
        senderId = project.requiredString("project_number"),
        projectId = project.requiredString("project_id"),
        storageBucket = project["storage_bucket"]?.jsonPrimitive?.content?.takeIf(String::isNotBlank),
    )
}

private fun kotlinx.serialization.json.JsonObject.requiredString(key: String): String =
    requireNotNull(this[key]?.jsonPrimitive?.content?.takeIf(String::isNotBlank)) { "Missing $key" }
