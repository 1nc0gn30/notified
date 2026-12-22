package app.held.domain.extract

import kotlin.math.roundToInt

data class ExtractedBits(
    val codes: List<String> = emptyList(),
    val links: List<String> = emptyList(),
    val dates: List<String> = emptyList(),
    val addresses: List<String> = emptyList(),
    val amounts: List<Double> = emptyList(),
    val distancesMiles: List<Double> = emptyList(),
    val dollarsPerMile: Double? = null,
    val phones: List<String> = emptyList(),
    val trackingNumbers: List<String> = emptyList(),
    val times: List<String> = emptyList(),
    val urgencyScore: Int = 0,
    val isDeliveryPromo: Boolean = false,
    val isMarketingPromo: Boolean = false,
) {
    fun isEmpty(): Boolean =
        codes.isEmpty() &&
            links.isEmpty() &&
            dates.isEmpty() &&
            addresses.isEmpty() &&
            amounts.isEmpty() &&
            distancesMiles.isEmpty() &&
            phones.isEmpty() &&
            trackingNumbers.isEmpty() &&
            times.isEmpty()

    /**
     * True when extracted dollars represent a real gig delivery offer or payout rather than
     * Peak Pay, hourly earnings ads ("earn $22 per active hour"), or marketing promos.
     */
    val hasRealOffer: Boolean
        get() {
            if (isDeliveryPromo) return false
            val amt = amounts.firstOrNull() ?: return false
            if (amt < 2.0 || amt > 250.0) return false
            return distancesMiles.isNotEmpty() || amt >= 4.0
        }

    fun offerGrade(): String? {
        if (isDeliveryPromo) return null
        val dpm = dollarsPerMile ?: return null
        return when {
            dpm >= 3.0 -> "S"
            dpm >= 2.0 -> "A"
            dpm >= 1.5 -> "B"
            else -> "C"
        }
    }

    fun formattedOfferSummary(): String? {
        if (isDeliveryPromo) return null
        val amt = amounts.firstOrNull() ?: return null
        val dist = distancesMiles.firstOrNull()
        val amtStr = "$${"%.2f".format(amt)}"
        return if (dist != null && dist > 0.05) {
            val dpm = amt / dist
            val grade = offerGrade()?.let { "$it · " }.orEmpty()
            "$grade$amtStr · ${"%.1f".format(dist)} mi ($${"%.2f".format(dpm)}/mi)"
        } else {
            amtStr
        }
    }
}

