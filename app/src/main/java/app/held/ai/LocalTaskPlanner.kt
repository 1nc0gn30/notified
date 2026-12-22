package app.held.ai

import app.held.graph.AppGraph
import kotlinx.coroutines.flow.first

data class PlannerOutcome(
    val reply: String,
    val receipts: List<AiToolReceipt>,
)

/**
 * Deterministic local command planner used when no .litertlm Gemma weights are loaded yet,
 * so users can still execute natural-language task control commands immediately and offline.
 * Never fabricates LLM prose; transparently reports exact local actions executed.
 */
object LocalTaskPlanner {
    private val promoBrands = listOf(
        "amazon",
        "equifax",
        "experian",
        "credit karma",
        "lendingclub",
        "happen",
        "linux foundation",
        "submit to speak",
        "reddit",
        "coastalcurb",
        "uber",
        "doordash",
        "grubhub",
        "newsletter",
        "product hunt",
        "haro",
        "promo",
        "sale",
        "credit score",
        "you might like",
        "rate drop",
        "limited time",
    )

    private val leadHints = listOf(
        "quote",
        "invoice",
        "client",
        "urgent",
        "inaccessible",
        "locked",
        "fraud",
        "code",
        "otp",
        "missed call",
        "interested",
        "deadline",
        "24 hours",
    )

