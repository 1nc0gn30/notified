package app.held.domain.todo

import app.held.domain.extract.SenderFilter
import app.held.domain.model.TagIds
import app.held.domain.model.TodoCandidate
import app.held.domain.model.TodoKind
import app.held.domain.model.TodoSignal

object TodoDetector {
    const val OTP_TTL_MS = 10 * 60 * 1000L

    private val otpPhrases = listOf(
        "verification code",
        "security code",
        "one-time password",
        "one time password",
        "one-time code",
        "one time code",
        "login code",
        "passcode",
        "auth code",
        "authentication code",
        "your code is",
        "2fa",
        "two-factor",
        "two factor",
    )
    private val otpWord = Regex("\\botp\\b", RegexOption.IGNORE_CASE)
    private val codeRegex = Regex("(?<!\\d)(\\d{3}[\\s-]\\d{3}|\\d{4,8})(?!\\d)")
    private val promoHints = listOf(
        "% off",
        "sale",
        "unsubscribe",
        "limited time",
        "rate drop",
        "% apr",
        "don't miss",
        "dont miss",
        "lendingclub",
        "shop now",
        "deal",
        "promo",
        "peak pay",
        "extra per delivery",
        "per active hour",
        "could earn",
        "earn up to",
        "find busy areas",
        "start a dash",
        "daily digest",
        "weekly digest",
        "newsletter",
        "product hunt",
        "submit to speak",
        "call for proposals",
        "webinar",
        "credit score",
        "experian",
        "equifax",
        "haro",
    )
    private val arrivalWords = listOf(
        "out for delivery",
        "delivery offer",
        "picked up",
        "arriving",
        "heading to",
        "order is ready",
        "new order",
        "accept the order",
        "new delivery",
    )
    private val calendarWords = listOf("meeting", "appointment", "starts in", "starts at", "event reminder")
    private val actionPhrases = listOf(
        "action required",
        "please confirm",
        "needs your approval",
        "waiting for your",
        "reply needed",
        "please review",
        "signature requested",
        "card declined",
        "unusual activity",
        "fraud alert",
        "payment due",
        "bill due",
        "insufficient funds",
    )

    fun detect(signal: TodoSignal): TodoCandidate? {
        val body = listOfNotNull(signal.title, signal.text, signal.bigText)
            .joinToString("\n")
            .trim()
        if (body.isBlank()) return null
        val lower = body.lowercase()
        val otp = looksLikeOtp(body)
        if (!otp && signal.tags.size == 1 && TagIds.SYSTEM in signal.tags && !lower.contains("missed call")) {
            return null
        }
        detectOtp(signal, body, otp)?.let { return it }
        detectMissedCall(signal, body)?.let { return it }
        detectCalendar(signal, lower, body)?.let { return it }
        detectDelivery(signal, lower, body)?.let { return it }
        if (signal.ongoing) return null
        if (signal.category.equals("promo", ignoreCase = true) && !otp) return null
        detectReminder(signal, lower, body)?.let { return it }
        detectAction(signal, lower, body)?.let { return it }
        detectQuestion(signal, lower, body)?.let { return it }
        return null
    }

    private fun detectOtp(signal: TodoSignal, body: String, otp: Boolean): TodoCandidate? {
        val securityTagged = TagIds.SECURITY in signal.tags
        if (!otp && !securityTagged) return null
        if (looksLikeDelivery(body.lowercase()) && !otp) return null
        val code = codeRegex.find(body)?.groupValues?.getOrNull(1)?.replace(Regex("[\\s-]"), "")
        if (!otp && code == null) return null
        val title = if (code != null) "Code $code · ${signal.appName}" else "Security code · ${signal.appName}"
        return TodoCandidate(
            kind = TodoKind.OTP,
            title = title,
            detail = detailLine(signal, body),
            expiresAt = signal.postedAt + OTP_TTL_MS,
        )
    }

    private fun detectMissedCall(signal: TodoSignal, body: String): TodoCandidate? {
        val lower = body.lowercase()
        val missed = lower.contains("missed call") ||
            (signal.category.equals("call", ignoreCase = true) && lower.contains("missed"))
        if (!missed) return null
        val who = signal.personName?.takeIf { it.isNotBlank() }
            ?: signal.title?.takeIf { it.isNotBlank() && !it.contains("missed", ignoreCase = true) }
        val title = if (who.isNullOrBlank()) "Missed call" else "Missed call · $who"
        return TodoCandidate(TodoKind.MISSED_CALL, title, detailLine(signal, body), null)
    }

