package app.held.data.repo

import app.held.data.db.HeldDatabase
import app.held.data.prefs.HeldPreferences
import app.held.domain.model.AppliedTag
import app.held.domain.model.CapturedNotification
import app.held.domain.model.Removal
import app.held.domain.model.TagSource
import app.held.domain.model.TodoSignal
import app.held.domain.smart.QuietHours
import app.held.domain.smart.SmartRuleEngine
import app.held.domain.tagging.TaggingEngine
import app.held.domain.todo.TodoDetector
import app.held.service.ListenerConnection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

class CapturePipeline(
    private val notifications: NotificationRepository,
    private val tags: TagRepository,
    private val todos: TodoRepository,
    private val db: HeldDatabase? = null,
    private val preferences: HeldPreferences? = null,
) {
    private val gate = Mutex()

    suspend fun onPosted(capture: CapturedNotification): Long = gate.withLock {
        if (capture.groupSummary) return -1L
        tags.ensureSeeded()
        val result = notifications.upsert(capture)
        if (!result.changed) return result.id

        val applied = TaggingEngine.tag(
            input = capture.toTagInput(),
            rules = tags.rules(),
            appDefaults = tags.defaultsFor(capture.packageName),
        ).toMutableList()

        // Evaluate v3 Smart Automation Rules, VIPs, and App Controls
        val now = capture.postedAt
        val inQuiet = if (preferences != null) {
            val qOn = preferences.quietEnabled.first()
            if (qOn) {
                val h = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).hour
                QuietHours.contains(h, preferences.quietStart.first(), preferences.quietEnd.first())
            } else {
                false
            }
        } else {
            false
        }
        val inDriving = preferences?.focusEnabled?.first() ?: false

        val smartRules = db?.smartRules()?.enabledRules().orEmpty()
        val outcome = SmartRuleEngine.evaluate(capture, smartRules, now, inQuiet, inDriving)
        if (outcome.matchedRuleIds.isNotEmpty() && db != null) {
            outcome.matchedRuleIds.forEach { db.smartRules().recordHit(it, now) }
        }
        outcome.extraTagIds.forEach { extraTag ->
            if (applied.none { it.tagId == extraTag }) {
                applied += AppliedTag(extraTag, TagSource.USER_RULE, 110)
            }
        }

        tags.replaceAutoTags(result.id, applied)

        val appControl = db?.appControls()?.get(capture.packageName)
        if (appControl != null) {
            db.appControls().touchLastNotified(capture.packageName, now)
        }

        // Check VIP contacts
        val vips = db?.vips()?.all().orEmpty()
        val personLower = capture.personName?.trim()?.lowercase()
        val titleLower = capture.title?.trim()?.lowercase()
        val matchedVip = vips.firstOrNull { vip ->
            val target = vip.displayName.trim().lowercase()
            val pkgOk = vip.packageName.isNullOrBlank() || vip.packageName == capture.packageName
            pkgOk && (personLower == target || titleLower == target || (titleLower != null && titleLower.contains(target)))
        }

        val candidate = TodoDetector.detect(
            TodoSignal(
                packageName = capture.packageName,
                appName = capture.appName,
                title = capture.title,
                text = capture.text,
                bigText = capture.bigText,
                category = capture.category,
                personName = capture.personName,
                conversation = capture.conversation,
                ongoing = capture.ongoing,
                tags = applied.map { it.tagId }.toSet(),
                postedAt = capture.postedAt,
            ),
        )
        if (candidate != null) {
            todos.upsertFromDetection(result.id, candidate, capture.postedAt)
            if (matchedVip?.autoPin == true || outcome.pinTodo) {
                db?.todos()?.byNotification(result.id)?.let { existing ->
                    todos.setPinned(existing.id, true)
                }
            }
        } else if (outcome.createTodo || matchedVip?.autoPin == true) {
            val detail = listOfNotNull(capture.bigText, capture.text).firstOrNull { it.isNotBlank() } ?: capture.appName
            val todoId = todos.addManual(
                notificationId = result.id,
                title = capture.title?.takeIf { it.isNotBlank() } ?: capture.personName ?: capture.appName,
                detail = detail,
                now = now,
            )
            if (outcome.pinTodo || matchedVip?.autoPin == true) {
                todos.setPinned(todoId, true)
            }
            outcome.autoSnoozeMs?.let { delayMs ->
                todos.snooze(todoId, now + delayMs)
            }
        }

        // Auto-sweep from Android shade if a rule or app control requests it (while keeping saved in Held!)
        val shouldAutoSweep = (outcome.autoDismissShade || (appControl?.autoClearShade == true && capture.clearable && !capture.ongoing)) &&
            matchedVip == null &&
            !capture.sbnKey.startsWith("sample-")
        if (shouldAutoSweep) {
            ListenerConnection.cancelNotification(capture.sbnKey)
        }

        result.id
    }

    suspend fun onRemoved(key: String, at: Long, reason: Int) = gate.withLock {
        if (reason == Removal.CLICK) notifications.markOpenedByKey(key, at)
        notifications.markRemoved(key, at, reason)
    }

    suspend fun reconcile(activeKeys: Set<String>, now: Long) = gate.withLock {
        notifications.activeKeys()
            .asSequence()
            .filter { it !in activeKeys && !it.startsWith("sample-") }
            .forEach { notifications.markRemoved(it, now, null) }
    }
}
