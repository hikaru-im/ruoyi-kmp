package im.hikaru.ruoyi.client.core.database

import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.ConstructedBy
import im.hikaru.ruoyi.client.feature.member.data.local.MemberLevelDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberLevelEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberAddressEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberProfileEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberExperienceRecordDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberExperienceRecordEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberPointRecordDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberPointRecordEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInConfigDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInConfigEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInRecordDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInRecordEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInSummaryDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSignInSummaryEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSocialUserDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSocialTemplateDao
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSocialUserEntity
import im.hikaru.ruoyi.client.feature.member.data.local.MemberSocialSubscribeTemplateEntity
import im.hikaru.ruoyi.client.feature.system.data.local.AppAreaDao
import im.hikaru.ruoyi.client.feature.system.data.local.AppAreaEntity
import im.hikaru.ruoyi.client.feature.system.data.local.AppDictDataDao
import im.hikaru.ruoyi.client.feature.system.data.local.AppDictDataEntity
import im.hikaru.ruoyi.client.feature.system.data.local.AppTenantDao
import im.hikaru.ruoyi.client.feature.system.data.local.AppTenantEntity
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandDao
import im.hikaru.ruoyi.client.core.sync.local.OutboxCommandEntity
import im.hikaru.ruoyi.client.core.sync.local.SyncCursorDao
import im.hikaru.ruoyi.client.core.sync.local.SyncCursorEntity
import im.hikaru.ruoyi.client.core.sync.local.SyncConflictDao
import im.hikaru.ruoyi.client.core.sync.local.SyncConflictEntity

@Database(
    entities = [
        MemberLevelEntity::class,
        MemberProfileEntity::class,
        MemberAddressEntity::class,
        MemberExperienceRecordEntity::class,
        MemberPointRecordEntity::class,
        MemberSignInConfigEntity::class,
        MemberSignInRecordEntity::class,
        MemberSignInSummaryEntity::class,
        MemberSocialUserEntity::class,
        MemberSocialSubscribeTemplateEntity::class,
        AppAreaEntity::class,
        AppDictDataEntity::class,
        AppTenantEntity::class,
        OutboxCommandEntity::class,
        SyncCursorEntity::class,
        SyncConflictEntity::class,
    ],
    version = 12,
    exportSchema = false,
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun memberLevelDao(): MemberLevelDao

    abstract fun memberAddressDao(): MemberAddressDao

    abstract fun memberProfileDao(): MemberProfileDao

    abstract fun memberExperienceRecordDao(): MemberExperienceRecordDao

    abstract fun memberPointRecordDao(): MemberPointRecordDao

    abstract fun memberSignInConfigDao(): MemberSignInConfigDao

    abstract fun memberSignInRecordDao(): MemberSignInRecordDao

    abstract fun memberSignInSummaryDao(): MemberSignInSummaryDao

    abstract fun memberSocialUserDao(): MemberSocialUserDao

    abstract fun memberSocialTemplateDao(): MemberSocialTemplateDao

    abstract fun appAreaDao(): AppAreaDao

    abstract fun appDictDataDao(): AppDictDataDao

    abstract fun appTenantDao(): AppTenantDao

    abstract fun outboxCommandDao(): OutboxCommandDao

    abstract fun syncCursorDao(): SyncCursorDao

    abstract fun syncConflictDao(): SyncConflictDao

    companion object {
        const val DATABASE_NAME = "ruoyi-kmp.db"
    }
}

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
