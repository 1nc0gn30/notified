package app.held.domain.capture

enum class DedupAction { INSERT, TOUCH, UPDATE }

data class ActiveCapture(val contentHash: String)

object CaptureDedup {
    fun decide(active: ActiveCapture?, incomingHash: String): DedupAction = when {
        active == null -> DedupAction.INSERT
        active.contentHash == incomingHash -> DedupAction.TOUCH
        else -> DedupAction.UPDATE
    }

    fun contentHash(
        title: String?,
        text: String?,
        bigText: String?,
        category: String?,
        channelId: String?,
        personName: String?,
        ongoing: Boolean,
    ): String {
        val raw = listOf(
            title.orEmpty(),
            text.orEmpty(),
            bigText.orEmpty(),
            category.orEmpty(),
            channelId.orEmpty(),
            personName.orEmpty(),
            ongoing.toString(),
        ).joinToString("\u001f")
        var hash = 0x811c9dc5.toInt()
        raw.forEach { ch ->
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        return hash.toUInt().toString(16)
    }
}
