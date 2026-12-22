package app.held.ui.insights

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.held.data.db.ChannelAggregate
import app.held.data.db.DayCountRow
import app.held.data.db.HourAppCount
import app.held.data.db.HourSignalRow
import app.held.data.db.PersonAggregate
import app.held.data.db.ShiftSessionEntity
import app.held.data.db.SmartRuleEntity
import app.held.data.db.TagEntity
import app.held.data.db.VipContactEntity
import app.held.domain.extract.SenderFilter
import app.held.domain.model.DateRange
import app.held.domain.noise.AppRuleCandidate
import app.held.domain.noise.DeliveryShiftMetrics
import app.held.domain.noise.NoiseIntelligence
import app.held.domain.noise.NoiseScore
import app.held.domain.noise.QuietHourIntruder
import app.held.domain.noise.SignalToNoiseSummary
import app.held.domain.smart.QuietHours
import app.held.domain.smart.Streaks
import app.held.domain.smart.WeeklyTrend
import app.held.graph.AppGraph
import app.held.ui.access.channelSettingsIntent
import app.held.ui.access.safeStart
import app.held.ui.theme.readableTone
import app.held.ui.components.ActionPill
import app.held.ui.components.AppAvatar
import app.held.ui.components.EmptyNote
import app.held.ui.components.HeldCard
import app.held.ui.components.HeldIcons
import app.held.ui.components.LiveDot
import app.held.ui.components.SectionLabel
import app.held.ui.components.StackedNoiseBar
import app.held.ui.format.formatStamp
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.argb
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class MapApp(val packageName: String, val label: String, val weight: Int, val noiseScore: Int)
data class MapTag(val id: String, val label: String, val color: Long, val weight: Int)
data class MapEdge(val packageName: String, val tagId: String, val weight: Int)

