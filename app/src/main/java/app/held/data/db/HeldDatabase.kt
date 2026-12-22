package app.held.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        NotificationEntity::class,
        NotificationFts::class,
        TagEntity::class,
        TagRuleEntity::class,
        NotificationTagEntity::class,
        AppDefaultTagEntity::class,
        TodoEntity::class,
        SmartRuleEntity::class,
        VipContactEntity::class,
        AppControlEntity::class,
        ShiftSessionEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class HeldDatabase : RoomDatabase() {
    abstract fun notifications(): NotificationDao
    abstract fun tags(): TagDao
    abstract fun rules(): TagRuleDao
    abstract fun notificationTags(): NotificationTagDao
    abstract fun appDefaults(): AppDefaultDao
    abstract fun todos(): TodoDao
    abstract fun smartRules(): SmartRuleDao
    abstract fun vips(): VipContactDao
    abstract fun appControls(): AppControlDao
    abstract fun shifts(): ShiftSessionDao

    fun rebuildSearchIndex(): Int {
        val db = openHelper.writableDatabase
        installFtsTriggers(db)
        db.execSQL("DELETE FROM notifications_fts")
        db.execSQL(
            """
            INSERT INTO notifications_fts(rowid, title, text, bigText, appName, personName)
            SELECT id, COALESCE(title,''), COALESCE(text,''), COALESCE(bigText,''), COALESCE(appName,''), COALESCE(personName,'')
            FROM notifications
            """.trimIndent(),
        )
        return db.query("SELECT COUNT(*) FROM notifications_fts").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun wipeVaultHistory(): Int {
        val db = openHelper.writableDatabase
        var removed = 0
        db.beginTransaction()
        try {
            removed = db.query("SELECT COUNT(*) FROM notifications").use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            db.execSQL("DELETE FROM notification_tags")
            db.execSQL("DELETE FROM todos")
            db.execSQL("DELETE FROM notifications")
            db.execSQL("DELETE FROM notifications_fts")
            db.execSQL("DELETE FROM shift_sessions")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return removed
    }

    fun diagnosticJson(versionName: String, versionCode: Int, flavor: String): String {
        val db = openHelper.readableDatabase
        fun count(table: String): Int = db.query("SELECT COUNT(*) FROM $table").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        return """
            {
              "app": "Notified",
              "versionName": "$versionName",
              "versionCode": $versionCode,
              "distribution": "$flavor",
              "schemaVersion": 3,
              "sdkInt": ${android.os.Build.VERSION.SDK_INT},
              "notifications": ${count("notifications")},
              "ftsRows": ${count("notifications_fts")},
              "todos": ${count("todos")},
              "smartRules": ${count("smart_rules")},
              "vips": ${count("vip_contacts")},
              "shifts": ${count("shift_sessions")},
              "networkPermission": false
            }
        """.trimIndent()
    }

    companion object {
        fun create(context: Context): HeldDatabase =
            Room.databaseBuilder(context, HeldDatabase::class.java, "held.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .addCallback(FtsTriggers)
                .build()

        /**
         * v1 and v2 use the same tables. This migration only makes sure the
         * search triggers exist. It does not drop or rewrite captured rows.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                installFtsTriggers(db)
            }
        }

        /**
         * v2 -> v3 is strictly additive: zero drops, zero rewrites of captured notifications,
         * tags, rules, app defaults, or todos. Adds smart automation rules, VIP contacts,
         * per-app controls, and shift tracking sessions.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                installFtsTriggers(db)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `smart_rules` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `packagePattern` TEXT,
                        `channelPattern` TEXT,
                        `keywordPattern` TEXT,
                        `regexMode` INTEGER NOT NULL,
                        `tagId` TEXT,
                        `action` TEXT NOT NULL,
                        `quietHoursOnly` INTEGER NOT NULL,
                        `drivingOnly` INTEGER NOT NULL,
                        `cooldownMinutes` INTEGER NOT NULL,
                        `hitCount` INTEGER NOT NULL,
                        `lastHitAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_smart_rules_enabled` ON `smart_rules` (`enabled`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vip_contacts` (
                        `id` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `packageName` TEXT,
                        `breakFocus` INTEGER NOT NULL,
                        `autoPin` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_controls` (
                        `packageName` TEXT NOT NULL,
                        `cooldownMinutes` INTEGER NOT NULL,
                        `autoClearShade` INTEGER NOT NULL,
                        `priorityBias` INTEGER NOT NULL,
                        `mutedInBubble` INTEGER NOT NULL,
                        `lastNotifiedAt` INTEGER,
                        PRIMARY KEY(`packageName`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `shift_sessions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `label` TEXT NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER,
                        `triggerSource` TEXT NOT NULL,
                        `capturedCount` INTEGER NOT NULL,
                        `todoCount` INTEGER NOT NULL,
                        `offerCount` INTEGER NOT NULL,
                        `estimatedOfferTotalCents` INTEGER NOT NULL,
                        `summaryText` TEXT
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_shift_sessions_startedAt` ON `shift_sessions` (`startedAt`)")
            }
        }

        fun memory(context: Context): HeldDatabase =
            Room.inMemoryDatabaseBuilder(context, HeldDatabase::class.java)
                .addCallback(FtsTriggers)
                .allowMainThreadQueries()
                .build()
    }
}

private fun installFtsTriggers(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        CREATE TRIGGER IF NOT EXISTS notifications_ai AFTER INSERT ON notifications BEGIN
          INSERT INTO notifications_fts(rowid, title, text, bigText, appName, personName)
          VALUES (
            new.id,
            COALESCE(new.title, ''),
            COALESCE(new.text, ''),
            COALESCE(new.bigText, ''),
            COALESCE(new.appName, ''),
            COALESCE(new.personName, '')
          );
        END
        """.trimIndent(),
    )
    db.execSQL(
        """
        CREATE TRIGGER IF NOT EXISTS notifications_ad AFTER DELETE ON notifications BEGIN
          DELETE FROM notifications_fts WHERE rowid = old.id;
        END
        """.trimIndent(),
    )
    db.execSQL(
        """
        CREATE TRIGGER IF NOT EXISTS notifications_au AFTER UPDATE ON notifications BEGIN
          DELETE FROM notifications_fts WHERE rowid = old.id;
          INSERT INTO notifications_fts(rowid, title, text, bigText, appName, personName)
          VALUES (
            new.id,
            COALESCE(new.title, ''),
            COALESCE(new.text, ''),
            COALESCE(new.bigText, ''),
            COALESCE(new.appName, ''),
            COALESCE(new.personName, '')
          );
        END
        """.trimIndent(),
    )
}

private object FtsTriggers : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        installFtsTriggers(db)
    }
}
