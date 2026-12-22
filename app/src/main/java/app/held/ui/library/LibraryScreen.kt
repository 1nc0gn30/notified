package app.held.ui.library

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.held.data.db.AppControlEntity
import app.held.data.db.AppDefaultTagEntity
import app.held.data.db.AppTotal
import app.held.data.db.NotificationEntity
import app.held.data.db.SmartRuleEntity
import app.held.data.db.TagEntity
import app.held.data.db.TagRuleEntity
import app.held.data.db.VipContactEntity
import app.held.domain.smart.SmartAction
import app.held.domain.smart.SmartRuleEngine
import app.held.graph.AppGraph
import app.held.ui.access.appNotificationSettingsIntent
import app.held.ui.access.safeStart
import app.held.ui.components.ActionPill
import app.held.ui.components.AppAvatar
import app.held.ui.components.EmptyNote
import app.held.ui.components.HeldCard
import app.held.ui.components.HeldIcons
import app.held.ui.components.SectionLabel
import app.held.ui.components.TagChip
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.readableTone
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

data class LibraryUi(
    val tags: List<TagEntity> = emptyList(),
    val rules: List<TagRuleEntity> = emptyList(),
    val apps: List<AppTotal> = emptyList(),
    val defaults: List<AppDefaultTagEntity> = emptyList(),
    val smartRules: List<SmartRuleEntity> = emptyList(),
    val vips: List<VipContactEntity> = emptyList(),
    val appControls: List<AppControlEntity> = emptyList(),
    val previewPool: List<NotificationEntity> = emptyList(),
)

class LibraryViewModel(private val graph: AppGraph) : ViewModel() {
    private val base = combine(
        graph.tags.observeTags(),
        graph.tags.observeRules(),
        graph.notifications.observeApps(),
        graph.tags.observeDefaults(),
    ) { tags, rules, apps, defaults ->
        Quad(tags, rules, apps, defaults)
    }

