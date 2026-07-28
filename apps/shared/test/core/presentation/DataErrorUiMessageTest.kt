package im.hikaru.ruoyi.client.core.presentation

import im.hikaru.ruoyi.client.core.error.DataError
import kotlin.test.Test
import kotlin.test.assertEquals

class DataErrorUiMessageTest {
    @Test
    fun apiErrorUsesServerMessageWhenAvailable() {
        assertEquals(
            "验证码不存在",
            DataError.Api(1_002_010_003, "验证码不存在").toUiMessage(),
        )
    }

    @Test
    fun apiErrorFallsBackWhenServerMessageIsBlank() {
        assertEquals(
            "服务端拒绝了本次请求",
            DataError.Api(500, "").toUiMessage(),
        )
    }
}
