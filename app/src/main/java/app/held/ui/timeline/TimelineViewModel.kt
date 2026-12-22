package app.held.ui.timeline

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.held.data.capture.ActiveIntentCache
import app.held.data.db.AppControlEntity
import app.held.data.db.NotificationEntity
import app.held.data.db.NotificationTagEntity
import app.held.data.db.SmartRuleEntity
import app.held.data.db.TagEntity
import app.held.data.db.VipContactEntity
import app.held.domain.extract.ContentExtract
import app.held.domain.extract.ExtractedBits
import app.held.domain.model.DateRange
import app.held.domain.model.Removal
import app.held.domain.priority.DetailedPriorityInput
import app.held.domain.priority.PriorityScorer
import app.held.domain.smart.AppBurstAlert
import app.held.domain.smart.BurstDetector
import app.held.domain.todo.TodoDetector
import app.held.graph.AppGraph
import app.held.service.ListenerConnection
import app.held.ui.format.dayLabel
import app.held.ui.format.formatClock
import app.held.ui.format.localDateOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.UUID

enum class TimelineLens(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    URGENT("Urgent"),
    CODES("Codes"),
    VIP("VIP"),
    OFFERS("Offers"),
}

data class TagChipUi(val id: String, val label: String, val color: Long)

data class RowUi(
    val id: Long,
    val sbnKey: String,
    val packageName: String,
    val time: String,
    val appName: String,
    val title: String,
    val body: String,
    val full: String,
    val personName: String?,
    val hidden: Boolean,
    val tags: List<TagChipUi>,
    val ongoing: Boolean,
    val liveInShade: Boolean,
    val reviewed: Boolean,
    val removedLabel: String?,
    val updates: Int,
    val channelId: String?,
    val channel: String?,
    val postedAt: Long,
    val priorityScore: Int,
    val priorityReason: String,
    val isVip: Boolean,
    val extracted: ExtractedBits,
)

data class DayUi(val label: String, val count: Int, val unreadCount: Int, val rows: List<RowUi>)

data class ThreadEntryUi(
    val id: Long,
    val appName: String,
    val time: String,
    val body: String,
)

