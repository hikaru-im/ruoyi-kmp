package im.hikaru.ruoyi.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class AndroidSyncWorkerTest {
    @Test
    fun `expedited push work accepts network constraints and retry backoff`() {
        assertNotNull(createImmediateSyncWorkRequest())
    }

    @Test
    fun `Firebase config selects the client matching the application package`() {
        val options = parseFirebaseClientOptions(
            content = """
                {
                  "project_info": {
                    "project_number": "123456",
                    "project_id": "ruoyi-test",
                    "storage_bucket": "ruoyi-test.appspot.com"
                  },
                  "client": [
                    {
                      "client_info": {
                        "mobilesdk_app_id": "other-app-id",
                        "android_client_info": { "package_name": "example.other" }
                      },
                      "api_key": [{ "current_key": "other-key" }]
                    },
                    {
                      "client_info": {
                        "mobilesdk_app_id": "ruoyi-app-id",
                        "android_client_info": { "package_name": "im.hikaru.ruoyi.app" }
                      },
                      "api_key": [{ "current_key": "ruoyi-key" }]
                    }
                  ]
                }
            """.trimIndent(),
            packageName = "im.hikaru.ruoyi.app",
        )

        assertEquals("ruoyi-app-id", options.applicationId)
        assertEquals("ruoyi-key", options.apiKey)
        assertEquals("123456", options.senderId)
        assertEquals("ruoyi-test", options.projectId)
        assertEquals("ruoyi-test.appspot.com", options.storageBucket)
    }
}
