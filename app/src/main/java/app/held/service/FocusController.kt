package app.held.service

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import app.held.data.db.HeldDatabase
import app.held.data.db.ShiftSessionEntity
import app.held.data.prefs.HeldPreferences
import app.held.data.repo.NotificationRepository
import app.held.data.repo.TodoRepository
import app.held.domain.noise.NoiseIntelligence
import app.held.widget.HeldWidget
import kotlinx.coroutines.flow.first
import kotlin.math.roundToLong

class FocusController(
    private val context: Context,
    private val preferences: HeldPreferences,
    private val notifications: NotificationRepository,
    private val todos: TodoRepository,
    private val notifier: HeldNotifier,
    private val db: HeldDatabase? = null,
) {
    suspend fun enabled(): Boolean = preferences.focusEnabled.first()

    suspend fun toggle(triggerSource: String = "MANUAL") = setEnabled(!enabled(), triggerSource = triggerSource)

    suspend fun setEnabled(
        enabled: Boolean,
        triggerSource: String = "MANUAL",
        speakSummary: Boolean = false,
        label: String = if (triggerSource == "BLUETOOTH") "Car Drive Shift" else "Focus Shift",
    ): String? {
        val was = preferences.focusEnabled.first()
        val now = System.currentTimeMillis()
        var spokenText: String? = null

        if (enabled != was) {
            if (enabled) {
                preferences.setFocus(true, now)
                val shiftId = db?.shifts()?.insert(
                    ShiftSessionEntity(
                        label = label,
                        startedAt = now,
                        endedAt = null,
                        triggerSource = triggerSource,
                        capturedCount = 0,
                        todoCount = 0,
                        offerCount = 0,
                        estimatedOfferTotalCents = 0L,
                        summaryText = null,
                    ),
                ) ?: 0L
                preferences.setActiveShiftId(shiftId)
            } else {
                val since = preferences.focusSince.first()
                val activeShiftId = preferences.activeShiftId.first()
                preferences.setFocus(false, 0L)
                preferences.setActiveShiftId(0L)

                val total = if (since > 0) notifications.countBetween(since, now) else 0
                val made = if (since > 0) todos.countCreatedBetween(since, now) else 0
                val topApps = if (since > 0) notifications.topAppsBetween(since, now) else emptyList()
                val deliveries = if (since > 0) notifications.deliveryBetween(since, now) else emptyList()
                val deliveryTexts = deliveries.map { listOfNotNull(it.title, it.text, it.bigText).joinToString(" ") }
                val offerStats = NoiseIntelligence.analyzeDeliveries(deliveryTexts)

                val lines = buildList {
                    topApps.forEach { add("${it.appName} · ${it.total}") }
                    if (offerStats.offerCount > 0) {
                        val avgStr = "$${"%.2f".format(offerStats.averageOfferDollars)}"
                        val dpmPart = offerStats.averageDollarsPerMile?.let { " ($${"%.2f".format(it)}/mi)" }.orEmpty()
                        add("Delivery offers: ${offerStats.offerCount} · avg $avgStr$dpmPart")
                    }
                }

                spokenText = buildSpokenBriefing(total, made, topApps.map { it.appName to it.total }, offerStats)

                if (db != null) {
                    val existing = if (activeShiftId > 0L) db.shifts().get(activeShiftId) else db.shifts().getActive()
                    if (existing != null) {
                        db.shifts().update(
                            existing.copy(
                                endedAt = now,
                                capturedCount = total,
                                todoCount = made,
                                offerCount = offerStats.offerCount,
                                estimatedOfferTotalCents = (offerStats.totalValueDollars * 100.0).roundToLong(),
                                summaryText = spokenText,
                            ),
                        )
                    }
                }

                if (total > 0 || made > 0) {
                    notifier.showFocusDigest(total, made, lines)
                }
                val ttsAllowed = preferences.drivingTtsEnabled.first()
                if (speakSummary && ttsAllowed) {
                    ShiftSpeaker.speak(context, spokenText)
                }
            }
        }
        OverlayHost.refresh()
        HeldWidget.refresh(context)
        try {
            TileService.requestListeningState(
                context,
                ComponentName(context, FocusTileService::class.java),
            )
        } catch (_: Throwable) {}
        return spokenText
    }

    suspend fun speakLatestSummary(): String {
        val now = System.currentTimeMillis()
        val since = preferences.focusSince.first().takeIf { it > 0L } ?: (now - 4L * 60 * 60 * 1000)
        val total = notifications.countBetween(since, now)
        val made = todos.countCreatedBetween(since, now)
        val topApps = notifications.topAppsBetween(since, now).map { it.appName to it.total }
        val deliveries = notifications.deliveryBetween(since, now)
        val offerStats = NoiseIntelligence.analyzeDeliveries(
            deliveries.map { listOfNotNull(it.title, it.text, it.bigText).joinToString(" ") },
        )
        val summary = buildSpokenBriefing(total, made, topApps, offerStats)
        ShiftSpeaker.speak(context, summary)
        return summary
    }

    companion object {
        fun buildSpokenBriefing(
            total: Int,
            todos: Int,
            topApps: List<Pair<String, Int>>,
            offers: app.held.domain.noise.DeliveryShiftMetrics,
        ): String {
            if (total == 0 && todos == 0) {
                return "Shift ended. Everything stayed quiet while you were busy."
            }
            return buildString {
                append("Shift ended. Notified saved ")
                append(if (total == 1) "1 notification" else "$total notifications")
                if (todos > 0) {
                    append(", with ")
                    append(if (todos == 1) "1 action item" else "$todos action items")
                }
                append(". ")
                if (offers.offerCount > 0) {
                    append("${offers.offerCount} delivery ")
                    append(if (offers.offerCount == 1) "offer" else "offers")
                    append(" averaging $${"%.2f".format(offers.averageOfferDollars)}")
                    offers.averageDollarsPerMile?.let {
                        append(", at $${"%.2f".format(it)} per mile")
                    }
                    append(". ")
                }
                if (topApps.isNotEmpty()) {
                    val topText = topApps.take(2).joinToString(" and ") { (name, count) -> "$count from $name" }
                    append("Most came from $topText.")
                }
            }.trim()
        }
    }
}