object ContentExtract {
    private val codeNearPhrase = Regex(
        "(?i)(?:code|otp|passcode|pin|verification|security)\\D{0,18}(\\d{3}[\\s-]\\d{3}|\\d{4,8})\\b",
    )
    private val link = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val date = Regex(
        """\b(?:today|tomorrow|\d{1,2}/\d{1,2}(?:/\d{2,4})?|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\s+\d{1,2})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val address = Regex(
        """\b\d{1,6}\s+[A-Z][a-z]+(?:\s+[A-Z][a-z]+){0,3}\s+(?:St|Street|Ave|Avenue|Rd|Road|Blvd|Dr|Drive|Ln|Lane|Way|Ct|Court|Pkwy|Pl|Place)\b""",
    )
    private val amount = Regex("""\$(\d{1,5}(?:,\d{3})*(?:\.\d{1,2})?)""")
    private val distance = Regex("""\b(\d{1,3}(?:\.\d{1,2})?)\s*(?:mi|miles|mile)\b""", RegexOption.IGNORE_CASE)
    private val phone = Regex("""(?<!\d)(?:\+?1[-.\s]?)?\(?\d{3}\)?[-.\s]\d{3}[-.\s]\d{4}(?!\d)""")
    private val upsTracking = Regex("""\b1Z[A-Z0-9]{16}\b""", RegexOption.IGNORE_CASE)
    private val clockTime = Regex("""\b(?:1[0-2]|0?[1-9])(?::[0-5]\d)?\s?(?:am|pm)\b|\bin\s+\d{1,3}\s*(?:min|mins|minutes|hr|hrs|hours)\b""", RegexOption.IGNORE_CASE)

    private val deliveryPromoPhrases = listOf(
        "peak pay",
        "extra per delivery",
        "per active hour",
        "per hour",
        "could earn",
        "earn up to",
        "find busy areas",
        "start a dash",
        "streak bonus",
        "bonus per",
        "it's busy in",
        "very busy in",
        "dash now",
        "make your time count",
    )

    private val marketingPromoPhrases = listOf(
        "limited time",
        "rate drop",
        "% apr",
        "don't miss",
        "dont miss",
        "% off",
        "unsubscribe",
        "just in time for",
        "for the holidays",
        "flash sale",
        "special offer",
        "free shipping",
        "shop now",
        "lendingclub",
        "submit to speak",
        "call for proposals",
        "daily digest",
        "weekly digest",
        "newsletter",
        "credit score",
        "pre-approved",
        "preapproved",
        "earn cash back",
    )

    private val genuineFraudHints = listOf(
        "fraud",
        "unauthorized",
        "declined",
        "suspicious",
        "missed call",
        "at the door",
        "arriving now",
    )

    private val highUrgencyHints = listOf(
        "fraud",
        "unauthorized",
        "declined",
        "suspicious",
        "arriving now",
        "at the door",
        "outside",
        "urgent",
        "asap",
        "missed call",
        "expires in",
        "action required",
        "accept the order",
    )

    fun extract(text: String?): ExtractedBits {
        if (text.isNullOrBlank()) return ExtractedBits()
        val codes = codeNearPhrase.findAll(text)
            .map { it.groupValues[1].replace(Regex("[\\s-]"), "") }
            .distinct()
            .toList()
        val links = link.findAll(text).map { it.value.trimEnd('.', ',', ')', ']') }.distinct().take(4).toList()
        val dates = date.findAll(text).map { it.value }.distinct().take(4).toList()
        val addresses = address.findAll(text).map { it.value }.distinct().take(3).toList()
        val amounts = amount.findAll(text)
            .mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }
            .distinct()
            .take(4)
            .toList()
        val distances = distance.findAll(text)
            .mapNotNull { it.groupValues[1].toDoubleOrNull() }
            .filter { it > 0.0 }
            .distinct()
            .take(3)
            .toList()
        val lower = text.lowercase()
        val deliveryPromo = distances.isEmpty() && deliveryPromoPhrases.any { lower.contains(it) }
        val marketingPromo = codes.isEmpty() &&
            genuineFraudHints.none { lower.contains(it) } &&
            marketingPromoPhrases.any { lower.contains(it) }
        val dpm = if (!deliveryPromo && !marketingPromo && amounts.isNotEmpty() && distances.isNotEmpty() && distances.first() >= 0.1) {
            ((amounts.first() / distances.first()) * 100.0).roundToInt() / 100.0
        } else {
            null
        }
        val phones = phone.findAll(text).map { it.value.trim() }.distinct().take(2).toList()
        val tracking = upsTracking.findAll(text).map { it.value.uppercase() }.distinct().take(2).toList()
        val times = clockTime.findAll(text).map { it.value.trim() }.distinct().take(3).toList()

        var urgency = 0
        if (codes.isNotEmpty()) urgency += 45
        if (!marketingPromo && !deliveryPromo) {
            if (highUrgencyHints.any { lower.contains(it) }) urgency += 40
            if (times.any { it.lowercase().startsWith("in ") }) urgency += 20
            if (text.contains('?') && !lower.contains("% off") && !lower.contains("sale")) urgency += 15
            if (dpm != null && dpm >= 2.0) urgency += 20
        }

        return ExtractedBits(
            codes = codes,
            links = links,
            dates = dates,
            addresses = addresses,
            amounts = amounts,
            distancesMiles = distances,
            dollarsPerMile = dpm,
            phones = phones,
            trackingNumbers = tracking,
            times = times,
            urgencyScore = urgency.coerceIn(0, 100),
            isDeliveryPromo = deliveryPromo,
            isMarketingPromo = marketingPromo,
        )
    }

    private val relMinutes = Regex("""\bin\s+(\d{1,3})\s*(?:min|mins|minutes)\b""", RegexOption.IGNORE_CASE)
    private val relHours = Regex("""\bin\s+(\d{1,2})\s*(?:hr|hrs|hour|hours)\b""", RegexOption.IGNORE_CASE)
    private val exactClock = Regex("""\b(1[0-2]|0?[1-9])(?::([0-5]\d))?\s*(am|pm)\b""", RegexOption.IGNORE_CASE)

    /**
     * Parses relative or explicit clock times ("starts in 30 min", "tomorrow at 9:30 AM", "at 5 PM")
     * into epoch milliseconds so Android Calendar handoffs pre-fill exact event start/end times.
     */
    fun parseCalendarTimeMillis(
        text: String?,
        baseTimeMillis: Long,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): Long? {
        if (text.isNullOrBlank()) return null
        relMinutes.find(text)?.let { m ->
            val mins = m.groupValues[1].toLongOrNull() ?: return@let
            return baseTimeMillis + mins * 60_000L
        }
        relHours.find(text)?.let { m ->
            val hrs = m.groupValues[1].toLongOrNull() ?: return@let
            return baseTimeMillis + hrs * 3_600_000L
        }
        val base = java.time.Instant.ofEpochMilli(baseTimeMillis).atZone(zone)
        val isTomorrow = text.contains("tomorrow", ignoreCase = true)
        exactClock.find(text)?.let { m ->
            val rawHour = m.groupValues[1].toIntOrNull() ?: return@let
            val minute = m.groupValues[2].toIntOrNull() ?: 0
            val ampm = m.groupValues[3].lowercase()
            var hour24 = rawHour % 12
            if (ampm == "pm") hour24 += 12
            var target = base.withHour(hour24).withMinute(minute).withSecond(0).withNano(0)
            if (isTomorrow) {
                target = target.plusDays(1)
            } else if (target.toInstant().toEpochMilli() < baseTimeMillis) {
                target = target.plusDays(1)
            }
            return target.toInstant().toEpochMilli()
        }
        if (isTomorrow) {
            return base.plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0).toInstant().toEpochMilli()
        }
        return null
    }
}
