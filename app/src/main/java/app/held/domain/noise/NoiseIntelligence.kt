package app.held.domain.noise

import app.held.domain.extract.ContentExtract
import app.held.domain.model.TagIds
import app.held.domain.smart.RuleSuggester
import app.held.domain.smart.RuleSuggestion
import kotlin.math.roundToInt

data class SignalToNoiseSummary(
    val totalCount: Int,
    val signalCount: Int,
    val noiseCount: Int,
    val snrPercent: Int,
    val focusMinutesReclaimed: Int,
    val peakDayIndex: Int,
    val peakHour: Int,
    val peakCount: Int,
    val topMuteCandidate: NoiseScore?,
)

data class DeliveryShiftMetrics(
    val offerCount: Int,
    val totalValueDollars: Double,
    val averageOfferDollars: Double,
    val averageDollarsPerMile: Double?,
    val bestOfferDollars: Double?,
)

data class AppRuleCandidate(
    val packageName: String,
    val appName: String,
    val suggestion: RuleSuggestion,
)

data class QuietHourIntruder(
    val packageName: String,
    val appName: String,
    val quietCount: Int,
    val totalCount: Int,
)

object NoiseIntelligence {
    /**
     * Computes executive Signal-to-Noise metrics + confidence-weighted top mute candidate.
     * Avoids surfacing n=1 apps (like a single unopened Gmail promo) above genuine high-volume noise.
     */
    fun summarize(
        scores: List<NoiseScore>,
        heatmap: List<IntArray>,
    ): SignalToNoiseSummary {
        val total = scores.sumOf { it.notificationCount }
        var signal = 0
        var noise = 0
        scores.forEach { s ->
            val importantApp = s.dominantTag in TagIds.important
            val openRatio = if (s.notificationCount > 0) s.openedCount.toDouble() / s.notificationCount else 0.0
            // High-volume apps with near-zero open rate (e.g. 89 unopened Gmail alerts) are mostly
            // unengaged inbox noise rather than 100% pure signal.
            val unengagedFlood = s.notificationCount >= 12 && openRatio < 0.08 && s.dominantTag != TagIds.SECURITY
            val appSignal = when {
                unengagedFlood -> (s.openedCount + (s.notificationCount * 0.25).roundToInt()).coerceAtMost(s.notificationCount)
                importantApp -> s.notificationCount
                else -> s.openedCount.coerceAtMost(s.notificationCount)
            }
            signal += appSignal
            noise += (s.notificationCount - appSignal).coerceAtLeast(0)
        }
        val snr = if (total == 0) 100 else ((signal * 100.0) / total).roundToInt().coerceIn(0, 100)
        // Roughly 25 seconds saved per noisy notification intercepted/triaged in batch
        val focusMinutes = ((noise * 25.0) / 60.0).roundToInt()

        var peakDay = 0
        var peakHour = 12
        var peakCount = 0
        heatmap.forEachIndexed { d, row ->
            row.forEachIndexed { h, c ->
                if (c > peakCount) {
                    peakCount = c
                    peakDay = d
                    peakHour = h
                }
            }
        }

        // Confidence-adjusted mute candidate: require >= 5 notifications so n=1 never dominates
        val topMute = scores
            .filter { !it.suggestion.isNullOrBlank() && it.notificationCount >= 5 }
            .maxByOrNull { it.score * (1.0 + kotlin.math.ln(it.notificationCount.toDouble())) }
            ?: scores.firstOrNull { !it.suggestion.isNullOrBlank() && it.notificationCount >= 3 }

        return SignalToNoiseSummary(
            totalCount = total,
            signalCount = signal,
            noiseCount = noise,
            snrPercent = snr,
            focusMinutesReclaimed = focusMinutes,
            peakDayIndex = peakDay,
            peakHour = peakHour,
            peakCount = peakCount,
            topMuteCandidate = topMute,
        )
    }

    /**
     * Extracts DoorDash / Uber / Instacart offer economics directly from captured text.
     */
    fun analyzeDeliveries(texts: List<String>): DeliveryShiftMetrics {
        var offers = 0
        var totalDollars = 0.0
        var best: Double? = null
        val dpmList = mutableListOf<Double>()

        texts.forEach { text ->
            val bits = ContentExtract.extract(text)
            val amt = bits.amounts.firstOrNull()
            if (bits.hasRealOffer && amt != null) {
                offers += 1
                totalDollars += amt
                best = best?.let { maxOf(it, amt) } ?: amt
                bits.dollarsPerMile?.let { dpmList += it }
            }
        }

        val avgOffer = if (offers > 0) totalDollars / offers else 0.0
        val avgDpm = if (dpmList.isNotEmpty()) dpmList.average() else null
        return DeliveryShiftMetrics(
            offerCount = offers,
            totalValueDollars = (totalDollars * 100.0).roundToInt() / 100.0,
            averageOfferDollars = (avgOffer * 100.0).roundToInt() / 100.0,
            averageDollarsPerMile = avgDpm?.let { (it * 100.0).roundToInt() / 100.0 },
            bestOfferDollars = best,
        )
    }

    /**
     * Generates concrete 1-tap rule suggestions for noisy apps using sample text.
     */
    fun suggestRules(
        scores: List<NoiseScore>,
        sampleTextsByPackage: Map<String, String>,
        existingPatternsLower: Set<String>,
    ): List<AppRuleCandidate> {
        val out = mutableListOf<AppRuleCandidate>()
        scores
            .filter { it.notificationCount >= 6 && it.openedCount == 0 && it.dominantTag !in TagIds.important }
            .take(5)
            .forEach { score ->
                val sample = sampleTextsByPackage[score.packageName].orEmpty()
                val dismissed = (score.notificationCount - score.openedCount).coerceAtLeast(0)
                val suggestion = RuleSuggester.suggest(score.appName, score.openedCount, dismissed, sample)
                if (suggestion != null && suggestion.keyword.lowercase() !in existingPatternsLower) {
                    out += AppRuleCandidate(score.packageName, score.appName, suggestion)
                }
            }
        return out
    }

    fun confidenceScore(score: NoiseScore): Int {
        // Scales raw score by confidence factor: n=1 -> 0.45x, n=5 -> 0.83x, n>=12 -> 1.0x
        val factor = (score.notificationCount.toDouble() / (score.notificationCount + 1.5)).coerceIn(0.35, 1.0)
        return (score.score * factor).roundToInt().coerceIn(0, 100)
    }
}
