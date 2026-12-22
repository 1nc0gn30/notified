package app.held.domain.smart

import app.held.data.db.SmartRuleEntity
import app.held.domain.model.CapturedNotification

enum class SmartAction {
    TAG,
    AUTO_TODO,
    PIN_TODO,
    AUTO_SNOOZE_1H,
    AUTO_DISMISS_SHADE,
    PRIORITY_BOOST,
    MUTE_BUBBLE,
    ;

    fun pretty(): String = when (this) {
        TAG -> "Apply tag"
        AUTO_TODO -> "Add to To-dos"
        PIN_TODO -> "Pin to To-dos"
        AUTO_SNOOZE_1H -> "Auto-snooze 1h"
        AUTO_DISMISS_SHADE -> "Auto-sweep from shade"
        PRIORITY_BOOST -> "Boost priority"
        MUTE_BUBBLE -> "Hide from bubble"
    }
}

data class SmartRuleOutcome(
    val extraTagIds: Set<String> = emptySet(),
    val createTodo: Boolean = false,
    val pinTodo: Boolean = false,
    val autoSnoozeMs: Long? = null,
    val autoDismissShade: Boolean = false,
    val priorityBoost: Int = 0,
    val muteBubble: Boolean = false,
    val matchedRuleIds: List<String> = emptyList(),
)

object SmartRuleEngine {
    fun evaluate(
        capture: CapturedNotification,
        rules: List<SmartRuleEntity>,
        now: Long,
        inQuietHours: Boolean,
        inDrivingMode: Boolean,
    ): SmartRuleOutcome {
        if (rules.isEmpty()) return SmartRuleOutcome()
        val extraTags = linkedSetOf<String>()
        var createTodo = false
        var pinTodo = false
        var snoozeMs: Long? = null
        var dismissShade = false
        var boost = 0
        var muteBubble = false
        val matched = mutableListOf<String>()

        val haystack = listOfNotNull(
            capture.title,
            capture.text,
            capture.bigText,
            capture.subText,
            capture.personName,
            capture.appName,
        ).joinToString("\n")

        rules.asSequence()
            .filter { it.enabled }
            .forEach { rule ->
                if (!matches(rule, capture, haystack, now, inQuietHours, inDrivingMode)) return@forEach
                matched += rule.id
                rule.tagId?.takeIf { it.isNotBlank() }?.let { extraTags += it }
                when (runCatching { SmartAction.valueOf(rule.action) }.getOrDefault(SmartAction.TAG)) {
                    SmartAction.TAG -> Unit
                    SmartAction.AUTO_TODO -> createTodo = true
                    SmartAction.PIN_TODO -> {
                        createTodo = true
                        pinTodo = true
                    }
                    SmartAction.AUTO_SNOOZE_1H -> {
                        createTodo = true
                        snoozeMs = 60 * 60_000L
                    }
                    SmartAction.AUTO_DISMISS_SHADE -> {
                        if (capture.clearable && !capture.ongoing) dismissShade = true
                    }
                    SmartAction.PRIORITY_BOOST -> boost += 20
                    SmartAction.MUTE_BUBBLE -> muteBubble = true
                }
            }

        return SmartRuleOutcome(
            extraTagIds = extraTags,
            createTodo = createTodo,
            pinTodo = pinTodo,
            autoSnoozeMs = snoozeMs,
            autoDismissShade = dismissShade,
            priorityBoost = boost,
            muteBubble = muteBubble,
            matchedRuleIds = matched,
        )
    }

    fun matches(
        rule: SmartRuleEntity,
        capture: CapturedNotification,
        haystack: String,
        now: Long,
        inQuietHours: Boolean,
        inDrivingMode: Boolean,
    ): Boolean {
        if (rule.quietHoursOnly && !inQuietHours) return false
        if (rule.drivingOnly && !inDrivingMode) return false
        if (Cooldown.suppress(rule.lastHitAt, now, rule.cooldownMinutes, urgent = false)) return false

        val hasPkg = !rule.packagePattern.isNullOrBlank()
        val hasChan = !rule.channelPattern.isNullOrBlank()
        val hasKw = !rule.keywordPattern.isNullOrBlank()
        if (!hasPkg && !hasChan && !hasKw) return false

        if (hasPkg) {
            val pat = rule.packagePattern.trim()
            val pkgHit = capture.packageName.contains(pat, ignoreCase = true) ||
                capture.appName.contains(pat, ignoreCase = true)
            if (!pkgHit) return false
        }
        if (hasChan) {
            val pat = rule.channelPattern.trim()
            val chHit = capture.channelId.orEmpty().contains(pat, ignoreCase = true) ||
                capture.channelName.orEmpty().contains(pat, ignoreCase = true)
            if (!chHit) return false
        }
        if (hasKw) {
            val pat = rule.keywordPattern.trim()
            val kwHit = if (rule.regexMode) {
                runCatching { Regex(pat, RegexOption.IGNORE_CASE).containsMatchIn(haystack) }.getOrDefault(false)
            } else {
                haystack.contains(pat, ignoreCase = true)
            }
            if (!kwHit) return false
        }
        return true
    }

    /**
     * Live dry-run simulator: tests a draft rule against stored notifications so the user sees
     * exact match counts & sample titles before saving!
     */
    fun previewMatches(
        rule: SmartRuleEntity,
        samples: List<app.held.data.db.NotificationEntity>,
        now: Long,
    ): List<app.held.data.db.NotificationEntity> {
        return samples.filter { entity ->
            val cap = CapturedNotification(
                sbnKey = entity.sbnKey,
                sbnId = entity.sbnId,
                sbnTag = entity.sbnTag,
                packageName = entity.packageName,
                appName = entity.appName,
                title = entity.title,
                text = entity.text,
                bigText = entity.bigText,
                subText = entity.subText,
                category = entity.category,
                channelId = entity.channelId,
                channelName = entity.channelName,
                postedAt = entity.postedAt,
                ongoing = entity.ongoing,
                clearable = entity.clearable,
                conversation = entity.conversation,
                personName = entity.personName,
                groupKey = entity.groupKey,
                groupSummary = false,
                hiddenContent = entity.hiddenContent,
            )
            val haystack = listOfNotNull(
                entity.title,
                entity.text,
                entity.bigText,
                entity.subText,
                entity.personName,
                entity.appName,
            ).joinToString("\n")
            matches(
                rule = rule.copy(quietHoursOnly = false, drivingOnly = false, cooldownMinutes = 0),
                capture = cap,
                haystack = haystack,
                now = now,
                inQuietHours = true,
                inDrivingMode = true,
            )
        }
    }
}
