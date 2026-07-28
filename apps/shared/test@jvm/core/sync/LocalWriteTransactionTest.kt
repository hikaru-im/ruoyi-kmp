package im.hikaru.ruoyi.client.core.sync

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import im.hikaru.ruoyi.client.core.database.AppDatabase
import im.hikaru.ruoyi.client.core.database.buildAppDatabase
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressEntity
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import im.hikaru.ruoyi.client.core.error.DataException

class LocalWriteTransactionTest {
    @Test
    fun commitsBusinessMutationAndOutboxTogether() = withDatabase { database ->
        val scheduler = CountingSyncScheduler()
        val transaction = transaction(database, scheduler)

        transaction.commit(
            scope = OutboxScope(tenantId = 1L, userId = 7L),
            command = NewOutboxCommand(
                aggregateType = "member-address",
                aggregateId = "42",
                operation = "update",
                payload = "{\"id\":42}",
            ),
        ) {
            database.memberAddressDao().upsertAll(listOf(address()))
        }

        val savedAddress = database.memberAddressDao().observeAll(1L, 7L).first().single()
        val command = database.outboxCommandDao().get("command-1")

        assertEquals(42L, savedAddress.addressId)
        assertNotNull(command)
        assertEquals(OutboxStatus.Pending.storageValue, command.status)
        assertEquals(1, scheduler.requests)
    }

    @Test
    fun rollsBackBusinessMutationWhenCommandTransactionFails() = withDatabase { database ->
        val scheduler = CountingSyncScheduler()
        val transaction = transaction(database, scheduler)

        assertFailsWith<IllegalStateException> {
            transaction.commit(
                scope = OutboxScope(tenantId = 1L, userId = 7L),
                command = NewOutboxCommand(
                    aggregateType = "member-address",
                    aggregateId = "42",
                    operation = "update",
                    payload = "{}",
                ),
            ) {
                database.memberAddressDao().upsertAll(listOf(address()))
                error("stop transaction")
            }
        }

        assertTrue(database.memberAddressDao().observeAll(1L, 7L).first().isEmpty())
        assertNull(database.outboxCommandDao().get("command-1"))
        assertEquals(0, scheduler.requests)
    }

    @Test
    fun coalescesRepeatedPendingEditsWithoutChangingCommandIdentityOrBaseVersion() = withDatabase { database ->
        val scheduler = CountingSyncScheduler()
        val transaction = transaction(database, scheduler)
        val scope = OutboxScope(tenantId = 1L, userId = 7L)

        transaction.commitLatest(
            scope,
            NewOutboxCommand("member-address", "42", "update", "{\"name\":\"First\"}", 1),
        ) { database.memberAddressDao().upsert(address().copy(name = "First")) }
        transaction.commitLatest(
            scope,
            NewOutboxCommand("member-address", "42", "update", "{\"name\":\"Latest\"}", 1),
        ) { database.memberAddressDao().upsert(address().copy(name = "Latest")) }

        val ready = database.outboxCommandDao().findReady(1, 7, 10_000, 10)
        assertEquals(1, ready.size)
        assertEquals("command-1", ready.single().commandId)
        assertEquals(1, ready.single().baseVersion)
        assertEquals("{\"name\":\"Latest\"}", ready.single().payload)
        assertEquals("Latest", database.memberAddressDao().get(1, 7, 42)?.name)
        assertEquals(2, scheduler.requests)
    }

    @Test
    fun doesNotCoalesceDifferentOperationsForTheSameAggregate() = withDatabase { database ->
        val transaction = transaction(database, CountingSyncScheduler())
        val scope = OutboxScope(tenantId = 1L, userId = 7L)
        transaction.commitLatest(
            scope,
            NewOutboxCommand("member-address", "-1", "create", "{\"name\":\"First\"}", null),
        ) {}

        assertFailsWith<DataException> {
            transaction.commitLatest(
                scope,
                NewOutboxCommand("member-address", "-1", "update", "{\"name\":\"Wrong\"}", null),
            ) {}
        }

        assertEquals(
            "{\"name\":\"First\"}",
            database.outboxCommandDao().get("command-1")?.payload,
        )
    }

    private fun transaction(
        database: AppDatabase,
        scheduler: SyncScheduler,
    ): LocalWriteTransaction = LocalWriteTransaction(
        database = database,
        outboxDao = database.outboxCommandDao(),
        commandFactory = OutboxCommandFactory(
            clock = AppClock { 10_000L },
            commandIdGenerator = CommandIdGenerator { "command-1" },
        ),
        syncScheduler = scheduler,
    )

    private fun address(): MemberAddressEntity = MemberAddressEntity(
        tenantId = 1L,
        userId = 7L,
        addressId = 42L,
        name = "Member",
        mobile = "13800000000",
        areaId = 100L,
        areaName = "Area",
        detailAddress = "Street 1",
        defaultStatus = true,
    )

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("ruoyi-kmp-outbox-test")
        val database = buildAppDatabase(
            Room.databaseBuilder<AppDatabase>(directory.resolve("test.db").toString()),
            BundledSQLiteDriver(),
            Dispatchers.IO,
        )
        try {
            block(database)
        } finally {
            database.close()
            directory.toFile().deleteRecursively()
        }
    }
}

private class CountingSyncScheduler : SyncScheduler {
    var requests: Int = 0
        private set

    override fun requestSync() {
        requests += 1
    }
}
