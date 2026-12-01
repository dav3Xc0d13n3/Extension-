package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AgentTask::class,
        TaskStep::class,
        TaskCheckpoint::class,
        TaskEvent::class,
        BrowserSession::class,
        RecoveryEvent::class,
        UsageRecord::class,
        PairedDevice::class,
        SpokenEvent::class
    ],
    version = 5,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class NemoDatabase : RoomDatabase() {
    abstract fun taskDao(): AgentTaskDao
    abstract fun stepDao(): TaskStepDao
    abstract fun checkpointDao(): TaskCheckpointDao
    abstract fun eventDao(): TaskEventDao
    abstract fun browserSessionDao(): BrowserSessionDao
    abstract fun recoveryEventDao(): RecoveryEventDao
    abstract fun usageRecordDao(): UsageRecordDao
    abstract fun pairedDeviceDao(): PairedDeviceDao
    abstract fun spokenEventDao(): SpokenEventDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE agent_tasks ADD COLUMN pendingConfirmationActionKey TEXT"
                )
                db.execSQL(
                    "ALTER TABLE agent_tasks ADD COLUMN approvedActionsJson TEXT NOT NULL DEFAULT '[]'"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `browser_sessions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `monitoringIntervalMs` INTEGER NOT NULL,
                        `maxReconnectAttempts` INTEGER NOT NULL,
                        `retryDelayMs` INTEGER NOT NULL,
                        `maxDurationMs` INTEGER NOT NULL,
                        `notifyOnDisconnect` INTEGER NOT NULL,
                        `autoReconnect` INTEGER NOT NULL,
                        `preservePage` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `healthState` TEXT NOT NULL,
                        `networkAvailable` INTEGER NOT NULL,
                        `pageLoaded` INTEGER NOT NULL,
                        `pageResponsive` INTEGER NOT NULL,
                        `httpReachable` INTEGER NOT NULL,
                        `loginRequired` INTEGER NOT NULL,
                        `pageCrashed` INTEGER NOT NULL,
                        `userClosed` INTEGER NOT NULL,
                        `hasUnsavedWork` INTEGER NOT NULL,
                        `unsavedWorkReason` TEXT,
                        `pendingReloadPrompt` INTEGER NOT NULL,
                        `reconnectAttempts` INTEGER NOT NULL,
                        `startedAt` INTEGER,
                        `lastCheckedAt` INTEGER,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN usedRetries INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN maxRetries INTEGER NOT NULL DEFAULT 6")
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN replanCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN maxReplans INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN budgetPauseReason TEXT")
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN rateLimitResumeAtMs INTEGER")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recovery_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER,
                        `sessionId` INTEGER,
                        `sourceLabel` TEXT NOT NULL,
                        `failureType` TEXT NOT NULL,
                        `strategyUsed` TEXT NOT NULL,
                        `actionSignature` TEXT NOT NULL,
                        `outcome` TEXT NOT NULL,
                        `details` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovery_events_taskId` ON `recovery_events` (`taskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovery_events_timestamp` ON `recovery_events` (`timestamp`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `usage_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER,
                        `taskGoalSnapshot` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `requests` INTEGER NOT NULL,
                        `promptTokens` INTEGER NOT NULL,
                        `completionTokens` INTEGER NOT NULL,
                        `totalTokens` INTEGER NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_usage_records_taskId` ON `usage_records` (`taskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_usage_records_timestamp` ON `usage_records` (`timestamp`)")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `paired_devices` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `origin` TEXT NOT NULL,
                        `publicKeySpki` TEXT NOT NULL,
                        `scopesJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `expiresAt` INTEGER NOT NULL,
                        `lastSeenAt` INTEGER NOT NULL,
                        `lastInboundCounter` INTEGER NOT NULL,
                        `isRevoked` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_paired_devices_expiresAt` ON `paired_devices` (`expiresAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_paired_devices_isRevoked` ON `paired_devices` (`isRevoked`)")
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN maxIterations INTEGER NOT NULL DEFAULT 25")
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN planApprovalPending INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE task_steps ADD COLUMN outcomeState TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE task_steps ADD COLUMN redactedArgs TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `spoken_events` (
                        `eventId` TEXT NOT NULL,
                        `textHash` TEXT NOT NULL,
                        `spokenAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`eventId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_spoken_events_spokenAtMs` ON `spoken_events` (`spokenAtMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `paired_devices_new` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `origin` TEXT NOT NULL,
                        `publicKeySpki` TEXT NOT NULL,
                        `scopesJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `expiresAt` INTEGER NOT NULL,
                        `lastSeenAt` INTEGER NOT NULL,
                        `isRevoked` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `paired_devices_new` (`id`, `name`, `origin`, `publicKeySpki`, `scopesJson`, `createdAt`, `expiresAt`, `lastSeenAt`, `isRevoked`)
                    SELECT `id`, `name`, `origin`, `publicKeySpki`, `scopesJson`, `createdAt`, `expiresAt`, `lastSeenAt`, `isRevoked`
                    FROM `paired_devices`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `paired_devices`")
                db.execSQL("ALTER TABLE `paired_devices_new` RENAME TO `paired_devices`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_paired_devices_expiresAt` ON `paired_devices` (`expiresAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_paired_devices_isRevoked` ON `paired_devices` (`isRevoked`)")
            }
        }

        fun build(context: Context): NemoDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                NemoDatabase::class.java,
                "nemo_ai.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build()
        }
    }
}