    val state = combine(
        base,
        graph.db.smartRules().observe(),
        graph.db.vips().observe(),
        graph.db.appControls().observe(),
    ) { b, smartRules, vips, controls ->
        val pool = graph.db.notifications().recentForPreview(250)
        LibraryUi(
            tags = b.tags,
            rules = b.rules,
            apps = b.apps,
            defaults = b.defaults,
            smartRules = smartRules,
            vips = vips,
            appControls = controls,
            previewPool = pool,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUi())

    fun addTag(label: String) = viewModelScope.launch { graph.tags.addTag(label) }
    fun rename(id: String, label: String) = viewModelScope.launch { graph.tags.rename(id, label) }
    fun deleteTag(id: String) = viewModelScope.launch { graph.tags.deleteCustomTag(id) }
    fun addRule(tagId: String, field: String, pattern: String) = viewModelScope.launch {
        graph.tags.addRule(tagId, field, pattern)
    }
    fun setRule(id: String, enabled: Boolean) = viewModelScope.launch { graph.tags.setRuleEnabled(id, enabled) }
    fun deleteRule(id: String) = viewModelScope.launch { graph.tags.deleteCustomRule(id) }
    fun setDefaults(packageName: String, tagIds: List<String>) = viewModelScope.launch {
        graph.tags.setAppDefaults(packageName, tagIds)
    }

    fun saveSmartRule(
        name: String,
        pkg: String?,
        channel: String?,
        keyword: String?,
        regex: Boolean,
        tagId: String?,
        action: SmartAction,
        quietOnly: Boolean,
        drivingOnly: Boolean,
        cooldownMinutes: Int,
    ) = viewModelScope.launch {
        val cleanName = name.trim().ifBlank { "${action.pretty()} rule" }
        graph.db.smartRules().upsert(
            SmartRuleEntity(
                id = "smart:${UUID.randomUUID()}",
                name = cleanName,
                enabled = true,
                packagePattern = pkg?.trim()?.ifBlank { null },
                channelPattern = channel?.trim()?.ifBlank { null },
                keywordPattern = keyword?.trim()?.ifBlank { null },
                regexMode = regex,
                tagId = tagId,
                action = action.name,
                quietHoursOnly = quietOnly,
                drivingOnly = drivingOnly,
                cooldownMinutes = cooldownMinutes.coerceAtLeast(0),
                hitCount = 0,
                lastHitAt = null,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    fun setSmartRuleEnabled(id: String, enabled: Boolean) = viewModelScope.launch {
        graph.db.smartRules().setEnabled(id, enabled)
    }

    fun deleteSmartRule(id: String) = viewModelScope.launch {
        graph.db.smartRules().delete(id)
    }

    fun saveAppControl(control: AppControlEntity) = viewModelScope.launch {
        graph.db.appControls().upsert(control)
    }

    fun addVip(name: String, breakFocus: Boolean, autoPin: Boolean) = viewModelScope.launch {
        val clean = name.trim()
        if (clean.isEmpty()) return@launch
        graph.db.vips().upsert(
            VipContactEntity(
                id = clean.lowercase(),
                displayName = clean,
                packageName = null,
                breakFocus = breakFocus,
                autoPin = autoPin,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    fun deleteVip(id: String) = viewModelScope.launch {
        graph.db.vips().delete(id)
    }

    private data class Quad(
        val tags: List<TagEntity>,
        val rules: List<TagRuleEntity>,
        val apps: List<AppTotal>,
        val defaults: List<AppDefaultTagEntity>,
    )

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { LibraryViewModel(graph) }
        }
    }
}

@Composable
fun LibraryScreen(
    state: LibraryUi,
    vm: LibraryViewModel,
    onOpenAi: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableIntStateOf(0) }
    var showNewSmartRule by remember { mutableStateOf(false) }
    var showTagDialog by remember { mutableStateOf(false) }
    var showVipDialog by remember { mutableStateOf(false) }
    var newTag by remember { mutableStateOf("") }
    var newVip by remember { mutableStateOf("") }

    Column(modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Smart Rules") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Apps") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Tags & VIP") })
        }

        when (tab) {
            0 -> SmartRulesTab(
                rules = state.smartRules,
                vm = vm,
                onNewRule = { showNewSmartRule = true },
                onOpenAi = onOpenAi,
            )
            1 -> AppsTab(state, vm)
            else -> TagsAndVipTab(
                state = state,
                vm = vm,
                onAddTag = { showTagDialog = true },
                onAddVip = { showVipDialog = true },
            )
        }
    }

    if (showNewSmartRule) {
        NewSmartRuleDialog(
            tags = state.tags,
            previewPool = state.previewPool,
            onDismiss = { showNewSmartRule = false },
            onSave = { name, pkg, ch, kw, regex, tagId, action, quietOnly, drivingOnly ->
                vm.saveSmartRule(name, pkg, ch, kw, regex, tagId, action, quietOnly, drivingOnly, 0)
                showNewSmartRule = false
            },
        )
    }

    if (showTagDialog) {
        AlertDialog(
            onDismissRequest = { showTagDialog = false },
            title = { Text("New Tag") },
            text = {
                OutlinedTextField(value = newTag, onValueChange = { newTag = it }, label = { Text("Tag name") }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newTag.isNotBlank()) vm.addTag(newTag)
                    newTag = ""
                    showTagDialog = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showTagDialog = false }) { Text("Cancel") } },
        )
    }

