package im.hikaru.ruoyi.client.core.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class IosPlatformTest {
    @Test
    fun exposesIosPlatformName() {
        assertEquals("iOS", platformName())
    }
}
