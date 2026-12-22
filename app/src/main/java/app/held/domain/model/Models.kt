package app.held.domain.model

enum class RuleField {
    PACKAGE,
    PACKAGE_PREFIX,
    CATEGORY,
    CHANNEL,
    KEYWORD,
}

enum class TagSource {
    USER_RULE,
    APP_DEFAULT,
    BUILTIN,
}

enum class DateRange {
    TODAY,
    WEEK,
    MONTH,
    ALL,
    ;

    fun windowLabel(): String = when (this) {
        TODAY -> "today"
        WEEK -> "this week"
        MONTH -> "this month"
        ALL -> "in this view"
    }
}

enum class TodoKind {
    QUESTION,
    REMINDER,
    CALENDAR,
    DELIVERY,
    MISSED_CALL,
    OTP,
    ACTION,
}

enum class TodoStatus {
    OPEN,
    DONE,
    SNOOZED,
}

object TagIds {
    const val MESSAGES = "messages"
    const val WORK = "work"
    const val FINANCE = "finance"
    const val DELIVERY = "delivery"
    const val SOCIAL = "social"
    const val PROMOTIONS = "promotions"
    const val SYSTEM = "system"
    const val SECURITY = "security"
    const val CALENDAR = "calendar"

    val important = setOf(MESSAGES, WORK, FINANCE, DELIVERY, SECURITY, CALENDAR)

    data class Spec(val id: String, val label: String, val color: Long)

    val builtin = listOf(
        Spec(MESSAGES, "Messages", 0xFF7EB6FF),
        Spec(WORK, "Work", 0xFFF0B45A),
        Spec(FINANCE, "Finance", 0xFF8FCB8A),
        Spec(DELIVERY, "Delivery", 0xFFFF8A5B),
        Spec(SOCIAL, "Social", 0xFFD7A0FF),
        Spec(PROMOTIONS, "Promotions", 0xFFF2C14E),
        Spec(SYSTEM, "System", 0xFFB7B7A8),
        Spec(SECURITY, "Security", 0xFFFF6B6B),
        Spec(CALENDAR, "Calendar", 0xFF7ED0C8),
    )

    fun label(id: String): String = builtin.firstOrNull { it.id == id }?.label ?: id
}

data class TagRule(
    val id: String,
    val tagId: String,
    val field: RuleField,
    val pattern: String,
    val priority: Int,
    val builtin: Boolean,
    val enabled: Boolean = true,
)

data class TagInput(
    val packageName: String,
    val appName: String,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val category: String?,
    val channelId: String?,
    val channelName: String?,
    val conversation: Boolean,
)

data class AppliedTag(
    val tagId: String,
    val source: TagSource,
    val priority: Int,
)

data class CapturedNotification(
    val sbnKey: String,
    val sbnId: Int,
    val sbnTag: String?,
    val packageName: String,
    val appName: String,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val subText: String?,
    val category: String?,
    val channelId: String?,
    val channelName: String?,
    val postedAt: Long,
    val ongoing: Boolean,
    val clearable: Boolean,
    val conversation: Boolean,
    val personName: String?,
    val groupKey: String?,
    val groupSummary: Boolean,
    val hiddenContent: Boolean,
) {
    fun toTagInput(): TagInput = TagInput(
        packageName = packageName,
        appName = appName,
        title = title,
        text = text,
        bigText = bigText,
        category = category,
        channelId = channelId,
        channelName = channelName,
        conversation = conversation,
    )
}

data class TodoSignal(
    val packageName: String,
    val appName: String,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val category: String?,
    val personName: String?,
    val conversation: Boolean,
    val ongoing: Boolean,
    val tags: Set<String>,
    val postedAt: Long,
)

data class TodoCandidate(
    val kind: TodoKind,
    val title: String,
    val detail: String,
    val expiresAt: Long?,
)

object Removal {
    const val CLICK = 1
    const val CANCEL = 2
    const val CANCEL_ALL = 3
    const val APP_CANCEL = 8
    const val APP_CANCEL_ALL = 9
    const val LISTENER_CANCEL = 10
    const val LISTENER_CANCEL_ALL = 11
    const val SNOOZED = 18
    const val TIMEOUT = 19

    fun isUserDismiss(reason: Int?): Boolean = reason == CANCEL || reason == CANCEL_ALL

    fun label(reason: Int?, removed: Boolean): String? = when {
        !removed -> null
        reason == null -> "Gone while Notified was asleep"
        reason == CLICK -> "Opened from the shade"
        reason == CANCEL -> "Cleared"
        reason == CANCEL_ALL -> "Cleared with the tray"
        reason == APP_CANCEL || reason == APP_CANCEL_ALL -> "Dismissed by the app"
        reason == LISTENER_CANCEL || reason == LISTENER_CANCEL_ALL -> "Cleared from Notified"
        reason == SNOOZED -> "Snoozed in the shade"
        reason == TIMEOUT -> "Timed out"
        else -> "Removed"
    }
}

data class ExportNotification(
    val id: Long,
    val packageName: String,
    val appName: String,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val category: String?,
    val channelId: String?,
    val channelName: String?,
    val postedAt: Long,
    val removedAt: Long?,
    val removalReason: String?,
    val ongoing: Boolean,
    val conversation: Boolean,
    val personName: String?,
    val openedAt: Long?,
    val tags: List<String>,
    val updateCount: Int,
)
