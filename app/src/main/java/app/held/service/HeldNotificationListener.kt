package app.held.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import app.held.HeldApp
import app.held.data.capture.ActiveIntentCache
import app.held.data.capture.NotificationExtractor
import app.held.widget.HeldWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class HeldNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var overlay: OverlayController? = null

    override fun onCreate() {
        super.onCreate()
        overlay = OverlayController(this, (application as HeldApp).graph)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        ListenerConnection.attach(this)
        val bubble = overlay ?: return
        OverlayHost.attach(bubble)
        bubble.attach()
        val current = activeNotifications?.toList().orEmpty()
        val keys = current.map { it.key }.toSet()
        val captures = current.mapNotNull { sbn -> prepare(sbn) }
        scope.launch {
            val graph = (application as HeldApp).graph
            val pipeline = graph.pipeline
            val captureOngoing = runCatching { graph.preferences.captureOngoingSystem.first() }.getOrDefault(false)
            try {
                pipeline.reconcile(keys, System.currentTimeMillis())
                captures
                    .filter { captureOngoing || !NotificationExtractor.isOngoingSystemNoise(it) }
                    .forEach { pipeline.onPosted(it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.e(TAG, "reconcile failed", error)
            }
            bubble.requestRefresh()
            HeldWidget.refresh(applicationContext)
        }
    }

    override fun onListenerDisconnected() {
        ListenerConnection.detach(this)
        overlay?.detach()
        overlay?.let { OverlayHost.detach(it) }
        ListenerConnection.requestRebind(this)
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        ListenerConnection.detach(this)
        overlay?.let { OverlayHost.detach(it) }
        overlay?.shutdown()
        overlay = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val capture = prepare(sbn) ?: return
        val bubble = overlay
        scope.launch {
            try {
                val graph = (application as HeldApp).graph
                val captureOngoing = runCatching { graph.preferences.captureOngoingSystem.first() }.getOrDefault(false)
                if (!captureOngoing && NotificationExtractor.isOngoingSystemNoise(capture)) {
                    return@launch
                }
                val savedId = graph.pipeline.onPosted(capture)
                if (savedId > 0L) {
                    graph.aiEngine.autoTriageIncoming(capture, savedId)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.e(TAG, "save failed", error)
            }
            bubble?.requestRefresh()
            HeldWidget.refresh(applicationContext)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        ActiveIntentCache.remove(sbn.key)
        val bubble = overlay
        scope.launch {
            try {
                (application as HeldApp).graph.pipeline.onRemoved(sbn.key, System.currentTimeMillis(), reason)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.e(TAG, "remove failed", error)
            }
            bubble?.requestRefresh()
            HeldWidget.refresh(applicationContext)
        }
    }

    private fun prepare(sbn: StatusBarNotification) = try {
        if (sbn.packageName == packageName || NotificationExtractor.isSelfOverlayBanner(packageName, sbn)) null
        else {
            val ranking = Ranking()
            val channel = if (currentRanking.getRanking(sbn.key, ranking)) ranking.channel?.name?.toString() else null
            val capture = NotificationExtractor.extract(this, sbn, channel)
            if (capture.groupSummary) {
                null
            } else {
                sbn.notification?.contentIntent?.let { ActiveIntentCache.put(capture.sbnKey, it) }
                ActiveIntentCache.putActions(capture.sbnKey, sbn.notification?.actions)
                capture
            }
        }
    } catch (error: Throwable) {
        Log.e(TAG, "extract failed", error)
        null
    }

    private companion object {
        const val TAG = "Notified"
    }
}