    if (showVipDialog) {
        AlertDialog(
            onDismissRequest = { showVipDialog = false },
            title = { Text("Add VIP Contact") },
            text = {
                OutlinedTextField(
                    value = newVip,
                    onValueChange = { newVip = it },
                    label = { Text("Sender or contact name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newVip.isNotBlank()) vm.addVip(newVip, breakFocus = true, autoPin = true)
                    newVip = ""
                    showVipDialog = false
                }) { Text("Save VIP") }
            },
            dismissButton = { TextButton(onClick = { showVipDialog = false }) { Text("Cancel") } },
        )
    }
}

private data class StarterRuleTemplate(
    val title: String,
    val conditionLabel: String,
    val actionLabel: String,
    val tone: androidx.compose.ui.graphics.Color,
    val ruleName: String,
    val pkg: String?,
    val channel: String?,
    val keyword: String?,
    val regex: Boolean,
    val tagId: String?,
    val action: SmartAction,
    val quietOnly: Boolean,
    val drivingOnly: Boolean,
    val cooldownMinutes: Int,
)

@Composable
private fun SmartRulesTab(
    rules: List<SmartRuleEntity>,
    vm: LibraryViewModel,
    onNewRule: () -> Unit,
    onOpenAi: () -> Unit,
) {
    val context = LocalContext.current
    val existingNames = remember(rules) { rules.map { it.name.lowercase() }.toSet() }
    val templates = remember {
        listOf(
            StarterRuleTemplate(
                title = "Auto-sweep % off promos",
                conditionLabel = "IF text contains \"% off\" or promo channel",
                actionLabel = "Clear from shade (still archived)",
                tone = HeldPalette.Coral,
                ruleName = "Auto-sweep % off promos",
                pkg = null, channel = "promo", keyword = "% off", regex = false,
                tagId = "promotions", action = SmartAction.AUTO_DISMISS_SHADE,
                quietOnly = false, drivingOnly = false, cooldownMinutes = 0,
            ),
            StarterRuleTemplate(
                title = "Pin high-pay delivery offers (\$10+)",
                conditionLabel = "IF DoorDash matches \$10+",
                actionLabel = "Pin to top of Action Queue",
                tone = HeldPalette.Sage,
                ruleName = "Pin high-pay offers (\$10+)",
                pkg = "doordash", channel = null, keyword = """\$\d{2,}""", regex = true,
                tagId = "delivery", action = SmartAction.PIN_TODO,
                quietOnly = false, drivingOnly = false, cooldownMinutes = 0,
            ),
            StarterRuleTemplate(
                title = "Snooze social alerts during Shift",
                conditionLabel = "IF Instagram while Shift Mode is ON",
                actionLabel = "Auto-snooze 1 hour",
                tone = HeldPalette.Sky,
                ruleName = "Auto-snooze Instagram while driving",
                pkg = "instagram", channel = null, keyword = null, regex = false,
                tagId = "social", action = SmartAction.AUTO_SNOOZE_1H,
                quietOnly = false, drivingOnly = true, cooldownMinutes = 15,
            ),
            StarterRuleTemplate(
                title = "Sweep night promos during Quiet Hours",
                conditionLabel = "IF promo alerts arrive overnight",
                actionLabel = "Clear from shade quietly",
                tone = HeldPalette.Lavender,
                ruleName = "Sweep overnight promos",
                pkg = null, channel = "promo", keyword = null, regex = false,
                tagId = "promotions", action = SmartAction.AUTO_DISMISS_SHADE,
                quietOnly = true, drivingOnly = false, cooldownMinutes = 0,
            ),
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ActionPill(
                    label = "New Rule",
                    icon = Icons.Filled.Add,
                    emphasized = true,
                    tone = HeldPalette.Amber,
                    onClick = onNewRule,
                )
                ActionPill(
                    label = "Build with Notified AI",
                    icon = HeldIcons.AiSpark,
                    tone = HeldPalette.Sage,
                    onClick = onOpenAi,
                )
            }
        }
        if (rules.isNotEmpty()) {
            item { SectionLabel("Active Automations", "${rules.count { it.enabled }}/${rules.size}") }
            items(rules, key = { it.id }) { rule ->
                val action = runCatching { SmartAction.valueOf(rule.action) }.getOrDefault(SmartAction.TAG)
                HeldCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(rule.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${action.pretty()} · ${rule.hitCount} ${if (rule.hitCount == 1) "hit" else "hits"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = readableTone(HeldPalette.Amber),
                                )
                            }
                            Switch(checked = rule.enabled, onCheckedChange = { vm.setSmartRuleEnabled(rule.id, it) })
                            IconButton(onClick = { vm.deleteSmartRule(rule.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                        val conditions = listOfNotNull(
                            rule.packagePattern?.let { "app:$it" },
                            rule.channelPattern?.let { "channel:$it" },
                            rule.keywordPattern?.let { if (rule.regexMode) "regex:/$it/" else "text:\"$it\"" },
                            if (rule.quietHoursOnly) "quiet hours" else null,
                            if (rule.drivingOnly) "shift mode" else null,
                        )
                        if (conditions.isNotEmpty()) {
                            Text(
                                "IF ${conditions.joinToString(" AND ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        item {
            SectionLabel(
                if (rules.isEmpty()) "Starter Automations" else "Add a Starter Rule",
                "1-tap enable",
            )
        }
        items(templates, key = { it.ruleName }) { tpl ->
            val added = tpl.ruleName.lowercase() in existingNames
            HeldCard(borderColor = tpl.tone.copy(alpha = if (added) 0.25f else 0.45f)) {
                Row(
                    Modifier.padding(13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(tpl.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            tpl.conditionLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "THEN ${tpl.actionLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = readableTone(tpl.tone),
                        )
                    }
                    ActionPill(
                        label = if (added) "Active" else "Enable",
                        icon = if (added) null else Icons.Filled.Add,
                        emphasized = !added,
                        tone = tpl.tone,
                        onClick = {
                            if (!added) {
                                vm.saveSmartRule(
                                    tpl.ruleName, tpl.pkg, tpl.channel, tpl.keyword,
                                    tpl.regex, tpl.tagId, tpl.action,
                                    tpl.quietOnly, tpl.drivingOnly, tpl.cooldownMinutes,
                                )
                                Toast.makeText(context, "Enabled \"${tpl.title}\"", Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppsTab(state: LibraryUi, vm: LibraryViewModel) {
    if (state.apps.isEmpty()) {
        EmptyNote(
            "No apps captured yet",
            "Apps appear here as soon as Notified captures their notifications. Configure per-app default tags, cooldowns, auto-shade sweep, and priority bias.",
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        return
    }
    val controlsByPkg = state.appControls.associateBy { it.packageName }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SectionLabel("Captured Apps", "${state.apps.size}")
                Text(
                    "Tap any app to configure auto-sweep, alert cooldowns, HUD visibility, or priority bias.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(state.apps, key = { it.packageName }) { app ->
            AppControlRow(app, state, controlsByPkg[app.packageName], vm)
        }
    }
}

@Composable
private fun AppControlRow(
    app: AppTotal,
    state: LibraryUi,
    control: AppControlEntity?,
    vm: LibraryViewModel,
) {
    val context = LocalContext.current
    var open by remember(app.packageName) { mutableStateOf(false) }
    val selected = state.defaults.filter { it.packageName == app.packageName }.map { it.tagId }.toSet()

    HeldCard(onClick = { open = true }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppAvatar(app.packageName, app.appName, size = 34.dp)
                Column(Modifier.weight(1f)) {
                    Text(app.appName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val flags = listOfNotNull(
                        control?.takeIf { it.autoClearShade }?.let { "Auto-sweep" },
                        control?.takeIf { it.cooldownMinutes > 0 }?.let { "${it.cooldownMinutes}m cooldown" },
                        control?.takeIf { it.mutedInBubble }?.let { "Hidden in HUD" },
                        control?.takeIf { it.priorityBias != 0 }?.let { "Bias ${if (it.priorityBias > 0) "+" else ""}${it.priorityBias}" },
                    )
                    Text(
                        if (flags.isNotEmpty()) flags.joinToString(" · ") else app.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${app.total}", style = MaterialTheme.typography.titleMedium, color = readableTone(HeldPalette.Amber))
                    Text(if (app.total == 1) "alert" else "alerts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            if (selected.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.tags.filter { it.id in selected }.forEach { TagChip(it.label, it.color) }
                }
            }
        }
    }

    if (open) {
        val draftTags: SnapshotStateList<String> = remember(app.packageName, open) { selected.toMutableStateList() }
        var autoClear by remember(open) { mutableStateOf(control?.autoClearShade ?: false) }
        var mutedBubble by remember(open) { mutableStateOf(control?.mutedInBubble ?: false) }
        var cooldown by remember(open) { mutableFloatStateOf((control?.cooldownMinutes ?: 0).toFloat()) }
        var bias by remember(open) { mutableFloatStateOf((control?.priorityBias ?: 0).toFloat()) }

        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(app.appName) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Auto-sweep from shade", style = MaterialTheme.typography.titleSmall)
                            Text("Archive in Notified, dismiss from tray", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = autoClear, onCheckedChange = { autoClear = it })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Hide in Floating HUD", style = MaterialTheme.typography.titleSmall)
                            Text("Keep in Timeline, omit from bubble", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = mutedBubble, onCheckedChange = { mutedBubble = it })
                    }
                    Column {
                        Text("Priority bias: ${bias.roundToInt()}", style = MaterialTheme.typography.labelMedium)
                        @Suppress("DEPRECATION")
                        Slider(value = bias, onValueChange = { bias = it }, valueRange = -30f..30f, steps = 5)
                    }
                    Column {
                        Text("Alert cooldown: ${cooldown.roundToInt()} min", style = MaterialTheme.typography.labelMedium)
                        @Suppress("DEPRECATION")
                        Slider(value = cooldown, onValueChange = { cooldown = it }, valueRange = 0f..60f, steps = 5)
                    }
                    Text("Default tags", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.tags.forEach { tag ->
                            FilterChip(
                                selected = tag.id in draftTags,
                                onClick = { if (tag.id in draftTags) draftTags.remove(tag.id) else draftTags.add(tag.id) },
                                label = { Text(tag.label) },
                            )
                        }
                    }
                    ActionPill("Android notification settings") {
                        context.safeStart(context.appNotificationSettingsIntent(app.packageName))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setDefaults(app.packageName, draftTags.toList())
                    vm.saveAppControl(
                        AppControlEntity(
                            packageName = app.packageName,
                            cooldownMinutes = cooldown.roundToInt(),
                            autoClearShade = autoClear,
                            priorityBias = bias.roundToInt(),
                            mutedInBubble = mutedBubble,
                            lastNotifiedAt = control?.lastNotifiedAt,
                        ),
                    )
                    open = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TagsAndVipTab(
    state: LibraryUi,
    vm: LibraryViewModel,
    onAddTag: () -> Unit,
    onAddVip: () -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionPill("Add VIP Sender", icon = Icons.Filled.Star, emphasized = true, tone = HeldPalette.GoldVip, onClick = onAddVip)
                ActionPill("New Tag", icon = Icons.Filled.Add, onClick = onAddTag)
            }
        }
        if (state.vips.isEmpty()) {
            item {
                HeldCard(borderColor = HeldPalette.GoldVip.copy(alpha = 0.35f)) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("No VIP contacts yet", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "VIP senders get gold rings in Map & Intel, auto-pin to Action Queue, and break through Shift Mode.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            item { SectionLabel("VIP Contacts", "${state.vips.size}") }
            items(state.vips, key = { "vip-${it.id}" }) { vip ->
                HeldCard(borderColor = HeldPalette.GoldVip.copy(alpha = 0.45f)) {
                    Row(
                        Modifier.padding(13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Filled.Star, contentDescription = null, tint = HeldPalette.GoldVip)
                        Column(Modifier.weight(1f)) {
                            Text(vip.displayName, style = MaterialTheme.typography.titleSmall)
                            Text("Breaks Shift mode · Auto-pins to Action Queue", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.deleteVip(vip.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove VIP")
                        }
                    }
                }
            }
        }
        item { SectionLabel("Tags & Keyword Rules", "${state.tags.size}") }
        items(state.tags, key = { it.id }) { tag ->
            TagBlock(tag, state.rules.filter { it.tagId == tag.id }, vm)
        }
    }
}

@Composable
private fun TagBlock(tag: TagEntity, rules: List<TagRuleEntity>, vm: LibraryViewModel) {
    var expanded by remember(tag.id) { mutableStateOf(false) }
    var keyword by remember(tag.id) { mutableStateOf("") }
    var field by remember(tag.id) { mutableStateOf("KEYWORD") }
    var rename by remember(tag.id) { mutableStateOf(tag.label) }

    HeldCard(onClick = { expanded = !expanded }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TagChip(tag.label, tag.color)
                Text("${rules.count { it.enabled }} active rules", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (!tag.builtin) {
                    TextButton(onClick = { vm.deleteTag(tag.id) }) { Text("Delete") }
                }
            }
            if (expanded) {
                OutlinedTextField(
                    value = rename,
                    onValueChange = { rename = it },
                    label = { Text("Rename label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { TextButton(onClick = { vm.rename(tag.id, rename) }) { Text("Save") } },
                )
                rules.take(15).forEach { rule ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.pattern, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${if (rule.builtin) "Built-in" else "Custom"} · ${rule.field.lowercase().replace('_', ' ')}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = rule.enabled, onCheckedChange = { vm.setRule(rule.id, it) })
                        if (!rule.builtin) {
                            IconButton(onClick = { vm.deleteRule(rule.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete")
                            }
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("KEYWORD", "PACKAGE", "CATEGORY", "CHANNEL").forEach { choice ->
                        FilterChip(
                            selected = field == choice,
                            onClick = { field = choice },
                            label = { Text(choice.lowercase().replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text("Add ${field.lowercase()} match") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        vm.addRule(tag.id, field, keyword)
                        keyword = ""
                    }) { Text("Add") }
                }
            }
        }
    }
}

@Composable
private fun NewSmartRuleDialog(
    tags: List<TagEntity>,
    previewPool: List<NotificationEntity>,
    onDismiss: () -> Unit,
    onSave: (String, String?, String?, String?, Boolean, String?, SmartAction, Boolean, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var regex by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf(SmartAction.AUTO_DISMISS_SHADE) }
    var tagId by remember { mutableStateOf<String?>(null) }
    var quietOnly by remember { mutableStateOf(false) }
    var drivingOnly by remember { mutableStateOf(false) }

    val draftRule = SmartRuleEntity(
        id = "preview",
        name = name,
        enabled = true,
        packagePattern = pkg.trim().ifBlank { null },
        channelPattern = channel.trim().ifBlank { null },
        keywordPattern = keyword.trim().ifBlank { null },
        regexMode = regex,
        tagId = tagId,
        action = action.name,
        quietHoursOnly = false,
        drivingOnly = false,
        cooldownMinutes = 0,
        hitCount = 0,
        lastHitAt = null,
        createdAt = 0L,
    )
    val regexError = remember(keyword, regex) {
        if (!regex || keyword.isBlank()) {
            null
        } else {
            runCatching { Regex(keyword.trim(), RegexOption.IGNORE_CASE) }.exceptionOrNull()?.message?.substringBefore('\n')
        }
    }
    val previewHits = remember(pkg, channel, keyword, regex, regexError, previewPool) {
        if (regexError != null || (pkg.isBlank() && channel.isBlank() && keyword.isBlank())) {
            emptyList()
        } else {
            SmartRuleEngine.previewMatches(draftRule, previewPool, System.currentTimeMillis())
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Smart Automation Rule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Rule name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pkg, onValueChange = { pkg = it }, label = { Text("App or package contains (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = channel, onValueChange = { channel = it }, label = { Text("Channel contains (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = { Text(if (regex) "Regex pattern" else "Text keyword (optional)") },
                    isError = regexError != null,
                    supportingText = regexError?.let { err -> { Text("Invalid regex: $err") } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                // Live Dry-Run Simulator Feedback
                if (regexError == null && (pkg.isNotBlank() || channel.isNotBlank() || keyword.isNotBlank())) {
                    HeldCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                "Dry-run: matches ${previewHits.size} of ${previewPool.size} recent alerts",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (previewHits.isNotEmpty()) HeldPalette.Sage else HeldPalette.Amber,
                            )
                            previewHits.take(2).forEach { hit ->
                                Text(
                                    "• ${hit.appName}: ${hit.title ?: hit.text ?: "(hidden)"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = regex, onClick = { regex = !regex }, label = { Text("Regex") })
                    FilterChip(selected = quietOnly, onClick = { quietOnly = !quietOnly }, label = { Text("Quiet hrs") })
                    FilterChip(selected = drivingOnly, onClick = { drivingOnly = !drivingOnly }, label = { Text("Shift only") })
                }
                Text("Action", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmartAction.entries.forEach { opt ->
                        FilterChip(selected = action == opt, onClick = { action = opt }, label = { Text(opt.pretty()) })
                    }
                }
                if (tags.isNotEmpty()) {
                    Text("Also apply tag (optional)", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.take(8).forEach { t ->
                            FilterChip(
                                selected = tagId == t.id,
                                onClick = { tagId = if (tagId == t.id) null else t.id },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, pkg, channel, keyword, regex, tagId, action, quietOnly, drivingOnly) },
                enabled = regexError == null && (pkg.isNotBlank() || channel.isNotBlank() || keyword.isNotBlank()),
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
