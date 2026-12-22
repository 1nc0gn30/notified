package app.held.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationDao {
    @Insert
    suspend fun insert(entity: NotificationEntity): Long

    @Update
    suspend fun update(entity: NotificationEntity)

    @Query("SELECT * FROM notifications WHERE sbnKey = :key AND removedAt IS NULL LIMIT 1")
    suspend fun findActiveByKey(key: String): NotificationEntity?

    @Query("SELECT * FROM notifications WHERE packageName = :packageName AND contentHash = :contentHash AND updatedAt >= :since ORDER BY updatedAt DESC LIMIT 1")
    suspend fun findRecentIdentical(packageName: String, contentHash: String, since: Long): NotificationEntity?

    @Query("SELECT * FROM notifications WHERE packageName = :packageName AND postedAt = :postedAt AND COALESCE(title,'') = COALESCE(:title,'') LIMIT 1")
    suspend fun findDuplicateForImport(packageName: String, postedAt: Long, title: String?): NotificationEntity?

    @Query("SELECT * FROM notifications WHERE id = :id")
    suspend fun get(id: Long): NotificationEntity?

    @Query("SELECT sbnKey FROM notifications WHERE removedAt IS NULL")
    suspend fun activeKeys(): List<String>

    @Query(
        """
        SELECT DISTINCT n.sbnKey FROM notifications n
        JOIN notification_tags t ON t.notificationId = n.id AND t.source != 'BLOCK'
        WHERE n.removedAt IS NULL AND n.clearable = 1 AND t.tagId IN (:tagIds)
        """,
    )
    suspend fun activeClearableKeysForTags(tagIds: List<String>): List<String>

    @Query(
        """
        SELECT DISTINCT notifications.* FROM notifications
        LEFT JOIN notification_tags ON notification_tags.notificationId = notifications.id
        WHERE notifications.postedAt >= :start AND notifications.postedAt < :end
        AND (:packageName IS NULL OR notifications.packageName = :packageName)
        AND (:tagId IS NULL OR notification_tags.tagId = :tagId)
        ORDER BY notifications.postedAt DESC
        LIMIT 800
        """,
    )
    fun observe(
        start: Long,
        end: Long,
        packageName: String?,
        tagId: String?,
    ): Flow<List<NotificationEntity>>

    @Query(
        """
        SELECT notifications.* FROM notifications
        JOIN notifications_fts ON notifications.id = notifications_fts.rowid
        WHERE notifications_fts MATCH :match
        ORDER BY notifications.postedAt DESC
        LIMIT 200
        """,
    )
    fun search(match: String): Flow<List<NotificationEntity>>

    @Query(
        """
        SELECT packageName AS packageName,
               MAX(appName) AS appName,
               COUNT(*) AS total,
               SUM(CASE WHEN openedAt IS NOT NULL THEN 1 ELSE 0 END) AS opened,
               SUM(CASE WHEN openedAt IS NULL AND removalReason IN (2, 3) THEN 1 ELSE 0 END) AS dismissed,
               SUM(CASE WHEN ongoing = 1 THEN 1 ELSE 0 END) AS ongoing
        FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        GROUP BY packageName
        """,
    )
    suspend fun aggregates(start: Long, end: Long): List<AppAggregate>

    @Query(
        """
        SELECT packageName AS packageName,
               MAX(appName) AS appName,
               channelId AS channelId,
               MAX(channelName) AS channelName,
               COUNT(*) AS total,
               SUM(CASE WHEN openedAt IS NOT NULL THEN 1 ELSE 0 END) AS opened
        FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        GROUP BY packageName, channelId
        ORDER BY total DESC
        LIMIT 80
        """,
    )
    suspend fun channelAggregates(start: Long, end: Long): List<ChannelAggregate>

    @Query(
        """
        SELECT personName AS personName,
               packageName AS packageName,
               MAX(appName) AS appName,
               COUNT(*) AS total,
               SUM(CASE WHEN openedAt IS NOT NULL THEN 1 ELSE 0 END) AS opened,
               MAX(postedAt) AS lastAt
        FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        AND personName IS NOT NULL AND TRIM(personName) != ''
        GROUP BY personName, packageName
        ORDER BY total DESC
        LIMIT 30
        """,
    )
    suspend fun personAggregates(start: Long, end: Long): List<PersonAggregate>

    @Query(
        """
        SELECT CAST(strftime('%H', n.postedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) AS hour,
               SUM(CASE WHEN n.openedAt IS NOT NULL OR EXISTS (
                   SELECT 1 FROM notification_tags t
                   WHERE t.notificationId = n.id AND t.source != 'BLOCK'
                   AND t.tagId IN ('messages', 'work', 'finance', 'delivery', 'security', 'calendar')
               ) THEN 1 ELSE 0 END) AS signal,
               SUM(CASE WHEN n.openedAt IS NULL AND NOT EXISTS (
                   SELECT 1 FROM notification_tags t
                   WHERE t.notificationId = n.id AND t.source != 'BLOCK'
                   AND t.tagId IN ('messages', 'work', 'finance', 'delivery', 'security', 'calendar')
               ) THEN 1 ELSE 0 END) AS noise
        FROM notifications n
        WHERE n.postedAt >= :start AND n.postedAt < :end
        GROUP BY hour
        ORDER BY hour ASC
        """,
    )
    suspend fun hourlySignalVsNoise(start: Long, end: Long): List<HourSignalRow>

    @Query(
        """
        SELECT strftime('%Y-%m-%d', postedAt / 1000, 'unixepoch', 'localtime') AS dayKey,
               COUNT(*) AS total,
               SUM(CASE WHEN openedAt IS NOT NULL THEN 1 ELSE 0 END) AS opened
        FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        GROUP BY dayKey
        ORDER BY dayKey ASC
        """,
    )
    suspend fun dailyTrend(start: Long, end: Long): List<DayCountRow>

    @Query(
        """
        SELECT packageName AS packageName, MAX(appName) AS appName, COUNT(*) AS total
        FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        AND CAST(strftime('%w', postedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) = :sqliteDow
        AND CAST(strftime('%H', postedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) = :hour
        GROUP BY packageName
        ORDER BY total DESC
        LIMIT 5
        """,
    )
    suspend fun topAppsForCell(start: Long, end: Long, sqliteDow: Int, hour: Int): List<HourAppCount>

    @Query(
        """
        SELECT * FROM notifications n
        WHERE n.postedAt >= :start AND n.postedAt < :end
        AND EXISTS (
            SELECT 1 FROM notification_tags t
            WHERE t.notificationId = n.id AND t.source != 'BLOCK' AND t.tagId = 'delivery'
        )
        ORDER BY n.postedAt DESC
        LIMIT 300
        """,
    )
    suspend fun deliveryBetween(start: Long, end: Long): List<NotificationEntity>

    @Query(
        """
        SELECT * FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        ORDER BY postedAt DESC
        LIMIT 500
        """,
    )
    suspend fun recentBetween(start: Long, end: Long): List<NotificationEntity>

    @Query(
        """
        SELECT * FROM notifications
        WHERE LOWER(TRIM(COALESCE(personName, ''))) = LOWER(TRIM(:personName))
        ORDER BY postedAt DESC
        LIMIT :limit
        """,
    )
    suspend fun threadByPerson(personName: String, limit: Int = 12): List<NotificationEntity>

    @Query("SELECT * FROM notifications ORDER BY postedAt DESC LIMIT :limit")
    suspend fun recentForPreview(limit: Int = 250): List<NotificationEntity>

    @Query("SELECT * FROM notifications WHERE postedAt >= :since ORDER BY postedAt DESC LIMIT 200")
    suspend fun recentSince(since: Long): List<NotificationEntity>

    @Query(
        """
        SELECT packageName AS packageName, COUNT(*) AS total
        FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        AND (
            CAST(strftime('%H', postedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) >= 22
            OR CAST(strftime('%H', postedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) < 7
        )
        GROUP BY packageName
        """,
    )
    suspend fun quietCounts(start: Long, end: Long): List<PackageCount>

    @Query(
        """
        SELECT n.packageName AS packageName, COUNT(*) AS total
        FROM notifications n
        JOIN notification_tags t ON t.notificationId = n.id AND t.tagId = 'promotions' AND t.source != 'BLOCK'
        WHERE n.postedAt >= :start AND n.postedAt < :end
        GROUP BY n.packageName
        """,
    )
    suspend fun promoCounts(start: Long, end: Long): List<PackageCount>

    @Query(
        """
        SELECT n.packageName AS packageName, t.tagId AS tagId, COUNT(*) AS total
        FROM notifications n
        JOIN notification_tags t ON t.notificationId = n.id AND t.source != 'BLOCK'
        WHERE n.postedAt >= :start AND n.postedAt < :end
        GROUP BY n.packageName, t.tagId
        """,
    )
    suspend fun tagCounts(start: Long, end: Long): List<PackageTagCount>

    @Query(
        """
        SELECT CAST(strftime('%w', postedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) AS dow,
               CAST(strftime('%H', postedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) AS hour,
               COUNT(*) AS total
        FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        GROUP BY dow, hour
        """,
    )
    suspend fun heatmap(start: Long, end: Long): List<HeatRow>

    @Query(
        """
        SELECT t.tagId AS tagId, COUNT(*) AS total
        FROM notification_tags t
        JOIN notifications n ON n.id = t.notificationId
        WHERE t.source != 'BLOCK' AND n.postedAt >= :start AND n.postedAt < :end
        GROUP BY t.tagId
        ORDER BY total DESC
        """,
    )
    suspend fun tagTotals(start: Long, end: Long): List<TagTotal>

    @Query(
        """
        SELECT packageName AS packageName, MAX(appName) AS appName, COUNT(*) AS total
        FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        GROUP BY packageName
        ORDER BY total DESC
        """,
    )
    suspend fun appTotals(start: Long, end: Long): List<AppTotal>

    @Query(
        """
        SELECT packageName AS packageName, MAX(appName) AS appName, COUNT(*) AS total
        FROM notifications
        GROUP BY packageName
        ORDER BY MAX(postedAt) DESC
        """,
    )
    fun observeApps(): Flow<List<AppTotal>>

    @Query("SELECT * FROM notifications ORDER BY postedAt DESC LIMIT :limit")
    suspend fun allForExport(limit: Int): List<NotificationEntity>

    @Query("SELECT COUNT(*) FROM notifications")
    suspend fun totalCount(): Int

    @Query("SELECT COUNT(*) FROM notifications WHERE postedAt >= :start AND postedAt < :end")
    suspend fun countBetween(start: Long, end: Long): Int

    @Query("SELECT openedAt FROM notifications WHERE openedAt IS NOT NULL AND openedAt >= :since")
    suspend fun openedSince(since: Long): List<Long>

    @Query(
        """
        SELECT packageName AS packageName, MAX(appName) AS appName, COUNT(*) AS total
        FROM notifications
        WHERE postedAt >= :start AND postedAt < :end
        GROUP BY packageName
        ORDER BY total DESC
        LIMIT 3
        """,
    )
    suspend fun topAppsBetween(start: Long, end: Long): List<AppTotal>

    @Query(
        """
        SELECT * FROM notifications n
        WHERE n.postedAt >= :since
        AND n.openedAt IS NULL
        AND NOT EXISTS (
            SELECT 1 FROM app_controls c
            WHERE c.packageName = n.packageName AND c.mutedInBubble = 1
        )
        AND EXISTS (
            SELECT 1 FROM notification_tags t
            WHERE t.notificationId = n.id
            AND t.source != 'BLOCK'
            AND t.tagId IN ('messages', 'work', 'finance', 'delivery', 'security', 'calendar')
        )
        AND NOT EXISTS (SELECT 1 FROM todos td WHERE td.notificationId = n.id)
        ORDER BY n.postedAt DESC
        LIMIT :limit
        """,
    )
    fun observeUnreviewed(since: Long, limit: Int): Flow<List<NotificationEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM notifications n
        WHERE n.postedAt >= :since
        AND n.openedAt IS NULL
        AND NOT EXISTS (
            SELECT 1 FROM app_controls c
            WHERE c.packageName = n.packageName AND c.mutedInBubble = 1
        )
        AND EXISTS (
            SELECT 1 FROM notification_tags t
            WHERE t.notificationId = n.id
            AND t.source != 'BLOCK'
            AND t.tagId IN ('messages', 'work', 'finance', 'delivery', 'security', 'calendar')
        )
        AND NOT EXISTS (SELECT 1 FROM todos td WHERE td.notificationId = n.id)
        """,
    )
    fun observeUnreviewedCount(since: Long): Flow<Int>

    @Query("UPDATE notifications SET openedAt = :at WHERE id = :id AND openedAt IS NULL")
    suspend fun markOpened(id: Long, at: Long)

    @Query("UPDATE notifications SET openedAt = :at WHERE openedAt IS NULL AND postedAt >= :since")
    suspend fun markAllReviewedSince(since: Long, at: Long)

    @Query("UPDATE notifications SET openedAt = :at WHERE sbnKey = :key AND removedAt IS NULL AND openedAt IS NULL")
    suspend fun markOpenedByKey(key: String, at: Long)

    @Query("UPDATE notifications SET removedAt = :at, removalReason = :reason WHERE sbnKey = :key AND removedAt IS NULL")
    suspend fun markRemoved(key: String, at: Long, reason: Int?)

    @Query("DELETE FROM notifications WHERE sbnKey LIKE 'sample-%'")
    suspend fun deleteSamples()

    @Query("DELETE FROM notifications WHERE postedAt < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("UPDATE notifications SET openedAt = :at WHERE openedAt IS NULL AND packageName = :packageName")
    suspend fun markPackageReviewed(packageName: String, at: Long)
}

@Dao
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTags(tags: List<TagEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTag(tag: TagEntity)

    @Query("SELECT COUNT(*) FROM tags")
    suspend fun count(): Int

    @Query("SELECT * FROM tags WHERE id = :id")
    suspend fun get(id: String): TagEntity?

    @Query("SELECT * FROM tags ORDER BY builtin DESC, label COLLATE NOCASE ASC")
    fun observe(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags")
    suspend fun all(): List<TagEntity>

    @Query("UPDATE tags SET label = :label WHERE id = :id")
    suspend fun rename(id: String, label: String)

    @Query("DELETE FROM tags WHERE id = :id AND builtin = 0")
    suspend fun deleteCustom(id: String)
}

@Dao
interface TagRuleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rules: List<TagRuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: TagRuleEntity)

    @Query("SELECT * FROM tag_rules")
    suspend fun all(): List<TagRuleEntity>

    @Query("SELECT id FROM tag_rules WHERE builtin = 1")
    suspend fun builtinIds(): List<String>

    @Query("SELECT * FROM tag_rules ORDER BY builtin ASC, priority DESC, pattern ASC")
    fun observe(): Flow<List<TagRuleEntity>>

    @Query("UPDATE tag_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM tag_rules WHERE id = :id AND builtin = 0")
    suspend fun deleteCustom(id: String)

    @Query("DELETE FROM tag_rules WHERE tagId = :tagId")
    suspend fun deleteForTag(tagId: String)
}

@Dao
interface NotificationTagDao {
    @Query("SELECT * FROM notification_tags WHERE notificationId IN (:ids)")
    suspend fun forNotifications(ids: List<Long>): List<NotificationTagEntity>

    @Query("DELETE FROM notification_tags WHERE notificationId = :id AND source = 'AUTO'")
    suspend fun deleteAuto(id: Long)

    @Query("DELETE FROM notification_tags WHERE notificationId = :id AND tagId = :tagId")
    suspend fun deleteOne(id: Long, tagId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rows: List<NotificationTagEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(row: NotificationTagEntity)
}

@Dao
interface AppDefaultDao {
    @Query("SELECT * FROM app_defaults")
    suspend fun all(): List<AppDefaultTagEntity>

    @Query("SELECT * FROM app_defaults")
    fun observe(): Flow<List<AppDefaultTagEntity>>

    @Query("SELECT tagId FROM app_defaults WHERE packageName = :packageName")
    suspend fun forPackage(packageName: String): List<String>

    @Query("DELETE FROM app_defaults WHERE packageName = :packageName")
    suspend fun clear(packageName: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<AppDefaultTagEntity>)

    @Query("DELETE FROM app_defaults WHERE tagId = :tagId")
    suspend fun deleteTag(tagId: String)
}

@Dao
interface TodoDao {
    @Insert
    suspend fun insert(entity: TodoEntity): Long

    @Update
    suspend fun update(entity: TodoEntity)

    @Query("SELECT * FROM todos WHERE notificationId = :notificationId LIMIT 1")
    suspend fun byNotification(notificationId: Long): TodoEntity?

    @Query("SELECT * FROM todos WHERE id = :id")
    suspend fun get(id: Long): TodoEntity?

    @Query("SELECT * FROM todos ORDER BY pinned DESC, createdAt DESC")
    fun observe(): Flow<List<TodoEntity>>

    @Query(
        """
        SELECT td.id, td.notificationId, td.kind, td.title, td.detail, td.createdAt,
               td.expiresAt, td.status, td.pinned, td.snoozeUntil, td.revivedAt,
               n.packageName AS packageName,
               n.appName AS appName,
               n.sbnKey AS sbnKey,
               n.channelId AS channelId,
               CASE WHEN n.id IS NOT NULL AND n.removedAt IS NULL AND n.clearable = 1 THEN 1 ELSE 0 END AS liveInShade
        FROM todos td
        LEFT JOIN notifications n ON n.id = td.notificationId
        ORDER BY td.pinned DESC, td.createdAt DESC
        """,
    )
    fun observeWithSource(): Flow<List<TodoWithSource>>

    @Query("SELECT * FROM todos ORDER BY createdAt DESC LIMIT :limit")
    suspend fun allForExport(limit: Int = 5000): List<TodoEntity>

    @Query("SELECT COUNT(*) FROM todos")
    suspend fun totalCount(): Int

    @Query("SELECT * FROM todos WHERE status = 'OPEN' OR pinned = 1 ORDER BY pinned DESC, createdAt DESC")
    fun observeAttention(): Flow<List<TodoEntity>>

    @Query(
        """
        SELECT td.id, td.notificationId, td.kind, td.title, td.detail, td.createdAt,
               td.expiresAt, td.status, td.pinned, td.snoozeUntil, td.revivedAt,
               n.packageName AS packageName,
               n.appName AS appName,
               n.sbnKey AS sbnKey,
               n.channelId AS channelId,
               CASE WHEN n.id IS NOT NULL AND n.removedAt IS NULL AND n.clearable = 1 THEN 1 ELSE 0 END AS liveInShade
        FROM todos td
        LEFT JOIN notifications n ON n.id = td.notificationId
        WHERE td.status = 'OPEN' OR td.pinned = 1
        ORDER BY td.pinned DESC, td.createdAt DESC
        """,
    )
    fun observeAttentionWithSource(): Flow<List<TodoWithSource>>

    @Query("SELECT COUNT(*) FROM todos WHERE status = 'OPEN' OR pinned = 1")
    fun observeAttentionCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM todos WHERE createdAt >= :start AND createdAt < :end")
    suspend fun countCreatedBetween(start: Long, end: Long): Int

    @Query("SELECT * FROM todos WHERE status = 'SNOOZED' AND snoozeUntil IS NOT NULL AND snoozeUntil <= :now")
    suspend fun dueSnoozes(now: Long): List<TodoEntity>

    @Query("SELECT * FROM todos WHERE revivedAt IS NOT NULL AND revivedAt >= :since ORDER BY revivedAt DESC")
    suspend fun revivedSince(since: Long): List<TodoEntity>

    @Query("UPDATE todos SET status = 'DONE', pinned = 0 WHERE kind = 'OTP' AND status = 'OPEN' AND expiresAt IS NOT NULL AND expiresAt < :now")
    suspend fun expireOldOtps(now: Long): Int

    @Query("UPDATE todos SET status = 'OPEN', snoozeUntil = NULL WHERE id = :id")
    suspend fun reopen(id: Long)

    @Query("DELETE FROM todos WHERE status = 'DONE'")
    suspend fun deleteDone(): Int

    @Query("DELETE FROM todos WHERE notificationId IN (SELECT id FROM notifications WHERE sbnKey LIKE 'sample-%')")
    suspend fun deleteSampleTodos()
}

@Dao
interface SmartRuleDao {
    @Query("SELECT * FROM smart_rules ORDER BY enabled DESC, hitCount DESC, createdAt DESC")
    fun observe(): Flow<List<SmartRuleEntity>>

    @Query("SELECT * FROM smart_rules WHERE enabled = 1")
    suspend fun enabledRules(): List<SmartRuleEntity>

    @Query("SELECT * FROM smart_rules")
    suspend fun all(): List<SmartRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: SmartRuleEntity)

    @Query("UPDATE smart_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("UPDATE smart_rules SET hitCount = hitCount + 1, lastHitAt = :at WHERE id = :id")
    suspend fun recordHit(id: String, at: Long)

    @Query("DELETE FROM smart_rules WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface VipContactDao {
    @Query("SELECT * FROM vip_contacts ORDER BY displayName COLLATE NOCASE ASC")
    fun observe(): Flow<List<VipContactEntity>>

    @Query("SELECT * FROM vip_contacts")
    suspend fun all(): List<VipContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: VipContactEntity)

    @Query("DELETE FROM vip_contacts WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface AppControlDao {
    @Query("SELECT * FROM app_controls")
    fun observe(): Flow<List<AppControlEntity>>

    @Query("SELECT * FROM app_controls WHERE packageName = :packageName LIMIT 1")
    suspend fun get(packageName: String): AppControlEntity?

    @Query("SELECT * FROM app_controls")
    suspend fun all(): List<AppControlEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(control: AppControlEntity)

    @Query("UPDATE app_controls SET lastNotifiedAt = :at WHERE packageName = :packageName")
    suspend fun touchLastNotified(packageName: String, at: Long)
}

@Dao
interface ShiftSessionDao {
    @Query("SELECT * FROM shift_sessions ORDER BY startedAt DESC LIMIT 30")
    fun observeRecent(): Flow<List<ShiftSessionEntity>>

    @Query("SELECT * FROM shift_sessions WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    fun observeActive(): Flow<ShiftSessionEntity?>

    @Query("SELECT * FROM shift_sessions WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun getActive(): ShiftSessionEntity?

    @Query("SELECT * FROM shift_sessions WHERE id = :id LIMIT 1")
    suspend fun get(id: Long): ShiftSessionEntity?

    @Insert
    suspend fun insert(session: ShiftSessionEntity): Long

    @Update
    suspend fun update(session: ShiftSessionEntity)
}
