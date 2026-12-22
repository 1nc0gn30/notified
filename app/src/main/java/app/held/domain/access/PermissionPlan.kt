package app.held.domain.access

enum class PermissionId {
    RESTRICTED_SETTINGS,
    NOTIFICATION_LISTENER,
    POST_NOTIFICATIONS,
    OVERLAY,
    BATTERY,
    EXACT_ALARM,
    DRIVING_BLUETOOTH,
}

enum class SettingsDestination {
    APP_INFO,
    NOTIFICATION_LISTENER,
    NOTIFICATION_LISTENER_LIST,
    POST_NOTIFICATIONS,
    OVERLAY,
    BATTERY,
    EXACT_ALARM,
    BLUETOOTH,
    NONE,
}

data class PermissionSnapshot(
    val sdk: Int,
    val restrictedSettingsAllowed: Boolean,
    val listenerEnabled: Boolean,
    val listenerConnected: Boolean,
    val notificationsGranted: Boolean,
    val overlayGranted: Boolean,
    val batteryUnrestricted: Boolean,
    val exactAlarmGranted: Boolean,
    val bluetoothGranted: Boolean,
)

data class PermissionStep(
    val id: PermissionId,
    val title: String,
    val detail: String,
    val granted: Boolean,
    val blockedByRestrictedSettings: Boolean,
    val required: Boolean,
)

object PermissionPlan {
    fun steps(snapshot: PermissionSnapshot, isPlayBuild: Boolean = false): List<PermissionStep> {
        val restrictedBlocked = !isPlayBuild && snapshot.sdk >= 33 && !snapshot.restrictedSettingsAllowed
        val steps = mutableListOf<PermissionStep>()
        if (!isPlayBuild && snapshot.sdk >= 33) {
            steps += PermissionStep(
                id = PermissionId.RESTRICTED_SETTINGS,
                title = "Allow restricted settings",
                detail = "Sideloaded apps cannot turn on notification access or display over other apps until you allow this. Open Notified's App info, tap the three-dot menu, then Allow restricted settings.",
                granted = snapshot.restrictedSettingsAllowed,
                blockedByRestrictedSettings = false,
                required = true,
            )
        }
        steps += PermissionStep(
            id = PermissionId.NOTIFICATION_LISTENER,
            title = "Notification access",
            detail = if (snapshot.listenerEnabled && !snapshot.listenerConnected) {
                "Access is on, but Android disconnected Notified. Reconnect so new notifications are captured."
            } else {
                "Notified reads the shade so you can clear it. This stays on the phone."
            },
            granted = snapshot.listenerEnabled && snapshot.listenerConnected,
            blockedByRestrictedSettings = restrictedBlocked,
            required = true,
        )
        if (snapshot.sdk >= 33) {
            steps += PermissionStep(
                id = PermissionId.POST_NOTIFICATIONS,
                title = "Notified's own notifications",
                detail = "One quiet digest when Shift ends, a snooze returns, or the daily recap is due.",
                granted = snapshot.notificationsGranted,
                blockedByRestrictedSettings = false,
                required = true,
            )
        }
        steps += PermissionStep(
            id = PermissionId.OVERLAY,
            title = "Display over other apps",
            detail = if (isPlayBuild) {
                "Optional. Floats a compact triage orb above other apps and auto-hides while Notified is open."
            } else {
                "Optional. Floats a compact triage orb above other apps. On Android 13+ sideloads, unlock restricted settings first."
            },
            granted = snapshot.overlayGranted,
            blockedByRestrictedSettings = restrictedBlocked,
            required = false,
        )
        steps += PermissionStep(
            id = PermissionId.BATTERY,
            title = "Battery unrestricted",
            detail = "Stops Android from freezing the listener in your pocket during a shift.",
            granted = snapshot.batteryUnrestricted,
            blockedByRestrictedSettings = false,
            required = false,
        )
        if (snapshot.sdk >= 31) {
            steps += PermissionStep(
                id = PermissionId.EXACT_ALARM,
                title = "Alarms and reminders",
                detail = "Lets the daily recap fire at the time you picked. Without it, the recap can slip while the phone is idle.",
                granted = snapshot.exactAlarmGranted,
                blockedByRestrictedSettings = false,
                required = false,
            )
        }
        steps += PermissionStep(
            id = PermissionId.DRIVING_BLUETOOTH,
            title = "Nearby devices",
            detail = "Optional. When a saved car or headset connects, Notified can switch on Shift mode automatically.",
            granted = snapshot.bluetoothGranted || snapshot.sdk < 31,
            blockedByRestrictedSettings = false,
            required = false,
        )
        return steps
    }

    fun destination(step: PermissionStep, snapshot: PermissionSnapshot): SettingsDestination {
        if (step.blockedByRestrictedSettings || (step.id == PermissionId.RESTRICTED_SETTINGS && !step.granted)) {
            return SettingsDestination.APP_INFO
        }
        return when (step.id) {
            PermissionId.RESTRICTED_SETTINGS -> SettingsDestination.APP_INFO
            PermissionId.NOTIFICATION_LISTENER ->
                if (snapshot.listenerEnabled && !snapshot.listenerConnected) {
                    SettingsDestination.NONE
                } else {
                    SettingsDestination.NOTIFICATION_LISTENER
                }
            PermissionId.POST_NOTIFICATIONS -> SettingsDestination.POST_NOTIFICATIONS
            PermissionId.OVERLAY -> SettingsDestination.OVERLAY
            PermissionId.BATTERY -> SettingsDestination.BATTERY
            PermissionId.EXACT_ALARM -> SettingsDestination.EXACT_ALARM
            PermissionId.DRIVING_BLUETOOTH -> SettingsDestination.BLUETOOTH
        }
    }

    fun listenerNeedsRebind(snapshot: PermissionSnapshot): Boolean =
        snapshot.listenerEnabled && !snapshot.listenerConnected
}
