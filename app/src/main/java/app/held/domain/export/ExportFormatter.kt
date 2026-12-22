package app.held.domain.export

import app.held.domain.model.ExportNotification
import app.held.domain.noise.NoiseScore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ExportTodo(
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
)

data class ExportSmartRule(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val packagePattern: String?,
    val channelPattern: String?,
    val keywordPattern: String?,
    val regexMode: Boolean,
    val tagId: String?,
    val action: String,
    val quietHoursOnly: Boolean,
    val drivingOnly: Boolean,
    val cooldownMinutes: Int,
)

data class ExportVip(
    val id: String,
    val displayName: String,
    val packageName: String?,
    val breakFocus: Boolean,
    val autoPin: Boolean,
)

object ExportFormatter {
    private val csvHeader = listOf(
        "id",
        "package",
        "app",
        "title",
        "text",
        "bigText",
        "category",
        "channelId",
        "channelName",
        "postedAt",
        "removedAt",
        "removalReason",
        "ongoing",
        "conversation",
        "person",
        "openedAt",
        "tags",
        "updateCount",
    )

    fun toJson(
        exportedAt: Long,
        rows: List<ExportNotification>,
        todos: List<ExportTodo> = emptyList(),
        vips: List<ExportVip> = emptyList(),
        smartRules: List<ExportSmartRule> = emptyList(),
    ): String = buildString {
        append("{\n  \"app\": \"Notified\",\n  \"schemaVersion\": 3,\n  \"exportedAt\": ")
        append(exportedAt)
        append(",\n  \"notifications\": [\n")
        rows.forEachIndexed { index, row ->
            append("    {\n")
            append("      \"id\": ").append(row.id).append(",\n")
            append("      \"package\": ").append(jsonString(row.packageName)).append(",\n")
            append("      \"app\": ").append(jsonString(row.appName)).append(",\n")
            append("      \"title\": ").append(jsonString(row.title)).append(",\n")
            append("      \"text\": ").append(jsonString(row.text)).append(",\n")
            append("      \"bigText\": ").append(jsonString(row.bigText)).append(",\n")
            append("      \"category\": ").append(jsonString(row.category)).append(",\n")
            append("      \"channelId\": ").append(jsonString(row.channelId)).append(",\n")
            append("      \"channelName\": ").append(jsonString(row.channelName)).append(",\n")
            append("      \"postedAt\": ").append(row.postedAt).append(",\n")
            append("      \"removedAt\": ").append(row.removedAt?.toString() ?: "null").append(",\n")
            append("      \"removalReason\": ").append(jsonString(row.removalReason)).append(",\n")
            append("      \"ongoing\": ").append(row.ongoing).append(",\n")
            append("      \"conversation\": ").append(row.conversation).append(",\n")
            append("      \"person\": ").append(jsonString(row.personName)).append(",\n")
            append("      \"openedAt\": ").append(row.openedAt?.toString() ?: "null").append(",\n")
            append("      \"tags\": [")
            row.tags.forEachIndexed { i, tag ->
                if (i > 0) append(", ")
                append(jsonString(tag))
            }
            append("],\n")
            append("      \"updateCount\": ").append(row.updateCount).append("\n")
            append("    }")
            if (index != rows.lastIndex) append(",")
            append("\n")
        }
        append("  ]")
        if (todos.isNotEmpty()) {
            append(",\n  \"todos\": [\n")
            todos.forEachIndexed { index, t ->
                append("    {")
                append("\"id\": ").append(t.id)
                append(", \"notificationId\": ").append(t.notificationId?.toString() ?: "null")
                append(", \"kind\": ").append(jsonString(t.kind))
                append(", \"title\": ").append(jsonString(t.title))
                append(", \"detail\": ").append(jsonString(t.detail))
                append(", \"createdAt\": ").append(t.createdAt)
                append(", \"expiresAt\": ").append(t.expiresAt?.toString() ?: "null")
                append(", \"status\": ").append(jsonString(t.status))
                append(", \"pinned\": ").append(t.pinned)
                append(", \"snoozeUntil\": ").append(t.snoozeUntil?.toString() ?: "null")
                append("}")
                if (index != todos.lastIndex) append(",")
                append("\n")
            }
            append("  ]")
        }
        if (vips.isNotEmpty()) {
            append(",\n  \"vips\": [\n")
            vips.forEachIndexed { index, v ->
                append("    {")
                append("\"id\": ").append(jsonString(v.id))
                append(", \"displayName\": ").append(jsonString(v.displayName))
                append(", \"packageName\": ").append(jsonString(v.packageName))
                append(", \"breakFocus\": ").append(v.breakFocus)
                append(", \"autoPin\": ").append(v.autoPin)
                append("}")
                if (index != vips.lastIndex) append(",")
                append("\n")
            }
            append("  ]")
        }
        if (smartRules.isNotEmpty()) {
            append(",\n  \"smartRules\": [\n")
            smartRules.forEachIndexed { index, r ->
                append("    {")
                append("\"id\": ").append(jsonString(r.id))
                append(", \"name\": ").append(jsonString(r.name))
                append(", \"enabled\": ").append(r.enabled)
                append(", \"packagePattern\": ").append(jsonString(r.packagePattern))
                append(", \"channelPattern\": ").append(jsonString(r.channelPattern))
                append(", \"keywordPattern\": ").append(jsonString(r.keywordPattern))
                append(", \"regexMode\": ").append(r.regexMode)
                append(", \"tagId\": ").append(jsonString(r.tagId))
                append(", \"action\": ").append(jsonString(r.action))
                append(", \"quietHoursOnly\": ").append(r.quietHoursOnly)
                append(", \"drivingOnly\": ").append(r.drivingOnly)
                append(", \"cooldownMinutes\": ").append(r.cooldownMinutes)
                append("}")
                if (index != smartRules.lastIndex) append(",")
                append("\n")
            }
            append("  ]")
        }
        append("\n}\n")
    }

