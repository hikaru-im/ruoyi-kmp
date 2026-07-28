package im.hikaru.ruoyi.client.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OutboxCommandFactoryTest {
    @Test
    fun createsPendingCommandWithStableScopeAndId() {
        val factory = OutboxCommandFactory(
            clock = AppClock { 1_234L },
            commandIdGenerator = CommandIdGenerator { "command-1" },
        )

        val entity = factory.create(
            scope = OutboxScope(tenantId = 1L, userId = 7L),
            command = NewOutboxCommand(
                aggregateType = "member-address",
                aggregateId = "42",
                operation = "update",
                payload = "{}",
                baseVersion = 3L,
            ),
        )

        assertEquals("command-1", entity.commandId)
        assertEquals(1L, entity.tenantId)
        assertEquals(7L, entity.userId)
        assertEquals(OutboxStatus.Pending.storageValue, entity.status)
        assertEquals(1_234L, entity.nextRetryAt)
        assertEquals(0, entity.retryCount)
    }

    @Test
    fun rejectsBlankCommandIdentity() {
        val factory = OutboxCommandFactory(
            clock = AppClock { 0L },
            commandIdGenerator = CommandIdGenerator { "command-1" },
        )

        assertFailsWith<IllegalArgumentException> {
            factory.create(
                OutboxScope(1L, 1L),
                NewOutboxCommand(aggregateType = "", operation = "update", payload = "{}"),
            )
        }
    }

    @Test
    fun backoffDoublesUntilMaximum() {
        val backoff = ExponentialBackoff(baseDelayMillis = 1_000, maxDelayMillis = 8_000)

        assertEquals(1_000, backoff.delayMillis(0))
        assertEquals(2_000, backoff.delayMillis(1))
        assertEquals(8_000, backoff.delayMillis(3))
        assertEquals(8_000, backoff.delayMillis(20))
    }
}
