package app.held.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import app.held.HeldApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

class DigestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? HeldApp ?: return
        val pending = goAsync()
        app.appScope.launchDigest(app, context, pending)
    }

    companion object {
        fun schedule(context: Context, hour: Int) {
            val alarm = context.getSystemService(AlarmManager::class.java) ?: return
            val fire = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }
            val pending = PendingIntent.getBroadcast(
                context,
                42,
                Intent(context, DigestReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val trigger = fire.timeInMillis
            if (Build.VERSION.SDK_INT >= 31 && alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }
        }
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchDigest(
    app: HeldApp,
    context: Context,
    pending: android.content.BroadcastReceiver.PendingResult,
) {
    launch(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis()
            val since = now - 24 * 60 * 60 * 1000L
            if (app.graph.preferences.autoExpireOtps.first()) {
                app.graph.todos.expireOldOtps(now)
            }
            if (app.graph.preferences.digestEnabled.first()) {
                val total = app.graph.notifications.countBetween(since, now)
                val openTodos = app.graph.todos.countCreatedBetween(since, now)
                val top = app.graph.notifications.topAppsBetween(since, now).map { "${it.appName} · ${it.total}" }
                if (total > 0) app.graph.notifier.showFocusDigest(total, openTodos, top)
            }
            val days = app.graph.preferences.retentionDays.first()
            val cutoff = now - days * 24L * 60 * 60 * 1000
            app.graph.db.notifications().deleteOlderThan(cutoff)
            val hour = app.graph.preferences.digestHour.first()
            DigestReceiver.schedule(context, hour)
        } finally {
            pending.finish()
        }
    }
}
