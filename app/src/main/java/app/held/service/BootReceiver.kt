package app.held.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            return
        }
        val sweep = OneTimeWorkRequestBuilder<SnoozeWorker>()
            .setInputData(workDataOf(SnoozeWorker.KEY_ID to -1L))
            .build()
        WorkManager.getInstance(context).enqueue(sweep)
    }
}