    fun toObsidianMarkdown(
        exportedAt: Long,
        rows: List<ExportNotification>,
        todos: List<ExportTodo>,
        scores: List<NoiseScore>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val dateStr = Instant.ofEpochMilli(exportedAt).atZone(zone).format(DateTimeFormatter.ISO_LOCAL_DATE)
        val stampFmt = DateTimeFormatter.ofPattern("MMM d, h:mm a")
        return buildString {
            append("---\n")
            append("title: Notified Notification Digest ($dateStr)\n")
            append("date: $dateStr\n")
            append("source: Notified v4.4.0\n")
            append("captured: ${rows.size}\n")
            append("open_todos: ${todos.count { it.status == "OPEN" }}\n")
            append("tags: [notified, notifications, digest]\n")
            append("---\n\n")
            append("# Notified Digest · $dateStr\n\n")
            append("## Action Queue\n\n")
            val openTodos = todos.filter { it.status != "DONE" }.take(30)
            if (openTodos.isEmpty()) {
                append("_All clear — no open items._\n\n")
            } else {
                openTodos.forEach { t ->
                    val pinMark = if (t.pinned) " ★" else ""
                    append("- [ ] **${t.title}**$pinMark (`${t.kind}`) — ${t.detail.replace('\n', ' ')}\n")
                }
                append("\n")
            }
            if (scores.isNotEmpty()) {
                append("## Noise Radar\n\n")
                append("| App | Noise | Total | Opened | Recommendation |\n")
                append("|---|---:|---:|---:|---|\n")
                scores.take(12).forEach { s ->
                    append("| ${s.appName} | ${s.score} | ${s.notificationCount} | ${s.openedCount} | ${s.suggestion ?: "—"} |\n")
                }
                append("\n")
            }
            append("## Recent Captures\n\n")
            rows.take(120).forEach { r ->
                val whenStr = Instant.ofEpochMilli(r.postedAt).atZone(zone).format(stampFmt)
                val tagStr = if (r.tags.isEmpty()) "" else " " + r.tags.joinToString(" ") { "#$it" }
                val body = (r.bigText ?: r.text ?: "(hidden)").replace('\n', ' ').take(240)
                append("- **$whenStr** · **${r.appName}** — ${r.title ?: "Notification"}: $body$tagStr\n")
            }
        }
    }

    fun toCsv(rows: List<ExportNotification>): String = buildString {
        append(csvHeader.joinToString(","))
        append('\n')
        rows.forEach { row ->
            val cells = listOf(
                row.id.toString(),
                csv(row.packageName),
                csv(row.appName),
                csv(row.title),
                csv(row.text),
                csv(row.bigText),
                csv(row.category),
                csv(row.channelId),
                csv(row.channelName),
                row.postedAt.toString(),
                row.removedAt?.toString() ?: "",
                csv(row.removalReason),
                row.ongoing.toString(),
                row.conversation.toString(),
                csv(row.personName),
                row.openedAt?.toString() ?: "",
                csv(row.tags.joinToString("|")),
                row.updateCount.toString(),
            )
            append(cells.joinToString(","))
            append('\n')
        }
    }

    fun jsonString(value: String?): String {
        if (value == null) return "null"
        return buildString {
            append('"')
            value.forEach { c ->
                when (c) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
                }
            }
            append('"')
        }
    }

    fun csv(value: String?): String {
        val raw = value ?: ""
        val escaped = raw.replace("\"", "\"\"")
        return if (escaped.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"$escaped\""
        } else {
            escaped
        }
    }
}
