package im.hikaru.ruoyi.client.core.database

import androidx.room3.RoomDatabase
import androidx.sqlite.SQLiteDriver
import kotlin.coroutines.CoroutineContext

fun buildAppDatabase(
    builder: RoomDatabase.Builder<AppDatabase>,
    driver: SQLiteDriver,
    queryCoroutineContext: CoroutineContext,
): AppDatabase =
    builder
        .addMigrations(*AppDatabaseMigrations.all)
        .setDriver(driver)
        .setQueryCoroutineContext(queryCoroutineContext)
        .build()
