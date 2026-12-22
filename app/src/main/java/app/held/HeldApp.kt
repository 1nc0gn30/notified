package app.held

import android.app.Application
import app.held.graph.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class HeldApp : Application() {
    lateinit var graph: AppGraph
        private set

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.notifier.ensureChannel()
        appScope.launch(Dispatchers.IO) {
            graph.tags.ensureSeeded()
            graph.aiEngine.refreshCatalog()
            val hour = graph.preferences.digestHour.first()
            app.held.service.DigestReceiver.schedule(this@HeldApp, hour)
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_CRITICAL && ::graph.isInitialized) {
            appScope.launch(Dispatchers.IO) { graph.aiEngine.unload() }
        }
    }
}
