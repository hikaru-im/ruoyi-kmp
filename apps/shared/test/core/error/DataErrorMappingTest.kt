package im.hikaru.ruoyi.client.core.error

import im.hikaru.ruoyi.client.core.network.AppApiException
import im.hikaru.ruoyi.client.core.network.requireData
import im.hikaru.ruoyi.client.core.network.toDataError
import im.hikaru.ruoyi.contracts.common.ApiResult
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DataErrorMappingTest {
    @Test
    fun preservesTypedApiError() {
        val failure = AppApiException(
            code = 401,
            message = "expired",
            error = DataError.Remote.UNAUTHORIZED,
        )

        assertEquals(DataError.Remote.UNAUTHORIZED, failure.toDataError())
    }

    @Test
    fun mapsSerializationFailure() {
        assertEquals(
            DataError.Remote.SERIALIZATION,
            SerializationException("bad payload").toDataError(),
        )
    }

    @Test
    fun mapsLocalDiskFullFailure() {
        assertEquals(
            DataError.Local.DISK_FULL,
            IllegalStateException("SQLITE_FULL: database or disk is full").toDataError(),
        )
    }

    @Test
    fun cancellationIsNeverConvertedToDataError() {
        assertFailsWith<CancellationException> {
            CancellationException("cancelled").toDataError()
        }
    }

    @Test
    fun mapsHttpStatusToStableRemoteError() {
        assertEquals(DataError.Remote.UNAUTHORIZED, 401.toDataError())
        assertEquals(DataError.Remote.TOO_MANY_REQUESTS, 429.toDataError())
        assertEquals(DataError.Remote.SERVICE_UNAVAILABLE, 503.toDataError())
    }

    @Test
    fun successfulEnvelopeWithoutDataIsInvalidResponse() {
        val failure = assertFailsWith<AppApiException> {
            ApiResult<Int>(code = ApiResult.SUCCESS_CODE).requireData()
        }

        assertEquals(
            DataError.Validation(ValidationReason.INVALID_RESPONSE),
            failure.error,
        )
    }
}
