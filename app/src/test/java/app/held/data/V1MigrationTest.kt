package app.held.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.held.data.db.AppControlEntity
import app.held.data.db.HeldDatabase
import app.held.data.db.ShiftSessionEntity
import app.held.data.db.SmartRuleEntity
import app.held.data.db.VipContactEntity
import app.held.domain.search.FtsQuery
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V1MigrationTest {
    @Test
    fun v1NotificationAndTodoSurviveUpgradeToV3() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "held-v1-${System.nanoTime()}"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        V1Schema.create(raw, version = 1)
        seedLegacyRows(raw)
        raw.close()

        val upgraded = Room.databaseBuilder(context, HeldDatabase::class.java, name)
            .addMigrations(HeldDatabase.MIGRATION_1_2, HeldDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        assertLegacyDataIntactAndV3TablesReady(upgraded)
        upgraded.close()
    }

    @Test
    fun v2DatabaseMigratesLosslesslyToV3() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "held-v2-${System.nanoTime()}"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        V1Schema.create(raw, version = 2)
        seedLegacyRows(raw)
        raw.close()

        val upgraded = Room.databaseBuilder(context, HeldDatabase::class.java, name)
            .addMigrations(HeldDatabase.MIGRATION_1_2, HeldDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        assertLegacyDataIntactAndV3TablesReady(upgraded)
        upgraded.close()
    }

    private suspend fun assertLegacyDataIntactAndV3TablesReady(upgraded: HeldDatabase) {
        val saved = upgraded.notifications().allForExport(10).single()
        assertEquals("Chase", saved.appName)
        assertEquals("Your code is 482193", saved.text)
        assertEquals("v1-chase", saved.sbnKey)
        assertNull(saved.openedAt)
        val todo = upgraded.todos().byNotification(saved.id)
        assertEquals("Code 482193 · Chase", todo?.title)
        assertEquals(true, todo?.pinned)
        assertEquals("custom-work", upgraded.tags().get("custom-work")?.id)
        assertTrue(upgraded.appDefaults().forPackage("com.chase.sig.android").contains("finance"))

        // Verify all 4 new v3 tables are active and writable
        upgraded.smartRules().upsert(
            SmartRuleEntity(
                id = "sr-1",
                name = "Sweep promos",
                enabled = true,
                packagePattern = "instagram",
                channelPattern = null,
                keywordPattern = "sale",
                regexMode = false,
                tagId = "promotions",
                action = "AUTO_DISMISS_SHADE",
                quietHoursOnly = false,
                drivingOnly = false,
                cooldownMinutes = 0,
                hitCount = 0,
                lastHitAt = null,
                createdAt = 1700000000000,
            ),
        )
        assertEquals(1, upgraded.smartRules().enabledRules().size)

        upgraded.vips().upsert(VipContactEntity("sam", "Sam", null, breakFocus = true, autoPin = true, createdAt = 1700000000000))
        assertEquals("Sam", upgraded.vips().all().single().displayName)

        upgraded.appControls().upsert(AppControlEntity("com.instagram.android", 15, true, -10, true, null))
        assertNotNull(upgraded.appControls().get("com.instagram.android"))

        val shiftId = upgraded.shifts().insert(
            ShiftSessionEntity(
                label = "Evening Dash",
                startedAt = 1700000000000,
                endedAt = null,
                triggerSource = "BLUETOOTH",
                capturedCount = 0,
                todoCount = 0,
                offerCount = 0,
                estimatedOfferTotalCents = 0,
                summaryText = null,
            ),
        )
        assertNotNull(upgraded.shifts().get(shiftId))

        // Verify FTS trigger works on new inserts after upgrade
        val newId = upgraded.notifications().insert(saved.copy(id = 0, sbnKey = "v3-new", title = "DoorDash Offer", text = "Delivery $12.50"))
        assertTrue(newId > saved.id)
        val hits = upgraded.notifications().search(FtsQuery.toMatch("doordash")!!).first()
        assertEquals(1, hits.size)
    }

    private fun seedLegacyRows(raw: SQLiteDatabase) {
        raw.execSQL(
            """
            INSERT INTO notifications (
              sbnKey, sbnId, sbnTag, packageName, appName, title, text, bigText, subText,
              category, channelId, channelName, postedAt, updatedAt, removedAt, removalReason,
              ongoing, clearable, conversation, personName, groupKey, hiddenContent, updateCount,
              contentHash, openedAt
            ) VALUES (
              'v1-chase', 7, NULL, 'com.chase.sig.android', 'Chase', 'Code',
              'Your code is 482193', 'Your code is 482193', NULL,
              NULL, 'alerts', 'alerts', 1700000000000, 1700000000000, NULL, NULL,
              0, 1, 0, NULL, NULL, 0, 0, 'abc', NULL
            )
            """.trimIndent(),
        )
        val notificationId = raw.rawQuery("SELECT last_insert_rowid()", null).use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }
        raw.execSQL(
            """
            INSERT INTO todos (
              notificationId, kind, title, detail, createdAt, expiresAt, status, pinned, snoozeUntil, revivedAt
            ) VALUES (
              $notificationId, 'OTP', 'Code 482193 · Chase', 'Your code is 482193',
              1700000000000, 1700000600000, 'OPEN', 1, NULL, NULL
            )
            """.trimIndent(),
        )
        raw.execSQL("INSERT INTO tags (id, label, color, builtin) VALUES ('custom-work', 'Client Ops', 4293964890, 0)")
        raw.execSQL("INSERT INTO app_defaults (packageName, tagId) VALUES ('com.chase.sig.android', 'finance')")
    }
}

