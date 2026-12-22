package app.held.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.held.MainActivity
import app.held.R

class HeldNotifier(private val context: Context) {
    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL, "Digests", NotificationManager.IMPORTANCE_LOW).apply {
            description = "One quiet note when Shift ends or a snoozed item comes back."
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun showFocusDigest(total: Int, todos: Int, lines: List<String>) {
        val text = buildString {
            append("$total captured")
            if (todos > 0) append(" · $todos to review")
        }
        notify("Shift summary ready", text, lines.ifEmpty { listOf(text) }, startRoute = "briefing")
    }

    fun showSnoozeDigest(lines: List<String>) {
        if (lines.isEmpty()) return
        val text = if (lines.size == 1) lines.first() else "${lines.size} items are back"
        notify("Back on your list", text, lines, startRoute = "todos")
    }

    private fun notify(title: String, text: String, lines: List<String>, startRoute: String = "timeline") {
        ensureChannel()
        val open = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_START, startRoute)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(
            context,
            0,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val style = NotificationCompat.InboxStyle().setBigContentTitle(title)
        lines.take(6).forEach { style.addLine(it) }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_held)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(style)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(DIGEST_ID, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet. The history is still saved.
        }
    }

    companion object {
        const val CHANNEL = "held_digest"
        private const val DIGEST_ID = 1001
    }
}
