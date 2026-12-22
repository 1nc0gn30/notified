package app.held.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.held.HeldApp
import app.held.MainActivity
import app.held.data.prefs.ThemeMode
import app.held.domain.model.DateRange
import app.held.service.HeldNotificationListener
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w411dp-h914dp-xxhdpi")
class ScreenShotTest {
    @Before
    fun seed(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<HeldApp>()
        val graph = context.graph
        graph.preferences.setOnboarded(true)
        graph.preferences.setTheme(ThemeMode.DARK)
        graph.samples.load(System.currentTimeMillis())
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "${context.packageName}/${HeldNotificationListener::class.java.name}",
        )
    }

    @Test
    fun timeline() {
        val graph = ApplicationProvider.getApplicationContext<HeldApp>().graph
        runBlocking {
            graph.notifications.observe(
                DateRange.WEEK,
                null,
                null,
                System.currentTimeMillis(),
                ZoneId.systemDefault(),
            ).first()
        }
        capture("timeline", "v3_timeline.png")
    }

    @Test
    fun todos() = capture("todos", "v3_todos.png")

    @Test
    fun insights() = capture("insights", "v3_insights.png")

    @Test
    fun insightsFlow() = capture("insights_flow", "v3_insights_flow.png")

    @Test
    fun insightsPulse() = capture("insights_pulse", "v3_insights_pulse.png")

    @Test
    fun insightsPeople() = capture("insights_people", "v3_insights_people.png")

    @Test
    fun briefing() = capture("briefing", "v3_briefing.png")

    @Test
    fun search() = capture("search", "v3_search.png")

    @Test
    fun timelineLight() {
        val context = ApplicationProvider.getApplicationContext<HeldApp>()
        runBlocking { context.graph.preferences.setTheme(ThemeMode.LIGHT) }
        try {
            capture("timeline", "v3_timeline_light.png")
        } finally {
            runBlocking { context.graph.preferences.setTheme(ThemeMode.DARK) }
        }
    }

    @Test
    fun library() = capture("library", "v3_rules.png")

    @Test
    fun settings() = capture("settings", "v3_settings.png")

    @Test
    fun aiAgent() = capture("ai", "v4_ai.png")

    @Test
    fun aiAgentLight() {
        val context = ApplicationProvider.getApplicationContext<HeldApp>()
        runBlocking { context.graph.preferences.setTheme(ThemeMode.LIGHT) }
        try {
            capture("ai", "v4_ai_light.png")
        } finally {
            runBlocking { context.graph.preferences.setTheme(ThemeMode.DARK) }
        }
    }

    @Test
    fun todosLight() {
        val context = ApplicationProvider.getApplicationContext<HeldApp>()
        runBlocking { context.graph.preferences.setTheme(ThemeMode.LIGHT) }
        try {
            capture("todos", "v4_todos_light.png")
        } finally {
            runBlocking { context.graph.preferences.setTheme(ThemeMode.DARK) }
        }
    }

    @Test
    fun insightsLight() {
        val context = ApplicationProvider.getApplicationContext<HeldApp>()
        runBlocking { context.graph.preferences.setTheme(ThemeMode.LIGHT) }
        try {
            capture("insights", "v4_insights_light.png")
        } finally {
            runBlocking { context.graph.preferences.setTheme(ThemeMode.DARK) }
        }
    }

    @Test
    fun permissions() {
        val context = ApplicationProvider.getApplicationContext<HeldApp>()
        runBlocking { context.graph.preferences.setOnboarded(false) }
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.use { it.onActivity { activity -> idle(); saveView(activity, "v3_permissions.png") } }
        runBlocking { context.graph.preferences.setOnboarded(true) }
    }

    private fun capture(route: String, name: String) {
        val context = ApplicationProvider.getApplicationContext<HeldApp>()
        val intent = Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_START, route)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                idle()
                saveView(activity, name)
            }
        }
    }

    private fun saveView(activity: android.app.Activity, name: String) {
        val view = activity.window.decorView
        val width = view.width.takeIf { it > 0 } ?: 1080
        val height = view.height.takeIf { it > 0 } ?: 2400
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        val dir = artifactsDir()
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun idle() {
        val shadow = Shadows.shadowOf(Looper.getMainLooper())
        repeat(20) {
            Thread.sleep(150)
            shadow.idle()
        }
    }

    private fun artifactsDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        val root = if (cwd.name == "app") cwd.parentFile ?: cwd else cwd
        return File(root, "artifacts/v3")
    }
}