    private fun detectCalendar(signal: TodoSignal, lower: String, body: String): TodoCandidate? {
        val fromCalendarApp = signal.category.equals("event", ignoreCase = true) ||
            signal.packageName.contains("calendar", ignoreCase = true)
        val tagged = TagIds.CALENDAR in signal.tags
        val word = calendarWords.any { lower.contains(it) }
        if (!fromCalendarApp && !tagged && !word) return null
        if (!fromCalendarApp && (promoHints.any { lower.contains(it) } || TagIds.PROMOTIONS in signal.tags)) return null
        val title = signal.title?.takeIf { it.isNotBlank() } ?: "On your calendar"
        return TodoCandidate(TodoKind.CALENDAR, title, detailLine(signal, body), null)
    }

    private fun detectDelivery(signal: TodoSignal, lower: String, body: String): TodoCandidate? {
        if (promoHints.any { lower.contains(it) }) return null
        val strong = arrivalWords.any { lower.contains(it) }
        val tagged = TagIds.DELIVERY in signal.tags
        val hasMilesAndDollars = lower.contains("$") && Regex("""\b\d+(?:\.\d+)?\s*(?:mi|miles)\b""").containsMatchIn(lower)
        if (!strong && !hasMilesAndDollars && !(tagged && lower.contains("order"))) return null
        val title = signal.title?.takeIf { it.isNotBlank() } ?: "Delivery · ${signal.appName}"
        return TodoCandidate(TodoKind.DELIVERY, title, detailLine(signal, body), null)
    }

    private fun detectReminder(signal: TodoSignal, lower: String, body: String): TodoCandidate? {
        val reminder = signal.category.equals("reminder", ignoreCase = true) ||
            lower.contains("don't forget") ||
            lower.contains("dont forget") ||
            lower.contains("reminder")
        if (!reminder) return null
        if (promoHints.any { lower.contains(it) }) return null
        val title = signal.title?.takeIf { it.isNotBlank() } ?: "Reminder"
        return TodoCandidate(TodoKind.REMINDER, title, detailLine(signal, body), null)
    }

    private fun detectAction(signal: TodoSignal, lower: String, body: String): TodoCandidate? {
        if (actionPhrases.none { lower.contains(it) }) return null
        if (promoHints.any { lower.contains(it) }) return null
        val title = signal.title?.takeIf { it.isNotBlank() } ?: "Needs you · ${signal.appName}"
        return TodoCandidate(TodoKind.ACTION, title, detailLine(signal, body), null)
    }

    private fun detectQuestion(signal: TodoSignal, lower: String, body: String): TodoCandidate? {
        if (!body.contains('?')) return null
        if (body.length > 320) return null
        if (promoHints.any { lower.contains(it) }) return null
        val conversational = signal.conversation ||
            signal.category.equals("msg", ignoreCase = true) ||
            signal.category.equals("email", ignoreCase = true) ||
            TagIds.MESSAGES in signal.tags ||
            TagIds.WORK in signal.tags
        if (!conversational) return null
        val who = signal.personName?.takeIf { it.isNotBlank() }
        if (who != null && SenderFilter.isAutomatedSender(who)) return null
        if (who == null && SenderFilter.isAutomatedSender(signal.title)) return null
        val title = if (who != null) "$who asked" else (signal.title?.takeIf { it.isNotBlank() } ?: "Question")
        return TodoCandidate(TodoKind.QUESTION, title, detailLine(signal, body), null)
    }

    private fun looksLikeOtp(body: String): Boolean {
        val lower = body.lowercase()
        if (otpPhrases.any { lower.contains(it) }) return true
        return otpWord.containsMatchIn(body)
    }

    private fun looksLikeDelivery(lower: String): Boolean = arrivalWords.any { lower.contains(it) }

    /**
     * Fixes v2 bug where firstLine(body) returned `signal.title` (e.g. "Sam") instead of the
     * actual message text ("Can you grab oat milk on the way home?").
     */
    private fun detailLine(signal: TodoSignal, fallbackBody: String): String {
        val preferred = listOfNotNull(signal.bigText, signal.text)
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() && !it.equals(signal.title?.trim(), ignoreCase = true) }
            ?: listOfNotNull(signal.text, signal.bigText).firstOrNull { it.isNotBlank() }
            ?: fallbackBody
        return preferred.lineSequence().firstOrNull { it.isNotBlank() }?.take(220) ?: fallbackBody.take(220)
    }
}
