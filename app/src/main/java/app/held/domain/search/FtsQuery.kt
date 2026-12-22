package app.held.domain.search

object FtsQuery {
    fun toMatch(raw: String): String? {
        val tokens = raw.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
            .distinct()
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { "${it}*" }
    }
}
