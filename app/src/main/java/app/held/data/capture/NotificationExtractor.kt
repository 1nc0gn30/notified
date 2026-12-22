package app.held.data.capture

import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.StatusBarNotification
import app.held.domain.extract.SenderFilter
import app.held.domain.model.CapturedNotification
import java.util.concurrent.ConcurrentHashMap

object NotificationExtractor {
    private val labels = ConcurrentHashMap<String, String>()

    private val emailPackages = setOf(
        "com.google.android.gm",
        "email.titan.app",
        "com.microsoft.office.outlook",
        "ch.protonmail.android",
        "net.thunderbird.android",
        "com.fsck.k9",
        "me.bluemail.mail",
        "com.yahoo.mobile.client.android.mail",
        "com.readdle.spark",
    )

    private val genericTitleFragments = listOf(
        "new message",
        "new mail",
        "unread",
        "notification",
        "syncing",
        "checking",
        "draft",
        "outbox",
    )

    /**
     * Detects Android System's own "Held is displaying over other apps" banner so Held
     * never pollutes the user's archive with self-referential overlay status notifications.
     */
    fun isSelfOverlayBanner(ownPackage: String, sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != "android" && sbn.packageName != "com.android.systemui") return false
        val tag = sbn.tag.orEmpty()
        val channel = sbn.notification?.channelId.orEmpty()
        val extras = sbn.notification?.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        return tag.contains(ownPackage, ignoreCase = true) ||
            channel.contains(ownPackage, ignoreCase = true) ||
            (channel.contains("AlertWindowNotification", ignoreCase = true) && (title.contains("Notified", ignoreCase = true) || title.contains("Held", ignoreCase = true))) ||
            (title.contains("Notified is displaying over other apps", ignoreCase = true) || title.contains("Held is displaying over other apps", ignoreCase = true)) ||
            (text.contains("don't want Notified to use this feature", ignoreCase = true) || text.contains("don't want Held to use this feature", ignoreCase = true))
    }

    /**
     * Returns true for persistent ongoing foreground-service / system-chrome status banners
     * (VPN connected, USB debugging, live scanner tickers, Play Protect background scans)
     * that aren't human messages or security codes.
     */
    fun isOngoingSystemNoise(capture: CapturedNotification): Boolean {
        val isFgOrUnclearable = capture.ongoing || !capture.clearable
        if (!isFgOrUnclearable) return false
        if (capture.conversation || !capture.personName.isNullOrBlank()) return false
        val combined = "${capture.title.orEmpty()}\n${capture.text.orEmpty()}\n${capture.bigText.orEmpty()}".lowercase()
        val importantHints = listOf("code", "otp", "missed call", "fraud", "declined", "delivery", "order", "arriving")
        if (importantHints.any { combined.contains(it) }) return false
        return true
    }

    fun inferEmailSender(packageName: String, appName: String, category: String?, title: String?): String? {
        val isEmail = category.equals("email", ignoreCase = true) || packageName in emailPackages
        if (!isEmail) return null
        val clean = title?.trim()?.takeIf { it.length in 2..48 } ?: return null
        if (clean.equals(appName, ignoreCase = true)) return null
        if (clean.contains(" new ", ignoreCase = true) || clean.first().isDigit()) return null
        val lower = clean.lowercase()
        if (genericTitleFragments.any { lower.contains(it) }) return null
        // Strip email angle brackets or trailing "(2)" counters, and ignore automated brand senders
        val candidate = clean.substringBefore('<').replace(Regex("\\s*\\(\\d+\\)$"), "").trim()
        if (candidate.isBlank() || SenderFilter.isAutomatedSender(candidate)) return null
        return candidate
    }

    fun extract(context: Context, sbn: StatusBarNotification, channelName: String?): CapturedNotification {
        val notification = sbn.notification
        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()?.ifBlank { null }
        var text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()?.ifBlank { null }
        var big = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()?.ifBlank { null }
        val lines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.map { it.toString().trim() }
            ?.filter { it.isNotEmpty() }
            ?.joinToString("\n")
            ?.ifBlank { null }
        if (big == null && lines != null) big = lines
        val messages = messageLines(extras)
        if (big == null && messages.isNotEmpty()) {
            big = messages.joinToString("\n") { (sender, body) ->
                if (sender.isNullOrBlank()) body else "$sender: $body"
            }
        }
        if (text == null && messages.isNotEmpty()) text = messages.last().second
        val resolvedAppName = appLabel(context, sbn.packageName)
        val person = extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()?.ifBlank { null }
            ?: people(extras).firstOrNull()?.name?.toString()?.trim()?.ifBlank { null }
            ?: messages.lastOrNull()?.first?.trim()?.ifBlank { null }
            ?: inferEmailSender(sbn.packageName, resolvedAppName, notification.category, title)
        val conversation = person != null ||
            notification.category == Notification.CATEGORY_MESSAGE ||
            messages.isNotEmpty()
        val hidden = title == null && text == null && big == null
        val flags = notification.flags
        return CapturedNotification(
            sbnKey = sbn.key,
            sbnId = sbn.id,
            sbnTag = sbn.tag,
            packageName = sbn.packageName,
            appName = resolvedAppName,
            title = title,
            text = text,
            bigText = big,
            subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim()?.ifBlank { null },
            category = notification.category,
            channelId = notification.channelId,
            channelName = channelName?.trim()?.ifBlank { null },
            postedAt = sbn.postTime,
            ongoing = sbn.isOngoing || (flags and Notification.FLAG_ONGOING_EVENT) != 0,
            clearable = sbn.isClearable,
            conversation = conversation,
            personName = person,
            groupKey = sbn.groupKey,
            groupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            hiddenContent = hidden,
        )
    }

    private fun appLabel(context: Context, packageName: String): String =
        labels.getOrPut(packageName) {
            try {
                val pm = context.packageManager
                val info = if (Build.VERSION.SDK_INT >= 33) {
                    pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(packageName, 0)
                }
                pm.getApplicationLabel(info).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                packageName.substringAfterLast('.')
            }
        }

    private fun people(extras: Bundle?): List<Person> {
        if (extras == null) return emptyList()
        return if (Build.VERSION.SDK_INT >= 33) {
            extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, Person::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelableArrayList<Person>(Notification.EXTRA_PEOPLE_LIST).orEmpty()
        }
    }

    private fun messageLines(extras: Bundle?): List<Pair<String?, String>> {
        if (extras == null) return emptyList()
        val raw = if (Build.VERSION.SDK_INT >= 33) {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        } ?: return emptyList()
        return raw.mapNotNull { item ->
            val bundle = item as? Bundle ?: return@mapNotNull null
            val body = bundle.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (body.isEmpty()) return@mapNotNull null
            val sender = personFrom(bundle, "sender_person")
                ?: bundle.getCharSequence("sender")?.toString()
            sender to body
        }
    }

    private fun personFrom(bundle: Bundle, key: String): String? {
        val person = if (Build.VERSION.SDK_INT >= 33) {
            bundle.getParcelable(key, Person::class.java)
        } else {
            @Suppress("DEPRECATION")
            bundle.getParcelable(key) as? Person
        }
        return person?.name?.toString()
    }
}
