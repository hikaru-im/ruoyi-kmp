package im.hikaru.ruoyi.client.feature.member.data.local

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

internal fun Long?.toLocalDateTimeText(): String? = this?.let { epochMillis ->
    Instant.fromEpochMilliseconds(epochMillis)
        .toLocalDateTime(TimeZone.currentSystemDefault())
        .toString()
}
