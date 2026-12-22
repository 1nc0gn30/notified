package app.held.domain

import app.held.domain.capture.ActiveCapture
import app.held.domain.capture.CaptureDedup
import app.held.domain.capture.DedupAction
import app.held.domain.export.ExportFormatter
import app.held.domain.model.ExportNotification
import app.held.domain.search.FtsQuery
import app.held.domain.time.TimeBuckets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class SupportLogicTest {
    @Test
    fun dedupDecisions() {
        assertEquals(DedupAction.INSERT, CaptureDedup.decide(null, "a"))
        assertEquals(DedupAction.TOUCH, CaptureDedup.decide(ActiveCapture("a"), "a"))
        assertEquals(DedupAction.UPDATE, CaptureDedup.decide(ActiveCapture("a"), "b"))
    }

    @Test
    fun contentHashIsStable() {
        val first = CaptureDedup.contentHash("Hi", "There", null, "msg", "ch", "Sam", false)
        val second = CaptureDedup.contentHash("Hi", "There", null, "msg", "ch", "Sam", false)
        val changed = CaptureDedup.contentHash("Hi", "Later", null, "msg", "ch", "Sam", false)
        assertEquals(first, second)
        assertTrue(first != changed)
    }

    @Test
    fun ftsQuerySanitizes() {
        assertEquals("door* dash*", FtsQuery.toMatch("Door Dash!"))
        assertEquals("otp* code*", FtsQuery.toMatch("otp code"))
        assertNull(FtsQuery.toMatch("a"))
        assertNull(FtsQuery.toMatch("  "))
    }

    @Test
    fun heatmapBucketUsesLocalMonday() {
        val zone = ZoneId.of("America/Chicago")
        val instant = Instant.parse("2026-12-07T15:30:00Z")
        val (day, hour) = TimeBuckets.cell(instant.toEpochMilli(), zone)
        assertEquals(0, day)
        assertEquals(9, hour)
        assertFalse(TimeBuckets.isQuietHour(instant.toEpochMilli(), zone))
        val night = ZonedDateTime.of(2026, 12, 7, 23, 0, 0, 0, zone).toInstant()
        assertTrue(TimeBuckets.isQuietHour(night.toEpochMilli(), zone))
    }

    @Test
    fun tomorrowMorningIsEightAm() {
        val zone = ZoneId.of("America/Chicago")
        val now = ZonedDateTime.of(2026, 12, 9, 15, 0, 0, 0, zone).toInstant().toEpochMilli()
        val morning = TimeBuckets.tomorrowMorning(now, zone)
        val zoned = Instant.ofEpochMilli(morning).atZone(zone)
        assertEquals(10, zoned.dayOfMonth)
        assertEquals(8, zoned.hour)
        assertEquals(0, zoned.minute)
    }

    @Test
    fun csvQuotesCommasAndJsonEscapes() {
        val row = ExportNotification(
            id = 1,
            packageName = "com.example",
            appName = "Shop",
            title = "Hello, \"friend\"",
            text = "line\nbreak",
            bigText = null,
            category = null,
            channelId = null,
            channelName = null,
            postedAt = 10,
            removedAt = null,
            removalReason = null,
            ongoing = false,
            conversation = false,
            personName = null,
            openedAt = null,
            tags = listOf("promotions"),
            updateCount = 0,
        )
        val csv = ExportFormatter.toCsv(listOf(row))
        assertTrue(csv.contains("\"Hello, \"\"friend\"\"\""))
        val json = ExportFormatter.toJson(99, listOf(row))
        assertTrue(json.contains("\\n"))
        assertTrue(json.contains("\\\"friend\\\""))
        assertTrue(json.contains("\"exportedAt\": 99"))
    }
}
