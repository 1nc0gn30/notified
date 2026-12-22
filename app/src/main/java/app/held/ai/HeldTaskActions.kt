package app.held.ai

import app.held.data.db.SmartRuleEntity
import app.held.data.db.VipContactEntity
import app.held.graph.AppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

enum class UndoKind {
    NONE,
    REOPEN_TODO,
    UNPIN_TODO,
    PIN_TODO,
    DELETE_RULE,
    DELETE_VIP,
}

data class AiToolReceipt(
    val id: String = UUID.randomUUID().toString(),
    val toolName: String,
    val summary: String,
    val success: Boolean = true,
    val undoKind: UndoKind = UndoKind.NONE,
    val undoTargetId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Pure Kotlin local action executor controlling Held's Room database, Smart Rules,
 * VIP contacts, Driving Shift mode, and notification shade sweep.
 * Decoupled from LiteRT-LM reflection bindings so both local Gemma tool calls and
 * deterministic offline planning share one verifiable implementation with 1-tap Undo.
 */
class HeldTaskActions(
    private val graph: AppGraph,
    private val onReceipt: (AiToolReceipt) -> Unit = {},
) {
    private val recorded = CopyOnWriteArrayList<AiToolReceipt>()

    fun receipts(): List<AiToolReceipt> = recorded.toList()

    private fun emitReceipt(
        toolName: String,
        summary: String,
        success: Boolean = true,
        undoKind: UndoKind = UndoKind.NONE,
        undoTargetId: String? = null,
    ) {
        val receipt = AiToolReceipt(
            toolName = toolName,
            summary = summary,
            success = success,
            undoKind = undoKind,
            undoTargetId = undoTargetId,
        )
        recorded += receipt
        onReceipt(receipt)
    }

    fun listWaitingTasks(limit: Int = 20, compact: Boolean = false): String = runBlocking(Dispatchers.IO) {
        val items = graph.todos.observeAttentionWithSource().first().take(limit)
        if (items.isEmpty()) {
            "None."
        } else {
            items.joinToString("\n") { t ->
                val pinFlag = if (t.pinned) "* " else ""
                val app = t.appName ?: "Manual"
                if (compact) {
                    "#${t.id} $pinFlag$app: ${t.title.take(42)}"
                } else {
                    "#${t.id} $pinFlag($app · ${t.kind}) ${t.title}: ${t.detail.take(90)}"
                }
            }
        }
    }

    fun completeTask(todoId: Int): String = runBlocking(Dispatchers.IO) {
        val existing = graph.db.todos().get(todoId.toLong())
        if (existing == null) {
            emitReceipt("completeTask", "Task #$todoId not found", success = false)
            return@runBlocking "Task #$todoId was not found."
        }
        graph.todos.markDone(existing.id)
        existing.notificationId?.let { nid ->
            graph.notifications.markOpened(nid, System.currentTimeMillis())
        }
        val msg = "Completed #${existing.id}: ${existing.title}"
        emitReceipt("completeTask", msg, undoKind = UndoKind.REOPEN_TODO, undoTargetId = existing.id.toString())
        msg
    }

    fun snoozeTask(todoId: Int, minutes: Int): String = runBlocking(Dispatchers.IO) {
        val existing = graph.db.todos().get(todoId.toLong())
        if (existing == null) {
            emitReceipt("snoozeTask", "Task #$todoId not found", success = false)
            return@runBlocking "Task #$todoId was not found."
        }
        val mins = minutes.coerceIn(5, 1440)
        val until = System.currentTimeMillis() + mins * 60_000L
        graph.todos.snooze(existing.id, until)
        val label = if (mins >= 60 && mins % 60 == 0) "${mins / 60}h" else "${mins}m"
        val msg = "Snoozed #${existing.id} (${existing.title}) for $label"
        emitReceipt("snoozeTask", msg, undoKind = UndoKind.REOPEN_TODO, undoTargetId = existing.id.toString())
        msg
    }

    fun pinTask(todoId: Int, pinned: Boolean): String = runBlocking(Dispatchers.IO) {
        val existing = graph.db.todos().get(todoId.toLong())
        if (existing == null) {
            emitReceipt("pinTask", "Task #$todoId not found", success = false)
            return@runBlocking "Task #$todoId was not found."
        }
        graph.todos.setPinned(existing.id, pinned)
        val msg = if (pinned) "Pinned #${existing.id}: ${existing.title}" else "Unpinned #${existing.id}: ${existing.title}"
        emitReceipt(
            "pinTask",
            msg,
            undoKind = if (pinned) UndoKind.UNPIN_TODO else UndoKind.PIN_TODO,
            undoTargetId = existing.id.toString(),
        )
        msg
    }

    fun createTask(title: String, detail: String, pin: Boolean): String = runBlocking(Dispatchers.IO) {
        val cleanTitle = title.trim().take(120)
        if (cleanTitle.isEmpty()) {
            emitReceipt("createTask", "Skipped empty task title", success = false)
            return@runBlocking "Task title cannot be empty."
        }
        val id = graph.todos.addManual(null, cleanTitle, detail.trim().take(240), System.currentTimeMillis())
        if (pin) graph.todos.setPinned(id, true)
        val msg = "Created ${if (pin) "pinned " else ""}task #$id: $cleanTitle"
        emitReceipt("createTask", msg)
        msg
    }

    fun sweepNoiseFromShade(): String = runBlocking(Dispatchers.IO) {
        val swept = graph.sweepNoiseFromShade()
        val msg = if (swept > 0) "Swept $swept noisy alerts from shade" else "Shade is already free of promo/social noise"
        emitReceipt("sweepNoiseFromShade", msg)
        msg
    }

    fun createSmartRule(name: String, appPattern: String, keyword: String, action: String): String = runBlocking(Dispatchers.IO) {
        val allowedActions = setOf("AUTO_DISMISS_SHADE", "AUTO_TODO", "PIN_TODO", "AUTO_SNOOZE_1H", "PRIORITY_BOOST", "MUTE_BUBBLE")
        val resolvedAction = action.trim().uppercase().takeIf { it in allowedActions } ?: "AUTO_DISMISS_SHADE"
        val cleanPkg = appPattern.trim().ifBlank { null }
        val cleanKw = keyword.trim().ifBlank { null }
        if (cleanPkg == null && cleanKw == null) {
            emitReceipt("createSmartRule", "Rule needs an app or keyword pattern", success = false)
            return@runBlocking "Provide either appPattern or keyword so the rule doesn't match everything."
        }
        val ruleId = "smart:ai:${UUID.randomUUID().toString().take(8)}"
        val ruleName = name.trim().ifBlank { "$resolvedAction · ${cleanKw ?: cleanPkg}" }
        graph.db.smartRules().upsert(
            SmartRuleEntity(
                id = ruleId,
                name = ruleName,
                enabled = true,
                packagePattern = cleanPkg,
                channelPattern = null,
                keywordPattern = cleanKw,
                regexMode = false,
                tagId = null,
                action = resolvedAction,
                quietHoursOnly = false,
                drivingOnly = false,
                cooldownMinutes = 0,
                hitCount = 0,
                lastHitAt = null,
                createdAt = System.currentTimeMillis(),
            ),
        )
        val msg = "Created rule \"$ruleName\" ($resolvedAction)"
        emitReceipt("createSmartRule", msg, undoKind = UndoKind.DELETE_RULE, undoTargetId = ruleId)
        msg
    }

    fun promoteVipSender(senderName: String): String = runBlocking(Dispatchers.IO) {
        val clean = senderName.trim().take(60)
        if (clean.isEmpty()) {
            emitReceipt("promoteVipSender", "Sender name was empty", success = false)
            return@runBlocking "Sender name cannot be empty."
        }
        val vipId = clean.lowercase()
        graph.db.vips().upsert(
            VipContactEntity(
                id = vipId,
                displayName = clean,
                packageName = null,
                breakFocus = true,
                autoPin = true,
                createdAt = System.currentTimeMillis(),
            ),
        )
        val msg = "Promoted $clean to VIP (auto-pin + Shift breakthrough)"
        emitReceipt("promoteVipSender", msg, undoKind = UndoKind.DELETE_VIP, undoTargetId = vipId)
        msg
    }

    fun setShiftMode(enabled: Boolean): String = runBlocking(Dispatchers.IO) {
        graph.focus.setEnabled(enabled, triggerSource = "AI_AGENT")
        val msg = if (enabled) "Shift Mode enabled — holding noisy alerts quietly" else "Shift Mode ended"
        emitReceipt("setShiftMode", msg)
        msg
    }

    companion object {
        suspend fun undoReceipt(graph: AppGraph, receipt: AiToolReceipt): Boolean {
            val target = receipt.undoTargetId ?: return false
            return when (receipt.undoKind) {
                UndoKind.REOPEN_TODO -> target.toLongOrNull()?.let { graph.todos.reopen(it); true } ?: false
                UndoKind.UNPIN_TODO -> target.toLongOrNull()?.let { graph.todos.setPinned(it, false); true } ?: false
                UndoKind.PIN_TODO -> target.toLongOrNull()?.let { graph.todos.setPinned(it, true); true } ?: false
                UndoKind.DELETE_RULE -> {
                    graph.db.smartRules().delete(target)
                    true
                }
                UndoKind.DELETE_VIP -> {
                    graph.db.vips().delete(target)
                    true
                }
                UndoKind.NONE -> false
            }
        }
    }
}
