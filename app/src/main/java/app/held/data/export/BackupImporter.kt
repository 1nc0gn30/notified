package app.held.data.export

import app.held.data.db.HeldDatabase
import app.held.data.db.NotificationEntity
import app.held.data.db.NotificationTagEntity
import app.held.data.db.SmartRuleEntity
import app.held.data.db.TodoEntity
import app.held.data.db.VipContactEntity
import app.held.domain.backup.BackupCrypto
import app.held.domain.capture.CaptureDedup
import org.json.JSONObject

data class ImportReport(
    val importedNotifications: Int,
    val skippedDuplicates: Int,
    val importedTodos: Int,
    val importedVips: Int,
    val importedSmartRules: Int,
)

class BackupImporter(private val db: HeldDatabase) {
    suspend fun restoreEncrypted(passphrase: CharArray, bytes: ByteArray): ImportReport {
        val plain = BackupCrypto.decrypt(passphrase, bytes).decodeToString()
        return restoreJson(plain)
    }

    suspend fun restoreJson(jsonText: String): ImportReport {
        val root = JSONObject(jsonText)
        val nDao = db.notifications()
        val ntDao = db.notificationTags()
        val tDao = db.todos()
        val vDao = db.vips()
        val srDao = db.smartRules()

        var importedNotes = 0
        var skipped = 0
        val idMap = mutableMapOf<Long, Long>()

        val notes = root.optJSONArray("notifications")
        if (notes != null) {
            for (i in 0 until notes.length()) {
                val obj = notes.getJSONObject(i)
                val pkg = obj.optString("package", "").ifBlank { continue }
                val app = obj.optString("app", pkg)
                val title = obj.optStringOrNull("title")
                val text = obj.optStringOrNull("text")
                val bigText = obj.optStringOrNull("bigText")
                val category = obj.optStringOrNull("category")
                val channelId = obj.optStringOrNull("channelId")
                val channelName = obj.optStringOrNull("channelName")
                val postedAt = obj.optLong("postedAt", System.currentTimeMillis())
                val removedAt = if (obj.isNull("removedAt")) null else obj.optLong("removedAt")
                val ongoing = obj.optBoolean("ongoing", false)
                val conversation = obj.optBoolean("conversation", false)
                val person = obj.optStringOrNull("person")
                val openedAt = if (obj.isNull("openedAt")) null else obj.optLong("openedAt")
                val updateCount = obj.optInt("updateCount", 0)
                val oldId = obj.optLong("id", -1L)

                val existing = nDao.findDuplicateForImport(pkg, postedAt, title)
                if (existing != null) {
                    skipped += 1
                    if (oldId >= 0) idMap[oldId] = existing.id
                    continue
                }
                val hash = CaptureDedup.contentHash(title, text, bigText, category, channelId, person, ongoing)
                val newId = nDao.insert(
                    NotificationEntity(
                        sbnKey = "import-$pkg-$postedAt-$i",
                        sbnId = i,
                        sbnTag = null,
                        packageName = pkg,
                        appName = app,
                        title = title,
                        text = text,
                        bigText = bigText,
                        subText = null,
                        category = category,
                        channelId = channelId,
                        channelName = channelName,
                        postedAt = postedAt,
                        updatedAt = postedAt,
                        removedAt = removedAt,
                        removalReason = null,
                        ongoing = ongoing,
                        clearable = !ongoing,
                        conversation = conversation,
                        personName = person,
                        groupKey = null,
                        hiddenContent = title == null && text == null && bigText == null,
                        updateCount = updateCount,
                        contentHash = hash,
                        openedAt = openedAt,
                    ),
                )
                importedNotes += 1
                if (oldId >= 0) idMap[oldId] = newId
                val tagsArr = obj.optJSONArray("tags")
                if (tagsArr != null && tagsArr.length() > 0) {
                    val tagEntities = mutableListOf<NotificationTagEntity>()
                    for (tIdx in 0 until tagsArr.length()) {
                        val tagId = tagsArr.optString(tIdx, "").trim()
                        if (tagId.isNotEmpty()) {
                            tagEntities += NotificationTagEntity(newId, tagId, "AUTO")
                        }
                    }
                    if (tagEntities.isNotEmpty()) ntDao.insertAll(tagEntities)
                }
            }
        }

        var importedTodos = 0
        val todosArr = root.optJSONArray("todos")
        if (todosArr != null) {
            for (i in 0 until todosArr.length()) {
                val obj = todosArr.getJSONObject(i)
                val oldNid = if (obj.isNull("notificationId")) null else obj.optLong("notificationId")
                val mappedNid = oldNid?.let { idMap[it] }
                if (mappedNid != null && tDao.byNotification(mappedNid) != null) continue
                tDao.insert(
                    TodoEntity(
                        notificationId = mappedNid,
                        kind = obj.optString("kind", "ACTION"),
                        title = obj.optString("title", "Restored item"),
                        detail = obj.optString("detail", ""),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                        expiresAt = if (obj.isNull("expiresAt")) null else obj.optLong("expiresAt"),
                        status = obj.optString("status", "OPEN"),
                        pinned = obj.optBoolean("pinned", false),
                        snoozeUntil = if (obj.isNull("snoozeUntil")) null else obj.optLong("snoozeUntil"),
                        revivedAt = null,
                    ),
                )
                importedTodos += 1
            }
        }

        var importedVips = 0
        val vipsArr = root.optJSONArray("vips")
        if (vipsArr != null) {
            for (i in 0 until vipsArr.length()) {
                val obj = vipsArr.getJSONObject(i)
                val id = obj.optString("id", "").ifBlank { continue }
                vDao.upsert(
                    VipContactEntity(
                        id = id,
                        displayName = obj.optString("displayName", id),
                        packageName = obj.optStringOrNull("packageName"),
                        breakFocus = obj.optBoolean("breakFocus", true),
                        autoPin = obj.optBoolean("autoPin", false),
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                importedVips += 1
            }
        }

        var importedRules = 0
        val rulesArr = root.optJSONArray("smartRules")
        if (rulesArr != null) {
            for (i in 0 until rulesArr.length()) {
                val obj = rulesArr.getJSONObject(i)
                val id = obj.optString("id", "").ifBlank { continue }
                srDao.upsert(
                    SmartRuleEntity(
                        id = id,
                        name = obj.optString("name", "Imported Rule"),
                        enabled = obj.optBoolean("enabled", true),
                        packagePattern = obj.optStringOrNull("packagePattern"),
                        channelPattern = obj.optStringOrNull("channelPattern"),
                        keywordPattern = obj.optStringOrNull("keywordPattern"),
                        regexMode = obj.optBoolean("regexMode", false),
                        tagId = obj.optStringOrNull("tagId"),
                        action = obj.optString("action", "TAG"),
                        quietHoursOnly = obj.optBoolean("quietHoursOnly", false),
                        drivingOnly = obj.optBoolean("drivingOnly", false),
                        cooldownMinutes = obj.optInt("cooldownMinutes", 0),
                        hitCount = 0,
                        lastHitAt = null,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                importedRules += 1
            }
        }

        return ImportReport(
            importedNotifications = importedNotes,
            skippedDuplicates = skipped,
            importedTodos = importedTodos,
            importedVips = importedVips,
            importedSmartRules = importedRules,
        )
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() && it != "null" }
}
