package app.held.service

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.held.HeldApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class CarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? HeldApp ?: return
        val device = if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val name = runCatching { device?.name }.getOrNull().orEmpty()
        if (name.isBlank()) return
        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            try {
                val saved = app.graph.preferences.carName.first()
                if (saved.isBlank() || !name.contains(saved, ignoreCase = true)) return@launch
                val connected = intent.action == BluetoothDevice.ACTION_ACL_CONNECTED
                app.graph.focus.setEnabled(
                    enabled = connected,
                    triggerSource = "BLUETOOTH",
                    speakSummary = !connected,
                    label = "Drive · $name",
                )
            } finally {
                pending.finish()
            }
        }
    }
}
