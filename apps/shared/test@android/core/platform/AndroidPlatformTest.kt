package im.hikaru.ruoyi.client.core.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidPlatformTest {
    @Test
    fun exposesAndroidPlatformName() {
        assertEquals("Android", platformName())
    }
}
