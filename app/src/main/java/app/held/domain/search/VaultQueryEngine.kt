package app.held.domain.search

import app.held.data.db.NotificationEntity
import app.held.domain.extract.ContentExtract

data class ParsedVaultQuery(
    val raw: String,
    val freeTerms: List<String> = emptyList(),
    val appFilter: String? = null,
    val tagFilter: String? = null,
    val fromFilter: String? = null,
    val onlyUnread: Boolean = false,
    val onlyLive: Boolean = false,
    val onlyVip: Boolean = false,
    val requireCode: Boolean = false,
    val requireOffer: Boolean = false,
    val requireLink: Boolean = false,
    val requireAddress: Boolean = false,
    val minDollars: Double? = null,
    val minDollarsPerMile: Double? = null,
) {
    fun hasStructuredFilters(): Boolean =
        appFilter != null ||
            tagFilter != null ||
            fromFilter != null ||
            onlyUnread ||
            onlyLive ||
            onlyVip ||
            requireCode ||
            requireOffer ||
            requireLink ||
            requireAddress ||
            minDollars != null ||
            minDollarsPerMile != null

    fun chips(): List<String> = buildList {
        appFilter?.let { add("app:$it") }
        tagFilter?.let { add("tag:$it") }
        fromFilter?.let { add("from:$it") }
        if (onlyUnread) add("is:unread")
        if (onlyLive) add("is:live")
        if (onlyVip) add("is:vip")
        if (requireCode) add("has:code")
        if (requireOffer) add("has:offer")
        if (requireLink) add("has:link")
        if (requireAddress) add("has:address")
        minDollars?.let { add("min:$${"%.0f".format(it)}") }
        minDollarsPerMile?.let { add("min:$${"%.1f".format(it)}/mi") }
    }
}

/**
 * On-device structured + natural-language query parser & matcher.
 * Examples:
 *  - "app:doordash min:$8 has:offer"
 *  - "unread messages from sam"
 *  - "doordash offers over $8"
 *  - "codes is:unread"
 */
object VaultQueryEngine {
    private val overDollarsRegex = Regex("""(?:over|above|>=|min:)\s*\$(\d+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
    private val minDpmRegex = Regex("""min:\s*\$?(\d+(?:\.\d{1,2})?)/mi""", RegexOption.IGNORE_CASE)
    private val fromNaturalRegex = Regex("""\bfrom\s+([a-z][a-z0-9._-]{1,24})\b""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): ParsedVaultQuery {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ParsedVaultQuery(raw = raw)

        var working = trimmed
        var appFilter: String? = null
        var tagFilter: String? = null
        var fromFilter: String? = null
        var onlyUnread = false
        var onlyLive = false
        var onlyVip = false
        var requireCode = false
        var requireOffer = false
        var requireLink = false
        var requireAddress = false
        var minDollars: Double? = null
        var minDpm: Double? = null

        minDpmRegex.find(working)?.let { m ->
            minDpm = m.groupValues[1].toDoubleOrNull()
            requireOffer = true
            working = working.removeRange(m.range)
        }
        overDollarsRegex.find(working)?.let { m ->
            minDollars = m.groupValues[1].toDoubleOrNull()
            requireOffer = true
            working = working.removeRange(m.range)
        }
        fromNaturalRegex.find(working)?.let { m ->
            fromFilter = m.groupValues[1]
            working = working.removeRange(m.range)
        }

        val free = mutableListOf<String>()
        working.split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .forEach { token ->
                val lower = token.lowercase()
                when {
                    lower.startsWith("app:") -> appFilter = token.substring(4).ifBlank { appFilter }
                    lower.startsWith("tag:") -> tagFilter = token.substring(4).ifBlank { tagFilter }
                    lower.startsWith("from:") -> fromFilter = token.substring(5).ifBlank { fromFilter }
                    lower == "is:unread" || lower == "unread" -> onlyUnread = true
                    lower == "is:live" || lower == "live" -> onlyLive = true
                    lower == "is:vip" || lower == "vip" -> onlyVip = true
                    lower == "has:code" || lower == "codes" || lower == "otps" -> requireCode = true
                    lower == "has:offer" || lower == "offers" -> requireOffer = true
                    lower == "has:link" || lower == "links" -> requireLink = true
                    lower == "has:address" || lower == "addresses" -> requireAddress = true
                    lower == "promos" || lower == "promotions" -> tagFilter = "promotions"
                    lower == "messages" && (onlyUnread || fromFilter != null) -> tagFilter = "messages"
                    lower in setOf("with", "show", "find", "me", "my", "the", "all") -> Unit
                    else -> free += token
                }
            }

        return ParsedVaultQuery(
            raw = raw,
            freeTerms = free,
            appFilter = appFilter,
            tagFilter = tagFilter,
            fromFilter = fromFilter,
            onlyUnread = onlyUnread,
            onlyLive = onlyLive,
            onlyVip = onlyVip,
            requireCode = requireCode,
            requireOffer = requireOffer,
            requireLink = requireLink,
            requireAddress = requireAddress,
            minDollars = minDollars,
            minDollarsPerMile = minDpm,
        )
    }

    fun filter(
        query: ParsedVaultQuery,
        candidates: List<NotificationEntity>,
        tagsByNotification: Map<Long, Set<String>>,
        vipIdsLower: Set<String>,
    ): List<NotificationEntity> {
        if (query.raw.isBlank()) return emptyList()
        return candidates.filter { n ->
            if (query.onlyUnread && n.openedAt != null) return@filter false
            if (query.onlyLive && (n.removedAt != null || !n.clearable)) return@filter false
            if (query.appFilter != null) {
                val a = query.appFilter
                if (!n.appName.contains(a, true) && !n.packageName.contains(a, true)) return@filter false
            }
            if (query.tagFilter != null) {
                val tags = tagsByNotification[n.id].orEmpty()
                if (tags.none { it.contains(query.tagFilter, true) }) return@filter false
            }
            if (query.fromFilter != null) {
                val f = query.fromFilter
                val senderHit = n.personName.orEmpty().contains(f, true) || n.title.orEmpty().contains(f, true)
                if (!senderHit) return@filter false
            }
            if (query.onlyVip) {
                val p = n.personName?.trim()?.lowercase()
                val t = n.title?.trim()?.lowercase()
                if (vipIdsLower.none { v -> p == v || t == v || (t != null && t.contains(v)) }) return@filter false
            }

            val fullText = listOfNotNull(n.appName, n.title, n.text, n.bigText, n.personName, n.channelName).joinToString("\n")
            if (query.freeTerms.any { term -> !fullText.contains(term, ignoreCase = true) }) return@filter false

            if (query.requireCode || query.requireOffer || query.requireLink || query.requireAddress ||
                query.minDollars != null || query.minDollarsPerMile != null
            ) {
                val bits = ContentExtract.extract(fullText)
                if (query.requireCode && bits.codes.isEmpty()) return@filter false
                if (query.requireOffer && bits.amounts.isEmpty()) return@filter false
                if (query.requireLink && bits.links.isEmpty()) return@filter false
                if (query.requireAddress && bits.addresses.isEmpty()) return@filter false
                if (query.minDollars != null) {
                    val topAmt = bits.amounts.maxOrNull() ?: return@filter false
                    if (topAmt < query.minDollars) return@filter false
                }
                if (query.minDollarsPerMile != null) {
                    val dpm = bits.dollarsPerMile ?: return@filter false
                    if (dpm < query.minDollarsPerMile) return@filter false
                }
            }
            true
        }
    }
}
