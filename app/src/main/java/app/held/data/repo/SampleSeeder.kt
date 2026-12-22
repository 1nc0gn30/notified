package app.held.data.repo

import app.held.domain.model.CapturedNotification
import app.held.domain.model.Removal

class SampleSeeder(
    private val pipeline: CapturePipeline,
    private val notifications: NotificationRepository,
) {
    suspend fun load(now: Long) {
        notifications.deleteSamples()
        specs(now).forEach { spec ->
            pipeline.onPosted(spec.capture)
            if (spec.opened) notifications.markOpenedByKey(spec.capture.sbnKey, spec.capture.postedAt + 60_000)
            if (spec.removal != null) {
                notifications.markRemoved(spec.capture.sbnKey, spec.capture.postedAt + 120_000, spec.removal)
            }
        }
    }

    suspend fun clear() {
        notifications.deleteSamples()
    }

    private data class Spec(
        val capture: CapturedNotification,
        val removal: Int?,
        val opened: Boolean,
    )

    private fun specs(now: Long): List<Spec> {
        val items = mutableListOf<Spec>()
        val promos = listOf(
            "Your week, 40% off" to "Shop now before the drop ends. Unsubscribe anytime.",
            "Someone liked your photo" to "And three other updates you can catch up on later.",
            "Reels picked for you" to "A limited time look at what you missed.",
            "Summer sale is live" to "Exclusive offer: 30% off this week only.",
        )
        repeat(42) { index ->
            val pair = promos[index % promos.size]
            val hoursAgo = 6 + (index * 3) % 150
            items += spec(
                now = now,
                key = "sample-ig-$index",
                packageName = "com.instagram.android",
                appName = "Instagram",
                title = pair.first,
                text = pair.second,
                category = "promo",
                channelName = "promotions",
                hoursAgo = hoursAgo.toLong(),
                minuteShift = index % 50,
                removal = Removal.CANCEL_ALL,
                opened = false,
            )
        }
        val offers = listOf(
            "Delivery offer · \$8.50" to "2.1 mi · Maya's Kitchen · accept the order",
            "Heading to the restaurant" to "Order from Luis is ready for pickup.",
            "Dasher arriving" to "You're 4 minutes from the door.",
            "New order nearby" to "Picked up? Not yet. Customer is on the way to the lobby.",
        )
        repeat(16) { index ->
            val pair = offers[index % offers.size]
            items += spec(
                now = now,
                key = "sample-dd-$index",
                packageName = "com.doordash.driver",
                appName = "DoorDash Driver",
                title = pair.first,
                text = pair.second,
                category = "transport",
                channelName = "offers",
                hoursAgo = (4 + index * 5).toLong(),
                minuteShift = 10 + index,
                removal = if (index % 4 == 0) null else Removal.CANCEL,
                opened = index % 5 == 0,
                ongoing = index % 7 == 0,
            )
        }
        items += spec(
            now, "sample-otp", "com.chase.sig.android", "Chase",
            "Your code is 482193", "Your code is 482193. Don't share it.",
            category = null, channelName = "alerts", hoursAgo = 0, minuteShift = 2,
            removal = null, opened = false,
        )
        items += spec(
            now, "sample-cal", "com.google.android.calendar", "Calendar",
            "Shift handoff starts in 30 min", "Meeting with the evening crew.",
            category = "event", channelName = "events", hoursAgo = 5, minuteShift = 12,
            removal = Removal.CLICK, opened = true,
        )
        items += spec(
            now, "sample-msg", "com.google.android.apps.messaging", "Messages",
            "Sam", "Can you grab oat milk on the way home?",
            category = "msg", channelName = "messages", hoursAgo = 3, minuteShift = 20,
            removal = null, opened = false, person = "Sam", conversation = true,
        )
        items += spec(
            now, "sample-call", "com.google.android.dialer", "Phone",
            "Missed call", "Missed call from Alex",
            category = "call", channelName = "calls", hoursAgo = 8, minuteShift = 2,
            removal = Removal.CANCEL, opened = false, person = "Alex",
        )
        items += spec(
            now, "sample-slack", "com.slack", "Slack",
            "Reminder", "Don't forget the inventory count before you clock out.",
            category = "reminder", channelName = "mentions", hoursAgo = 26, minuteShift = 15,
            removal = null, opened = false,
        )
        items += spec(
            now, "sample-mail", "com.google.android.gm", "Gmail",
            "50% off your next order", "Limited time. Unsubscribe at the bottom.",
            category = "promo", channelName = "promotions", hoursAgo = 20, minuteShift = 40,
            removal = Removal.CANCEL_ALL, opened = false,
        )
        items += spec(
            now, "sample-sys", "com.android.systemui", "Android System",
            "Charging", "USB debugging connected",
            category = "sys", channelName = "system", hoursAgo = 2, minuteShift = 0,
            removal = null, opened = false, ongoing = true,
        )
        return items
    }

    private fun spec(
        now: Long,
        key: String,
        packageName: String,
        appName: String,
        title: String,
        text: String,
        category: String?,
        channelName: String,
        hoursAgo: Long,
        minuteShift: Int,
        removal: Int?,
        opened: Boolean,
        ongoing: Boolean = false,
        person: String? = null,
        conversation: Boolean = false,
    ): Spec {
        val posted = now - hoursAgo * 3_600_000L - minuteShift * 60_000L
        return Spec(
            capture = CapturedNotification(
                sbnKey = key,
                sbnId = key.hashCode(),
                sbnTag = null,
                packageName = packageName,
                appName = appName,
                title = title,
                text = text,
                bigText = text,
                subText = null,
                category = category,
                channelId = channelName,
                channelName = channelName,
                postedAt = posted,
                ongoing = ongoing,
                clearable = !ongoing,
                conversation = conversation,
                personName = person,
                groupKey = null,
                groupSummary = false,
                hiddenContent = false,
            ),
            removal = removal,
            opened = opened,
        )
    }
}
