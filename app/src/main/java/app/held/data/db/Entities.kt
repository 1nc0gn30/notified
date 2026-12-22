package app.held.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "notifications",
    indices = [
        Index("sbnKey"),
        Index("packageName"),
        Index("postedAt"),
    ],
)
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sbnKey: String,
    val sbnId: Int,
    val sbnTag: String?,
    val packageName: String,
    val appName: String,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val subText: String?,
    val category: String?,
    val channelId: String?,
    val channelName: String?,
    val postedAt: Long,
    val updatedAt: Long,
    val removedAt: Long?,
    val removalReason: Int?,
    val ongoing: Boolean,
    val clearable: Boolean,
    val conversation: Boolean,
    val personName: String?,
    val groupKey: String?,
    val hiddenContent: Boolean,
    val updateCount: Int,
    val contentHash: String,
    val openedAt: Long?,
)

@Fts4
@Entity(tableName = "notifications_fts")
data class NotificationFts(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowid: Long,
    val title: String,
    val text: String,
    val bigText: String,
    val appName: String,
    val personName: String,
)

@Entity(tableName = "tags")
data class TagEntity(
    @PrimaryKey val id: String,
    val label: String,
    val color: Long,
    val builtin: Boolean,
)

@Entity(
    tableName = "tag_rules",
    indices = [Index("tagId")],
)
data class TagRuleEntity(
    @PrimaryKey val id: String,
    val tagId: String,
    val field: String,
    val pattern: String,
    val priority: Int,
    val builtin: Boolean,
    val enabled: Boolean,
)

@Entity(
    tableName = "notification_tags",
    primaryKeys = ["notificationId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = NotificationEntity::class,
            parentColumns = ["id"],
            childColumns = ["notificationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tagId")],
)
data class NotificationTagEntity(
    val notificationId: Long,
    val tagId: String,
    val source: String,
)

@Entity(
    tableName = "app_defaults",
    primaryKeys = ["packageName", "tagId"],
)
data class AppDefaultTagEntity(
    val packageName: String,
    val tagId: String,
)

@Entity(
    tableName = "todos",
    foreignKeys = [
        ForeignKey(
            entity = NotificationEntity::class,
            parentColumns = ["id"],
            childColumns = ["notificationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("notificationId"),
        Index("status"),
    ],
)
data class TodoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val notificationId: Long?,
    val kind: String,
    val title: String,
    val detail: String,
    val createdAt: Long,
    val expiresAt: Long?,
    val status: String,
    val pinned: Boolean,
    val snoozeUntil: Long?,
    val revivedAt: Long?,
)

// --- Held v3.0 lossless additive tables ---

@Entity(
    tableName = "smart_rules",
    indices = [Index("enabled")],
)
data class SmartRuleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val enabled: Boolean,
    val packagePattern: String?,
    val channelPattern: String?,
    val keywordPattern: String?,
    val regexMode: Boolean,
    val tagId: String?,
    val action: String, // TAG, AUTO_TODO, PIN_TODO, AUTO_SNOOZE_1H, AUTO_DISMISS_SHADE, PRIORITY_BOOST, MUTE_BUBBLE
    val quietHoursOnly: Boolean,
    val drivingOnly: Boolean,
    val cooldownMinutes: Int,
    val hitCount: Int,
    val lastHitAt: Long?,
    val createdAt: Long,
)

@Entity(tableName = "vip_contacts")
data class VipContactEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val packageName: String?,
    val breakFocus: Boolean,
    val autoPin: Boolean,
    val createdAt: Long,
)

@Entity(tableName = "app_controls")
data class AppControlEntity(
    @PrimaryKey val packageName: String,
    val cooldownMinutes: Int,
    val autoClearShade: Boolean,
    val priorityBias: Int,
    val mutedInBubble: Boolean,
    val lastNotifiedAt: Long?,
)

@Entity(
    tableName = "shift_sessions",
    indices = [Index("startedAt")],
)
data class ShiftSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val startedAt: Long,
    val endedAt: Long?,
    val triggerSource: String, // MANUAL, BLUETOOTH, TILE
    val capturedCount: Int,
    val todoCount: Int,
    val offerCount: Int,
    val estimatedOfferTotalCents: Long,
    val summaryText: String?,
)

// --- Query projections ---

data class AppAggregate(
    val packageName: String,
    val appName: String,
    val total: Int,
    val opened: Int,
    val dismissed: Int,
    val ongoing: Int,
)

data class PackageCount(
    val packageName: String,
    val total: Int,
)

data class PackageTagCount(
    val packageName: String,
    val tagId: String,
    val total: Int,
)

data class HeatRow(
    val dow: Int,
    val hour: Int,
    val total: Int,
)

data class TagTotal(
    val tagId: String,
    val total: Int,
)

data class AppTotal(
    val packageName: String,
    val appName: String,
    val total: Int,
)

data class ChannelAggregate(
    val packageName: String,
    val appName: String,
    val channelId: String?,
    val channelName: String?,
    val total: Int,
    val opened: Int,
)

data class PersonAggregate(
    val personName: String,
    val packageName: String,
    val appName: String,
    val total: Int,
    val opened: Int,
    val lastAt: Long,
)

data class HourSignalRow(
    val hour: Int,
    val signal: Int,
    val noise: Int,
)

data class DayCountRow(
    val dayKey: String,
    val total: Int,
    val opened: Int,
)

data class HourAppCount(
    val packageName: String,
    val appName: String,
    val total: Int,
)

data class TodoWithSource(
    val id: Long,
    val notificationId: Long?,
    val kind: String,
    val title: String,
    val detail: String,
    val createdAt: Long,
    val expiresAt: Long?,
    val status: String,
    val pinned: Boolean,
    val snoozeUntil: Long?,
    val revivedAt: Long?,
    val packageName: String?,
    val appName: String?,
    val sbnKey: String?,
    val channelId: String?,
    val liveInShade: Boolean,
)
