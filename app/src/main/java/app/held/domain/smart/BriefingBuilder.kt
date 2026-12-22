package app.held.domain.smart

import app.held.data.db.NotificationEntity
import app.held.domain.extract.ContentExtract
import app.held.domain.extract.SenderFilter
import app.held.domain.model.TagIds
import app.held.domain.noise.DeliveryShiftMetrics
import app.held.domain.noise.NoiseIntelligence
import app.held.domain.todo.TodoDetector

data class BriefingUrgentItem(
    val id: Long,
    val sbnKey: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val detail: String,
    val code: String?,
    val postedAt: Long,
    val isVip: Boolean,
)

data class BriefingPersonGroup(
    val personName: String,
    val packageName: String,
    val appName: String,
    val latestSbnKey: String,
    val latestNotificationId: Long,
    val messageCount: Int,
    val latestBody: String,
    val isVip: Boolean,
)

data class BriefingNoiseBucket(
    val packageName: String,
    val appName: String,
    val count: Int,
)

data class CatchUpBriefing(
    val totalUnread: Int,
    val importantCount: Int,
    val noiseCount: Int,
    val urgentItems: List<BriefingUrgentItem>,
    val people: List<BriefingPersonGroup>,
    val delivery: DeliveryShiftMetrics,
    val noiseBuckets: List<BriefingNoiseBucket>,
    val allUnreadIds: List<Long>,
    val noiseIds: List<Long>,
    val spokenText: String,
)

/**
 * Compiles a 10-second executive Catch-Up Briefing from unread notifications so users
 * returning from a shift or busy stretch see what mattered in seconds without scrolling noise.
 */
object BriefingBuilder {
    fun build(
        notifications: List<NotificationEntity>,
        tagsByNotification: Map<Long, Set<String>>,
        vipIdsLower: Set<String>,
        now: Long,
    ): CatchUpBriefing {
        val unread = notifications.filter { it.openedAt == null }
        val urgent = mutableListOf<BriefingUrgentItem>()
        val peopleRaw = mutableListOf<NotificationEntity>()
        val deliveries = mutableListOf<String>()
        val noiseRows = mutableListOf<NotificationEntity>()

        unread.forEach { n ->
            val tags = tagsByNotification[n.id].orEmpty()
            val body = n.bigText ?: n.text ?: ""
            val combined = "${n.title.orEmpty()}\n$body"
            val bits = ContentExtract.extract(combined)
            val personLower = n.personName?.trim()?.lowercase()
            val titleLower = n.title?.trim()?.lowercase()
            val isVip = vipIdsLower.any { v -> personLower == v || titleLower == v || (titleLower != null && titleLower.contains(v)) }
            val freshCode = bits.codes.firstOrNull()?.takeIf { (now - n.postedAt) <= TodoDetector.OTP_TTL_MS }
            val isMissedCall = combined.contains("missed call", ignoreCase = true)
            val isPromo = bits.isMarketingPromo || bits.isDeliveryPromo || TagIds.PROMOTIONS in tags
            // Do not keep expired OTPs in "Urgent & Active Codes" once their TTL has elapsed.
            val effectiveUrgency = if (bits.codes.isNotEmpty() && freshCode == null) {
                (bits.urgencyScore - 45).coerceAtLeast(0)
            } else {
                bits.urgencyScore
            }

            if (TagIds.DELIVERY in tags) {
                deliveries += combined
            }
            if (freshCode != null || isMissedCall || isVip || (!isPromo && effectiveUrgency >= 40)) {
                urgent += BriefingUrgentItem(
                    id = n.id,
                    sbnKey = n.sbnKey,
                    packageName = n.packageName,
                    appName = n.appName,
                    title = n.title ?: n.personName ?: n.appName,
                    detail = body.ifBlank { n.appName },
                    code = freshCode,
                    postedAt = n.postedAt,
                    isVip = isVip,
                )
            }
            val humanSender = n.personName?.trim()?.takeIf { !SenderFilter.isAutomatedSender(it) }
            if (humanSender != null && !isPromo && (n.conversation || TagIds.MESSAGES in tags)) {
                peopleRaw += n
            }
            val isImportant = isVip || freshCode != null || isMissedCall || (!isPromo && tags.any { it in TagIds.important })
            if (!isImportant) {
                noiseRows += n
            }
        }

        val people = peopleRaw
            .groupBy { it.personName!!.trim() }
            .map { (name, list) ->
                val newest = list.maxBy { it.postedAt }
                val isVip = name.lowercase() in vipIdsLower
                BriefingPersonGroup(
                    personName = name,
                    packageName = newest.packageName,
                    appName = newest.appName,
                    latestSbnKey = newest.sbnKey,
                    latestNotificationId = newest.id,
                    messageCount = list.size,
                    latestBody = newest.bigText ?: newest.text ?: newest.title ?: "",
                    isVip = isVip,
                )
            }
            .sortedWith(compareByDescending<BriefingPersonGroup> { it.isVip }.thenByDescending { it.messageCount })

        val deliveryMetrics = NoiseIntelligence.analyzeDeliveries(deliveries)
        val noiseBuckets = noiseRows
            .groupBy { it.packageName }
            .map { (pkg, list) -> BriefingNoiseBucket(pkg, list.first().appName, list.size) }
            .sortedByDescending { it.count }

        val importantCount = (unread.size - noiseRows.size).coerceAtLeast(0)
        val spoken = buildSpoken(unread.size, importantCount, noiseRows.size, urgent, people, deliveryMetrics)

        return CatchUpBriefing(
            totalUnread = unread.size,
            importantCount = importantCount,
            noiseCount = noiseRows.size,
            urgentItems = urgent.take(8),
            people = people.take(8),
            delivery = deliveryMetrics,
            noiseBuckets = noiseBuckets.take(8),
            allUnreadIds = unread.map { it.id },
            noiseIds = noiseRows.map { it.id },
            spokenText = spoken,
        )
    }

    private fun buildSpoken(
        total: Int,
        important: Int,
        noise: Int,
        urgent: List<BriefingUrgentItem>,
        people: List<BriefingPersonGroup>,
        delivery: DeliveryShiftMetrics,
    ): String {
        if (total == 0) return "You're completely caught up. Nothing waiting."
        return buildString {
            append("Catch-up briefing: $important important ")
            append(if (important == 1) "alert" else "alerts")
            if (noise > 0) append(", and $noise low-priority noise items bucketed away")
            append(". ")
            if (people.isNotEmpty()) {
                val names = people.take(3).joinToString(", ") { "${it.personName} (${it.messageCount})" }
                append("Messages from $names. ")
            }
            if (urgent.any { it.code != null }) {
                append("You have an active verification code waiting. ")
            }
            if (delivery.offerCount > 0) {
                append("${delivery.offerCount} delivery offers averaging $${"%.2f".format(delivery.averageOfferDollars)}")
                delivery.averageDollarsPerMile?.let { append(" at $${"%.2f".format(it)} per mile") }
                append(".")
            }
        }.trim()
    }
}
