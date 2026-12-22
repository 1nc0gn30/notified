package app.held.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.held.HeldApp
import kotlinx.coroutines.flow.first

class SnoozeWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as HeldApp
        val now = System.currentTimeMillis()
        val id = inputData.getLong(KEY_ID, -1L)
        if (id >= 0) {
            app.graph.todos.reviveIfDue(id, now)
        } else {
            app.graph.todos.reviveDue(now)
        }
        if (!app.graph.preferences.focusEnabled.first()) {
            val revived = app.graph.todos.revivedSince(now - 2 * 60 * 1000)
            app.graph.notifier.showSnoozeDigest(revived.map { it.title })
        }
        return Result.success()
    }

    companion object {
        const val KEY_ID = "todo_id"
    }
}
