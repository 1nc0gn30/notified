package app.held.ui.todo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.held.data.db.TodoWithSource
import app.held.domain.extract.ContentExtract
import app.held.domain.extract.ExtractedBits
import app.held.domain.model.TodoKind
import app.held.domain.model.TodoStatus
import app.held.domain.time.TimeBuckets
import app.held.graph.AppGraph
import app.held.service.ListenerConnection
import app.held.ui.access.safeStart
import app.held.ui.components.ActionPill
import app.held.ui.components.AppAvatar
import app.held.ui.components.EmptyNote
import app.held.ui.components.HeldCard
import app.held.ui.components.HeldIcons
import app.held.ui.components.SectionLabel
import app.held.ui.format.formatStamp
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.readableTone
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

enum class TodoFilter(val label: String) {
    OPEN("Active"),
    URGENT("Urgent & Codes"),
    SNOOZED("Snoozed"),
    DONE("Done"),
}

data class TodoUi(
    val id: Long,
    val notificationId: Long?,
    val packageName: String?,
    val appName: String?,
    val sbnKey: String?,
    val liveInShade: Boolean,
    val title: String,
    val detail: String,
    val kindEnum: TodoKind,
    val kindLabel: String,
    val status: TodoStatus,
    val pinned: Boolean,
    val expiresLabel: String?,
    val expired: Boolean,
    val snoozeLabel: String?,
    val extracted: ExtractedBits,
)

data class TodoListUi(
    val pinned: List<TodoUi> = emptyList(),
    val open: List<TodoUi> = emptyList(),
    val snoozed: List<TodoUi> = emptyList(),
    val done: List<TodoUi> = emptyList(),
    val expiredOtpCount: Int = 0,
)

class TodoViewModel(private val graph: AppGraph) : ViewModel() {
    private val zone = ZoneId.systemDefault()

    val state = graph.todos.observeWithSource().map { items ->
        val now = System.currentTimeMillis()
        val ui = items.map { it.toUi(now) }
        val openList = ui.filter { it.status == TodoStatus.OPEN && !it.pinned }
        TodoListUi(
            pinned = ui.filter { it.pinned && it.status != TodoStatus.DONE },
            open = openList,
            snoozed = ui.filter { it.status == TodoStatus.SNOOZED && !it.pinned },
            done = ui.filter { it.status == TodoStatus.DONE }.take(30),
            expiredOtpCount = ui.count { it.kindEnum == TodoKind.OTP && it.expired && it.status == TodoStatus.OPEN },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodoListUi())

    fun done(id: Long) = viewModelScope.launch { graph.todos.markDone(id) }
    fun reopen(id: Long) = viewModelScope.launch { graph.todos.reopen(id) }
    fun pin(id: Long, pinned: Boolean) = viewModelScope.launch { graph.todos.setPinned(id, pinned) }
    fun snooze(id: Long, until: Long) = viewModelScope.launch { graph.todos.snooze(id, until) }
    fun expireOldOtps() = viewModelScope.launch { graph.todos.expireOldOtps(System.currentTimeMillis()) }
    fun clearDone() = viewModelScope.launch { graph.todos.clearDone() }
    fun addManual(title: String, detail: String) = viewModelScope.launch {
        val clean = title.trim()
        if (clean.isNotEmpty()) {
            graph.todos.addManual(null, clean, detail.trim(), System.currentTimeMillis())
        }
    }

    fun snoozePresets(now: Long = System.currentTimeMillis()): List<Pair<String, Long>> = listOf(
        "15 min" to now + 15 * 60_000,
        "1 hour" to now + 60 * 60_000,
        "3 hours" to now + 3 * 60 * 60_000,
        "Tomorrow 8 AM" to TimeBuckets.tomorrowMorning(now, zone),
    )

    fun openSource(context: android.content.Context, item: TodoUi) {
        val key = item.sbnKey
        val pkg = item.packageName
        if (key != null && pkg != null) {
            ActiveIntentCache.open(context, key, pkg)
        }
        item.notificationId?.let { nid ->
            viewModelScope.launch { graph.notifications.markOpened(nid, System.currentTimeMillis()) }
        }
    }

    fun clearFromShade(item: TodoUi) {
        item.sbnKey?.let { ListenerConnection.cancelNotification(it) }
    }

    private fun TodoWithSource.toUi(now: Long): TodoUi {
        val status = runCatching { TodoStatus.valueOf(this.status) }.getOrDefault(TodoStatus.OPEN)
        val kindEnum = runCatching { TodoKind.valueOf(kind) }.getOrDefault(TodoKind.ACTION)
        val expired = expiresAt != null && expiresAt < now
        val extracted = ContentExtract.extract("$title\n$detail")
        return TodoUi(
            id = id,
            notificationId = notificationId,
            packageName = packageName,
            appName = appName,
            sbnKey = sbnKey,
            liveInShade = liveInShade,
            title = title,
            detail = detail,
            kindEnum = kindEnum,
            kindLabel = kindEnum.pretty(),
            status = status,
            pinned = pinned,
            expiresLabel = expiresAt?.let { if (expired) "Expired ${formatStamp(it)}" else "Valid until ${formatStamp(it)}" },
            expired = expired,
            snoozeLabel = snoozeUntil?.let { "Returns ${formatStamp(it)}" },
            extracted = extracted,
        )
    }

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { TodoViewModel(graph) }
        }
    }
}

