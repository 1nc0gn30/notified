package app.held.data.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.held.data.db.HeldDatabase
import app.held.data.db.NotificationEntity
import app.held.data.repo.InsightRepository
import app.held.data.repo.NotificationRepository
import app.held.data.repo.TagRepository
import app.held.domain.export.ExportFormatter
import app.held.domain.export.ExportSmartRule
import app.held.domain.export.ExportTodo
import app.held.domain.export.ExportVip
import app.held.domain.model.DateRange
import app.held.domain.model.ExportNotification
import app.held.domain.model.Removal
import java.io.File
import java.time.ZoneId

class Exporter(
    private val context: Context,
    private val notifications: NotificationRepository,
    private val tags: TagRepository,
    private val db: HeldDatabase? = null,
    private val insights: InsightRepository? = null,
) {
    suspend fun jsonText(): String {
        val now = System.currentTimeMillis()
        val stored = notifications.allForExport()
        val tagMap = tags.tagsFor(stored.map { it.id })
        val rows = stored.map { entity ->
            entity.toExport(tagMap[entity.id].orEmpty().filter { tag -> tag.source != "BLOCK" }.map { tag -> tag.tagId })
        }
        val todos = db?.todos()?.allForExport()?.map {
            ExportTodo(it.id, it.notificationId, it.kind, it.title, it.detail, it.createdAt, it.expiresAt, it.status, it.pinned, it.snoozeUntil)
        }.orEmpty()
        val vips = db?.vips()?.all()?.map {
            ExportVip(it.id, it.displayName, it.packageName, it.breakFocus, it.autoPin)
        }.orEmpty()
        val rules = db?.smartRules()?.all()?.map {
            ExportSmartRule(
                it.id, it.name, it.enabled, it.packagePattern, it.channelPattern,
                it.keywordPattern, it.regexMode, it.tagId, it.action,
                it.quietHoursOnly, it.drivingOnly, it.cooldownMinutes,
            )
        }.orEmpty()
        return ExportFormatter.toJson(now, rows, todos, vips, rules)
    }

    suspend fun shareEncrypted(passphrase: CharArray): Intent {
        val sealed = app.held.domain.backup.BackupCrypto.encrypt(passphrase, jsonText().toByteArray())
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "notified-vault-backup.ntfbin")
        file.writeBytes(sealed)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun shareJson(): Intent {
        val now = System.currentTimeMillis()
        val text = jsonText()
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "held-$now.json")
        file.writeText(text)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun shareCsv(): Intent = share("csv", "text/csv") { rows, _ ->
        ExportFormatter.toCsv(rows)
    }

    suspend fun shareObsidianMarkdown(): Intent {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val stored = notifications.allForExport().take(500)
        val tagMap = tags.tagsFor(stored.map { it.id })
        val rows = stored.map { it.toExport(tagMap[it.id].orEmpty().filter { t -> t.source != "BLOCK" }.map { t -> t.tagId }) }
        val todos = db?.todos()?.allForExport(200)?.map {
            ExportTodo(it.id, it.notificationId, it.kind, it.title, it.detail, it.createdAt, it.expiresAt, it.status, it.pinned, it.snoozeUntil)
        }.orEmpty()
        val scores = insights?.load(DateRange.WEEK, now, zone)?.scores.orEmpty()
        val md = ExportFormatter.toObsidianMarkdown(now, rows, todos, scores, zone)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "held-digest-$now.md")
        file.writeText(md)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/markdown"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, md.take(1500))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private suspend fun share(
        extension: String,
        mime: String,
        render: (List<ExportNotification>, Long) -> String,
    ): Intent {
        val now = System.currentTimeMillis()
        val stored = notifications.allForExport()
        val tagMap = tags.tagsFor(stored.map { it.id })
        val rows = stored.map { it.toExport(tagMap[it.id].orEmpty().filter { tag -> tag.source != "BLOCK" }.map { tag -> tag.tagId }) }
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "held-$now.$extension")
        file.writeText(render(rows, now))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun NotificationEntity.toExport(tagIds: List<String>) = ExportNotification(
        id = id,
        packageName = packageName,
        appName = appName,
        title = title,
        text = text,
        bigText = bigText,
        category = category,
        channelId = channelId,
        channelName = channelName,
        postedAt = postedAt,
        removedAt = removedAt,
        removalReason = Removal.label(removalReason, removedAt != null),
        ongoing = ongoing,
        conversation = conversation,
        personName = personName,
        openedAt = openedAt,
        tags = tagIds,
        updateCount = updateCount,
    )
}
