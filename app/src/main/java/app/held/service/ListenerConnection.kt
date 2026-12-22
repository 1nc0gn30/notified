package app.held.service

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.lang.ref.WeakReference

object ListenerConnection {
    private val connected = MutableStateFlow(false)
    private val seen = MutableStateFlow(false)
    @Volatile private var listenerRef: WeakReference<NotificationListenerService>? = null

    val state: StateFlow<Boolean> = connected
    val everConnected: StateFlow<Boolean> = seen

    fun attach(service: NotificationListenerService) {
        listenerRef = WeakReference(service)
        markConnected()
    }

    fun detach(service: NotificationListenerService) {
        if (listenerRef?.get() === service) {
            listenerRef = null
        }
        markDisconnected()
    }

    fun markConnected() {
        connected.value = true
        seen.value = true
    }

    fun markDisconnected() {
        connected.value = false
    }

    /**
     * Dismisses a single live notification from Android's status bar shade while keeping
     * the full captured copy safely inside Held's local vault.
     */
    fun cancelNotification(sbnKey: String): Boolean {
        val service = listenerRef?.get() ?: return false
        return runCatching {
            service.cancelNotification(sbnKey)
            true
        }.getOrDefault(false)
    }

    fun cancelNotifications(keys: List<String>): Int {
        val service = listenerRef?.get() ?: return 0
        var count = 0
        keys.forEach { key ->
            if (runCatching { service.cancelNotification(key) }.isSuccess) {
                count += 1
            }
        }
        return count
    }

    fun requestRebind(context: Context) {
        if (Build.VERSION.SDK_INT < 24) return
        val component = ComponentName(context, HeldNotificationListener::class.java)
        try { NotificationListenerService.requestRebind(component) } catch (_: Throwable) {}
    }
}