data class TimelineUi(
    val range: DateRange = DateRange.WEEK,
    val lens: TimelineLens = TimelineLens.ALL,
    val packageName: String? = null,
    val tagId: String? = null,
    val apps: List<Pair<String, String>> = emptyList(),
    val tagOptions: List<TagChipUi> = emptyList(),
    val days: List<DayUi> = emptyList(),
    val totalCount: Int = 0,
    val unreadCount: Int = 0,
    val selected: RowUi? = null,
    val selectedThread: List<ThreadEntryUi> = emptyList(),
    val burstAlerts: List<AppBurstAlert> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class TimelineViewModel(private val graph: AppGraph) : ViewModel() {
    private val zone = ZoneId.systemDefault()
    private val selectedId = MutableStateFlow<Long?>(null)
    private val lens = MutableStateFlow(TimelineLens.ALL)

    private val listed = graph.filter.flatMapLatest { filter ->
        val now = System.currentTimeMillis()
        combine(
            graph.notifications.observe(filter.range, filter.packageName, filter.tagId, now, zone),
            graph.tags.observeTags(),
            graph.notifications.observeApps(),
            graph.db.vips().observe(),
            graph.db.appControls().observe(),
        ) { notes, tags, apps, vips, controls ->
            Payload(filter, notes, tags, apps, vips, controls)
        }
    }

    val state = combine(listed, selectedId, lens) { payload, selected, currentLens ->
        val now = System.currentTimeMillis()
        val tagById = payload.tags.associateBy { it.id }
        val controlsByPkg = payload.controls.associateBy { it.packageName }
        val links = if (payload.notes.isEmpty()) emptyMap() else graph.tags.tagsFor(payload.notes.map { it.id })

        // Compute per-app open/dismiss rates across current slice for adaptive priority
        val appStats = payload.notes.groupBy { it.packageName }.mapValues { (_, list) ->
            val opened = list.count { it.openedAt != null }
            val dismissed = list.count { it.openedAt == null && Removal.isUserDismiss(it.removalReason) }
            Triple(opened, dismissed, list.size)
        }

        val allRows = payload.notes.map { entity ->
            entity.toRow(
                now = now,
                tagById = tagById,
                attachedRaw = links[entity.id].orEmpty(),
                stats = appStats[entity.packageName] ?: Triple(0, 0, 1),
                vips = payload.vips,
                control = controlsByPkg[entity.packageName],
            )
        }

        val filtered = when (currentLens) {
            TimelineLens.ALL -> allRows
            TimelineLens.UNREAD -> allRows.filter { !it.reviewed }
            TimelineLens.URGENT -> allRows.filter { it.priorityScore >= 70 || it.isVip }
            TimelineLens.CODES -> allRows.filter { it.extracted.codes.isNotEmpty() }
            TimelineLens.VIP -> allRows.filter { it.isVip }
            TimelineLens.OFFERS -> allRows.filter { it.extracted.hasRealOffer }
        }

        val days = filtered.groupBy { localDateOf(it.postedAt, zone) }
            .entries
            .sortedByDescending { it.key }
            .map { (date, dayRows) ->
                DayUi(
                    label = dayLabel(date, zone),
                    count = dayRows.size,
                    unreadCount = dayRows.count { !it.reviewed },
                    rows = dayRows,
                )
            }

        val selectedRow = allRows.firstOrNull { it.id == selected }
        val threadEntries = if (selectedRow?.personName != null) {
            graph.db.notifications().threadByPerson(selectedRow.personName, 8).map { n ->
                ThreadEntryUi(
                    id = n.id,
                    appName = n.appName,
                    time = formatClock(n.postedAt, zone),
                    body = listOfNotNull(n.bigText, n.text, n.title).firstOrNull { it.isNotBlank() } ?: "(hidden)",
                )
            }
        } else {
            emptyList()
        }
        val bursts = BurstDetector.detect(payload.notes, now)

        TimelineUi(
            range = payload.filter.range,
            lens = currentLens,
            packageName = payload.filter.packageName,
            tagId = payload.filter.tagId,
            apps = payload.apps.map { it.packageName to it.appName },
            tagOptions = payload.tags.map { TagChipUi(it.id, it.label, it.color) },
            days = days,
            totalCount = allRows.size,
            unreadCount = allRows.count { !it.reviewed },
            selected = selectedRow,
            selectedThread = threadEntries,
            burstAlerts = bursts,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimelineUi())

    fun setRange(range: DateRange) {
        graph.range.value = range
    }

    fun setLens(next: TimelineLens) {
        lens.value = next
    }

    fun setPackage(packageName: String?) {
        graph.packageName.value = packageName
    }

    fun setTag(tagId: String?) {
        graph.tagId.value = tagId
    }

    fun clearFilters() {
        graph.packageName.value = null
        graph.tagId.value = null
        lens.value = TimelineLens.ALL
    }

    fun select(id: Long?) {
        selectedId.value = id
    }

    fun open(context: Context, row: RowUi) {
        viewModelScope.launch {
            ActiveIntentCache.open(context, row.sbnKey, row.packageName)
            graph.notifications.markOpened(row.id, System.currentTimeMillis())
        }
    }

    fun markReviewed(row: RowUi) {
        viewModelScope.launch { graph.notifications.markOpened(row.id, System.currentTimeMillis()) }
    }

    fun clearFromShade(row: RowUi) {
        ListenerConnection.cancelNotification(row.sbnKey)
    }

    fun sweepNoiseFromShade(onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val swept = graph.sweepNoiseFromShade()
            onDone(swept)
        }
    }

    fun toggleTag(row: RowUi, tagId: String) {
        viewModelScope.launch {
            val on = row.tags.none { it.id == tagId }
            graph.tags.setUserTag(row.id, tagId, on)
        }
    }

    fun toggleVip(row: RowUi) {
        viewModelScope.launch {
            val targetName = (row.personName ?: row.title).trim()
            if (targetName.isBlank()) return@launch
            val id = targetName.lowercase()
            if (row.isVip) {
                graph.db.vips().delete(id)
            } else {
                graph.db.vips().upsert(
                    VipContactEntity(
                        id = id,
                        displayName = targetName,
                        packageName = row.packageName,
                        breakFocus = true,
                        autoPin = true,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    fun createAutoSweepRule(row: RowUi) {
        viewModelScope.launch {
            graph.db.smartRules().upsert(
                SmartRuleEntity(
                    id = "smart:${UUID.randomUUID()}",
                    name = "Auto-sweep ${row.appName}",
                    enabled = true,
                    packagePattern = row.packageName,
                    channelPattern = row.channelId,
                    keywordPattern = null,
                    regexMode = false,
                    tagId = "promotions",
                    action = "AUTO_DISMISS_SHADE",
                    quietHoursOnly = false,
                    drivingOnly = false,
                    cooldownMinutes = 0,
                    hitCount = 0,
                    lastHitAt = null,
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun applyQuickCooldown(packageName: String, minutes: Int = 30) {
        viewModelScope.launch {
            val existing = graph.db.appControls().get(packageName)
            graph.db.appControls().upsert(
                AppControlEntity(
                    packageName = packageName,
                    cooldownMinutes = minutes,
                    autoClearShade = existing?.autoClearShade ?: true,
                    priorityBias = (existing?.priorityBias ?: 0) - 10,
                    mutedInBubble = true,
                    lastNotifiedAt = System.currentTimeMillis(),
                ),
            )
            graph.db.notifications().markPackageReviewed(packageName, System.currentTimeMillis())
        }
    }

    fun sendQuickReply(context: Context, row: RowUi, replyText: String): Boolean {
        val ok = ActiveIntentCache.sendReply(context, row.sbnKey, replyText)
        if (ok) {
            viewModelScope.launch {
                graph.notifications.markOpened(row.id, System.currentTimeMillis())
                graph.db.todos().byNotification(row.id)?.let { graph.todos.markDone(it.id) }
            }
        }
        return ok
    }

    fun makeTodo(row: RowUi) {
        viewModelScope.launch {
            graph.todos.addManual(row.id, row.title, row.full, System.currentTimeMillis())
        }
    }

    fun snoozeRow(row: RowUi) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val id = graph.todos.addManual(row.id, row.title, row.full, now)
            graph.todos.snooze(id, now + 60 * 60_000)
            graph.notifications.markOpened(row.id, now)
        }
    }

    fun markAllReviewed(rows: List<RowUi>) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            rows.forEach { graph.notifications.markOpened(it.id, now) }
        }
    }

    fun snoozeAll(rows: List<RowUi>) {
        rows.forEach { snoozeRow(it) }
    }

    private fun NotificationEntity.toRow(
        now: Long,
        tagById: Map<String, TagEntity>,
        attachedRaw: List<NotificationTagEntity>,
        stats: Triple<Int, Int, Int>,
        vips: List<VipContactEntity>,
        control: AppControlEntity?,
    ): RowUi {
        val attached = attachedRaw.filter { it.source != "BLOCK" }
        val chips = attached.mapNotNull { link ->
            val tag = tagById[link.tagId] ?: return@mapNotNull null
            TagChipUi(tag.id, tag.label, tag.color)
        }
        val tagSet = chips.map { it.id }.toSet()
        val full = listOfNotNull(bigText, text, subText).maxByOrNull { it.length }.orEmpty()
        val body = full.ifBlank { if (hiddenContent) "Android hid this content" else "No text" }
        val combinedText = listOfNotNull(title, body).joinToString("\n")
        val bits = ContentExtract.extract(combinedText)

        val personLower = personName?.trim()?.lowercase()
        val titleLower = title?.trim()?.lowercase()
        val isVip = vips.any { vip ->
            val needle = vip.displayName.trim().lowercase()
            val pkgOk = vip.packageName.isNullOrBlank() || vip.packageName == packageName
            pkgOk && (personLower == needle || titleLower == needle || (titleLower != null && titleLower.contains(needle)))
        }

        val codeExpired = bits.codes.isNotEmpty() && (now - postedAt) > TodoDetector.OTP_TTL_MS
        val priority = PriorityScorer.scoreDetailed(
            DetailedPriorityInput(
                openedCount = stats.first,
                dismissedWithoutOpen = stats.second,
                total = stats.third,
                tags = tagSet,
                hasCode = bits.codes.isNotEmpty(),
                codeExpired = codeExpired,
                isQuestion = body.contains('?') && conversation,
                isVip = isVip,
                appBias = control?.priorityBias ?: 0,
                dollarsPerMile = bits.dollarsPerMile,
                urgencyHint = bits.urgencyScore,
                ongoing = ongoing,
            ),
        )

        return RowUi(
            id = id,
            sbnKey = sbnKey,
            packageName = packageName,
            time = formatClock(postedAt, zone),
            appName = appName,
            title = title?.takeIf { it.isNotBlank() } ?: personName ?: appName,
            body = body,
            full = body,
            personName = personName,
            hidden = hiddenContent && full.isBlank(),
            tags = chips,
            ongoing = ongoing,
            liveInShade = removedAt == null && clearable && !sbnKey.startsWith("sample-"),
            reviewed = openedAt != null,
            removedLabel = Removal.label(removalReason, removedAt != null),
            updates = updateCount,
            channelId = channelId,
            channel = channelName ?: channelId,
            postedAt = postedAt,
            priorityScore = priority.score,
            priorityReason = priority.reason,
            isVip = isVip,
            extracted = bits,
        )
    }

    private data class Payload(
        val filter: app.held.graph.BrowseFilter,
        val notes: List<NotificationEntity>,
        val tags: List<TagEntity>,
        val apps: List<app.held.data.db.AppTotal>,
        val vips: List<VipContactEntity>,
        val controls: List<AppControlEntity>,
    )

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { TimelineViewModel(graph) }
        }
    }
}
