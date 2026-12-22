package app.held.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.held.data.db.HeldDatabase
import app.held.data.repo.CapturePipeline
import app.held.data.repo.NotificationRepository
import app.held.data.repo.TagRepository
import app.held.data.repo.TodoRepository
import app.held.domain.model.CapturedNotification
import app.held.domain.model.TagIds
import app.held.domain.search.FtsQuery
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CaptureStoreTest {
    @Test
    fun updatesSameKeyAndFindsItBySearch() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = HeldDatabase.memory(context)
        val tags = TagRepository(db)
        val notifications = NotificationRepository(db)
        val todos = TodoRepository(db, context)
        val pipeline = CapturePipeline(notifications, tags, todos)
        val first = capture(
            key = "dd-1",
            packageName = "com.doordash.driver",
            appName = "DoorDash Driver",
            title = "Delivery offer",
            text = "Dasher is arriving",
        )
        pipeline.onPosted(first)
        pipeline.onPosted(first.copy(postedAt = first.postedAt + 1_000))
        val rows = db.notifications().allForExport(10)
        assertEquals(1, rows.size)
        assertEquals(0, rows[0].updateCount)

        pipeline.onPosted(
            first.copy(
                text = "Dasher is arriving now",
                bigText = "Dasher is arriving now",
                postedAt = first.postedAt + 2_000,
            ),
        )
        val updated = db.notifications().get(rows[0].id)
        assertEquals(1, updated!!.updateCount)
        val found = db.notifications().search(FtsQuery.toMatch("dasher")!!).first()
        assertEquals(1, found.size)
        assertEquals("Dasher is arriving now", found[0].text)

        val links = db.notificationTags().forNotifications(listOf(updated.id))
        assertEquals(true, links.any { it.tagId == TagIds.DELIVERY && it.source != "BLOCK" })
        assertNotNull(db.todos().byNotification(updated.id))

        pipeline.onPosted(first.copy(sbnKey = "summary", groupSummary = true))
        assertEquals(1, db.notifications().allForExport(10).size)
        val visible = db.notifications().observe(0, Long.MAX_VALUE, null, null).first()
        assertEquals(1, visible.size)
        db.close()
    }

    private fun capture(
        key: String,
        packageName: String,
        appName: String,
        title: String,
        text: String,
    ) = CapturedNotification(
        sbnKey = key,
        sbnId = 1,
        sbnTag = null,
        packageName = packageName,
        appName = appName,
        title = title,
        text = text,
        bigText = text,
        subText = null,
        category = "transport",
        channelId = "offers",
        channelName = "offers",
        postedAt = 1_700_000_000_000,
        ongoing = false,
        clearable = true,
        conversation = false,
        personName = null,
        groupKey = null,
        groupSummary = false,
        hiddenContent = false,
    )
}