private fun TodoKind.pretty(): String = when (this) {
    TodoKind.QUESTION -> "Question"
    TodoKind.REMINDER -> "Reminder"
    TodoKind.CALENDAR -> "Calendar"
    TodoKind.DELIVERY -> "Delivery"
    TodoKind.MISSED_CALL -> "Missed call"
    TodoKind.OTP -> "Security Code"
    TodoKind.ACTION -> "Action Required"
}

@Composable
fun TodoScreen(
    state: TodoListUi,
    vm: TodoViewModel,
    onOpenAi: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var filter by remember { mutableStateOf(TodoFilter.OPEN) }
    var showAdd by remember { mutableStateOf(false) }
    var draftTitle by remember { mutableStateOf("") }
    var draftDetail by remember { mutableStateOf("") }

    Column(modifier.fillMaxSize()) {
        // Row 1: Queue view tabs (fit edge-to-edge without awkward right-edge clipping)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TodoFilter.entries.forEach { tab ->
                val count = when (tab) {
                    TodoFilter.OPEN -> state.pinned.size + state.open.size
                    TodoFilter.URGENT -> (state.pinned + state.open).count {
                        it.kindEnum == TodoKind.OTP || it.kindEnum == TodoKind.MISSED_CALL || it.pinned
                    }
                    TodoFilter.SNOOZED -> state.snoozed.size
                    TodoFilter.DONE -> state.done.size
                }
                val shortLabel = when (tab) {
                    TodoFilter.URGENT -> "Urgent"
                    else -> tab.label
                }
                ActionPill(
                    label = if (count > 0) "$shortLabel ($count)" else shortLabel,
                    emphasized = filter == tab,
                    tone = if (tab == TodoFilter.URGENT) HeldPalette.Coral else HeldPalette.Amber,
                    onClick = { filter = tab },
                )
            }
        }

        // Row 2: Always-visible utility actions (+ New Task, AI Handle, Clear expired)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionPill(
                label = "AI Handle",
                icon = HeldIcons.AiSpark,
                emphasized = true,
                tone = HeldPalette.Amber,
                onClick = onOpenAi,
            )
            ActionPill(
                label = "New Task",
                icon = Icons.Filled.Add,
                onClick = { showAdd = true },
            )
            if (state.expiredOtpCount > 0) {
                ActionPill(
                    label = "Clear ${state.expiredOtpCount} expired",
                    icon = HeldIcons.SweepShade,
                    tone = HeldPalette.Coral,
                    onClick = vm::expireOldOtps,
                )
            }
        }

        val visiblePinned = when (filter) {
            TodoFilter.OPEN -> state.pinned
            TodoFilter.URGENT -> state.pinned
            else -> emptyList()
        }
        val visibleMain = when (filter) {
            TodoFilter.OPEN -> state.open
            TodoFilter.URGENT -> state.open.filter {
                it.kindEnum == TodoKind.OTP || it.kindEnum == TodoKind.MISSED_CALL || it.extracted.urgencyScore >= 40
            }
            TodoFilter.SNOOZED -> state.snoozed
            TodoFilter.DONE -> state.done
        }

        if (visiblePinned.isEmpty() && visibleMain.isEmpty()) {
            EmptyNote(
                title = when (filter) {
                    TodoFilter.DONE -> "No completed items yet"
                    TodoFilter.SNOOZED -> "Nothing snoozed"
                    else -> "Action queue is clear"
                },
                body = "Questions, security codes, delivery offers, missed calls, and reminders surface here automatically so you can clear your tray guilt-free.",
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (visiblePinned.isNotEmpty()) {
                    item { SectionLabel("Pinned", "${visiblePinned.size}") }
                    items(visiblePinned, key = { "p${it.id}" }) { TodoCard(it, vm) }
                }
                if (visibleMain.isNotEmpty()) {
                    val heading = when (filter) {
                        TodoFilter.OPEN -> "Waiting now"
                        TodoFilter.URGENT -> "Urgent & Security"
                        TodoFilter.SNOOZED -> "Snoozed"
                        TodoFilter.DONE -> "Completed"
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { SectionLabel(heading, "${visibleMain.size}") }
                            if (filter == TodoFilter.DONE) {
                                TextButton(onClick = vm::clearDone) { Text("Clear done") }
                            }
                        }
                    }
                    items(visibleMain, key = { "m${it.id}" }) { TodoCard(it, vm) }
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("New Action Item") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        label = { Text("What needs doing?") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = draftDetail,
                        onValueChange = { draftDetail = it },
                        label = { Text("Notes (optional)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.addManual(draftTitle, draftDetail)
                    draftTitle = ""
                    draftDetail = ""
                    showAdd = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodoCard(item: TodoUi, vm: TodoViewModel) {
    var snoozeMenu by remember(item.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val kindColor = when (item.kindEnum) {
        TodoKind.OTP, TodoKind.MISSED_CALL -> HeldPalette.Coral
        TodoKind.DELIVERY -> HeldPalette.Sage
        TodoKind.QUESTION -> HeldPalette.Sky
        TodoKind.CALENDAR -> HeldPalette.Teal
        else -> HeldPalette.Amber
    }
    val code = item.extracted.codes.firstOrNull()
    val offer = remember(item.extracted) { item.extracted.formattedOfferSummary() }
    val address = item.extracted.addresses.firstOrNull()
    val phone = item.extracted.phones.firstOrNull()

    HeldCard(
        borderColor = if (item.pinned) HeldPalette.Amber.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (item.packageName != null && item.appName != null) {
                    AppAvatar(item.packageName, item.appName, size = 24.dp)
                }
                Text(
                    item.kindLabel.uppercase(),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(kindColor.copy(alpha = 0.16f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = readableTone(kindColor),
                )
                if (!item.appName.isNullOrBlank()) {
                    val displayApp = when {
                        item.appName.equals("DoorDash Driver", ignoreCase = true) -> "Dasher"
                        else -> item.appName
                    }
                    Text(
                        displayApp,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (offer != null) {
                    Text(
                        offer,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = readableTone(HeldPalette.Sage),
                        maxLines = 1,
                    )
                }
                if (item.pinned) {
                    Icon(Icons.Filled.Star, contentDescription = "Pinned", tint = HeldPalette.GoldVip, modifier = Modifier.size(16.dp))
                }
            }

            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)

            if (item.detail.isNotBlank() && !item.detail.equals(item.title, ignoreCase = true)) {
                Text(
                    item.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            item.expiresLabel?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = readableTone(if (item.expired) HeldPalette.Coral else HeldPalette.Amber),
                )
            }
            item.snoozeLabel?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = readableTone(HeldPalette.Sky))
            }

            // Wrapping FlowRow action bar so buttons never clip off the right edge of cards
            if (item.status != TodoStatus.DONE) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (code != null && !item.expired) {
                        ActionPill(
                            label = "Copy $code",
                            icon = HeldIcons.CopyDoc,
                            emphasized = true,
                            tone = HeldPalette.Coral,
                            onClick = {
                                val cb = context.getSystemService(ClipboardManager::class.java)
                                cb?.setPrimaryClip(ClipData.newPlainText("code", code))
                                Toast.makeText(context, "Copied $code", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                    ActionPill(
                        label = "Done",
                        icon = Icons.Filled.Check,
                        emphasized = code == null || item.expired,
                        tone = HeldPalette.Sage,
                        onClick = { vm.done(item.id) },
                    )
                    if (item.packageName != null && item.sbnKey != null) {
                        ActionPill(
                            label = "Open",
                            onClick = { vm.openSource(context, item) },
                        )
                    }
                    if (item.liveInShade) {
                        ActionPill(
                            label = "Clear",
                            icon = HeldIcons.SweepShade,
                            onClick = { vm.clearFromShade(item) },
                        )
                    }
                    if (item.kindEnum == TodoKind.MISSED_CALL) {
                        ActionPill(
                            label = "Call",
                            icon = Icons.Filled.Phone,
                            onClick = {
                                val uri = if (phone != null) Uri.parse("tel:$phone") else Uri.parse("tel:")
                                context.safeStart(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            },
                        )
                    }
                    if (address != null) {
                        ActionPill(
                            label = "Maps",
                            icon = HeldIcons.MapPin,
                            onClick = {
                                context.safeStart(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(address)}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            },
                        )
                    }
                    Box {
                        ActionPill(
                            label = "Snooze",
                            icon = HeldIcons.ClockSnooze,
                            onClick = { snoozeMenu = true },
                        )
                        DropdownMenu(expanded = snoozeMenu, onDismissRequest = { snoozeMenu = false }) {
                            vm.snoozePresets().forEach { (label, until) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = { snoozeMenu = false; vm.snooze(item.id, until) },
                                )
                            }
                        }
                    }
                    ActionPill(
                        label = if (item.pinned) "Unpin" else "Pin",
                        icon = Icons.Filled.Star,
                        emphasized = item.pinned,
                        tone = HeldPalette.GoldVip,
                        onClick = { vm.pin(item.id, !item.pinned) },
                    )
                    if (item.kindEnum != TodoKind.OTP) {
                        ActionPill(
                            label = "Calendar",
                            icon = Icons.Filled.DateRange,
                            onClick = {
                                val startMs = ContentExtract.parseCalendarTimeMillis(
                                    "${item.title}\n${item.detail}",
                                    System.currentTimeMillis(),
                                )
                                val insert = Intent(Intent.ACTION_INSERT).apply {
                                    data = CalendarContract.Events.CONTENT_URI
                                    putExtra(CalendarContract.Events.TITLE, item.title)
                                    putExtra(CalendarContract.Events.DESCRIPTION, item.detail)
                                    address?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
                                    if (startMs != null) {
                                        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
                                        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMs + 60 * 60_000L)
                                    }
                                }
                                context.safeStart(insert)
                            },
                        )
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionPill(label = "Reopen", onClick = { vm.reopen(item.id) })
                }
            }
        }
    }
}
