package im.hikaru.ruoyi.client.core.database

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.async.executeSQL
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppDatabaseMigrationTest {
    @Test
    fun migrationsAfterVersionFiveCreateCurrentCacheTables() {
        val directory = Files.createTempDirectory("ruoyi-kmp-migration-test")
        val connection = BundledSQLiteDriver().open(directory.resolve("migration.db").toString())
        try {
            runBlocking {
                connection.executeSQL(
                    """
                    CREATE TABLE `member_profiles` (
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `nickname` TEXT,
                        `avatar` TEXT,
                        `mobile` TEXT,
                        `email` TEXT,
                        `sex` INTEGER,
                        `point` INTEGER NOT NULL,
                        `experience` INTEGER NOT NULL,
                        `brokerage_enabled` INTEGER NOT NULL,
                        `level_id` INTEGER,
                        `level_name` TEXT,
                        `level_value` INTEGER,
                        `level_icon` TEXT,
                        PRIMARY KEY(`tenant_id`, `user_id`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE TABLE `member_addresses` (
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `address_id` INTEGER NOT NULL,
                        `name` TEXT,
                        `mobile` TEXT,
                        `area_id` INTEGER,
                        `area_name` TEXT,
                        `detail_address` TEXT,
                        `default_status` INTEGER NOT NULL,
                        PRIMARY KEY(`tenant_id`, `user_id`, `address_id`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE TABLE `outbox_commands` (
                        `command_id` TEXT NOT NULL,
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `aggregate_type` TEXT NOT NULL,
                        `aggregate_id` TEXT,
                        `operation` TEXT NOT NULL,
                        `payload` TEXT NOT NULL,
                        `base_version` INTEGER,
                        `status` TEXT NOT NULL,
                        `retry_count` INTEGER NOT NULL,
                        `next_retry_at` INTEGER NOT NULL,
                        `last_error` TEXT,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`command_id`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    INSERT INTO `outbox_commands` VALUES (
                        'legacy-conflict', 1, 7, 'member-address', '42', 'update',
                        '{"id":42}', 1, 'CONFLICT', 0, 0, 'VERSION_CONFLICT', 10, 20
                    )
                    """.trimIndent(),
                )
                AppDatabaseMigrations.all.drop(4).forEach { migration ->
                    migration.migrate(connection)
                }
            }

            val tables = connection.tableNames()
            assertTrue("member_social_users" in tables)
            assertTrue("member_social_templates" in tables)
            assertTrue("app_areas" in tables)
            assertTrue("app_dict_data" in tables)
            assertTrue("app_tenants" in tables)
            assertTrue("sync_cursors" in tables)
            assertTrue("sync_conflicts" in tables)
            assertTrue("version" in connection.columnNames("member_addresses"))
            assertTrue("deleted" in connection.columnNames("member_addresses"))
            assertTrue("profile_version" in connection.columnNames("member_profiles"))
            assertEquals(
                "VERSION_CONFLICT",
                connection.singleText(
                    "SELECT reason FROM sync_conflicts WHERE command_id = 'legacy-conflict'",
                ),
            )
        } finally {
            connection.close()
            directory.toFile().deleteRecursively()
        }
    }
}

private fun SQLiteConnection.singleText(sql: String): String? = prepare(sql).use { statement ->
    if (statement.step()) statement.getText(0) else null
}

private fun SQLiteConnection.columnNames(table: String): Set<String> {
    val names = mutableSetOf<String>()
    prepare("PRAGMA table_info(`$table`)").use { statement ->
        while (statement.step()) {
            names += statement.getText(1)
        }
    }
    return names
}

private fun SQLiteConnection.tableNames(): Set<String> {
    val names = mutableSetOf<String>()
    prepare("SELECT name FROM sqlite_master WHERE type = 'table'").use { statement ->
        while (statement.step()) {
            names += statement.getText(0)
        }
    }
    return names
}
