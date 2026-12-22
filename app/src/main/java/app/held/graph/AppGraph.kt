package app.held.graph

import android.app.Application
import app.held.ai.HeldAiEngine
import app.held.data.db.HeldDatabase
import app.held.data.export.BackupImporter
import app.held.data.export.Exporter
import app.held.data.prefs.HeldPreferences
import app.held.data.repo.CapturePipeline
import app.held.data.repo.InsightRepository
import app.held.data.repo.NotificationRepository
import app.held.data.repo.SampleSeeder
import app.held.data.repo.TagRepository
import app.held.data.repo.TodoRepository
import app.held.domain.model.DateRange
import app.held.domain.model.TagIds
import app.held.service.FocusController
import app.held.service.HeldNotifier
import app.held.service.ListenerConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

data class BrowseFilter(
    val range: DateRange = DateRange.WEEK,
    val packageName: String? = null,
    val tagId: String? = null,
)

class AppGraph(app: Application) {
    val db: HeldDatabase = HeldDatabase.create(app)
    val preferences = HeldPreferences(app)
    val tags = TagRepository(db)
    val notifications = NotificationRepository(db)
    val todos = TodoRepository(db, app)
    val pipeline = CapturePipeline(notifications, tags, todos, db, preferences)
    val insights = InsightRepository(db)
    val samples = SampleSeeder(pipeline, notifications)
    val notifier = HeldNotifier(app)
    val focus = FocusController(app, preferences, notifications, todos, notifier, db)
    val exporter = Exporter(app, notifications, tags, db, insights)
    val importer = BackupImporter(db)
    val aiEngine = HeldAiEngine(app, this)

    val range = MutableStateFlow(DateRange.WEEK)
    val packageName = MutableStateFlow<String?>(null)
    val tagId = MutableStateFlow<String?>(null)
    val filter = combine(range, packageName, tagId) { range, pkg, tag ->
        BrowseFilter(range, pkg, tag)
    }

    /**
     * Sweeps clearable promotional / social noise from Android's live shade while
     * keeping every record permanently archived inside Held.
     */
    suspend fun sweepNoiseFromShade(): Int {
        val keys = notifications.activeClearableKeysForTags(listOf(TagIds.PROMOTIONS, TagIds.SOCIAL))
        if (keys.isEmpty()) return 0
        return ListenerConnection.cancelNotifications(keys)
    }
}
