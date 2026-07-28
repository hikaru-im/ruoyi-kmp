package im.hikaru.ruoyi.client.core.database

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.async.executeSQL

object AppDatabaseMigrations {
    val all: Array<Migration> = arrayOf(
        object : Migration(1, 2) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_profiles` (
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
            }
        },
        object : Migration(2, 3) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_addresses` (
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
            }
        },
        object : Migration(3, 4) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_experience_records` (
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `record_key` TEXT NOT NULL,
                        `title` TEXT,
                        `experience` INTEGER NOT NULL,
                        `description` TEXT,
                        `create_time` TEXT,
                        PRIMARY KEY(`tenant_id`, `user_id`, `record_key`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_point_records` (
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `record_id` INTEGER NOT NULL,
                        `title` TEXT,
                        `description` TEXT,
                        `point` INTEGER NOT NULL,
                        `create_time` TEXT,
                        PRIMARY KEY(`tenant_id`, `user_id`, `record_id`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_sign_in_configs` (
                        `tenant_id` INTEGER NOT NULL,
                        `day` INTEGER NOT NULL,
                        `point` INTEGER NOT NULL,
                        PRIMARY KEY(`tenant_id`, `day`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_sign_in_records` (
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `record_key` TEXT NOT NULL,
                        `day` INTEGER NOT NULL,
                        `point` INTEGER NOT NULL,
                        `experience` INTEGER NOT NULL,
                        `create_time` TEXT,
                        PRIMARY KEY(`tenant_id`, `user_id`, `record_key`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_sign_in_summaries` (
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `total_day` INTEGER NOT NULL,
                        `continuous_day` INTEGER NOT NULL,
                        `today_sign_in` INTEGER NOT NULL,
                        PRIMARY KEY(`tenant_id`, `user_id`)
                    )
                    """.trimIndent(),
                )
            }
        },
        object : Migration(4, 5) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `outbox_commands` (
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
                    CREATE INDEX IF NOT EXISTS `idx_outbox_scope_ready`
                    ON `outbox_commands` (`tenant_id`, `user_id`, `status`, `next_retry_at`)
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_outbox_aggregate`
                    ON `outbox_commands` (`aggregate_type`, `aggregate_id`)
                    """.trimIndent(),
                )
            }
        },
        object : Migration(5, 6) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_social_users` (
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `social_type` INTEGER NOT NULL,
                        `openid` TEXT,
                        `nickname` TEXT,
                        `avatar` TEXT,
                        PRIMARY KEY(`tenant_id`, `user_id`, `social_type`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_social_templates` (
                        `tenant_id` INTEGER NOT NULL,
                        `template_id` TEXT NOT NULL,
                        `title` TEXT,
                        `content` TEXT,
                        `example` TEXT,
                        `template_type` INTEGER,
                        PRIMARY KEY(`tenant_id`, `template_id`)
                    )
                    """.trimIndent(),
                )
            }
        },
        object : Migration(6, 7) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_areas` (
                        `area_id` INTEGER NOT NULL,
                        `parent_id` INTEGER,
                        `name` TEXT,
                        PRIMARY KEY(`area_id`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_dict_data` (
                        `tenant_id` INTEGER NOT NULL,
                        `dict_type` TEXT NOT NULL,
                        `dict_key` TEXT NOT NULL,
                        `id` INTEGER,
                        `label` TEXT,
                        `value` TEXT,
                        PRIMARY KEY(`tenant_id`, `dict_type`, `dict_key`)
                    )
                    """.trimIndent(),
                )
            }
        },
        object : Migration(7, 8) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_tenants` (
                        `website` TEXT NOT NULL,
                        `tenant_id` INTEGER NOT NULL,
                        `name` TEXT,
                        PRIMARY KEY(`website`)
                    )
                    """.trimIndent(),
                )
            }
        },
        object : Migration(8, 9) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    "ALTER TABLE `member_addresses` ADD COLUMN `version` INTEGER NOT NULL DEFAULT 1",
                )
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_cursors` (
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `resource` TEXT NOT NULL,
                        `cursor` INTEGER NOT NULL,
                        PRIMARY KEY(`tenant_id`, `user_id`, `resource`)
                    )
                    """.trimIndent(),
                )
            }
        },
        object : Migration(9, 10) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_conflicts` (
                        `command_id` TEXT NOT NULL,
                        `tenant_id` INTEGER NOT NULL,
                        `user_id` INTEGER NOT NULL,
                        `aggregate_type` TEXT NOT NULL,
                        `aggregate_id` TEXT,
                        `operation` TEXT NOT NULL,
                        `local_payload` TEXT NOT NULL,
                        `base_version` INTEGER,
                        `server_version` INTEGER,
                        `server_payload` TEXT,
                        `reason` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `resolution` TEXT,
                        `resolved_at` INTEGER,
                        `replacement_command_id` TEXT,
                        PRIMARY KEY(`command_id`)
                    )
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_sync_conflict_scope_open`
                    ON `sync_conflicts` (`tenant_id`, `user_id`, `resolved_at`)
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `idx_sync_conflict_aggregate`
                    ON `sync_conflicts` (`aggregate_type`, `aggregate_id`, `resolved_at`)
                    """.trimIndent(),
                )
                connection.executeSQL(
                    """
                    INSERT OR IGNORE INTO `sync_conflicts` (
                        `command_id`, `tenant_id`, `user_id`, `aggregate_type`, `aggregate_id`,
                        `operation`, `local_payload`, `base_version`, `server_version`,
                        `server_payload`, `reason`, `created_at`, `resolution`, `resolved_at`,
                        `replacement_command_id`
                    )
                    SELECT
                        `command_id`, `tenant_id`, `user_id`, `aggregate_type`, `aggregate_id`,
                        `operation`, `payload`, `base_version`, NULL, NULL,
                        COALESCE(`last_error`, 'VERSION_CONFLICT'), `updated_at`, NULL, NULL, NULL
                    FROM `outbox_commands`
                    WHERE `status` = 'CONFLICT'
                    """.trimIndent(),
                )
            }
        },
        object : Migration(10, 11) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    "ALTER TABLE `member_addresses` ADD COLUMN `deleted` INTEGER NOT NULL DEFAULT 0",
                )
            }
        },
        object : Migration(11, 12) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.executeSQL(
                    "ALTER TABLE `member_profiles` ADD COLUMN `profile_version` INTEGER NOT NULL DEFAULT 1",
                )
            }
        },
    )
}
