package app.held.ui.access

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.held.BuildConfig
import app.held.domain.access.PermissionId
import app.held.domain.access.PermissionPlan
import app.held.domain.access.PermissionSnapshot
import app.held.domain.access.PermissionStep
import app.held.domain.access.SettingsDestination
import app.held.graph.AppGraph
import app.held.service.ListenerConnection
import app.held.service.OverlayHost
import app.held.ui.components.HeldCard
import app.held.ui.components.HeldIcons
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.readableTone
import kotlinx.coroutines.launch

@Composable
fun PermissionsScreen(graph: AppGraph, onFinished: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(context.permissionSnapshot()) }
    var showGuide by remember { mutableStateOf(!snapshot.restrictedSettingsAllowed) }
    val liveConnected by ListenerConnection.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(liveConnected) {
        snapshot = context.permissionSnapshot()
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                snapshot = context.permissionSnapshot()
                if (!snapshot.restrictedSettingsAllowed) showGuide = true
                if (PermissionPlan.listenerNeedsRebind(snapshot)) {
                    ListenerConnection.requestRebind(context)
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        snapshot = context.permissionSnapshot()
    }
    val askBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        snapshot = context.permissionSnapshot()
    }
    val isPlayBuild = BuildConfig.FLAVOR == "play"
    val steps = PermissionPlan.steps(snapshot, isPlayBuild = isPlayBuild)
    val readyCount = steps.count { it.granted }

    // Wrapped in Surface so LocalContentColor is ALWAYS onBackground (fixes v2 black-on-black header!)
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(HeldPalette.Amber.copy(alpha = 0.16f))
                        .border(1.dp, HeldPalette.Amber.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(HeldIcons.ShieldCheck, contentDescription = null, tint = HeldPalette.Amber, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Setup & Permissions",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "$readyCount of ${steps.size} active · 100% on-device, zero network",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // Readiness progress bar
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                val frac = (readyCount.toFloat() / steps.size.coerceAtLeast(1)).coerceIn(0.05f, 1f)
                Box(
                    Modifier
                        .fillMaxWidth(frac)
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (snapshot.listenerEnabled) HeldPalette.Sage else HeldPalette.Amber),
                )
            }

            // Prominent Disclosure required for Google Play Notification Listener review
            HeldCard(
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f),
                borderColor = HeldPalette.Sage.copy(alpha = 0.45f),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        "On-Device Privacy Disclosure",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        "With your permission, Notified reads incoming notifications (app name, title, sender, and message text) strictly on this device to power your searchable timeline, verification codes, noise maps, optional Floating HUD, and optional local Gemma AI (LiteRT-LM). Notified has zero network permission (INTERNET is stripped), collects no analytics, and lets you wipe all local history in one tap under Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f),
                    )
                }
            }

            if (!isPlayBuild && snapshot.sdk >= 33) {
                Text(
                    "Sideloaded apps on Android 13+ lock Notification access and Display over other apps until you unlock Restricted settings once in App info.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (showGuide || !snapshot.restrictedSettingsAllowed) {
                    RestrictedGuideCard()
                } else {
                    OutlinedButton(
                        onClick = { showGuide = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Show Android 13+ restricted settings guide")
                    }
                }
            }

            steps.forEachIndexed { index, step ->
                StepCard(index + 1, step, snapshot) {
                    openStep(context, step, snapshot, askNotifications, askBluetooth) {
                        scope.launch {
                            graph.preferences.setOverlay(true)
                            OverlayHost.refresh()
                        }
                    }
                    snapshot = context.permissionSnapshot()
                }
            }

            if (onFinished != null) {
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        if (PermissionPlan.listenerNeedsRebind(snapshot)) ListenerConnection.requestRebind(context)
                        scope.launch { graph.preferences.setOnboarded(true) }
                        onFinished()
                    },
                    enabled = snapshot.listenerEnabled,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(if (snapshot.listenerEnabled) "Enter Notified v${BuildConfig.VERSION_NAME}" else "Enable Notification access to continue")
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun RestrictedGuideCard() {
    val scheme = MaterialTheme.colorScheme
    HeldCard(
        containerColor = scheme.primaryContainer.copy(alpha = 0.55f),
        borderColor = HeldPalette.Amber.copy(alpha = 0.45f),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Android 13+ Unlock Guide",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onPrimaryContainer,
            )
            Text(
                "In Notified's App info screen, tap the 3 dots at top-right, then tap Allow restricted settings. Return here and the grey toggles unlock automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onPrimaryContainer.copy(alpha = 0.88f),
            )
            // Crisp mock Android App Info header schematic
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = scheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "←   App info · Notified",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(HeldPalette.Amber.copy(alpha = 0.22f))
                                .border(1.5.dp, HeldPalette.Amber, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Overflow menu", tint = HeldPalette.Amber, modifier = Modifier.size(18.dp))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = HeldPalette.Amber,
                        ) {
                            Text(
                                "Allow restricted settings",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = scheme.onPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepCard(
    number: Int,
    step: PermissionStep,
    snapshot: PermissionSnapshot,
    onOpen: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val statusColor = readableTone(
        when {
            step.granted -> HeldPalette.Sage
            step.blockedByRestrictedSettings -> HeldPalette.Amber
            else -> HeldPalette.Coral
        },
    )
    HeldCard(
        borderColor = if (step.granted) HeldPalette.Sage.copy(alpha = 0.35f) else scheme.outlineVariant.copy(alpha = 0.6f),
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = 0.18f))
                        .border(1.dp, statusColor.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (step.granted) {
                        Icon(Icons.Filled.Check, contentDescription = "Granted", tint = statusColor, modifier = Modifier.size(15.dp))
                    } else {
                        Text("$number", style = MaterialTheme.typography.labelMedium, color = statusColor)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(step.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                        if (step.required) {
                            Text("REQUIRED", style = MaterialTheme.typography.labelSmall, color = readableTone(HeldPalette.Amber))
                        }
                    }
                }
                Text(
                    when {
                        step.granted -> "Active"
                        step.blockedByRestrictedSettings -> "Locked"
                        else -> "Off"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = statusColor,
                )
            }
            Text(step.detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            val label = when {
                step.id == PermissionId.NOTIFICATION_LISTENER && snapshot.listenerEnabled && !snapshot.listenerConnected -> "Reconnect listener"
                step.blockedByRestrictedSettings || step.id == PermissionId.RESTRICTED_SETTINGS && !step.granted -> "Open App info"
                step.granted -> "Review settings"
                else -> "Enable now"
            }
            if (!step.granted || step.id == PermissionId.NOTIFICATION_LISTENER) {
                OutlinedButton(
                    onClick = onOpen,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(label)
                }
            }
        }
    }
}

private fun openStep(
    context: android.content.Context,
    step: PermissionStep,
    snapshot: PermissionSnapshot,
    askNotifications: androidx.activity.result.ActivityResultLauncher<String>,
    askBluetooth: androidx.activity.result.ActivityResultLauncher<String>,
    onOverlay: () -> Unit,
) {
    if (step.id == PermissionId.NOTIFICATION_LISTENER && snapshot.listenerEnabled && !snapshot.listenerConnected) {
        ListenerConnection.requestRebind(context)
        return
    }
    when (PermissionPlan.destination(step, snapshot)) {
        SettingsDestination.APP_INFO -> context.safeStart(context.appInfoIntent())
        SettingsDestination.NOTIFICATION_LISTENER -> {
            if (!context.safeStart(context.listenerSettingsIntent())) context.safeStart(context.listenerListIntent())
        }
        SettingsDestination.NOTIFICATION_LISTENER_LIST -> context.safeStart(context.listenerListIntent())
        SettingsDestination.POST_NOTIFICATIONS -> {
            if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        SettingsDestination.OVERLAY -> {
            onOverlay()
            context.safeStart(context.overlaySettingsIntent())
        }
        SettingsDestination.BATTERY -> {
            if (!context.safeStart(context.batterySettingsIntent())) context.safeStart(context.batteryListIntent())
        }
        SettingsDestination.EXACT_ALARM -> context.safeStart(context.exactAlarmIntent())
        SettingsDestination.BLUETOOTH -> {
            if (Build.VERSION.SDK_INT >= 31) askBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
        SettingsDestination.NONE -> ListenerConnection.requestRebind(context)
    }
}
