package app.held.domain.priority

import app.held.domain.model.TagIds

data class PriorityInput(
    val openedCount: Int,
    val dismissedWithoutOpen: Int,
    val total: Int,
    val tags: Set<String>,
    val hasCode: Boolean,
    val isQuestion: Boolean,
)

data class DetailedPriorityInput(
    val openedCount: Int,
    val dismissedWithoutOpen: Int,
    val total: Int,
    val tags: Set<String>,
    val hasCode: Boolean,
    val codeExpired: Boolean = false,
    val isQuestion: Boolean = false,
    val isVip: Boolean = false,
    val appBias: Int = 0,
    val dollarsPerMile: Double? = null,
    val urgencyHint: Int = 0,
    val ongoing: Boolean = false,
)

data class PriorityResult(val score: Int, val reason: String)

object PriorityScorer {
    /**
     * Backward-compatible v2 priority scorer.
     */
    fun score(input: PriorityInput): PriorityResult {
        val total = input.total.coerceAtLeast(0)
        val opened = input.openedCount.coerceAtLeast(0)
        val dismissed = input.dismissedWithoutOpen.coerceAtLeast(0)
        val openRate = if (total == 0) 0.5 else opened.toDouble() / total
        val dismissRate = if (total == 0) 0.0 else dismissed.toDouble() / total
        var value = (40 + (openRate * 45) - (dismissRate * 30)).toInt()
        val reasons = mutableListOf<String>()
        if (input.hasCode || TagIds.SECURITY in input.tags) {
            value += 25
            reasons += "code"
        }
        if (input.isQuestion || TagIds.MESSAGES in input.tags) {
            value += 10
            reasons += "message"
        }
        if (TagIds.DELIVERY in input.tags || TagIds.CALENDAR in input.tags) {
            value += 8
            reasons += "time-sensitive"
        }
        if (TagIds.PROMOTIONS in input.tags && openRate < 0.15) {
            value -= 20
            reasons += "usually ignored"
        }
        val score = value.coerceIn(0, 100)
        val reason = when {
            reasons.isEmpty() && openRate >= 0.4 -> "You often open this"
            reasons.isEmpty() && dismissRate >= 0.6 -> "You usually clear this"
            reasons.isEmpty() -> "Neutral"
            else -> reasons.joinToString(", ")
        }
        return PriorityResult(score, reason)
    }

    /**
     * v3 adaptive priority engine with Bayesian smoothing, VIP contact boosts,
     * per-app user bias, OTP freshness decay, and delivery $/mile value awareness.
     */
    fun scoreDetailed(input: DetailedPriorityInput): PriorityResult {
        val total = input.total.coerceAtLeast(0)
        val opened = input.openedCount.coerceIn(0, total)
        val dismissed = input.dismissedWithoutOpen.coerceIn(0, total)
        // Bayesian prior (1.5 opens out of 3 pseudo-observations) avoids extreme scores on n=1
        val smoothedOpen = (opened + 1.5) / (total + 3.0)
        val smoothedDismiss = (dismissed + 0.5) / (total + 3.0)
        var value = (42 + (smoothedOpen * 38) - (smoothedDismiss * 28)).toInt()
        val reasons = mutableListOf<String>()

        if (input.isVip) {
            value += 28
            reasons += "VIP"
        }
        if (input.hasCode || TagIds.SECURITY in input.tags) {
            if (input.codeExpired) {
                value -= 22
                reasons += "expired code"
            } else {
                value += 26
                reasons += "active code"
            }
        }
        if (input.isQuestion) {
            value += 14
            reasons += "question"
        } else if (TagIds.MESSAGES in input.tags) {
            value += 8
            reasons += "message"
        }
        if (input.dollarsPerMile != null) {
            if (input.dollarsPerMile >= 2.0) {
                value += 18
                reasons += "high $/mi"
            } else if (input.dollarsPerMile >= 1.25) {
                value += 8
                reasons += "delivery offer"
            }
        } else if (TagIds.DELIVERY in input.tags || TagIds.CALENDAR in input.tags) {
            value += 9
            reasons += "time-sensitive"
        }
        if (input.urgencyHint >= 40) {
            value += 14
            reasons += "urgent"
        }
        if (TagIds.PROMOTIONS in input.tags && smoothedOpen < 0.25) {
            value -= 24
            reasons += "promo noise"
        }
        if (input.ongoing && !input.isVip) {
            value -= 15
        }
        if (input.appBias != 0) {
            value += input.appBias.coerceIn(-30, 30)
            reasons += if (input.appBias > 0) "boosted app" else "deprioritized app"
        }

        val finalScore = value.coerceIn(0, 100)
        val summary = when {
            reasons.isNotEmpty() -> reasons.take(3).joinToString(" · ")
            total >= 5 && smoothedOpen >= 0.55 -> "${(smoothedOpen * 100).toInt()}% opened"
            total >= 5 && smoothedDismiss >= 0.65 -> "Usually cleared"
            else -> "Standard"
        }
        return PriorityResult(finalScore, summary)
    }

    fun level(score: Int): Int = when {
        score >= 70 -> 2
        score >= 40 -> 1
        else -> 0
    }
}