private object V1Schema {
    fun create(db: SQLiteDatabase, version: Int) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `notifications` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sbnKey` TEXT NOT NULL, `sbnId` INTEGER NOT NULL, `sbnTag` TEXT, `packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `title` TEXT, `text` TEXT, `bigText` TEXT, `subText` TEXT, `category` TEXT, `channelId` TEXT, `channelName` TEXT, `postedAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `removedAt` INTEGER, `removalReason` INTEGER, `ongoing` INTEGER NOT NULL, `clearable` INTEGER NOT NULL, `conversation` INTEGER NOT NULL, `personName` TEXT, `groupKey` TEXT, `hiddenContent` INTEGER NOT NULL, `updateCount` INTEGER NOT NULL, `contentHash` TEXT NOT NULL, `openedAt` INTEGER)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_sbnKey` ON `notifications` (`sbnKey`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_packageName` ON `notifications` (`packageName`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_postedAt` ON `notifications` (`postedAt`)")
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS `notifications_fts` USING FTS4(`title` TEXT NOT NULL, `text` TEXT NOT NULL, `bigText` TEXT NOT NULL, `appName` TEXT NOT NULL, `personName` TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `tags` (`id` TEXT NOT NULL, `label` TEXT NOT NULL, `color` INTEGER NOT NULL, `builtin` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `tag_rules` (`id` TEXT NOT NULL, `tagId` TEXT NOT NULL, `field` TEXT NOT NULL, `pattern` TEXT NOT NULL, `priority` INTEGER NOT NULL, `builtin` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_tag_rules_tagId` ON `tag_rules` (`tagId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `notification_tags` (`notificationId` INTEGER NOT NULL, `tagId` TEXT NOT NULL, `source` TEXT NOT NULL, PRIMARY KEY(`notificationId`, `tagId`), FOREIGN KEY(`notificationId`) REFERENCES `notifications`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_notification_tags_tagId` ON `notification_tags` (`tagId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `app_defaults` (`packageName` TEXT NOT NULL, `tagId` TEXT NOT NULL, PRIMARY KEY(`packageName`, `tagId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `todos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `notificationId` INTEGER, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `detail` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `expiresAt` INTEGER, `status` TEXT NOT NULL, `pinned` INTEGER NOT NULL, `snoozeUntil` INTEGER, `revivedAt` INTEGER, FOREIGN KEY(`notificationId`) REFERENCES `notifications`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_todos_notificationId` ON `todos` (`notificationId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_todos_status` ON `todos` (`status`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '3cfc0e2d469a17dab7267df5acf8f634')")
        db.execSQL("PRAGMA user_version = $version")
    }
}
