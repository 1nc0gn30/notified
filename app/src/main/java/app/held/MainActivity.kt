package app.held

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.held.service.AppForegroundTracker
import app.held.service.OverlayHost
import app.held.ui.HeldRoot

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_START = "held_start"
    }

    private var startRoute by mutableStateOf<String?>(null)
    private var routeNonce by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as HeldApp).graph
        startRoute = intent?.getStringExtra(EXTRA_START)
        setContent { HeldRoot(graph, startRoute, routeNonce) }
    }

    override fun onResume() {
        super.onResume()
        AppForegroundTracker.setForeground(true)
        OverlayHost.refresh()
    }

    override fun onPause() {
        AppForegroundTracker.setForeground(false)
        OverlayHost.refresh()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val requested = intent.getStringExtra(EXTRA_START)
        if (!requested.isNullOrBlank()) {
            startRoute = requested
            routeNonce += 1
        }
    }
}