data class InsightsUi(
    val range: DateRange = DateRange.WEEK,
    val ready: Boolean = false,
    val scores: List<NoiseScore> = emptyList(),
    val heatmap: List<IntArray> = List(7) { IntArray(24) },
    val heatmapMax: Int = 0,
    val tagTotals: List<Triple<String, String, Int>> = emptyList(), // id, label, count
    val apps: List<MapApp> = emptyList(),
    val tags: List<MapTag> = emptyList(),
    val edges: List<MapEdge> = emptyList(),
    val channels: List<ChannelAggregate> = emptyList(),
    val people: List<PersonAggregate> = emptyList(),
    val vipIds: Set<String> = emptySet(),
    val hourlySignal: List<HourSignalRow> = emptyList(),
    val dailyTrend: List<DayCountRow> = emptyList(),
    val snr: SignalToNoiseSummary = SignalToNoiseSummary(0, 0, 0, 100, 0, 0, 12, 0, null),
    val deliveryMetrics: DeliveryShiftMetrics = DeliveryShiftMetrics(0, 0.0, 0.0, null, null),
    val suggestedRules: List<AppRuleCandidate> = emptyList(),
    val quietIntruders: List<QuietHourIntruder> = emptyList(),
    val focusOn: Boolean = false,
    val shifts: List<ShiftSessionEntity> = emptyList(),
    val quietStart: Int = 22,
    val quietEnd: Int = 7,
    val headline: String = "Where your attention goes.",
    val thisWeek: Int = 0,
    val lastWeek: Int = 0,
    val quieterPercent: Int? = null,
    val streak: Int = 0,
    val selectedCellApps: List<HourAppCount> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class InsightsViewModel(private val graph: AppGraph) : ViewModel() {
    private val refreshTick = MutableStateFlow(0)
    private val cellApps = MutableStateFlow<List<HourAppCount>>(emptyList())

    private val bundleFlow = combine(graph.range, refreshTick) { range, tick -> range to tick }
        .flatMapLatest { (range, _) ->
            flow {
                val snapshot = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    graph.tags.ensureSeeded()
                    val now = System.currentTimeMillis()
                    val zone = ZoneId.systemDefault()
                    val bundle = graph.insights.load(range, now, zone)
                    val tags = graph.db.tags().all()
                    val week = 7L * 24 * 60 * 60 * 1000
                    val thisWeek = graph.db.notifications().countBetween(now - week, now)
                    val lastWeek = graph.db.notifications().countBetween(now - 2 * week, now - week)
                    val openedDays = graph.db.notifications().openedSince(now - 21 * 24 * 60 * 60 * 1000)
                        .map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
                        .toSet()
                    val streak = Streaks.current(openedDays, LocalDate.now(zone).toEpochDay())
                    LoadedInsights(range, bundle, tags, thisWeek, lastWeek, streak)
                }
                emit(snapshot)
            }
        }

    private val extrasFlow = combine(
        graph.db.vips().observe(),
        graph.preferences.focusEnabled,
        graph.db.shifts().observeRecent(),
        graph.preferences.quietStart,
        graph.preferences.quietEnd,
    ) { vips, focusOn, shifts, qStart, qEnd ->
        ExtrasState(vips, focusOn, shifts, qStart, qEnd)
    }

    val state = combine(
        bundleFlow,
        extrasFlow,
        cellApps,
    ) { loaded, extras, pickedApps ->
        present(
            range = loaded.range,
            bundle = loaded.bundle,
            tags = loaded.tags,
            vips = extras.vips,
            focusOn = extras.focusOn,
            shifts = extras.shifts,
            thisWeek = loaded.thisWeek,
            lastWeek = loaded.lastWeek,
            streak = loaded.streak,
        ).copy(
            selectedCellApps = pickedApps,
            quietStart = extras.quietStart,
            quietEnd = extras.quietEnd,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsUi())

    fun setRange(range: DateRange) {
        graph.range.value = range
    }

    fun inspectHeatmapCell(mondayDay: Int, hour: Int) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            cellApps.value = graph.insights.cellTopApps(graph.range.value, mondayDay, hour, now, ZoneId.systemDefault())
        }
    }

    fun applySuggestedRule(candidate: AppRuleCandidate) {
        viewModelScope.launch {
            graph.db.smartRules().upsert(
                SmartRuleEntity(
                    id = "smart:${UUID.randomUUID()}",
                    name = "Sweep ${candidate.appName} (${candidate.suggestion.keyword})",
                    enabled = true,
                    packagePattern = candidate.packageName,
                    channelPattern = null,
                    keywordPattern = candidate.suggestion.keyword,
                    regexMode = false,
                    tagId = candidate.suggestion.tagId,
                    action = "AUTO_DISMISS_SHADE",
                    quietHoursOnly = false,
                    drivingOnly = false,
                    cooldownMinutes = 0,
                    hitCount = 0,
                    lastHitAt = null,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            refreshTick.value += 1
        }
    }

    fun silenceInQuietHours(intruder: QuietHourIntruder) {
        viewModelScope.launch {
            graph.db.smartRules().upsert(
                SmartRuleEntity(
                    id = "smart:quiet:${intruder.packageName}",
                    name = "Quiet-hours sweep · ${intruder.appName}",
                    enabled = true,
                    packagePattern = intruder.packageName,
                    channelPattern = null,
                    keywordPattern = null,
                    regexMode = false,
                    tagId = null,
                    action = "AUTO_DISMISS_SHADE",
                    quietHoursOnly = true,
                    drivingOnly = false,
                    cooldownMinutes = 0,
                    hitCount = 0,
                    lastHitAt = null,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            refreshTick.value += 1
        }
    }

    fun toggleVipPerson(person: PersonAggregate, currentlyVip: Boolean) {
        viewModelScope.launch {
            val id = person.personName.trim().lowercase()
            if (currentlyVip) {
                graph.db.vips().delete(id)
            } else {
                graph.db.vips().upsert(
                    VipContactEntity(
                        id = id,
                        displayName = person.personName.trim(),
                        packageName = person.packageName,
                        breakFocus = true,
                        autoPin = true,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    fun toggleShift() {
        viewModelScope.launch {
            graph.focus.toggle(triggerSource = "INSIGHTS")
            refreshTick.value += 1
        }
    }

    fun speakShiftSummary(onSpoken: (String) -> Unit) {
        viewModelScope.launch {
            val text = graph.focus.speakLatestSummary()
            onSpoken(text)
        }
    }

    private fun present(
        range: DateRange,
        bundle: app.held.data.repo.InsightBundle,
        tags: List<TagEntity>,
        vips: List<VipContactEntity>,
        focusOn: Boolean,
        shifts: List<ShiftSessionEntity>,
        thisWeek: Int,
        lastWeek: Int,
        streak: Int,
    ): InsightsUi {
        val tagById = tags.associateBy { it.id }
        val scoreByPkg = bundle.scores.associateBy { it.packageName }
        val topApps = bundle.appTotals.take(9)
        val shown = topApps.map { it.first }.toSet()
        val edgeUi = bundle.edges.filter { it.first in shown }.map { MapEdge(it.first, it.second, it.third) }
        val tagWeights = edgeUi.groupingBy { it.tagId }.fold(0) { acc, edge -> acc + edge.weight }
        val topMute = bundle.snr.topMuteCandidate
        val headline = when {
            bundle.scores.isEmpty() -> "A quiet window."
            topMute != null -> "Mute ${topMute.appName} — ${topMute.notificationCount} alerts, ${topMute.openedCount} opened"
            else -> "${bundle.scores.first().appName} led your tray."
        }
        val humanPeople = bundle.people.filter { !SenderFilter.isAutomatedSender(it.personName) }
        return InsightsUi(
            range = range,
            ready = true,
            scores = bundle.scores,
            heatmap = bundle.heatmap,
            heatmapMax = bundle.heatmapMax,
            tagTotals = bundle.tagTotals.map { (id, count) -> Triple(id, tagById[id]?.label ?: id, count) },
            apps = topApps.map { MapApp(it.first, it.second, it.third, scoreByPkg[it.first]?.score ?: 0) },
            tags = tagWeights.map { (id, weight) ->
                val spec = tagById[id]
                MapTag(id, spec?.label ?: id, spec?.color ?: 0xFFF0B45A, weight)
            },
            edges = edgeUi,
            channels = bundle.channels,
            people = humanPeople,
            vipIds = vips.map { it.id.lowercase() }.toSet(),
            hourlySignal = bundle.hourlySignal,
            dailyTrend = bundle.dailyTrend,
            snr = bundle.snr,
            deliveryMetrics = bundle.deliveryMetrics,
            suggestedRules = bundle.suggestedRules,
            quietIntruders = bundle.quietIntruders,
            focusOn = focusOn,
            shifts = shifts,
            headline = headline,
            thisWeek = thisWeek,
            lastWeek = lastWeek,
            quieterPercent = WeeklyTrend.quieterPercent(thisWeek, lastWeek),
            streak = streak,
        )
    }

    private data class LoadedInsights(
        val range: DateRange,
        val bundle: app.held.data.repo.InsightBundle,
        val tags: List<TagEntity>,
        val thisWeek: Int,
        val lastWeek: Int,
        val streak: Int,
    )

    private data class ExtrasState(
        val vips: List<VipContactEntity>,
        val focusOn: Boolean,
        val shifts: List<ShiftSessionEntity>,
        val quietStart: Int,
        val quietEnd: Int,
    )

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { InsightsViewModel(graph) }
        }
    }
}

@Composable
fun InsightsScreen(
    state: InsightsUi,
    vm: InsightsViewModel,
    onJumpToTimeline: (packageName: String?, tagId: String?) -> Unit = { _, _ -> },
    initialMapTab: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var mapTab by remember(initialMapTab) { mutableIntStateOf(initialMapTab) } // 0 = Network, 1 = Flow, 2 = Pulse, 3 = People

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    DateRange.TODAY to "Today",
                    DateRange.WEEK to "7 days",
                    DateRange.MONTH to "30 days",
                    DateRange.ALL to "All time",
                ).forEach { (range, label) ->
                    FilterChip(
                        selected = state.range == range,
                        onClick = { vm.setRange(range) },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        }

        if (state.ready && state.scores.isEmpty()) {
            item {
                EmptyNote(
                    title = "No captures in this window",
                    body = "Once notifications arrive, Notified builds your Signal-to-Noise gauge, interactive App-to-Tag constellation, hourly pulse heatmap, and DoorDash shift economics.",
                )
            }
        } else {
            // 1. Executive Signal-to-Noise HUD Card (above the fold!)
            item {
                SignalHudCard(
                    state = state,
                    onMuteTop = { pkg ->
                        context.safeStart(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
                    },
                    onFilterTop = { pkg -> onJumpToTimeline(pkg, null) },
                )
            }

            // 2. Interactive 4-Mode Visual Mapper (Network / Flow / Pulse / People)
            item {
                HeldCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Visual Mapping", style = MaterialTheme.typography.titleMedium)
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf("Network", "Flow", "Pulse", "People").forEachIndexed { idx, label ->
                                ActionPill(
                                    label = label,
                                    emphasized = mapTab == idx,
                                    tone = HeldPalette.Amber,
                                    onClick = { mapTab = idx },
                                )
                            }
                        }
                        when (mapTab) {
                            0 -> InteractiveRelationMap(
                                apps = state.apps,
                                tags = state.tags,
                                edges = state.edges,
                                onJumpToTimeline = onJumpToTimeline,
                                onOpenSettings = { pkg ->
                                    context.safeStart(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
                                },
                            )
                            1 -> SankeyFlowMap(
                                apps = state.apps,
                                tags = state.tags,
                                edges = state.edges,
                                snr = state.snr,
                                dailyTrend = state.dailyTrend,
                                onFilterApp = { pkg -> onJumpToTimeline(pkg, null) },
                            )
                            2 -> TemporalPulseMap(
                                heatmap = state.heatmap,
                                max = state.heatmapMax,
                                hourly = state.hourlySignal,
                                quietStart = state.quietStart,
                                quietEnd = state.quietEnd,
                                pickedApps = state.selectedCellApps,
                                onPickCell = vm::inspectHeatmapCell,
                                onFilterApp = { pkg -> onJumpToTimeline(pkg, null) },
                            )
                            else -> PeopleVipMap(
                                people = state.people,
                                vipIds = state.vipIds,
                                onToggleVip = vm::toggleVipPerson,
                                onFilterApp = { pkg -> onJumpToTimeline(pkg, null) },
                            )
                        }
                    }
                }
            }

            // 3. Driving & DoorDash Shift Intelligence Card
            item {
                ShiftIntelligenceCard(
                    state = state,
                    onToggleShift = vm::toggleShift,
                    onSpeakSummary = {
                        vm.speakShiftSummary { summary ->
                            Toast.makeText(context, summary.take(80), Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }

            // 4. Late-Night Quiet Hours Intruders
            if (state.quietIntruders.isNotEmpty()) {
                item { SectionLabel("Quiet-Hours Intruders (${formatHour(state.quietStart)}–${formatHour(state.quietEnd)})", "${state.quietIntruders.size}") }
                items(state.quietIntruders, key = { "qi-${it.packageName}" }) { intruder ->
                    HeldCard(borderColor = HeldPalette.Sky.copy(alpha = 0.45f)) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AppAvatar(intruder.packageName, intruder.appName, size = 32.dp)
                            Column(Modifier.weight(1f)) {
                                Text(intruder.appName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${intruder.quietCount} alerts arrived during your Quiet Hours",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            ActionPill("Auto-sweep nights", emphasized = true, tone = HeldPalette.Sky) {
                                vm.silenceInQuietHours(intruder)
                                Toast.makeText(context, "${intruder.appName} will auto-sweep during quiet hours", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }

            // 5. Live Smart Rule Suggestions (wired RuleSuggester!)
            if (state.suggestedRules.isNotEmpty()) {
                item { SectionLabel("Suggested Auto-Sweep Rules", "${state.suggestedRules.size}") }
                items(state.suggestedRules, key = { "${it.packageName}:${it.suggestion.keyword}" }) { cand ->
                    HeldCard(borderColor = HeldPalette.Amber.copy(alpha = 0.45f)) {
                        Row(
                            Modifier.padding(13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AppAvatar(cand.packageName, cand.appName, size = 32.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "Auto-sweep \"${cand.suggestion.keyword}\" in ${cand.appName}",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    cand.suggestion.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            ActionPill(
                                label = "Apply",
                                icon = Icons.Filled.Add,
                                emphasized = true,
                                tone = HeldPalette.Sage,
                                onClick = {
                                    vm.applySuggestedRule(cand)
                                    Toast.makeText(context, "Smart auto-sweep rule activated", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                }
            }

            // 5. Noise Radar Leaderboard with 4-part Stacked Bar + Channel Drill-Down
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    SectionLabel("Noise Radar", "${state.scores.size} apps")
                }
            }
            item {
                NoiseLegendRow()
            }
            items(state.scores, key = { it.packageName }) { score ->
                val appChannels = state.channels.filter { it.packageName == score.packageName }
                NoiseRadarCard(
                    score = score,
                    channels = appChannels,
                    onSettings = {
                        context.safeStart(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, score.packageName))
                    },
                    onChannelSettings = { chId ->
                        context.safeStart(context.channelSettingsIntent(score.packageName, chId))
                    },
                    onFilterApp = { onJumpToTimeline(score.packageName, null) },
                )
            }
        }
    }
}

@Composable
private fun SignalHudCard(
    state: InsightsUi,
    onMuteTop: (String) -> Unit,
    onFilterTop: (String) -> Unit,
) {
    val snr = state.snr
    val snrColor = when {
        snr.snrPercent >= 65 -> HeldPalette.Sage
        snr.snrPercent >= 35 -> HeldPalette.Amber
        else -> HeldPalette.Coral
    }
    val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val peakText = if (snr.peakCount > 0) "${dayNames.getOrElse(snr.peakDayIndex) { "" }} ${formatHour(snr.peakHour)}" else "—"

    HeldCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        borderColor = snrColor.copy(alpha = 0.38f),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // Circular Signal-to-Noise Gauge
                val gaugeTrack = MaterialTheme.colorScheme.surfaceContainerHighest
                Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 7.dp.toPx()
                        drawArc(
                            color = gaugeTrack,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = stroke),
                        )
                        drawArc(
                            color = snrColor,
                            startAngle = -90f,
                            sweepAngle = (snr.snrPercent / 100f) * 360f,
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${snr.snrPercent}%", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = snrColor)
                        Text("SIGNAL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        state.headline,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${snr.signalCount} signal · ${snr.noiseCount} noise · ~${snr.focusMinutesReclaimed}m saved",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Peak $peakText",
                            style = MaterialTheme.typography.labelSmall,
                            color = readableTone(HeldPalette.Amber),
                        )
                        state.quieterPercent?.let { q ->
                            Text("· $q% quieter vs last wk", style = MaterialTheme.typography.labelSmall, color = readableTone(HeldPalette.Sage))
                        }
                    }
                }
            }

            // Weekly comparison + 7-day open streak strip
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("7d streak", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    repeat(7) { idx ->
                        val active = idx >= 7 - state.streak
                        Box(
                            Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(if (active) HeldPalette.Amber else MaterialTheme.colorScheme.surfaceContainerHighest),
                        )
                    }
                    Text("${state.streak}d", style = MaterialTheme.typography.labelSmall, color = readableTone(HeldPalette.Amber))
                }
                Text(
                    "${state.thisWeek} wk vs ${state.lastWeek} prev",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            snr.topMuteCandidate?.let { top ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionPill(
                        label = "Mute ${top.appName}",
                        emphasized = true,
                        tone = HeldPalette.Coral,
                        onClick = { onMuteTop(top.packageName) },
                    )
                    ActionPill(
                        label = "Inspect ${top.appName}",
                        onClick = { onFilterTop(top.packageName) },
                    )
                }
            }
        }
    }
}

@Composable
private fun InteractiveRelationMap(
    apps: List<MapApp>,
    tags: List<MapTag>,
    edges: List<MapEdge>,
    onJumpToTimeline: (String?, String?) -> Unit,
    onOpenSettings: (String) -> Unit,
) {
    if (apps.isEmpty()) {
        Text("Notifications will map into an interactive App-to-Tag graph here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val scheme = MaterialTheme.colorScheme
    var selectedApp by remember { mutableStateOf<String?>(null) }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "Tap any node to inspect · pinch to zoom.",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
            if (zoom > 1.05f || panX != 0f || panY != 0f) {
                ActionPill("Reset zoom") { zoom = 1f; panX = 0f; panY = 0f }
            }
        }
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(332.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(scheme.surfaceContainerLowest)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        zoom = (zoom * gestureZoom).coerceIn(1f, 2.5f)
                        if (zoom > 1.02f) {
                            panX = (panX + pan.x).coerceIn(-220f, 220f)
                            panY = (panY + pan.y).coerceIn(-220f, 220f)
                        } else {
                            panX = 0f
                            panY = 0f
                        }
                    }
                }
                .graphicsLayer(
                    scaleX = zoom,
                    scaleY = zoom,
                    translationX = panX,
                    translationY = panY,
                ),
        ) {
            val density = LocalDensity.current
            val w = with(density) { maxWidth.toPx() }
            val h = with(density) { maxHeight.toPx() }
            val cx = w / 2f
            val cy = h / 2f
            val tagR = min(w, h) * 0.20f
            val appR = min(w, h) * 0.38f
            val shownTags = tags.sortedByDescending { it.weight }.take(7)
            val shownTagIds = shownTags.map { it.id }.toSet()

            val tagPos = shownTags.mapIndexed { index, tag ->
                val angle = (Math.PI * 2 * index / shownTags.size.coerceAtLeast(1) - Math.PI / 2).toFloat()
                tag.id to Offset(cx + cos(angle) * tagR, cy + sin(angle) * tagR)
            }.toMap()
            val appPos = apps.mapIndexed { index, app ->
                val angle = (Math.PI * 2 * index / apps.size.coerceAtLeast(1) - Math.PI / 2 + 0.22).toFloat()
                app.packageName to Offset(cx + cos(angle) * appR, cy + sin(angle) * appR)
            }.toMap()

            Canvas(Modifier.fillMaxSize()) {
                // Subtle orbital reference rings
                drawCircle(scheme.outlineVariant.copy(alpha = 0.22f), radius = tagR, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
                drawCircle(scheme.outlineVariant.copy(alpha = 0.16f), radius = appR, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))

                edges.forEach { edge ->
                    if (edge.tagId !in shownTagIds) return@forEach
                    val start = appPos[edge.packageName] ?: return@forEach
                    val end = tagPos[edge.tagId] ?: return@forEach
                    val tag = shownTags.firstOrNull { it.id == edge.tagId }
                    val highlighted = (selectedApp == null && selectedTag == null) ||
                        edge.packageName == selectedApp ||
                        edge.tagId == selectedTag
                    val baseColor = if (tag != null) argb(tag.color) else scheme.primary
                    drawLine(
                        color = baseColor.copy(alpha = if (highlighted) 0.72f else 0.08f),
                        start = start,
                        end = end,
                        strokeWidth = (if (highlighted) 2.2f else 1f) + edge.weight.coerceAtMost(8) * 0.55f,
                        cap = StrokeCap.Round,
                    )
                }
            }

            shownTags.forEach { tag ->
                val pos = tagPos[tag.id] ?: return@forEach
                val active = selectedTag == tag.id ||
                    (selectedApp != null && edges.any { it.packageName == selectedApp && it.tagId == tag.id })
                val dimmed = (selectedApp != null || selectedTag != null) && !active
                NodeBubble(
                    center = pos,
                    size = 30.dp,
                    fill = argb(tag.color).copy(alpha = if (dimmed) 0.25f else 0.92f),
                    border = if (selectedTag == tag.id) Color.White else argb(tag.color),
                    countText = "${tag.weight}",
                    label = tag.label,
                    darkText = true,
                    onClick = {
                        selectedApp = null
                        selectedTag = if (selectedTag == tag.id) null else tag.id
                    },
                )
            }

            val maxWeight = apps.maxOf { it.weight }.coerceAtLeast(1)
            apps.forEach { app ->
                val pos = appPos[app.packageName] ?: return@forEach
                val active = selectedApp == app.packageName ||
                    (selectedTag != null && edges.any { it.packageName == app.packageName && it.tagId == selectedTag })
                val dimmed = (selectedApp != null || selectedTag != null) && !active
                val bubbleSize = 30.dp + 18.dp * (app.weight / maxWeight.toFloat())
                val ring = when {
                    app.noiseScore >= 70 -> HeldPalette.Coral
                    app.noiseScore >= 40 -> HeldPalette.Amber
                    else -> HeldPalette.Sage
                }
                NodeBubble(
                    center = pos,
                    size = bubbleSize,
                    fill = scheme.surfaceContainerHigh.copy(alpha = if (dimmed) 0.35f else 0.96f),
                    border = if (selectedApp == app.packageName) Color.White else ring.copy(alpha = if (dimmed) 0.25f else 0.9f),
                    countText = "${app.weight}",
                    label = compactAppLabel(app.label),
                    darkText = false,
                    onClick = {
                        selectedTag = null
                        selectedApp = if (selectedApp == app.packageName) null else app.packageName
                    },
                )
            }
        }

        // Interactive Node Drill-Down Card
        val pickedApp = apps.firstOrNull { it.packageName == selectedApp }
        val pickedTag = tags.firstOrNull { it.id == selectedTag }
        if (pickedApp != null) {
            val linkedTags = edges.filter { it.packageName == pickedApp.packageName }
                .sortedByDescending { it.weight }
                .mapNotNull { e -> tags.firstOrNull { it.id == e.tagId }?.label?.let { "$it (${e.weight})" } }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppAvatar(pickedApp.packageName, pickedApp.label, size = 28.dp)
                        Column(Modifier.weight(1f)) {
                            Text(pickedApp.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${pickedApp.weight} alerts · Noise ${pickedApp.noiseScore} · ${linkedTags.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionPill("Open in Timeline", emphasized = true, tone = HeldPalette.Amber) {
                            onJumpToTimeline(pickedApp.packageName, null)
                        }
                        ActionPill("Notification settings") { onOpenSettings(pickedApp.packageName) }
                    }
                }
            }
        } else if (pickedTag != null) {
            val linkedApps = edges.filter { it.tagId == pickedTag.id }
                .sortedByDescending { it.weight }
                .mapNotNull { e -> apps.firstOrNull { it.packageName == e.packageName }?.label?.let { "$it (${e.weight})" } }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${pickedTag.label} · ${pickedTag.weight} alerts", style = MaterialTheme.typography.titleSmall, color = argb(pickedTag.color))
                    Text("Sources: ${linkedApps.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    ActionPill("Filter Timeline by ${pickedTag.label}", emphasized = true, tone = argb(pickedTag.color)) {
                        onJumpToTimeline(null, pickedTag.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.NodeBubble(
    center: Offset,
    size: androidx.compose.ui.unit.Dp,
    fill: Color,
    border: Color,
    countText: String,
    label: String,
    darkText: Boolean,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val px = with(density) { size.toPx() }
    val boxW = size + 36.dp
    val boxWPx = with(density) { boxW.toPx() }
    Column(
        Modifier
            .offset { IntOffset((center.x - boxWPx / 2f).roundToInt(), (center.y - px / 2f).roundToInt()) }
            .width(boxW)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(fill)
                .border(1.8.dp, border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                countText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (darkText) Color(0xFF141711) else MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(top = 2.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.84f))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun TemporalPulseMap(
    heatmap: List<IntArray>,
    max: Int,
    hourly: List<HourSignalRow>,
    quietStart: Int,
    quietEnd: Int,
    pickedApps: List<HourAppCount>,
    onPickCell: (Int, Int) -> Unit,
    onFilterApp: (String) -> Unit,
) {
    val days = listOf("M", "T", "W", "T", "F", "S", "S")
    val dayNames = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    var picked by remember { mutableIntStateOf(-1) }
    val scheme = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 24h Signal vs Noise Curve
        Text("24-Hour Signal (green) vs Noise (coral)", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerLowest)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        ) {
            val sigByHour = IntArray(24)
            val noiseByHour = IntArray(24)
            hourly.forEach {
                if (it.hour in 0..23) {
                    sigByHour[it.hour] = it.signal
                    noiseByHour[it.hour] = it.noise
                }
            }
            val peak = maxOf(sigByHour.maxOrNull() ?: 1, noiseByHour.maxOrNull() ?: 1, 1).toFloat()
            val stepX = size.width / 23f

            // Quiet hours backdrop
            for (h in 0..23) {
                if (QuietHours.contains(h, quietStart, quietEnd)) {
                    drawRect(
                        color = HeldPalette.Sky.copy(alpha = 0.08f),
                        topLeft = Offset(h * stepX, 0f),
                        size = Size(stepX, size.height),
                    )
                }
            }

            fun buildPath(arr: IntArray): Path {
                val p = Path()
                for (h in 0..23) {
                    val x = h * stepX
                    val y = size.height - (arr[h] / peak) * (size.height - 6f)
                    if (h == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                return p
            }

            drawPath(buildPath(noiseByHour), color = HeldPalette.Coral, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
            drawPath(buildPath(sigByHour), color = HeldPalette.Sage, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("12a", "6a", "12p", "6p", "11p").forEach { tick ->
                Text(tick, style = MaterialTheme.typography.labelSmall, color = scheme.outline)
            }
        }

        // 7x24 Interactive Heatmap Grid
        Text("7×24 Arrival Heatmap (tap any hour to inspect)", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(18.dp))
                listOf("12a", "4a", "8a", "12p", "4p", "8p").forEach { label ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.outline, maxLines = 1)
                    }
                }
            }
            days.forEachIndexed { day, label ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, modifier = Modifier.width(18.dp), style = MaterialTheme.typography.labelSmall, color = scheme.outline)
                    repeat(24) { hour ->
                        val count = heatmap.getOrNull(day)?.getOrNull(hour) ?: 0
                        val t = if (max <= 0 || count <= 0) 0f else (count.toFloat() / max).coerceIn(0f, 1f)
                        val isQuiet = QuietHours.contains(hour, quietStart, quietEnd)
                        val color = when {
                            t == 0f -> if (isQuiet) HeldPalette.Sky.copy(alpha = 0.12f) else scheme.surfaceContainerHighest.copy(alpha = 0.5f)
                            t > 0.72f -> HeldPalette.Coral
                            else -> lerp(scheme.surfaceContainerHigh, HeldPalette.Amber, 0.25f + 0.75f * t)
                        }
                        val isSelected = picked == day * 24 + hour
                        Box(
                            Modifier
                                .padding(0.7.dp)
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(3.dp))
                                .background(color)
                                .then(if (isSelected) Modifier.border(1.2.dp, Color.White, RoundedCornerShape(3.dp)) else Modifier)
                                .clickable {
                                    picked = day * 24 + hour
                                    onPickCell(day, hour)
                                },
                        )
                    }
                }
            }
        }

        if (picked >= 0) {
            val day = picked / 24
            val hour = picked % 24
            val count = heatmap.getOrNull(day)?.getOrNull(hour) ?: 0
            Surface(shape = RoundedCornerShape(12.dp), color = scheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "${dayNames[day]} · ${formatHour(hour)} · $count alerts",
                        style = MaterialTheme.typography.titleSmall,
                        color = readableTone(HeldPalette.Amber),
                    )
                    if (pickedApps.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pickedApps.forEach { a ->
                                ActionPill("${a.appName} (${a.total})") { onFilterApp(a.packageName) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeopleVipMap(
    people: List<PersonAggregate>,
    vipIds: Set<String>,
    onToggleVip: (PersonAggregate, Boolean) -> Unit,
    onFilterApp: (String) -> Unit,
) {
    if (people.isEmpty()) {
        Text(
            "Conversations with named senders appear here once Messages, WhatsApp, Slack, or Phone notifications arrive.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Your human communication constellation. VIPs get gold rings and break through Shift mode.",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        // Visual Contact Constellation Canvas (YOU at center -> top human contacts)
        val shownPeople = people.take(8)
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(264.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(scheme.surfaceContainerLowest)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
        ) {
            val density = LocalDensity.current
            val w = with(density) { maxWidth.toPx() }
            val h = with(density) { maxHeight.toPx() }
            val cx = w / 2f
            val cy = h / 2f
            val orbitR = min(w, h) * 0.35f
            val positions = shownPeople.mapIndexed { idx, p ->
                val angle = (Math.PI * 2 * idx / shownPeople.size.coerceAtLeast(1) - Math.PI / 2).toFloat()
                p to Offset(cx + cos(angle) * orbitR, cy + sin(angle) * orbitR)
            }
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(scheme.outlineVariant.copy(alpha = 0.25f), orbitR, Offset(cx, cy), style = Stroke(1.dp.toPx()))
                positions.forEach { (person, pos) ->
                    val isVip = person.personName.trim().lowercase() in vipIds
                    drawLine(
                        color = (if (isVip) HeldPalette.GoldVip else HeldPalette.Sky).copy(alpha = 0.6f),
                        start = Offset(cx, cy),
                        end = pos,
                        strokeWidth = (2.dp.toPx() + person.total.coerceAtMost(8) * 0.4f),
                        cap = StrokeCap.Round,
                    )
                }
            }
            // Center YOU node
            NodeBubble(
                center = Offset(cx, cy),
                size = 38.dp,
                fill = HeldPalette.Amber,
                border = scheme.onPrimary,
                countText = "YOU",
                label = "${shownPeople.size} people",
                darkText = true,
                onClick = {},
            )
            positions.forEach { (person, pos) ->
                val isVip = person.personName.trim().lowercase() in vipIds
                NodeBubble(
                    center = pos,
                    size = (30.dp + (person.total.coerceAtMost(10) * 1.4f).dp),
                    fill = if (isVip) HeldPalette.GoldVip.copy(alpha = 0.92f) else scheme.surfaceContainerHigh,
                    border = if (isVip) HeldPalette.GoldVip else HeldPalette.Sky,
                    countText = "${person.total}",
                    label = person.personName,
                    darkText = isVip,
                    onClick = { onToggleVip(person, isVip) },
                )
            }
        }
        people.take(10).forEach { person ->
            val isVip = person.personName.trim().lowercase() in vipIds
            val openPct = if (person.total > 0) (person.opened * 100) / person.total else 0
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, if (isVip) HeldPalette.GoldVip.copy(alpha = 0.55f) else Color.Transparent),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppAvatar(person.packageName, person.personName, size = 34.dp)
                    Column(Modifier.weight(1f)) {
                        Text(person.personName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${person.appName} · ${person.total} ${if (person.total == 1) "msg" else "msgs"} · $openPct% open",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ActionPill(
                        label = "VIP",
                        icon = Icons.Filled.Star,
                        emphasized = isVip,
                        tone = HeldPalette.GoldVip,
                        onClick = { onToggleVip(person, isVip) },
                    )
                    ActionPill(label = "View") { onFilterApp(person.packageName) }
                }
            }
        }
    }
}

@Composable
private fun ShiftIntelligenceCard(
    state: InsightsUi,
    onToggleShift: () -> Unit,
    onSpeakSummary: () -> Unit,
) {
    val offers = state.deliveryMetrics
    HeldCard(
        borderColor = if (state.focusOn) HeldPalette.Sage.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(HeldIcons.DriveShift, contentDescription = null, tint = if (state.focusOn) HeldPalette.Sage else HeldPalette.Amber, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text("Driving & Delivery Shift Intel", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (state.focusOn) "Shift active — holding alerts quietly until you finish"
                        else "Auto-tracks DoorDash/delivery offers, $/mi, and speaks a summary",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.focusOn) LiveDot(HeldPalette.Sage, size = 9.dp)
            }

            if (offers.offerCount > 0) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Offers", "${offers.offerCount}", Modifier.weight(1f))
                    StatTile("Avg Offer", "$${"%.2f".format(offers.averageOfferDollars)}", Modifier.weight(1f))
                    StatTile(
                        "Avg $/mi",
                        offers.averageDollarsPerMile?.let { "$${"%.2f".format(it)}" } ?: "—",
                        Modifier.weight(1f),
                    )
                }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionPill(
                    label = if (state.focusOn) "End Shift & Digest" else "Start Shift Mode",
                    icon = HeldIcons.DriveShift,
                    emphasized = true,
                    tone = if (state.focusOn) HeldPalette.Coral else HeldPalette.Sage,
                    onClick = onToggleShift,
                )
                ActionPill(
                    label = "Speak Briefing",
                    icon = HeldIcons.Speaker,
                    onClick = onSpeakSummary,
                )
                val ctx = LocalContext.current
                ActionPill(
                    label = "Share Shift .md",
                    onClick = {
                        val md = buildString {
                            append("# Notified Shift Report\n\n")
                            append("- Window: ${state.range.windowLabel()}\n")
                            append("- Signal vs Noise: ${state.snr.snrPercent}% signal (${state.snr.signalCount} signal / ${state.snr.noiseCount} noise)\n")
                            if (offers.offerCount > 0) {
                                append("- Delivery Offers: ${offers.offerCount} · Total $${"%.2f".format(offers.totalValueDollars)} · Avg $${"%.2f".format(offers.averageOfferDollars)}")
                                offers.averageDollarsPerMile?.let { append(" · Avg $${"%.2f".format(it)}/mi") }
                                append("\n")
                            }
                            state.scores.take(5).forEach { s ->
                                append("- ${s.appName}: ${s.notificationCount} alerts (opened ${s.openedCount}, noise ${s.score})\n")
                            }
                        }
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/markdown"
                            putExtra(Intent.EXTRA_SUBJECT, "Notified Shift Report")
                            putExtra(Intent.EXTRA_TEXT, md)
                        }
                        ctx.startActivity(Intent.createChooser(share, "Share Shift Report"))
                    },
                )
            }

            state.shifts.firstOrNull { it.endedAt != null }?.let { last ->
                Text(
                    "Last shift (${formatStamp(last.startedAt)}): ${last.capturedCount} held, ${last.todoCount} to-dos" +
                        if (last.offerCount > 0) ", ${last.offerCount} offers ($${"%.2f".format(last.estimatedOfferTotalCents / 100.0)})" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleMedium, color = readableTone(HeldPalette.Sage))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NoiseLegendRow() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(
            "Volume" to HeldPalette.Amber,
            "Cleared" to HeldPalette.Coral,
            "Promos" to HeldPalette.Lavender,
            "Night" to HeldPalette.Sky,
        ).forEach { (name, color) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun NoiseRadarCard(
    score: NoiseScore,
    channels: List<ChannelAggregate>,
    onSettings: () -> Unit,
    onChannelSettings: (String?) -> Unit,
    onFilterApp: () -> Unit,
) {
    var showChannels by remember(score.packageName) { mutableStateOf(false) }
    val adjScore = NoiseIntelligence.confidenceScore(score)
    val scoreColor = when {
        adjScore >= 65 -> HeldPalette.Coral
        adjScore >= 35 -> HeldPalette.Amber
        else -> HeldPalette.Sage
    }
    val openRate = if (score.notificationCount > 0) (score.openedCount * 100) / score.notificationCount else 0

    HeldCard(onClick = { showChannels = !showChannels }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppAvatar(score.packageName, score.appName, size = 34.dp)
                Column(Modifier.weight(1f)) {
                    Text(score.appName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${score.notificationCount} alerts · $openRate% opened" + (score.dominantTag?.let { " · #$it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("$adjScore", style = MaterialTheme.typography.titleLarge, color = scoreColor)
                    Text("NOISE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            StackedNoiseBar(score.parts)
            score.suggestion?.let { advice ->
                Text(advice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionPill("Mute settings", emphasized = adjScore >= 60, tone = HeldPalette.Coral, onClick = onSettings)
                ActionPill("View alerts", onClick = onFilterApp)
                if (channels.isNotEmpty()) {
                    ActionPill(if (showChannels) "Hide channels" else "Channels (${channels.size})") {
                        showChannels = !showChannels
                    }
                }
            }
            if (showChannels && channels.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    channels.take(5).forEach { ch ->
                        val chLabel = ch.channelName?.takeIf { it.isNotBlank() } ?: ch.channelId ?: "Default"
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(chLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${ch.total} sent · ${ch.opened} opened", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { onChannelSettings(ch.channelId) }) { Text("Channel") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SankeyFlowMap(
    apps: List<MapApp>,
    tags: List<MapTag>,
    edges: List<MapEdge>,
    snr: SignalToNoiseSummary,
    dailyTrend: List<DayCountRow>,
    onFilterApp: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    if (apps.isEmpty()) {
        Text("Notification streams will flow here once alerts arrive.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        return
    }
    val topApps = apps.take(5)
    val topTags = tags.sortedByDescending { it.weight }.take(5)
    val topAppIds = topApps.map { it.packageName }.toSet()
    val topTagIds = topTags.map { it.id }.toSet()
    val visibleEdges = edges.filter { it.packageName in topAppIds && it.tagId in topTagIds }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Attention Stream: Top Apps → Tag Categories → Signal vs Noise",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(236.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(scheme.surfaceContainerLowest)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 12.dp),
        ) {
            val density = LocalDensity.current
            val totalW = with(density) { maxWidth.toPx() }
            val totalH = with(density) { maxHeight.toPx() }
            val colW = with(density) { 10.dp.toPx() }
            val gap = with(density) { 7.dp.toPx() }
            val minBarH = with(density) { 14.dp.toPx() }

            fun layoutNodes(weights: List<Int>): List<Pair<Float, Float>> {
                val sum = weights.sum().coerceAtLeast(1).toFloat()
                val usableH = (totalH - gap * (weights.size - 1).coerceAtLeast(0)).coerceAtLeast(10f)
                val raw = weights.map { w -> maxOf(minBarH, (w / sum) * usableH) }
                val rawSum = raw.sum().coerceAtLeast(1f)
                val scale = if (rawSum > usableH) usableH / rawSum else 1f
                var y = 0f
                return raw.map { rh ->
                    val h = rh * scale
                    val span = y to h
                    y += h + gap
                    span
                }
            }

            val appSpans = layoutNodes(topApps.map { it.weight })
            val tagSpans = layoutNodes(topTags.map { it.weight })
            val outcomeSpans = layoutNodes(listOf(snr.signalCount.coerceAtLeast(1), snr.noiseCount.coerceAtLeast(1)))
            val leftX = 0f
            val midX = totalW * 0.50f - colW / 2f
            val rightX = totalW - colW

            Canvas(Modifier.fillMaxSize()) {
                val appOffsets = FloatArray(topApps.size)
                val tagLeftOffsets = FloatArray(topTags.size)
                val tagRightOffsets = FloatArray(topTags.size)
                val outOffsets = FloatArray(2)

                visibleEdges.forEach { edge ->
                    val ai = topApps.indexOfFirst { it.packageName == edge.packageName }
                    val ti = topTags.indexOfFirst { it.id == edge.tagId }
                    if (ai < 0 || ti < 0) return@forEach
                    val (ay, ah) = appSpans[ai]
                    val (ty, th) = tagSpans[ti]
                    val ribbonH = maxOf(2.5.dp.toPx(), (edge.weight.toFloat() / topApps[ai].weight.coerceAtLeast(1)) * ah)
                    val targetH = maxOf(2.5.dp.toPx(), (edge.weight.toFloat() / topTags[ti].weight.coerceAtLeast(1)) * th)
                    val y0 = ay + appOffsets[ai].coerceAtMost((ah - ribbonH).coerceAtLeast(0f))
                    val y1 = ty + tagLeftOffsets[ti].coerceAtMost((th - targetH).coerceAtLeast(0f))
                    appOffsets[ai] += ribbonH
                    tagLeftOffsets[ti] += targetH

                    val c = argb(topTags[ti].color).copy(alpha = 0.34f)
                    val midCtrl = (leftX + colW + midX) / 2f
                    val path = Path().apply {
                        moveTo(leftX + colW, y0)
                        cubicTo(midCtrl, y0, midCtrl, y1, midX, y1)
                        lineTo(midX, y1 + targetH)
                        cubicTo(midCtrl, y1 + targetH, midCtrl, y0 + ribbonH, leftX + colW, y0 + ribbonH)
                        close()
                    }
                    drawPath(path, color = c)
                }

                topTags.forEachIndexed { ti, tag ->
                    val isSignal = tag.id in app.held.domain.model.TagIds.important
                    val oi = if (isSignal) 0 else 1
                    val (ty, th) = tagSpans[ti]
                    val (oy, oh) = outcomeSpans[oi]
                    val outSum = if (oi == 0) snr.signalCount.coerceAtLeast(1) else snr.noiseCount.coerceAtLeast(1)
                    val targetH = maxOf(3.dp.toPx(), (tag.weight.toFloat() / outSum) * oh).coerceAtMost(oh)
                    val y0 = ty + tagRightOffsets[ti]
                    val y1 = oy + outOffsets[oi].coerceAtMost((oh - targetH).coerceAtLeast(0f))
                    outOffsets[oi] += targetH
                    val color = (if (isSignal) HeldPalette.Sage else HeldPalette.Coral).copy(alpha = 0.30f)
                    val ctrl = (midX + colW + rightX) / 2f
                    val path = Path().apply {
                        moveTo(midX + colW, y0)
                        cubicTo(ctrl, y0, ctrl, y1, rightX, y1)
                        lineTo(rightX, y1 + targetH)
                        cubicTo(ctrl, y1 + targetH, ctrl, y0 + th, midX + colW, y0 + th)
                        close()
                    }
                    drawPath(path, color = color)
                }

                topApps.forEachIndexed { i, app ->
                    val (y, h) = appSpans[i]
                    val barColor = if (app.noiseScore >= 65) HeldPalette.Coral else if (app.noiseScore >= 35) HeldPalette.Amber else HeldPalette.Sage
                    drawRoundRect(barColor, Offset(leftX, y), Size(colW, h), androidx.compose.ui.geometry.CornerRadius(6f, 6f))
                }
                topTags.forEachIndexed { i, tag ->
                    val (y, h) = tagSpans[i]
                    drawRoundRect(argb(tag.color), Offset(midX, y), Size(colW, h), androidx.compose.ui.geometry.CornerRadius(6f, 6f))
                }
                outcomeSpans.forEachIndexed { i, (y, h) ->
                    val barColor = if (i == 0) HeldPalette.Sage else HeldPalette.Coral
                    drawRoundRect(barColor, Offset(rightX, y), Size(colW, h), androidx.compose.ui.geometry.CornerRadius(6f, 6f))
                }
            }

            // Labels pinned to the EXACT vertical center of each Sankey bar (theme-safe for Light & Dark!)
            val pillBg = scheme.surfaceContainerLowest.copy(alpha = 0.88f)
            val labelHalfPx = with(density) { 9.dp.toPx() }
            topApps.forEachIndexed { i, app ->
                val (y, h) = appSpans[i]
                val midY = (y + h / 2f - labelHalfPx).coerceIn(0f, (totalH - labelHalfPx * 2).coerceAtLeast(0f))
                Text(
                    "${compactAppLabel(app.label)} (${app.weight})",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurface,
                    modifier = Modifier
                        .offset { IntOffset(with(density) { 14.dp.roundToPx() }, midY.roundToInt()) }
                        .clip(RoundedCornerShape(4.dp))
                        .background(pillBg)
                        .clickable { onFilterApp(app.packageName) }
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
            topTags.forEachIndexed { i, tag ->
                val (y, h) = tagSpans[i]
                val midY = (y + h / 2f - labelHalfPx).coerceIn(0f, (totalH - labelHalfPx * 2).coerceAtLeast(0f))
                Text(
                    tag.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = argb(tag.color),
                    modifier = Modifier
                        .offset { IntOffset((midX + colW + with(density) { 5.dp.toPx() }).roundToInt(), midY.roundToInt()) }
                        .clip(RoundedCornerShape(4.dp))
                        .background(pillBg)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
            listOf(
                Triple(0, "Signal ${snr.signalCount}", HeldPalette.Sage),
                Triple(1, "Noise ${snr.noiseCount}", HeldPalette.Coral),
            ).forEach { (idx, label, color) ->
                val (y, h) = outcomeSpans[idx]
                val midY = (y + h / 2f - labelHalfPx).coerceIn(0f, (totalH - labelHalfPx * 2).coerceAtLeast(0f))
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(-with(density) { 15.dp.roundToPx() }, midY.roundToInt()) }
                        .clip(RoundedCornerShape(4.dp))
                        .background(pillBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = color)
                }
            }
        }

        // 7-to-14 Day Daily Volume vs Opened Velocity Chart (padded cleanly on early days)
        if (dailyTrend.isNotEmpty()) {
            val paddedTrend = remember(dailyTrend) {
                if (dailyTrend.size >= 7) {
                    dailyTrend
                } else {
                    val missing = 7 - dailyTrend.size
                    List(missing) { idx ->
                        DayCountRow(dayKey = "pad-$idx", total = 0, opened = 0)
                    } + dailyTrend
                }
            }
            val peakDay = dailyTrend.maxOf { it.total }
            val avgDay = (dailyTrend.sumOf { it.total }.toFloat() / dailyTrend.size.coerceAtLeast(1)).roundToInt()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Daily Volume (amber) vs Opened (sage)", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Text("Peak $peakDay · ~$avgDay/d", style = MaterialTheme.typography.labelSmall, color = scheme.outline)
            }
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.surfaceContainerLowest)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                val peak = paddedTrend.maxOf { it.total }.coerceAtLeast(1).toFloat()
                val n = paddedTrend.size.coerceAtLeast(1)
                val slotW = size.width / n
                val barW = (slotW * 0.54f).coerceIn(6f, 24f)
                val openedPath = Path()
                paddedTrend.forEachIndexed { idx, row ->
                    val cx = idx * slotW + slotW / 2f
                    val totalH = if (row.total == 0) 3f else (row.total / peak) * (size.height - 6f)
                    drawRoundRect(
                        color = if (row.total == 0) scheme.outlineVariant.copy(alpha = 0.25f) else HeldPalette.Amber.copy(alpha = 0.68f),
                        topLeft = Offset(cx - barW / 2f, size.height - totalH),
                        size = Size(barW, totalH.coerceAtLeast(3f)),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f),
                    )
                    val openY = size.height - (row.opened / peak) * (size.height - 6f)
                    if (idx == 0) openedPath.moveTo(cx, openY) else openedPath.lineTo(cx, openY)
                    if (row.total > 0) {
                        drawCircle(HeldPalette.Sage, 3.dp.toPx(), Offset(cx, openY))
                    }
                }
                if (paddedTrend.size >= 2) {
                    drawPath(openedPath, color = HeldPalette.Sage.copy(alpha = 0.85f), style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${paddedTrend.size}d window", style = MaterialTheme.typography.labelSmall, color = scheme.outline)
                Text("Today", style = MaterialTheme.typography.labelSmall, color = scheme.outline)
            }
        }
    }
}

private fun compactAppLabel(raw: String): String {
    val clean = raw.trim()
    val lower = clean.lowercase()
    return when {
        lower.contains("play protect") -> "Play Protect"
        lower == "android system" -> "Android Sys"
        lower.contains("doordash") && lower.contains("driver") -> "Dasher"
        clean.length <= 12 -> clean
        else -> {
            val words = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.size >= 2 && words[0].length <= 4) {
                "${words[0]} ${words[1]}".take(12)
            } else {
                words.firstOrNull()?.take(12) ?: clean.take(12)
            }
        }
    }
}

private fun formatHour(hour: Int): String = when {
    hour == 0 -> "12 AM"
    hour < 12 -> "$hour AM"
    hour == 12 -> "12 PM"
    else -> "${hour - 12} PM"
}
