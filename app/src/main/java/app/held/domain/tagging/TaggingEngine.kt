package app.held.domain.tagging

import app.held.domain.model.AppliedTag
import app.held.domain.model.RuleField
import app.held.domain.model.TagIds
import app.held.domain.model.TagInput
import app.held.domain.model.TagRule
import app.held.domain.model.TagSource

object TaggingEngine {
    fun tag(input: TagInput, rules: List<TagRule>, appDefaults: List<String>): List<AppliedTag> {
        val best = linkedMapOf<String, AppliedTag>()
        rules
            .asSequence()
            .filter { it.enabled && matches(it, input) }
            .sortedByDescending { it.priority }
            .forEach { rule ->
                val source = if (rule.builtin) TagSource.BUILTIN else TagSource.USER_RULE
                best.putIfAbsent(rule.tagId, AppliedTag(rule.tagId, source, rule.priority))
            }
        appDefaults.forEach { tagId ->
            best.putIfAbsent(tagId, AppliedTag(tagId, TagSource.APP_DEFAULT, 80))
        }
        val promo = input.category.equals("promo", ignoreCase = true)
        if (input.conversation && !promo) {
            best.putIfAbsent(TagIds.MESSAGES, AppliedTag(TagIds.MESSAGES, TagSource.BUILTIN, 35))
        }
        return best.values.sortedByDescending { it.priority }.take(5)
    }

    fun matches(rule: TagRule, input: TagInput): Boolean {
        val pattern = rule.pattern.trim()
        if (pattern.isEmpty()) return false
        return when (rule.field) {
            RuleField.PACKAGE -> input.packageName.equals(pattern, ignoreCase = true)
            RuleField.PACKAGE_PREFIX -> input.packageName.startsWith(pattern, ignoreCase = true)
            RuleField.CATEGORY -> input.category.equals(pattern, ignoreCase = true)
            RuleField.CHANNEL ->
                input.channelId.orEmpty().contains(pattern, ignoreCase = true) ||
                    input.channelName.orEmpty().contains(pattern, ignoreCase = true)
            RuleField.KEYWORD -> keywordMatch(haystack(input), pattern)
        }
    }

    fun keywordMatch(haystack: String, pattern: String): Boolean {
        val needle = pattern.trim()
        if (needle.isEmpty()) return false
        val lowerNeedle = needle.lowercase()
        val lowerHay = haystack.lowercase()
        val phrase = lowerNeedle.any { it.isWhitespace() } || lowerNeedle.length >= 6
        if (phrase) return lowerHay.contains(lowerNeedle)
        return Regex("\\b${Regex.escape(lowerNeedle)}\\b").containsMatchIn(lowerHay)
    }

    fun haystack(input: TagInput): String = listOfNotNull(
        input.title,
        input.text,
        input.bigText,
        input.appName,
        input.channelName,
        input.channelId,
    ).joinToString("\n")
}
