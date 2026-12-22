package app.held.ui.settings

import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.held.BuildConfig
import app.held.data.prefs.ThemeMode
import app.held.graph.AppGraph
import app.held.service.BubbleOrb
import app.held.service.DigestReceiver
import app.held.service.ListenerConnection
import app.held.service.OverlayHost
import app.held.ui.access.batterySettingsIntent
import app.held.ui.access.canUseBluetooth
import app.held.ui.access.ignoresBatteryOptimizations
import app.held.ui.access.listenerEnabled
import app.held.ui.access.listenerSettingsIntent
import app.held.ui.access.overlaySettingsIntent
import app.held.ui.access.safeStart
import app.held.ui.components.ActionPill
import app.held.ui.components.HeldCard
import app.held.ui.components.HeldIcons
import app.held.ui.components.SectionLabel
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.readableTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(graph: AppGraph, onOpenAccess: () -> Unit = {}, onOpenAi: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val theme by graph.preferences.theme.collectAsStateWithLifecycle(ThemeMode.DARK)
    val focus by graph.preferences.focusEnabled.collectAsStateWithLifecycle(false)
    val overlay by graph.preferences.overlayEnabled.collectAsStateWithLifecycle(false)
    val bubbleCompact by graph.preferences.bubbleCompact.collectAsStateWithLifecycle(false)
    val bubbleOpacity by graph.preferences.bubbleOpacity.collectAsStateWithLifecycle(96)
    val bubblePeek by graph.preferences.bubblePeekEnabled.collectAsStateWithLifecycle(true)
    val quietEnabled by graph.preferences.quietEnabled.collectAsStateWithLifecycle(true)
    val quietStart by graph.preferences.quietStart.collectAsStateWithLifecycle(22)
    val quietEnd by graph.preferences.quietEnd.collectAsStateWithLifecycle(7)
    val digestEnabled by graph.preferences.digestEnabled.collectAsStateWithLifecycle(true)
    val digestHour by graph.preferences.digestHour.collectAsStateWithLifecycle(20)
    val retentionDays by graph.preferences.retentionDays.collectAsStateWithLifecycle(90)
    val savedCar by graph.preferences.carName.collectAsStateWithLifecycle("")
    val drivingTts by graph.preferences.drivingTtsEnabled.collectAsStateWithLifecycle(true)
    val autoExpireOtps by graph.preferences.autoExpireOtps.collectAsStateWithLifecycle(true)
    val captureOngoingSystem by graph.preferences.captureOngoingSystem.collectAsStateWithLifecycle(false)
    val aiAutopilot by graph.preferences.aiAutopilotEnabled.collectAsStateWithLifecycle(false)
    val aiState by graph.aiEngine.state.collectAsStateWithLifecycle()
    val listenerConnected by ListenerConnection.state.collectAsStateWithLifecycle()

    var carDraft by remember(savedCar) { mutableStateOf(savedCar) }
    var passphrase by remember { mutableStateOf("") }
    var totalNotes by remember { mutableIntStateOf(0) }
    var totalTodos by remember { mutableIntStateOf(0) }
    var totalSmartRules by remember { mutableIntStateOf(0) }
    var totalVips by remember { mutableIntStateOf(0) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var dbSizeKb by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            totalNotes = graph.notifications.totalCount()
            totalTodos = graph.todos.totalCount()
            totalSmartRules = graph.db.smartRules().all().size
            totalVips = graph.db.vips().all().size
            val dbFile = context.getDatabasePath("held.db")
            dbSizeKb = if (dbFile.exists()) ((dbFile.length() + 1023) / 1024).toInt() else 0
        }
    }

    val pairedDevices = remember {
        if (context.canUseBluetooth()) {
            runCatching {
                val mgr = context.getSystemService(BluetoothManager::class.java)
                mgr?.adapter?.bondedDevices?.mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }?.distinct().orEmpty()
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }

    // Real JSON / Encrypted Backup Restore Picker!
    val restoreJsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read file")
                    if (bytes.size > 5 && bytes.copyOfRange(0, 5).toString(Charsets.US_ASCII) == "HELD2") {
                        require(passphrase.isNotBlank()) { "Enter your backup passphrase above first." }
                        graph.importer.restoreEncrypted(passphrase.toCharArray(), bytes)
                    } else {
                        graph.importer.restoreJson(bytes.decodeToString())
                    }
                }
            }
            result.onSuccess { rep ->
                totalNotes = withContext(Dispatchers.IO) { graph.notifications.totalCount() }
                totalTodos = withContext(Dispatchers.IO) { graph.todos.totalCount() }
                Toast.makeText(
                    context,
                    "Restored ${rep.importedNotifications} alerts, ${rep.importedTodos} to-dos (${rep.skippedDuplicates} duplicates skipped)",
                    Toast.LENGTH_LONG,
                ).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "Restore failed", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Access & Health
        SectionLabel("System Access")
        HeldCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onOpenAccess, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Text("Guided permission checklist")
                }
                AccessRow(
                    "Notification listener",
                    when {
                        listenerConnected -> "Live · Connected"
                        context.listenerEnabled() -> "Enabled (reconnecting)"
                        else -> "Off"
                    },
                ) {
                    context.startActivity(context.listenerSettingsIntent())
                }
                AccessRow("Display over other apps", if (android.provider.Settings.canDrawOverlays(context)) "Allowed" else "Off") {
                    context.startActivity(context.overlaySettingsIntent())
                }
                AccessRow("Battery optimization", if (context.ignoresBatteryOptimizations()) "Unrestricted" else "Optimized") {
                    try { context.startActivity(context.batterySettingsIntent()) } catch (_: Throwable) {}
                }
                TextButton(onClick = {
                    ListenerConnection.requestRebind(context)
                    Toast.makeText(context, "Requested listener rebind", Toast.LENGTH_SHORT).show()
                }) { Text("Force listener reconnect") }
            }
        }

        // 2. Floating HUD Bubble Customizer + Live Preview
        SectionLabel("Floating HUD Bubble")
        HeldCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BubbleOrb(
                        count = 4,
                        priority = 1,
                        focusOn = focus,
                        compact = bubbleCompact,
                        opacity = bubbleOpacity / 100f,
                        armed = false,
                    )
                    Column(Modifier.weight(1f)) {
                        Text("Floating triage bubble", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Snaps to edges, auto-hides inside Notified, and opens searchable triage panel with Done, Snooze, Copy OTP & Shade Sweep.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = overlay,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                graph.preferences.setOverlay(enabled)
                                OverlayHost.refresh()
                            }
                        },
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Compact orb (52dp)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = bubbleCompact,
                        onCheckedChange = { c ->
                            scope.launch {
                                graph.preferences.setBubbleCompact(c)
                                OverlayHost.refresh()
                            }
                        },
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Urgent Peek Ticker", style = MaterialTheme.typography.bodyMedium)
                        Text("Shows a 5s mini-pill for live OTPs & high-pay offers", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = bubblePeek,
                        onCheckedChange = { p ->
                            scope.launch {
                                graph.preferences.setBubblePeekEnabled(p)
                                OverlayHost.refresh()
                            }
                        },
                    )
                }
                Column {
                    Text("Bubble opacity: $bubbleOpacity%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    @Suppress("DEPRECATION")
                    Slider(
                        value = bubbleOpacity.toFloat(),
                        onValueChange = { v ->
                            scope.launch {
                                graph.preferences.setBubbleOpacity(v.roundToInt())
                                OverlayHost.refresh()
                            }
                        },
                        valueRange = 55f..100f,
                    )
                }
            }
        }

        // 2b. Local On-Device AI (Gemma / LiteRT-LM)
        SectionLabel("On-Device AI (Gemma · LiteRT-LM)")
        HeldCard(borderColor = HeldPalette.Amber.copy(alpha = 0.4f)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Local Task Controller", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Status: ${aiState.activeBackend}" +
                        (aiState.activeModel?.let { " · ${it.name} (${it.sizeLabel})" } ?: " · Import a Gemma 4 or FunctionGemma .litertlm model for full local LLM tool calling"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("AI Autopilot on new alerts", style = MaterialTheme.typography.titleSmall)
                        Text("Lets loaded local Gemma evaluate incoming alerts against your policy", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = aiAutopilot, onCheckedChange = { scope.launch { graph.preferences.setAiAutopilotEnabled(it) } })
                }
                Button(
                    onClick = onOpenAi,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Open Notified AI & Model Manager")
                }
            }
        }

        // 3. Driving & Shift Automation (REAL Car Bluetooth Picker + Fixed TTS!)
        SectionLabel("Driving & Shift Mode")
        HeldCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Shift / Busy mode", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Silently holds incoming alerts and delivers one clean digest + delivery offer breakdown when finished.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = focus, onCheckedChange = { scope.launch { graph.focus.setEnabled(it) } })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Spoken post-shift briefing", style = MaterialTheme.typography.titleSmall)
                        Text("Reads top alerts & delivery stats aloud on disconnect", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = drivingTts, onCheckedChange = { scope.launch { graph.preferences.setDrivingTtsEnabled(it) } })
                }
                OutlinedTextField(
                    value = carDraft,
                    onValueChange = { carDraft = it },
                    label = { Text("Car Bluetooth device name") },
                    placeholder = { Text("e.g. HondaLink, CarPlay, Uconnect") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        TextButton(onClick = {
                            scope.launch { graph.preferences.setCarName(carDraft) }
                            Toast.makeText(context, "Saved car Bluetooth trigger", Toast.LENGTH_SHORT).show()
                        }) { Text("Save") }
                    },
                )
                if (pairedDevices.isNotEmpty()) {
                    Text("Paired devices (tap to select):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pairedDevices.take(10).forEach { dev ->
                            ActionPill(
                                label = dev,
                                emphasized = savedCar.equals(dev, ignoreCase = true),
                                tone = HeldPalette.Sage,
                                onClick = {
                                    carDraft = dev
                                    scope.launch { graph.preferences.setCarName(dev) }
                                    Toast.makeText(context, "Auto-Drive linked to $dev", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                }
                ActionPill("Test spoken briefing", icon = HeldIcons.Speaker) {
                    scope.launch { graph.focus.speakLatestSummary() }
                }
            }
        }

        // 4. Schedules: Quiet Hours & Daily Recap (REAL Interactive Steppers!)
        SectionLabel("Quiet Hours & Daily Recap")
        HeldCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Quiet hours", style = MaterialTheme.typography.titleSmall)
                        Text("Auto-hides floating bubble (${formatHour(quietStart)} – ${formatHour(quietEnd)})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = quietEnabled, onCheckedChange = { scope.launch { graph.preferences.setQuietEnabled(it); OverlayHost.refresh() } })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HourStepper("Start", quietStart, Modifier.weight(1f)) { h ->
                        scope.launch { graph.preferences.setQuiet(h, quietEnd); OverlayHost.refresh() }
                    }
                    HourStepper("End", quietEnd, Modifier.weight(1f)) { h ->
                        scope.launch { graph.preferences.setQuiet(quietStart, h); OverlayHost.refresh() }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Daily recap notification", style = MaterialTheme.typography.titleSmall)
                        Text("Scheduled at ${formatHour(digestHour)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = digestEnabled, onCheckedChange = { scope.launch { graph.preferences.setDigestEnabled(it) } })
                }
                HourStepper("Recap time", digestHour, Modifier.fillMaxWidth()) { h ->
                    scope.launch {
                        graph.preferences.setDigestHour(h)
                        DigestReceiver.schedule(context, h)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-archive expired OTP codes", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = autoExpireOtps, onCheckedChange = { scope.launch { graph.preferences.setAutoExpireOtps(it) } })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Capture ongoing system banners", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Off by default to hide persistent VPN, USB, and overlay status notices",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = captureOngoingSystem,
                        onCheckedChange = { scope.launch { graph.preferences.setCaptureOngoingSystem(it) } },
                    )
                }
            }
        }

        // 5. Theme & Retention
        SectionLabel("Appearance & Retention")
        HeldCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = theme == ThemeMode.DARK, onClick = { scope.launch { graph.preferences.setTheme(ThemeMode.DARK) } }, label = { Text("Dark Obsidian") })
                    FilterChip(selected = theme == ThemeMode.LIGHT, onClick = { scope.launch { graph.preferences.setTheme(ThemeMode.LIGHT) } }, label = { Text("Ivory Light") })
                    FilterChip(selected = theme == ThemeMode.SYSTEM, onClick = { scope.launch { graph.preferences.setTheme(ThemeMode.SYSTEM) } }, label = { Text("Dynamic") })
                }
                Text("Keep local history ($totalNotes alerts · $totalTodos to-dos stored)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7 to "7d", 30 to "30d", 90 to "90d", 180 to "180d", 365 to "1 yr", 3650 to "10 yr").forEach { (days, label) ->
                        FilterChip(
                            selected = retentionDays == days,
                            onClick = { scope.launch { graph.preferences.setRetentionDays(days) } },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }

        // 6. Zero-Loss Vault: Export, Obsidian Markdown & Restore
        SectionLabel("Vault Export & Restore")
        HeldCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Passphrase (for AES-256 backup / restore)") },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val intent = graph.exporter.shareEncrypted(passphrase.toCharArray())
                                context.startActivity(Intent.createChooser(intent, "Encrypted Vault Backup"))
                            }
                        },
                        enabled = passphrase.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text("Encrypted") }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val intent = graph.exporter.shareJson()
                                context.startActivity(Intent.createChooser(intent, "Export JSON Vault"))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("JSON Vault") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val intent = graph.exporter.shareObsidianMarkdown()
                                context.startActivity(Intent.createChooser(intent, "Export Obsidian Markdown"))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Obsidian .md") }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val intent = graph.exporter.shareCsv()
                                context.startActivity(Intent.createChooser(intent, "Export CSV"))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("CSV") }
                }
                Button(
                    onClick = { restoreJsonPicker.launch(arrayOf("application/json", "application/octet-stream", "*/*")) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Restore / Merge Backup (JSON or encrypted)")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        scope.launch {
                            graph.samples.load(System.currentTimeMillis())
                            totalNotes = withContext(Dispatchers.IO) { graph.notifications.totalCount() }
                            Toast.makeText(context, "Sample week loaded", Toast.LENGTH_SHORT).show()
                        }
                    }, modifier = Modifier.weight(1f)) { Text("Load sample data") }
                    TextButton(onClick = {
                        scope.launch {
                            graph.samples.clear()
                            totalNotes = withContext(Dispatchers.IO) { graph.notifications.totalCount() }
                            Toast.makeText(context, "Sample data removed", Toast.LENGTH_SHORT).show()
                        }
                    }, modifier = Modifier.weight(1f)) { Text("Clear samples") }
                }
            }
        }

        // 7. Vault Diagnostics & Maintenance
        SectionLabel("Vault Health & Search Index")
        HeldCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "held.db · ${dbSizeKb} KB · $totalNotes alerts · $totalTodos to-dos · $totalSmartRules smart rules · $totalVips VIPs",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionPill("Rebuild FTS Index", emphasized = true, tone = HeldPalette.Amber) {
                        scope.launch {
                            val indexed = withContext(Dispatchers.IO) { graph.db.rebuildSearchIndex() }
                            Toast.makeText(context, "Rebuilt search index ($indexed rows)", Toast.LENGTH_SHORT).show()
                        }
                    }
                    ActionPill("Expire old OTPs") {
                        scope.launch {
                            val expired = withContext(Dispatchers.IO) { graph.todos.expireOldOtps(System.currentTimeMillis()) }
                            Toast.makeText(context, "Archived $expired expired codes", Toast.LENGTH_SHORT).show()
                        }
                    }
                    ActionPill("Copy Health JSON") {
                        scope.launch {
                            val json = withContext(Dispatchers.IO) {
                                graph.db.diagnosticJson(
                                    BuildConfig.VERSION_NAME,
                                    BuildConfig.VERSION_CODE,
                                    BuildConfig.FLAVOR,
                                )
                            }
                            val cb = context.getSystemService(ClipboardManager::class.java)
                            cb?.setPrimaryClip(ClipData.newPlainText("held-diagnostics", json))
                            Toast.makeText(context, "Copied zero-PII diagnostic JSON", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionPill("Privacy & Permissions Disclosure", icon = HeldIcons.ShieldCheck, tone = HeldPalette.Sage, emphasized = true) {
                        showPrivacyDialog = true
                    }
                    ActionPill("Online Policy") {
                        context.safeStart(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://nullai.tech/held/privacy/"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                    ActionPill("Wipe local history", tone = HeldPalette.Coral) {
                        showWipeConfirm = true
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(
            "Notified v${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR} · code ${BuildConfig.VERSION_CODE}) · 100% On-Device · Zero Network Permission · Engineered by Neal Frazier Tech (@1nc0gn30)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Privacy & Prominent Disclosure") },
            text = {
                Text(
                    "Notified reads incoming Android notifications solely on your device via NotificationListenerService to build your searchable timeline, action queue, noise maps, and optional Floating HUD.\n\n" +
                        "• Zero Network Permission: android.permission.INTERNET is explicitly stripped from the manifest.\n" +
                        "• 100% On-Device AI: Optional local Gemma / LiteRT-LM models imported from your storage execute strictly in local device memory with zero cloud calls.\n" +
                        "• Zero Analytics or Cloud Sync: All data stays inside local held.db until you export or delete it.\n" +
                        "• Full Control: Revoke permissions anytime in Android Settings or wipe local history with one tap.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Close") }
            },
        )
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            title = { Text("Wipe all local history?") },
            text = {
                Text(
                    "This permanently deletes captured notifications, search index rows, to-dos, and shift logs from this device. Your tags, VIPs, and smart rules stay intact. Export a backup first if you want to keep a copy.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showWipeConfirm = false
                        scope.launch {
                            val removed = withContext(Dispatchers.IO) { graph.db.wipeVaultHistory() }
                            totalNotes = 0
                            totalTodos = 0
                            Toast.makeText(context, "Wiped $removed captured notifications", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text("Wipe history", color = readableTone(HeldPalette.Coral)) }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun HourStepper(label: String, hour: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ActionPill("−") { onChange((hour + 23) % 24) }
            Text(formatHour(hour), style = MaterialTheme.typography.labelLarge)
            ActionPill("+") { onChange((hour + 1) % 24) }
        }
    }
}

@Composable
private fun AccessRow(title: String, status: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ActionPill("Open", onClick = onClick)
    }
}

private fun formatHour(hour: Int): String = when {
    hour == 0 -> "12 AM"
    hour < 12 -> "$hour AM"
    hour == 12 -> "12 PM"
    else -> "${hour - 12} PM"
}
