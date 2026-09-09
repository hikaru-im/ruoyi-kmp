package im.hikaru.ruoyi.client.core.presentation

import im.hikaru.ruoyi.client.core.error.DataError
import im.hikaru.ruoyi.client.core.error.ValidationReason

/** Temporary string adapter until Compose resources own all localized error copy. */
fun DataError.toUiMessage(): String = when (this) {
    is DataError.Api -> serverMessage?.takeIf(String::isNotBlank) ?: "服务端拒绝了本次请求"
    is DataError.Validation -> when (reason) {
        ValidationReason.TENANT_REQUIRED -> "请先选择租户"
        ValidationReason.AUTHENTICATION_REQUIRED -> "请先登录会员账号"
        ValidationReason.USER_REQUIRED -> "当前会员信息不可用"
        ValidationReason.INVALID_RESPONSE -> "服务端返回的数据无效"
        ValidationReason.INVALID_ARGUMENT -> "请求参数无效"
    }
    DataError.Remote.BAD_REQUEST -> "请求参数有误"
    DataError.Remote.REQUEST_TIMEOUT -> "请求超时，请稍后重试"
    DataError.Remote.UNAUTHORIZED -> "登录状态已失效，请重新登录"
    DataError.Remote.FORBIDDEN -> "当前账号无权执行此操作"
    DataError.Remote.NOT_FOUND -> "没有找到请求的数据"
    DataError.Remote.CONFLICT -> "数据已发生变化，请刷新后重试"
    DataError.Remote.SYNC_CONFLICT -> "数据已发生变化，请刷新后重试"
    DataError.Remote.SYNC_NOT_ALLOWED -> "当前操作不允许同步"
    DataError.Remote.SYNC_REJECTED -> "服务端拒绝了同步操作"
    DataError.Remote.TOO_MANY_REQUESTS -> "操作过于频繁，请稍后重试"
    DataError.Remote.NO_INTERNET -> "网络不可用，已保留本地数据"
    DataError.Remote.PAYLOAD_TOO_LARGE -> "提交的数据过大"
    DataError.Remote.SERVER_ERROR -> "服务端暂时异常"
    DataError.Remote.SERVICE_UNAVAILABLE -> "服务暂时不可用"
    DataError.Remote.SERIALIZATION -> "服务端数据格式无法识别"
    DataError.Remote.UNKNOWN -> "请求失败，请稍后重试"
    DataError.Local.DISK_FULL -> "本地存储空间不足"
    DataError.Local.NOT_FOUND -> "本地数据不存在"
    DataError.Local.SYNC_COMMAND_INVALID -> "本地同步数据无效"
    DataError.Local.SYNC_RECEIPT_INVALID -> "服务端同步响应无效"
    DataError.Local.UNKNOWN -> "本地数据读取失败"
    DataError.Connection.NOT_CONNECTED -> "连接尚未建立"
    DataError.Connection.MESSAGE_SEND_FAILED -> "消息发送失败"
    DataError.Unknown -> "操作失败，请稍后重试"
}
