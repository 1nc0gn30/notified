package app.held.ui.access

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import app.held.domain.access.PermissionSnapshot
import app.held.service.HeldNotificationListener
import app.held.service.ListenerConnection

private const val OP_RESTRICTED_SETTINGS = "android:access_restricted_settings"

fun Context.listenerEnabled(): Boolean {
    val component = ComponentName(this, HeldNotificationListener::class.java)
    // Authoritative API on Android 8.1–17 (Settings.Secure can be restricted or stale on API 34+)
    if (Build.VERSION.SDK_INT >= 27) {
        val granted = try {
            getSystemService(NotificationManager::class.java)
                ?.isNotificationListenerAccessGranted(component)
        } catch (_: Throwable) {
            null
        }
        if (granted == true) return true
    }
    if (ListenerConnection.state.value) return true
    val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
    val flatComponent = component.flattenToString()
    return flat.split(":").any { entry ->
        entry.equals(flatComponent, ignoreCase = true) ||
            (entry.contains(packageName) && entry.contains(HeldNotificationListener::class.java.name))
    } || flat.contains(packageName)
}

fun Context.restrictedSettingsAllowed(): Boolean {
    if (Build.VERSION.SDK_INT < 33) return true
    return try {
        val appOps = getSystemService(AppOpsManager::class.java) ?: return true
        @Suppress("DEPRECATION")
        val mode = appOps.unsafeCheckOpNoThrow(OP_RESTRICTED_SETTINGS, Process.myUid(), packageName)
        mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
    } catch (_: Throwable) {
        true
    }
}

fun Context.ignoresBatteryOptimizations(): Boolean {
    val power = getSystemService(PowerManager::class.java) ?: return false
    return power.isIgnoringBatteryOptimizations(packageName)
}

fun Context.canPostNotifications(): Boolean {
    if (Build.VERSION.SDK_INT < 33) return true
    return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

fun Context.canScheduleExactAlarms(): Boolean {
    if (Build.VERSION.SDK_INT < 31) return true
    val alarms = getSystemService(AlarmManager::class.java) ?: return true
    return alarms.canScheduleExactAlarms()
}

fun Context.canUseBluetooth(): Boolean {
    if (Build.VERSION.SDK_INT < 31) return true
    return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
}

fun Context.permissionSnapshot(): PermissionSnapshot = PermissionSnapshot(
    sdk = Build.VERSION.SDK_INT,
    restrictedSettingsAllowed = restrictedSettingsAllowed(),
    listenerEnabled = listenerEnabled(),
    listenerConnected = ListenerConnection.state.value,
    notificationsGranted = canPostNotifications(),
    overlayGranted = Settings.canDrawOverlays(this),
    batteryUnrestricted = ignoresBatteryOptimizations(),
    exactAlarmGranted = canScheduleExactAlarms(),
    bluetoothGranted = canUseBluetooth(),
)

fun Context.appInfoIntent(): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

fun Context.listenerSettingsIntent(): Intent {
    val component = ComponentName(this, HeldNotificationListener::class.java)
    val detail = if (Build.VERSION.SDK_INT >= 30) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
    } else {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }
    return detail.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

fun Context.listenerListIntent(): Intent =
    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

fun Context.overlaySettingsIntent(): Intent =
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

fun Context.batterySettingsIntent(): Intent =
    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

fun Context.batteryListIntent(): Intent =
    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

fun Context.exactAlarmIntent(): Intent =
    if (Build.VERSION.SDK_INT >= 31) {
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    } else {
        appInfoIntent()
    }

fun Context.appNotificationSettingsIntent(targetPackage: String): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, targetPackage)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

fun Context.channelSettingsIntent(targetPackage: String, channelId: String?): Intent {
    if (channelId.isNullOrBlank()) return appNotificationSettingsIntent(targetPackage)
    return Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, targetPackage)
        .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

fun Context.safeStart(intent: Intent): Boolean =
    try {
        startActivity(intent)
        true
    } catch (_: RuntimeException) {
        false
    }
