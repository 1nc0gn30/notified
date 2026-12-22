package app.held.data.repo

import app.held.data.db.HeldDatabase
import app.held.data.db.NotificationEntity
import app.held.domain.capture.ActiveCapture
import app.held.domain.capture.CaptureDedup
import app.held.domain.capture.DedupAction
import app.held.domain.model.CapturedNotification
import app.held.domain.model.DateRange
import app.held.domain.time.TimeBuckets
import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

class NotificationRepository(private val db: HeldDatabase) {
    private val dao get() = db.notifications()

    data class Upsert(val id: Long, val changed: Boolean)

    suspend fun upsert(capture: CapturedNotification): Upsert {
        val hash = CaptureDedup.contentHash(
            title = capture.title,
            text = capture.text,
            bigText = capture.bigText,
            category = capture.category,
            channelId = capture.channelId,
            personName = capture.personName,
            ongoing = capture.ongoing,
        )
        val active = dao.findActiveByKey(capture.sbnKey)
        if (active == null && !capture.sbnKey.startsWith("sample-")) {
            val recentDup = dao.findRecentIdentical(
                packageName = capture.packageName,
                contentHash = hash,
                since = capture.postedAt - RAPID_DEDUP_WINDOW_MS,
            )
            if (recentDup != null) {
                dao.update(
                    recentDup.copy(
                        sbnKey = capture.sbnKey,
                        updatedAt = maxOf(recentDup.updatedAt, capture.postedAt),
                        removedAt = null,
                        removalReason = null,
                        updateCount = recentDup.updateCount + 1,
                    ),
                )
                return Upsert(recentDup.id, changed = false)
            }
        }
        return when (CaptureDedup.decide(active?.let { ActiveCapture(it.contentHash) }, hash)) {
            DedupAction.INSERT -> {
                val id = dao.insert(capture.toEntity(hash))
                Upsert(id, changed = true)
            }
            DedupAction.TOUCH -> {
                dao.update(active!!.copy(updatedAt = maxOf(active.updatedAt, capture.postedAt)))
                Upsert(active.id, changed = false)
            }
            DedupAction.UPDATE -> {
                val next = active!!.copy(
                    title = capture.title,
                    text = capture.text,
                    bigText = capture.bigText,
                    subText = capture.subText,
                    category = capture.category,
                    channelId = capture.channelId,
                    channelName = capture.channelName,
                    updatedAt = maxOf(active.updatedAt, capture.postedAt),
                    ongoing = capture.ongoing,
                    clearable = capture.clearable,
                    conversation = capture.conversation,
                    personName = capture.personName,
                    hiddenContent = capture.hiddenContent,
                    updateCount = active.updateCount + 1,
                    contentHash = hash,
                    appName = capture.appName,
                )
                dao.update(next)
                Upsert(active.id, changed = true)
            }
        }
    }

    fun observe(range: DateRange, packageName: String?, tagId: String?, now: Long, zone: ZoneId): Flow<List<NotificationEntity>> {
        val (start, end) = TimeBuckets.bounds(range, now, zone)
        return dao.observe(start, end, packageName, tagId)
    }

    fun search(match: String): Flow<List<NotificationEntity>> = dao.search(match)

    fun observeApps(): Flow<List<app.held.data.db.AppTotal>> = dao.observeApps()

    suspend fun markOpened(id: Long, at: Long) = dao.markOpened(id, at)

    suspend fun markAllReviewedSince(since: Long, at: Long) = dao.markAllReviewedSince(since, at)

    suspend fun markOpenedByKey(key: String, at: Long) = dao.markOpenedByKey(key, at)

    suspend fun markRemoved(key: String, at: Long, reason: Int?) = dao.markRemoved(key, at, reason)

    suspend fun activeKeys(): List<String> = dao.activeKeys()

    suspend fun activeClearableKeysForTags(tagIds: List<String>): List<String> =
        dao.activeClearableKeysForTags(tagIds)

    suspend fun get(id: Long): NotificationEntity? = dao.get(id)

    suspend fun allForExport(): List<NotificationEntity> = dao.allForExport(20_000)

    suspend fun totalCount(): Int = dao.totalCount()

    suspend fun countBetween(start: Long, end: Long) = dao.countBetween(start, end)

    suspend fun topAppsBetween(start: Long, end: Long) = dao.topAppsBetween(start, end)

    suspend fun deliveryBetween(start: Long, end: Long) = dao.deliveryBetween(start, end)

    suspend fun deleteSamples() = dao.deleteSamples()

    private fun CapturedNotification.toEntity(hash: String) = NotificationEntity(
        sbnKey = sbnKey,
        sbnId = sbnId,
        sbnTag = sbnTag,
        packageName = packageName,
        appName = appName,
        title = title,
        text = text,
        bigText = bigText,
        subText = subText,
        category = category,
        channelId = channelId,
        channelName = channelName,
        postedAt = postedAt,
        updatedAt = postedAt,
        removedAt = null,
        removalReason = null,
        ongoing = ongoing,
        clearable = clearable,
        conversation = conversation,
        personName = personName,
        groupKey = groupKey,
        hiddenContent = hiddenContent,
        updateCount = 0,
        contentHash = hash,
        openedAt = null,
    )

    private companion object {
        const val RAPID_DEDUP_WINDOW_MS = 2 * 60_000L
    }
}
