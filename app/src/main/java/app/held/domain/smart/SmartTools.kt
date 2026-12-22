package app.held.domain.smart

data class BubblePlacement(
    val x: Int,
    val y: Int,
    val dismiss: Boolean,
)

object BubbleMotion {
    fun snap(x: Int, y: Int, screenW: Int, screenH: Int, bubble: Int): BubblePlacement {
        val maxX = (screenW - bubble).coerceAtLeast(0)
        val maxY = (screenH - bubble).coerceAtLeast(0)
        val clampedY = y.coerceIn(0, maxY)
        val dismissLine = (screenH * 0.78f).toInt()
        if (y + bubble >= dismissLine) {
            return BubblePlacement(x.coerceIn(0, maxX), clampedY, dismiss = true)
        }
        val mid = screenW / 2
        val snappedX = if (x + bubble / 2 < mid) 0 else maxX
        return BubblePlacement(snappedX, clampedY, dismiss = false)
    }

    fun inDismissZone(y: Int, bubble: Int, screenH: Int): Boolean =
        y + bubble >= (screenH * 0.78f).toInt()
}

object QuietHours {
    fun contains(hour: Int, start: Int, end: Int): Boolean {
        val h = hour.coerceIn(0, 23)
        val s = start.coerceIn(0, 23)
        val e = end.coerceIn(0, 23)
        if (s == e) return false
        return if (s < e) h in s until e else h >= s || h < e
    }
}

object Cooldown {
    fun suppress(lastSeenAt: Long?, now: Long, minutes: Int, urgent: Boolean): Boolean {
        if (urgent || minutes <= 0 || lastSeenAt == null) return false
        return now - lastSeenAt < minutes * 60_000L
    }
}

data class RuleSuggestion(val tagId: String, val keyword: String, val reason: String)

object RuleSuggester {
    fun suggest(appName: String, opened: Int, dismissed: Int, sampleText: String): RuleSuggestion? {
        val total = opened + dismissed
        if (total < 8 || dismissed < opened * 3) return null
        val keyword = sampleText.lowercase()
            .split(Regex("[^a-z0-9%]+"))
            .firstOrNull { it.length >= 4 && it !in STOP }
            ?: return null
        return RuleSuggestion(
            tagId = "promotions",
            keyword = keyword,
            reason = "$appName is usually cleared without opening. A keyword rule for \"$keyword\" would tag the rest.",
        )
    }

    private val STOP = setOf("your", "this", "that", "with", "from", "have", "just", "been")
}

object BurstSummary {
    fun summarize(person: String?, lines: List<String>): String? {
        val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.size < 3) return null
        val who = person?.takeIf { it.isNotBlank() } ?: "This chat"
        val latest = clean.last().take(80)
        return "$who sent ${clean.size} messages. Latest: $latest"
    }
}

object Streaks {
    /** openDays are epoch-day numbers. today is the current epoch-day. */
    fun current(openDays: Set<Long>, today: Long): Int {
        var streak = 0
        var cursor = today
        while (cursor in openDays) {
            streak += 1
            cursor -= 1
        }
        return streak
    }
}

object WeeklyTrend {
    fun quieterPercent(thisWeek: Int, lastWeek: Int): Int? {
        if (lastWeek <= 0 || thisWeek >= lastWeek) return null
        return ((lastWeek - thisWeek) * 100) / lastWeek
    }
}

data class GroupKey(val packageName: String, val person: String?)

object AutoGroup {
    fun key(packageName: String, person: String?, conversation: Boolean): GroupKey =
        if (conversation && !person.isNullOrBlank()) GroupKey(packageName, person.trim())
        else GroupKey(packageName, null)
}
