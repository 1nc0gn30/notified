package app.held.domain.noise

import app.held.domain.model.TagIds

data class AppNoiseInput(
    val packageName: String,
    val appName: String,
    val windowLabel: String,
    val notificationCount: Int,
    val openedCount: Int,
    val dismissedWithoutOpenCount: Int,
    val promoCount: Int,
    val quietHoursCount: Int,
    val ongoingCount: Int,
    val dominantTag: String?,
)

data class NoiseParts(
    val volume: Int,
    val dismiss: Int,
    val promo: Int,
    val quiet: Int,
)

data class NoiseScore(
    val packageName: String,
    val appName: String,
    val score: Int,
    val suggestion: String?,
    val parts: NoiseParts,
    val notificationCount: Int,
    val openedCount: Int,
    val dominantTag: String?,
)

object NoiseScorer {
    /**
     * 0 is quiet, 100 is relentless. Volume caps at 40 once about 30 actionable
     * notifications land in the window. Dismiss-without-open adds up to 30,
     * promo tags up to 20, and late-night arrivals up to 10.
     * Ongoing status notifications are left out of the volume term.
     */
    fun score(input: AppNoiseInput): NoiseScore {
        val total = input.notificationCount.coerceAtLeast(0)
        if (total == 0) {
            return NoiseScore(
                packageName = input.packageName,
                appName = input.appName,
                score = 0,
                suggestion = null,
                parts = NoiseParts(0, 0, 0, 0),
                notificationCount = 0,
                openedCount = 0,
                dominantTag = input.dominantTag,
            )
        }
        val actionable = (total - input.ongoingCount.coerceAtLeast(0)).coerceAtLeast(0)
        val volume = minOf(40, (actionable * 40) / 30)
        val dismiss = (input.dismissedWithoutOpenCount.coerceIn(0, total) * 30) / total
        val promo = (input.promoCount.coerceIn(0, total) * 20) / total
        val quiet = (input.quietHoursCount.coerceIn(0, total) * 10) / total
        val combined = (volume + dismiss + promo + quiet).coerceIn(0, 100)
        val important = input.dominantTag in TagIds.important
        val suggestion = when {
            !important && input.openedCount == 0 && total >= 15 && volume > 0 ->
                muteLine(input)
            !important && input.openedCount == 0 && total >= 8 && combined >= 45 && volume > 0 ->
                muteLine(input)
            important && input.openedCount == 0 && total >= 20 && promo < 8 ->
                "${input.appName} sent ${countPhrase(total)} ${input.windowLabel} and you opened 0. " +
                    "They're tagged ${TagIds.label(input.dominantTag ?: "")}; pin the ones that matter instead of muting."
            promo >= 12 && input.openedCount * 4 < total ->
                "${input.appName} looks mostly like promotions. Mute its promo channel."
            else -> null
        }
        return NoiseScore(
            packageName = input.packageName,
            appName = input.appName,
            score = combined,
            suggestion = suggestion,
            parts = NoiseParts(volume, dismiss, promo, quiet),
            notificationCount = total,
            openedCount = input.openedCount.coerceAtLeast(0),
            dominantTag = input.dominantTag,
        )
    }

    private fun muteLine(input: AppNoiseInput): String =
        "Mute ${input.appName}, ${countPhrase(input.notificationCount)} ${input.windowLabel}, opened 0"

    private fun countPhrase(count: Int): String =
        if (count == 1) "1 notification" else "$count notifications"

    fun dominant(tagCounts: Map<String, Int>): String? {
        if (tagCounts.isEmpty()) return null
        return tagCounts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { noiseTieBreak(it.key) })
            .first()
            .key
    }

    private fun noiseTieBreak(tagId: String): Int = when (tagId) {
        TagIds.PROMOTIONS -> 0
        TagIds.SOCIAL -> 1
        TagIds.SYSTEM -> 2
        else -> 5
    }
}
