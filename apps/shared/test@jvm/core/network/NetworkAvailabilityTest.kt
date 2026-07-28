package im.hikaru.ruoyi.client.core.network

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class NetworkAvailabilityTest {
    @Test
    fun unknownMonitorDoesNotPretendTheNetworkIsAvailable() = runTest {
        assertEquals(NetworkAvailability.Unknown, UnknownNetworkMonitor.availability.first())
    }
}
