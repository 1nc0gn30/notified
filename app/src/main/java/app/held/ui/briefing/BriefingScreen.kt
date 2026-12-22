package app.held.ui.briefing

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.held.data.capture.ActiveIntentCache
import app.held.domain.extract.ContentExtract
import app.held.domain.smart.BriefingBuilder
import app.held.domain.smart.CatchUpBriefing
import app.held.graph.AppGraph
import app.held.service.ShiftSpeaker
import app.held.ui.access.safeStart
import app.held.ui.components.ActionPill
import app.held.ui.components.AppAvatar
import app.held.ui.components.EmptyNote
import app.held.ui.components.HeldCard
import app.held.ui.components.HeldIcons
import app.held.ui.components.SectionLabel
import app.held.ui.format.formatClock
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.readableTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class BriefingViewModel(private val graph: AppGraph) : ViewModel() {
    private val refreshTick = MutableStateFlow(0)

    val state = combine(
        refreshTick,
        graph.db.vips().observe(),
    ) { tick, vips -> tick to vips }
        .flatMapLatest { (_, vips) ->
            flow {
                val briefing = withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    val since = now - 7L * 24 * 60 * 60 * 1000
                    val recent = graph.db.notifications().recentBetween(since, Long.MAX_VALUE)
                    val links = if (recent.isEmpty()) emptyMap() else graph.tags.tagsFor(recent.map { it.id })
                    val tagMap = links.mapValues { (_, list) ->
                        list.filter { it.source != "BLOCK" }.map { it.tagId }.toSet()
                    }
                    val vipIds = vips.map { it.id.lowercase() }.toSet()
                    BriefingBuilder.build(recent, tagMap, vipIds, now)
                }
                emit(briefing)
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            CatchUpBriefing(
                totalUnread = 0,
                importantCount = 0,
                noiseCount = 0,
                urgentItems = emptyList(),
                people = emptyList(),
                delivery = app.held.domain.noise.DeliveryShiftMetrics(0, 0.0, 0.0, null, null),
                noiseBuckets = emptyList(),
                allUnreadIds = emptyList(),
                noiseIds = emptyList(),
                spokenText = "",
            ),
        )

    fun markCaughtUp(ids: List<Long>) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            ids.forEach { graph.notifications.markOpened(it, now) }
            graph.preferences.setLastBriefingAt(now)
            refreshTick.value += 1
        }
    }

    fun clearNoiseAndSweep(noiseIds: List<Long>, onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val swept = withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                noiseIds.forEach { graph.notifications.markOpened(it, now) }
                graph.sweepNoiseFromShade()
            }
            refreshTick.value += 1
            onDone(swept)
        }
    }

    fun openNotification(context: Context, id: Long, sbnKey: String, packageName: String) {
        ActiveIntentCache.open(context, sbnKey, packageName)
        viewModelScope.launch(Dispatchers.IO) {
            graph.notifications.markOpened(id, System.currentTimeMillis())
            refreshTick.value += 1
        }
    }

    fun sendInlineReply(context: Context, notificationId: Long, sbnKey: String, text: String): Boolean {
        val ok = ActiveIntentCache.sendReply(context, sbnKey, text)
        if (ok) {
            viewModelScope.launch(Dispatchers.IO) {
                graph.notifications.markOpened(notificationId, System.currentTimeMillis())
                refreshTick.value += 1
            }
        }
        return ok
    }

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { BriefingViewModel(graph) }
        }
    }
}

