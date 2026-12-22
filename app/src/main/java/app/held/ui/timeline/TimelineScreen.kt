package app.held.ui.timeline

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import app.held.data.capture.ActiveIntentCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.held.domain.model.DateRange
import app.held.domain.smart.BurstSummary
import app.held.ui.access.channelSettingsIntent
import app.held.ui.access.safeStart
import app.held.ui.components.ActionPill
import app.held.ui.components.AppAvatar
import app.held.ui.components.EmptyNote
import app.held.ui.components.HeldCard
import app.held.ui.components.HeldIcons
import app.held.ui.components.PriorityPill
import app.held.ui.components.TagChip
import app.held.ui.format.formatStamp
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.readableTone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(
    state: TimelineUi,
    vm: TimelineViewModel,
    onOpenBriefing: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var dismissedBursts by remember { mutableStateOf(setOf<String>()) }
    Column(modifier.fillMaxSize()) {
        FilterRow(state, vm)
        LensRow(state, vm, onOpenBriefing = onOpenBriefing, onSweep = {
            vm.sweepNoiseFromShade { swept ->
                Toast.makeText(
                    context,
                    if (swept > 0) "Swept $swept noisy alerts from shade" else "No noisy alerts in shade",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        })

        val topBurst = state.burstAlerts.firstOrNull { it.packageName !in dismissedBursts }
        if (topBurst != null) {
            HeldCard(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                borderColor = HeldPalette.Coral.copy(alpha = 0.65f),
                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
            ) {
                Row(
                    Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Spam burst: ${topBurst.appName} (${topBurst.countInWindow} in ${topBurst.windowMinutes}m)",
                            style = MaterialTheme.typography.titleSmall,
                            color = readableTone(HeldPalette.Coral),
                        )
                        Text(
                            "${topBurst.unopenedCount} unopened. Apply 30m cooldown & auto-sweep?",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ActionPill(label = "Quiet 30m", emphasized = true, tone = HeldPalette.Coral) {
                        vm.applyQuickCooldown(topBurst.packageName, 30)
                        dismissedBursts = dismissedBursts + topBurst.packageName
                        Toast.makeText(context, "${topBurst.appName} muted & set to 30m cooldown", Toast.LENGTH_SHORT).show()
                    }
                    androidx.compose.material3.IconButton(
                        onClick = { dismissedBursts = dismissedBursts + topBurst.packageName },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Dismiss burst warning",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (state.days.isEmpty()) {
            val hasFilter = state.packageName != null || state.tagId != null || state.lens != TimelineLens.ALL
            Column(Modifier.padding(horizontal = 20.dp)) {
                EmptyNote(
                    title = if (hasFilter) "No matching alerts" else "Nothing held yet",
                    body = if (hasFilter) {
                        "Try clearing the active filter or widening the time window."
                    } else {
                        "Clear the tray whenever you need to. Notified archives every notification locally, scores its priority, and catches what matters."
                    },
                )
                if (hasFilter) {
                    OutlinedButton(onClick = vm::clearFilters, modifier = Modifier.fillMaxWidth()) {
                        Text("Reset filters")
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.days.forEach { day ->
                    item(key = "day-${day.label}") {
                        DayHeaderRow(
                            label = day.label,
                            count = day.count,
                            unread = day.unreadCount,
                            onMarkDayReviewed = { vm.markAllReviewed(day.rows) },
                        )
                    }
                    val stacks = day.rows.groupBy { it.packageName }
                    stacks.forEach { (pkg, rows) ->
                        if (rows.size == 1) {
                            val single = rows.first()
                            item(key = "row-${single.id}") {
                                SwipeableNotificationCard(
                                    row = single,
                                    onOpen = { vm.select(single.id) },
                                    onReviewed = vm::markReviewed,
                                    onSnooze = vm::snoozeRow,
                                    onClearShade = vm::clearFromShade,
                                )
                            }
                        } else {
                            item(key = "stack-${day.label}-$pkg") {
                                AppStackCard(
                                    rows = rows,
                                    onOpen = { vm.select(it.id) },
                                    onReviewed = vm::markReviewed,
                                    onSnooze = vm::snoozeRow,
                                    onClearShade = vm::clearFromShade,
                                    onReviewAll = { vm.markAllReviewed(rows) },
                                    onSnoozeAll = { vm.snoozeAll(rows) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val selected = state.selected
    if (selected != null) {
        ModalBottomSheet(
            onDismissRequest = { vm.select(null) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            DetailSheet(
                row = selected,
                thread = state.selectedThread,
                options = state.tagOptions,
                onOpen = { vm.open(context, selected) },
                onReviewed = { vm.markReviewed(selected); vm.select(null) },
                onTodo = {
                    vm.makeTodo(selected)
                    Toast.makeText(context, "Added to Action Queue", Toast.LENGTH_SHORT).show()
                },
                onToggleTag = { vm.toggleTag(selected, it) },
                onToggleVip = {
                    vm.toggleVip(selected)
                    Toast.makeText(
                        context,
                        if (selected.isVip) "Removed from VIPs" else "Marked as VIP sender",
                        Toast.LENGTH_SHORT,
                    ).show()
                },
                onAutoSweep = {
                    vm.createAutoSweepRule(selected)
                    Toast.makeText(context, "Auto-sweep rule created for ${selected.appName}", Toast.LENGTH_SHORT).show()
                },
                onClearShade = {
                    vm.clearFromShade(selected)
                    Toast.makeText(context, "Cleared from shade", Toast.LENGTH_SHORT).show()
                },
                onSendReply = { reply -> vm.sendQuickReply(context, selected, reply) },
            )
        }
    }
}

@Composable
private fun DayHeaderRow(
    label: String,
    count: Int,
    unread: Int,
    onMarkDayReviewed: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.width(8.dp))
        Text(
            if (unread > 0) "$count · $unread new" else "$count",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (unread > 0) {
            TextButton(onClick = onMarkDayReviewed, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                Text("Mark day read", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun FilterRow(state: TimelineUi, vm: TimelineViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf(
            DateRange.TODAY to "Today",
            DateRange.WEEK to "7d",
            DateRange.MONTH to "30d",
            DateRange.ALL to "All time",
        ).forEach { (range, label) ->
            FilterChip(
                selected = state.range == range,
                onClick = { vm.setRange(range) },
                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
            )
        }
        MenuChip(
            label = state.apps.firstOrNull { it.first == state.packageName }?.second ?: "Apps",
            selected = state.packageName != null,
        ) { dismiss ->
            DropdownMenuItem(text = { Text("All apps") }, onClick = { vm.setPackage(null); dismiss() })
            state.apps.forEach { (pkg, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { vm.setPackage(pkg); dismiss() })
            }
        }
        MenuChip(
            label = state.tagOptions.firstOrNull { it.id == state.tagId }?.label ?: "Tags",
            selected = state.tagId != null,
        ) { dismiss ->
            DropdownMenuItem(text = { Text("All tags") }, onClick = { vm.setTag(null); dismiss() })
            state.tagOptions.forEach { tag ->
                DropdownMenuItem(text = { Text(tag.label) }, onClick = { vm.setTag(tag.id); dismiss() })
            }
        }
    }
}

@Composable
private fun LensRow(state: TimelineUi, vm: TimelineViewModel, onOpenBriefing: () -> Unit, onSweep: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionPill(
            label = "Catch-Up",
            icon = HeldIcons.Speaker,
            emphasized = true,
            tone = HeldPalette.Amber,
            onClick = onOpenBriefing,
        )
        TimelineLens.entries.forEach { option ->
            val active = state.lens == option
            ActionPill(
                label = if (option == TimelineLens.UNREAD && state.unreadCount > 0) "Unread (${state.unreadCount})" else option.label,
                emphasized = active,
                tone = when (option) {
                    TimelineLens.URGENT, TimelineLens.CODES -> HeldPalette.Coral
                    TimelineLens.VIP -> HeldPalette.GoldVip
                    TimelineLens.OFFERS -> HeldPalette.Sage
                    else -> HeldPalette.Amber
                },
                onClick = { vm.setLens(option) },
            )
        }
        ActionPill(
            label = "Sweep noise",
            icon = HeldIcons.SweepShade,
            onClick = onSweep,
        )
    }
}

@Composable
private fun MenuChip(label: String, selected: Boolean, content: @Composable (dismiss: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { open = true },
            label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            content { open = false }
        }
    }
}

@Composable
private fun AppStackCard(
    rows: List<RowUi>,
    onOpen: (RowUi) -> Unit,
    onReviewed: (RowUi) -> Unit,
    onSnooze: (RowUi) -> Unit,
    onClearShade: (RowUi) -> Unit,
    onReviewAll: () -> Unit,
    onSnoozeAll: () -> Unit,
) {
    val first = rows.first()
    var expanded by remember(first.packageName, rows.size) { mutableStateOf(rows.size <= 2) }
    val unread = rows.count { !it.reviewed }
    val burst = remember(rows) {
        if (!first.personName.isNullOrBlank()) {
            BurstSummary.summarize(first.personName, rows.map { it.body })
        } else {
            null
        }
    }
    val topPriority = rows.maxOf { it.priorityScore }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HeldCard(
            onClick = { expanded = !expanded },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppAvatar(first.packageName, first.appName, size = 32.dp)
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(first.appName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            PriorityPill(topPriority, rows.any { it.isVip })
                        }
                        Text(
                            if (unread > 0) "${rows.size} alerts · $unread unread · latest ${first.time}"
                            else "${rows.size} alerts · latest ${first.time}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (!expanded) {
                    Text(
                        burst ?: "${first.title}: ${first.body}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (unread > 0) {
                            ActionPill(label = "Review all (${rows.size})", icon = Icons.Filled.Check, emphasized = true, tone = HeldPalette.Sage, onClick = onReviewAll)
                        }
                        ActionPill(label = "Snooze stack 1h", icon = HeldIcons.ClockSnooze, onClick = onSnoozeAll)
                    }
                }
            }
        }
        if (expanded) {
            rows.forEach { row ->
                SwipeableNotificationCard(row, onOpen, onReviewed, onSnooze, onClearShade)
            }
        }
    }
}

@Suppress("DEPRECATION")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableNotificationCard(
    row: RowUi,
    onOpen: (RowUi) -> Unit,
    onReviewed: (RowUi) -> Unit,
    onSnooze: (RowUi) -> Unit,
    onClearShade: (RowUi) -> Unit,
) {
    val context = LocalContext.current
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.EndToStart -> {
                    onReviewed(row)
                    Toast.makeText(context, "Marked reviewed", Toast.LENGTH_SHORT).show()
                    false // Snap cleanly back so card doesn't ghost-vanish while still visible in All lens
                }
                SwipeToDismissBoxValue.StartToEnd -> {
                    onSnooze(row)
                    Toast.makeText(context, "Snoozed for 1 hour", Toast.LENGTH_SHORT).show()
                    false
                }
                else -> false
            }
        },
    )
    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            val isSnooze = dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd
            val bg = if (isSnooze) HeldPalette.Amber.copy(alpha = 0.22f) else HeldPalette.Sage.copy(alpha = 0.22f)
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.medium)
                    .background(bg)
                    .padding(horizontal = 18.dp),
                contentAlignment = if (isSnooze) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Text(
                    if (isSnooze) "Snooze 1h" else "Mark Reviewed",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSnooze) HeldPalette.Amber else HeldPalette.Sage,
                )
            }
        },
        content = {
            NotificationCard(
                row = row,
                onClick = { onOpen(row) },
                onClearShade = { onClearShade(row) },
            )
        },
    )
}

@Composable
private fun NotificationCard(
    row: RowUi,
    onClick: () -> Unit,
    onClearShade: () -> Unit,
) {
    val context = LocalContext.current
    val stripeColor = when {
        row.isVip -> HeldPalette.GoldVip
        row.priorityScore >= 75 -> HeldPalette.Coral
        row.priorityScore >= 50 -> HeldPalette.Amber
        row.reviewed -> MaterialTheme.colorScheme.outlineVariant
        else -> HeldPalette.Sage
    }
    val offerSummary = remember(row.extracted) { row.extracted.formattedOfferSummary() }
    val firstCode = row.extracted.codes.firstOrNull()
    val firstAddress = row.extracted.addresses.firstOrNull()
    val firstLink = row.extracted.links.firstOrNull()

    HeldCard(
        onClick = onClick,
        containerColor = if (row.reviewed) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            // Priority accent bar along left edge
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(stripeColor),
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Header row: App icon + App name + Live/Priority badge + Timestamp
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    AppAvatar(row.packageName, row.appName, size = 30.dp)
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                row.appName,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (row.ongoing) {
                                Text("LIVE", style = MaterialTheme.typography.labelSmall, color = readableTone(HeldPalette.Coral))
                            }
                            if (row.updates > 0) {
                                Text("×${row.updates + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                        }
                        Text(
                            row.time + (row.removedLabel?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PriorityPill(row.priorityScore, row.isVip)
                }

                // Title & Body
                Text(
                    row.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = if (row.reviewed) FontWeight.Medium else FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.body.isNotBlank() && row.body != row.title) {
                    Text(
                        row.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (row.hidden) readableTone(HeldPalette.Coral) else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Inline Smart Extractions + Tags row
                if (firstCode != null || offerSummary != null || firstAddress != null || firstLink != null || row.liveInShade) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (firstCode != null) {
                            ActionPill(
                                label = "Copy $firstCode",
                                icon = HeldIcons.CopyDoc,
                                emphasized = true,
                                tone = HeldPalette.Coral,
                                onClick = { copyText(context, "Code", firstCode) },
                            )
                        }
                        if (offerSummary != null) {
                            ActionPill(
                                label = offerSummary,
                                emphasized = true,
                                tone = HeldPalette.Sage,
                                onClick = onClick,
                            )
                        }
                        if (firstAddress != null) {
                            ActionPill(
                                label = "Maps",
                                icon = HeldIcons.MapPin,
                                onClick = { openMaps(context, firstAddress) },
                            )
                        }
                        if (firstLink != null) {
                            ActionPill(
                                label = "Open link",
                                onClick = { context.safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(firstLink)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                            )
                        }
                        if (row.liveInShade) {
                            ActionPill(
                                label = "Clear shade",
                                icon = HeldIcons.SweepShade,
                                onClick = onClearShade,
                            )
                        }
                    }
                }

                if (row.tags.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        row.tags.take(4).forEach { TagChip(it.label, it.color) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailSheet(
    row: RowUi,
    thread: List<ThreadEntryUi>,
    options: List<TagChipUi>,
    onOpen: () -> Unit,
    onReviewed: () -> Unit,
    onTodo: () -> Unit,
    onToggleTag: (String) -> Unit,
    onToggleVip: () -> Unit,
    onAutoSweep: () -> Unit,
    onClearShade: () -> Unit,
    onSendReply: (String) -> Boolean,
) {
    val context = LocalContext.current
    val replyAction = remember(row.sbnKey) { ActiveIntentCache.replyAction(row.sbnKey) }
    val liveActions = remember(row.sbnKey) { ActiveIntentCache.quickActions(row.sbnKey) }
    var replyDraft by remember(row.sbnKey) { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppAvatar(row.packageName, row.appName, size = 38.dp)
            Column(Modifier.weight(1f)) {
                Text(row.appName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(
                    buildString {
                        append(formatStamp(row.postedAt))
                        row.channel?.let { append(" · ").append(it) }
                        if (row.updates > 0) append(" · updated ${row.updates}×")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PriorityPill(row.priorityScore, row.isVip)
        }

        Text(row.title, style = MaterialTheme.typography.headlineSmall)
        Text(row.full, style = MaterialTheme.typography.bodyLarge)
        Text(
            "Priority ${row.priorityScore}/100 · ${row.priorityReason}" + (row.removedLabel?.let { " · $it" } ?: ""),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Native Android Direct-Reply inline bar (works without leaving Held!)
        if (replyAction != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = replyDraft,
                    onValueChange = { replyDraft = it },
                    placeholder = { Text("Reply via ${row.appName}…", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        if (onSendReply(replyDraft)) {
                            replyDraft = ""
                            Toast.makeText(context, "Reply sent", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Notification reply expired", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = replyDraft.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Send") }
            }
        }

        // Live notification action buttons (Mark as Read, Archive, Accept, etc.)
        if (liveActions.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                liveActions.forEach { act ->
                    ActionPill(label = act.title, emphasized = true, tone = HeldPalette.Sky) {
                        val fired = ActiveIntentCache.triggerAction(row.sbnKey, act.index)
                        Toast.makeText(context, if (fired) "${act.title} sent" else "Action expired", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        // Conversation Thread Context for named senders
        if (thread.size > 1 && row.personName != null) {
            HeldCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        "Recent thread with ${row.personName} (${thread.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = readableTone(HeldPalette.Sky),
                    )
                    thread.take(4).forEach { msg ->
                        Text(
                            "${msg.time} · ${msg.body}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Extracted intelligence quick actions
        val bits = row.extracted
        if (!bits.isEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                bits.codes.forEach { code ->
                    ActionPill(label = "Copy $code", icon = HeldIcons.CopyDoc, emphasized = true, tone = HeldPalette.Coral) {
                        copyText(context, "Code", code)
                    }
                }
                bits.formattedOfferSummary()?.let { offer ->
                    ActionPill(label = offer, emphasized = true, tone = HeldPalette.Sage) {}
                }
                bits.addresses.forEach { addr ->
                    ActionPill(label = addr, icon = HeldIcons.MapPin) { openMaps(context, addr) }
                }
                bits.phones.forEach { ph ->
                    ActionPill(label = "Call $ph") {
                        context.safeStart(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$ph")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                bits.trackingNumbers.forEach { tr ->
                    ActionPill(label = "Track $tr", icon = HeldIcons.CopyDoc) { copyText(context, "Tracking", tr) }
                }
                bits.links.forEach { url ->
                    ActionPill(label = "Open link") {
                        context.safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }

        // Smart Controls Row
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ActionPill(
                label = if (row.isVip) "VIP Active" else "Mark VIP",
                icon = Icons.Filled.Star,
                emphasized = row.isVip,
                tone = HeldPalette.GoldVip,
                onClick = onToggleVip,
            )
            ActionPill(
                label = "Channel settings",
                onClick = { context.safeStart(context.channelSettingsIntent(row.packageName, row.channelId)) },
            )
            ActionPill(
                label = "Auto-sweep app",
                icon = HeldIcons.SweepShade,
                onClick = onAutoSweep,
            )
            ActionPill(
                label = "Share",
                icon = Icons.Filled.Share,
                onClick = {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "${row.appName}: ${row.title}")
                        putExtra(Intent.EXTRA_TEXT, "${row.appName} (${formatStamp(row.postedAt)})\n${row.title}\n${row.full}")
                    }
                    context.startActivity(Intent.createChooser(share, "Share alert"))
                },
            )
        }

        Text("Tags", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { option ->
                val on = row.tags.any { it.id == option.id }
                FilterChip(selected = on, onClick = { onToggleTag(option.id) }, label = { Text(option.label) })
            }
        }

        Spacer(Modifier.height(2.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onOpen, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                Text("Open app")
            }
            OutlinedButton(onClick = onTodo, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                Text("Add To-do")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onReviewed) { Text("Mark reviewed") }
            if (row.liveInShade) {
                TextButton(onClick = onClearShade) { Text("Clear from shade") }
            }
        }
    }
}

private fun copyText(context: Context, label: String, value: String) {
    val cb = context.getSystemService(ClipboardManager::class.java)
    cb?.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "Copied $value", Toast.LENGTH_SHORT).show()
}

private fun openMaps(context: Context, address: String) {
    val uri = Uri.parse("geo:0,0?q=${Uri.encode(address)}")
    context.safeStart(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
