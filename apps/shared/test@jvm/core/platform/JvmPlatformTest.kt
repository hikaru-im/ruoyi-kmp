package im.hikaru.ruoyi.client.core.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class JvmPlatformTest {
    @Test
    fun exposesDesktopPlatformName() {
        assertEquals("Desktop", platformName())
    }
}