@Composable
fun BriefingScreen(
    briefing: CatchUpBriefing,
    vm: BriefingViewModel,
    onDone: () -> Unit = {},
    onOpenAi: () -> Unit = {},
) {
    val context = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Executive Hero Summary Card
        item {
            HeldCard(borderColor = HeldPalette.Amber.copy(alpha = 0.5f)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("10-Second Catch-Up", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (briefing.totalUnread == 0) {
                            "You are completely caught up. Zero unreviewed notifications waiting."
                        } else {
                            "${briefing.importantCount} important alerts surfaced · ${briefing.noiseCount} low-priority noise items grouped out of your way."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (briefing.totalUnread > 0) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                Triple("${briefing.urgentItems.size}", "Urgent", HeldPalette.Coral),
                                Triple("${briefing.people.size}", "People", HeldPalette.Sky),
                                Triple("${briefing.delivery.offerCount}", "Offers", HeldPalette.Sage),
                                Triple("${briefing.noiseCount}", "Noise", HeldPalette.Amber),
                            ).forEach { (num, lbl, tone) ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Column(
                                        Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Text(num, style = MaterialTheme.typography.titleMedium, color = readableTone(tone))
                                        Text(lbl, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ActionPill(
                            label = "Speak",
                            icon = HeldIcons.Speaker,
                            emphasized = true,
                            tone = HeldPalette.Amber,
                        ) {
                            ShiftSpeaker.speak(context, briefing.spokenText)
                            Toast.makeText(context, "Speaking briefing…", Toast.LENGTH_SHORT).show()
                        }
                        if (briefing.totalUnread > 0) {
                            ActionPill(
                                label = "All caught up",
                                icon = Icons.Filled.Check,
                                emphasized = true,
                                tone = HeldPalette.Sage,
                            ) {
                                vm.markCaughtUp(briefing.allUnreadIds)
                                Toast.makeText(context, "Caught up!", Toast.LENGTH_SHORT).show()
                                onDone()
                            }
                        }
                        ActionPill(
                            label = "AI Triage",
                            icon = HeldIcons.AiSpark,
                            tone = HeldPalette.Amber,
                            onClick = onOpenAi,
                        )
                    }
                }
            }
        }

        if (briefing.totalUnread == 0) {
            item {
                EmptyNote(
                    title = "Tray archive is clear",
                    body = "Next time you finish a DoorDash shift or come back from a busy stretch, tap Catch-Up for an instant priority summary.",
                )
            }
        }

        // 1. Active Codes & Urgent Alerts
        if (briefing.urgentItems.isNotEmpty()) {
            item { SectionLabel("Urgent & Active Codes", "${briefing.urgentItems.size}") }
            items(briefing.urgentItems, key = { "u-${it.id}" }) { item ->
                val offerSummary = remember(item.title, item.detail) {
                    ContentExtract.extract("${item.title}\n${item.detail}").formattedOfferSummary()
                }
                HeldCard(borderColor = HeldPalette.Coral.copy(alpha = 0.5f)) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppAvatar(item.packageName, item.appName, size = 30.dp)
                            Column(Modifier.weight(1f)) {
                                Text(item.appName, style = MaterialTheme.typography.labelLarge, color = readableTone(HeldPalette.Coral))
                                Text(formatClock(item.postedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                            if (offerSummary != null) {
                                Text(
                                    offerSummary,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = readableTone(HeldPalette.Sage),
                                )
                            }
                            if (item.isVip) {
                                Icon(Icons.Filled.Star, contentDescription = "VIP", tint = HeldPalette.GoldVip, modifier = Modifier.size(16.dp))
                            }
                        }
                        Text(item.title, style = MaterialTheme.typography.titleMedium)
                        if (item.detail != item.title) {
                            Text(item.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item.code?.let { code ->
                                ActionPill(label = "Copy $code", icon = HeldIcons.CopyDoc, emphasized = true, tone = HeldPalette.Coral) {
                                    val cb = context.getSystemService(ClipboardManager::class.java)
                                    cb?.setPrimaryClip(ClipData.newPlainText("code", code))
                                    Toast.makeText(context, "Copied $code", Toast.LENGTH_SHORT).show()
                                }
                            }
                            if (item.title.contains("missed call", ignoreCase = true) || item.detail.contains("missed call", ignoreCase = true)) {
                                val phone = remember(item.title, item.detail) {
                                    ContentExtract.extract("${item.title}\n${item.detail}").phones.firstOrNull()
                                }
                                ActionPill(label = "Call", icon = Icons.Filled.Phone, emphasized = true, tone = HeldPalette.Sage) {
                                    val uri = if (phone != null) Uri.parse("tel:$phone") else Uri.parse("tel:")
                                    context.safeStart(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            }
                            ActionPill(label = "Open") {
                                vm.openNotification(context, item.id, item.sbnKey, item.packageName)
                            }
                        }
                    }
                }
            }
        }

        // 2. People Who Messaged You (with Inline Direct Reply!)
        if (briefing.people.isNotEmpty()) {
            item { SectionLabel("People Who Reached Out", "${briefing.people.size}") }
            items(briefing.people, key = { "p-${it.personName}-${it.packageName}" }) { person ->
                val canReply = remember(person.latestSbnKey) { ActiveIntentCache.replyAction(person.latestSbnKey) != null }
                var replyDraft by remember(person.latestSbnKey) { mutableStateOf("") }
                HeldCard(borderColor = if (person.isVip) HeldPalette.GoldVip.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            AppAvatar(person.packageName, person.personName, size = 32.dp)
                            Column(Modifier.weight(1f)) {
                                Text(person.personName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                Text("${person.appName} · ${person.messageCount} ${if (person.messageCount == 1) "message" else "messages"}", style = MaterialTheme.typography.labelSmall, color = readableTone(HeldPalette.Sky))
                            }
                            ActionPill("Open") {
                                vm.openNotification(context, person.latestNotificationId, person.latestSbnKey, person.packageName)
                            }
                        }
                        Text(person.latestBody, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (canReply) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = replyDraft,
                                    onValueChange = { replyDraft = it },
                                    placeholder = { Text("Reply to ${person.personName}…", style = MaterialTheme.typography.bodySmall) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    onClick = {
                                        if (vm.sendInlineReply(context, person.latestNotificationId, person.latestSbnKey, replyDraft)) {
                                            replyDraft = ""
                                            Toast.makeText(context, "Sent to ${person.personName}", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    enabled = replyDraft.isNotBlank(),
                                ) { Text("Send") }
                            }
                        }
                    }
                }
            }
        }

        // 3. Delivery Offers Summary
        if (briefing.delivery.offerCount > 0) {
            item {
                val d = briefing.delivery
                HeldCard(borderColor = HeldPalette.Sage.copy(alpha = 0.5f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Delivery Offers Recap", style = MaterialTheme.typography.titleMedium, color = readableTone(HeldPalette.Sage))
                        Text(
                            "${d.offerCount} ${if (d.offerCount == 1) "offer" else "offers"} · Avg $${"%.2f".format(d.averageOfferDollars)}" +
                                (d.averageDollarsPerMile?.let { " · Avg $${"%.2f".format(it)}/mi" }.orEmpty()) +
                                (d.bestOfferDollars?.let { " · Best $${"%.2f".format(it)}" }.orEmpty()),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        // 4. Bucketed Noise Summary
        if (briefing.noiseBuckets.isNotEmpty()) {
            item { SectionLabel("Bucketed Noise (Safe to Dismiss)", "${briefing.noiseCount}") }
            item {
                HeldCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            briefing.noiseBuckets.joinToString(" · ") { "${it.appName} (${it.count})" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ActionPill(
                            label = "Mark noise read & sweep shade",
                            icon = HeldIcons.SweepShade,
                            emphasized = true,
                            tone = HeldPalette.Coral,
                        ) {
                            vm.clearNoiseAndSweep(briefing.noiseIds) { swept ->
                                Toast.makeText(
                                    context,
                                    "Cleared ${briefing.noiseIds.size} noise rows ($swept swept from shade)",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    }
                }
            }
        }
    }
}
