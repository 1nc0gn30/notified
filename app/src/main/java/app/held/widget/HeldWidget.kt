package app.held.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.held.HeldApp
import app.held.MainActivity
import app.held.R
import app.held.domain.model.DateRange
import app.held.domain.time.TimeBuckets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.ZoneId

class HeldWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE_FOCUS) {
            val app = context.applicationContext as? HeldApp ?: return
            val pending = goAsync()
            app.appScope.launch(Dispatchers.IO) {
                try {
                    app.graph.focus.toggle(triggerSource = "WIDGET")
                } finally {
                    pending.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as? HeldApp
        val (count, todayCount, focusOn) = if (app == null) {
            Triple(0, 0, false)
        } else {
            runBlocking(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val (start, end) = TimeBuckets.bounds(DateRange.TODAY, now, ZoneId.systemDefault())
                val attention = app.graph.todos.observeAttentionCount().first()
                val today = app.graph.notifications.countBetween(start, end)
                val focus = app.graph.preferences.focusEnabled.first()
                Triple(attention, today, focus)
            }
        }
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.widget_held)
            views.setTextViewText(R.id.widget_count, count.toString())
            views.setTextViewText(
                R.id.widget_label,
                if (count == 0) "All clear" else if (count == 1) "1 waiting" else "$count waiting",
            )
            views.setTextViewText(
                R.id.widget_sub,
                "$todayCount captured today",
            )
            views.setTextViewText(
                R.id.widget_focus_btn,
                if (focusOn) "Shift ON" else "Shift OFF",
            )
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_START, "todos"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)

            val toggle = PendingIntent.getBroadcast(
                context,
                1,
                Intent(context, HeldWidget::class.java).setAction(ACTION_TOGGLE_FOCUS),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_focus_btn, toggle)
            manager.updateAppWidget(id, views)
        }
    }

    companion object {
        const val ACTION_TOGGLE_FOCUS = "app.held.widget.TOGGLE_FOCUS"

        fun refresh(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, HeldWidget::class.java))
                if (ids.isNotEmpty()) {
                    val intent = Intent(context, HeldWidget::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    context.sendBroadcast(intent)
                }
            } catch (_: Throwable) {}
        }
    }
}
