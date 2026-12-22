package app.held.data.capture

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.util.concurrent.ConcurrentHashMap

data class LiveAction(
    val index: Int,
    val title: String,
    val pendingIntent: PendingIntent,
    val remoteInput: RemoteInput?,
)

object ActiveIntentCache {
    private val intents = ConcurrentHashMap<String, PendingIntent>()
    private val actions = ConcurrentHashMap<String, List<LiveAction>>()

    fun put(key: String, intent: PendingIntent) {
        intents[key] = intent
    }

    fun putActions(key: String, rawActions: Array<Notification.Action>?) {
        if (rawActions.isNullOrEmpty()) {
            actions.remove(key)
            return
        }
        val parsed = rawActions.mapIndexedNotNull { idx, action ->
            val pi = action.actionIntent ?: return@mapIndexedNotNull null
            val title = action.title?.toString()?.trim()?.ifBlank { null } ?: return@mapIndexedNotNull null
            val remote = action.remoteInputs?.firstOrNull { it.allowFreeFormInput }
            LiveAction(idx, title, pi, remote)
        }
        if (parsed.isEmpty()) actions.remove(key) else actions[key] = parsed
    }

    fun remove(key: String) {
        intents.remove(key)
        actions.remove(key)
    }

    fun replyAction(key: String): LiveAction? =
        actions[key]?.firstOrNull { it.remoteInput != null }

    fun quickActions(key: String): List<LiveAction> =
        actions[key].orEmpty().filter { it.remoteInput == null }.take(3)

    /**
     * Fires an Android Direct-Reply RemoteInput directly from Held's Timeline or Floating HUD
     * without switching apps!
     */
    fun sendReply(context: Context, key: String, message: String): Boolean {
        val clean = message.trim()
        if (clean.isEmpty()) return false
        val action = replyAction(key) ?: return false
        val remote = action.remoteInput ?: return false
        return try {
            val fillIn = Intent()
            val bundle = Bundle().apply { putCharSequence(remote.resultKey, clean) }
            RemoteInput.addResultsToIntent(arrayOf(remote), fillIn, bundle)
            action.pendingIntent.send(context, 0, fillIn)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Triggers a non-reply notification action button (e.g., "Mark as read", "Archive", "Accept").
     */
    fun triggerAction(key: String, actionIndex: Int): Boolean {
        val action = actions[key]?.firstOrNull { it.index == actionIndex } ?: return false
        return try {
            action.pendingIntent.send()
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        }
    }

    /**
     * Opens the notification's original content intent when Android still has it.
     * After the shade entry is gone, or after process death, falls back to launching the app.
     */
    fun open(context: Context, key: String, packageName: String): Boolean {
        val pending = intents[key]
        if (pending != null) {
            try {
                pending.send()
                return true
            } catch (_: PendingIntent.CanceledException) {
                intents.remove(key)
            }
        }
        val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launch)
            true
        } catch (_: RuntimeException) {
            false
        }
    }
}
