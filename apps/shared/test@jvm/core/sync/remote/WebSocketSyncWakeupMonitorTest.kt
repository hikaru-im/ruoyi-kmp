package im.hikaru.ruoyi.client.core.sync.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WebSocketSyncWakeupMonitorTest {
    @Test
    fun buildsWebSocketUrlFromTheApiOrigin() {
        assertEquals(
            "ws://127.0.0.1:48080/infra/ws",
            syncWebSocketUrl("http://127.0.0.1:48080/api?ignored=true"),
        )
        assertEquals(
            "wss://api.example.com/infra/ws",
            syncWebSocketUrl("https://api.example.com/app-api"),
        )
    }

    @Test
    fun decodesOnlyValidSyncChangeHints() {
        val notification = decodeSyncChangeNotification(
            """{"type":"sync-change","content":"{\"resource\":\"member-address\",\"cursor\":42}"}""",
        )

        assertEquals("member-address", notification?.resource)
        assertEquals(42L, notification?.cursor)
        assertNull(decodeSyncChangeNotification("pong"))
        assertNull(decodeSyncChangeNotification("""{"type":"notice","content":"{}"}"""))
        assertNull(
            decodeSyncChangeNotification(
                """{"type":"sync-change","content":"{\"resource\":\"\",\"cursor\":-1}"}""",
            ),
        )
        assertNull(decodeSyncChangeNotification("not-json"))
    }
}
