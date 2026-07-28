package im.hikaru.ruoyi.client.core.network

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class JvmNetworkMonitorTest {
    @Test
    fun publishesTransitionsAndConvertsProbeFailuresToUnknown() = runTest {
        var availability = NetworkAvailability.Unknown
        var failProbe = false
        val monitor = JvmNetworkMonitor(intervalMillis = 1_000) {
            if (failProbe) error("probe failed") else availability
        }
        val observed = mutableListOf<NetworkAvailability>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            monitor.availability.take(4).toList(observed)
        }

        runCurrent()
        assertEquals(listOf(NetworkAvailability.Unknown), observed)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, observed.size)

        availability = NetworkAvailability.Unavailable
        advanceTimeBy(1_000)
        runCurrent()

        failProbe = true
        advanceTimeBy(1_000)
        runCurrent()

        failProbe = false
        availability = NetworkAvailability.Available
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(
            listOf(
                NetworkAvailability.Unknown,
                NetworkAvailability.Unavailable,
                NetworkAvailability.Unknown,
                NetworkAvailability.Available,
            ),
            observed,
        )
    }

    @Test
    fun rejectsNonPositivePollingIntervals() {
        assertFailsWith<IllegalArgumentException> {
            JvmNetworkMonitor(intervalMillis = 0)
        }
    }

    @Test
    fun defaultProbeAlwaysReturnsAStableAvailabilityValue() {
        assertTrue(currentJvmNetworkAvailability() in NetworkAvailability.entries)
    }
}