    suspend fun execute(graph: AppGraph, prompt: String): PlannerOutcome {
        val tools = HeldTaskActions(graph)
        val raw = prompt.trim()
        val lower = raw.lowercase()

        // 1. Shift mode commands
        if (lower.contains("start shift") || lower.contains("enable shift") || lower.contains("turn on shift") || lower.contains("driving mode on")) {
            val res = tools.setShiftMode(true)
            return PlannerOutcome(res, tools.receipts())
        }
        if (lower.contains("end shift") || lower.contains("stop shift") || lower.contains("disable shift") || lower.contains("turn off shift")) {
            val res = tools.setShiftMode(false)
            return PlannerOutcome(res, tools.receipts())
        }

        // 2. Auto-triage / organize waiting tasks
        if (lower.contains("triage") || lower.contains("organize") || lower.contains("auto-handle") || lower.contains("clean up")) {
            val waiting = graph.todos.observeAttentionWithSource().first()
            var pinnedCount = 0
            var clearedCount = 0
            waiting.forEach { todo ->
                val text = "${todo.title} ${todo.detail}".lowercase()
                val looksPromo = promoBrands.any { text.contains(it) } && leadHints.none { text.contains(it) }
                val looksImportant = todo.kind == "OTP" || todo.kind == "MISSED_CALL" || leadHints.any { text.contains(it) }
                when {
                    looksPromo -> {
                        tools.completeTask(todo.id.toInt())
                        clearedCount += 1
                    }
                    looksImportant && !todo.pinned -> {
                        tools.pinTask(todo.id.toInt(), true)
                        pinnedCount += 1
                    }
                }
            }
            val sweepMsg = tools.sweepNoiseFromShade()
            val summary = buildString {
                append("Local triage complete: ")
                append("pinned $pinnedCount high-signal ")
                append(if (pinnedCount == 1) "task" else "tasks")
                append(", cleared $clearedCount promo ")
                append(if (clearedCount == 1) "item" else "items")
                append(". $sweepMsg.")
            }
            return PlannerOutcome(summary, tools.receipts())
        }

        // 3. Executive summary / digest ("summarize" / "what did i miss" / "brief")
        if (lower.contains("summarize") || lower.contains("summary") || lower.contains("what did i miss") || lower.contains("brief me")) {
            val waiting = graph.todos.observeAttentionWithSource().first()
            val recent = graph.db.notifications().recentForPreview(120)
            val unread = recent.count { it.openedAt == null }
            val topApp = recent.groupBy { it.appName }.maxByOrNull { it.value.size }
            val pinnedCount = waiting.count { it.pinned }
            val summary = buildString {
                append("Local summary: $unread unread in the last ${recent.size} alerts, ${waiting.size} waiting ")
                append(if (waiting.size == 1) "task" else "tasks")
                if (pinnedCount > 0) append(" ($pinnedCount pinned)")
                if (topApp != null) append(". Loudest app: ${topApp.key} (${topApp.value.size} alerts)")
                append(".")
                if (waiting.isNotEmpty()) {
                    append("\nTop tasks: ")
                    append(waiting.take(3).joinToString(" · ") { "#${it.id} ${it.title}" })
                }
            }
            return PlannerOutcome(summary, tools.receipts())
        }

        // 3b. Direct "mute <app>" rule shortcut
        val muteMatch = Regex("""^mute\s+([A-Za-z0-9 ._-]{2,28})$""", RegexOption.IGNORE_CASE).find(raw)
        if (muteMatch != null) {
            val targetApp = muteMatch.groupValues[1].trim()
            val res = tools.createSmartRule(
                name = "Mute $targetApp",
                appPattern = targetApp,
                keyword = "",
                action = "AUTO_DISMISS_SHADE",
            )
            return PlannerOutcome(res, tools.receipts())
        }

        // 4. Sweep noise
        if (lower.contains("sweep") && !lower.contains("rule")) {
            val res = tools.sweepNoiseFromShade()
            return PlannerOutcome(res, tools.receipts())
        }

        // 4. Create Smart Rule ("create rule to sweep uber promos" / "auto-sweep amazon")
        if (lower.contains("rule") || lower.startsWith("auto-sweep ") || lower.startsWith("always sweep ") || lower.startsWith("always pin ")) {
            val action = when {
                lower.contains("pin") -> "PIN_TODO"
                lower.contains("snooze") -> "AUTO_SNOOZE_1H"
                lower.contains("mute") -> "MUTE_BUBBLE"
                lower.contains("boost") -> "PRIORITY_BOOST"
                lower.contains("todo") || lower.contains("task") -> "AUTO_TODO"
                else -> "AUTO_DISMISS_SHADE"
            }
            val target = Regex("""(?:sweep|pin|snooze|mute|for|matching|from)\s+["']?([a-zA-Z0-9._\-\s]{2,28})["']?""", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.getOrNull(1)
                ?.replace(Regex("""\b(from|my|shade|at|night|while|driving|alerts?|notifications?|emails?)\b""", RegexOption.IGNORE_CASE), "")
                ?.trim()
                .orEmpty()
            if (target.length >= 2) {
                val res = tools.createSmartRule(
                    name = "AI Rule · $target",
                    appPattern = "",
                    keyword = target,
                    action = action,
                )
                return PlannerOutcome(res, tools.receipts())
            }
        }

        // 5. Promote VIP ("make Billy vip" / "promote Sam to vip")
        if (lower.contains("vip")) {
            val who = Regex("""(?:make|promote|mark|add)\s+([A-Za-z0-9 ._-]{2,36}?)(?:\s+(?:as\s+)?(?:a\s+)?vip|$)""", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.getOrNull(1)?.trim()
            if (!who.isNullOrBlank()) {
                val res = tools.promoteVipSender(who)
                return PlannerOutcome(res, tools.receipts())
            }
        }

        // 6. Create task ("remind me to ..." / "add task ..." / "create task ...")
        val createMatch = Regex("""^(?:remind me to|add task|create task|new task|todo:?)\s+(.+)$""", RegexOption.IGNORE_CASE).find(raw)
        if (createMatch != null) {
            val body = createMatch.groupValues[1].trim()
            val shouldPin = lower.contains("urgent") || lower.contains("pin") || lower.contains("important")
            val res = tools.createTask(body.take(100), "Created via Notified AI", shouldPin)
            return PlannerOutcome(res, tools.receipts())
        }

        // 7. Pin / Complete / Snooze matching existing task
        val waiting = graph.todos.observeAttentionWithSource().first()
        if (lower.startsWith("pin ") || lower.contains("pin real leads")) {
            val query = lower.removePrefix("pin ").trim()
            val matches = if (lower.contains("lead") || lower.contains("urgent")) {
                waiting.filter { t -> leadHints.any { "${t.title} ${t.detail}".lowercase().contains(it) } }
            } else {
                waiting.filter { t -> "${t.title} ${t.detail} ${t.appName.orEmpty()}".lowercase().contains(query) }
            }
            if (matches.isNotEmpty()) {
                matches.take(5).forEach { tools.pinTask(it.id.toInt(), true) }
                return PlannerOutcome("Pinned ${matches.take(5).size} matching task(s).", tools.receipts())
            }
        }
        if (lower.startsWith("done ") || lower.startsWith("complete ") || lower.startsWith("clear ")) {
            val query = lower.replaceFirst(Regex("^(?:done|complete|clear)\\s+"), "").trim()
            val matches = waiting.filter { t -> "${t.title} ${t.detail} ${t.appName.orEmpty()}".lowercase().contains(query) }
            if (matches.isNotEmpty()) {
                matches.take(5).forEach { tools.completeTask(it.id.toInt()) }
                return PlannerOutcome("Completed ${matches.take(5).size} matching task(s).", tools.receipts())
            }
        }
        if (lower.startsWith("snooze ")) {
            val mins = when {
                lower.contains("3h") || lower.contains("3 hour") -> 180
                lower.contains("2h") || lower.contains("2 hour") -> 120
                lower.contains("30m") || lower.contains("30 min") -> 30
                lower.contains("15m") || lower.contains("15 min") -> 15
                else -> 60
            }
            val query = lower.removePrefix("snooze ")
                .replace(Regex("""\bfor\s+\d+\s*(?:h|hr|hrs|hour|hours|m|min|mins)\b"""), "")
                .replace(Regex("""\b\d+\s*(?:h|m)\b"""), "")
                .trim()
            val matches = if (query.isBlank() || query == "all") waiting.take(4)
            else waiting.filter { t -> "${t.title} ${t.detail} ${t.appName.orEmpty()}".lowercase().contains(query) }
            if (matches.isNotEmpty()) {
                matches.take(5).forEach { tools.snoozeTask(it.id.toInt(), mins) }
                return PlannerOutcome("Snoozed ${matches.take(5).size} task(s) for ${mins}m.", tools.receipts())
            }
        }

        // 8. Default: summarize current waiting tasks clearly
        val list = tools.listWaitingTasks()
        return PlannerOutcome(
            "Offline Command Planner active (import a Gemma .litertlm model for full conversational LLM reasoning).\n\nWaiting tasks:\n$list",
            tools.receipts(),
        )
    }
}
