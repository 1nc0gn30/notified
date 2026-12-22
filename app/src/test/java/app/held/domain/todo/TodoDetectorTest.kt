package app.held.domain.todo

import app.held.domain.model.TagIds
import app.held.domain.model.TodoKind
import app.held.domain.model.TodoSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoDetectorTest {
    @Test
    fun otpExtractsCodeAndTenMinuteExpiry() {
        val todo = TodoDetector.detect(
            signal(app = "Chase", text = "Your code is 482193", postedAt = 1_000_000),
        )
        assertEquals(TodoKind.OTP, todo!!.kind)
        assertEquals("Code 482193 · Chase", todo.title)
        assertEquals(1_000_000 + TodoDetector.OTP_TTL_MS, todo.expiresAt)
    }

    @Test
    fun orderNumberIsDeliveryNotOtp() {
        val todo = TodoDetector.detect(
            signal(
                app = "DoorDash Driver",
                packageName = "com.doordash.driver",
                text = "Order 123456 is out for delivery",
                tags = setOf(TagIds.DELIVERY),
            ),
        )
        assertEquals(TodoKind.DELIVERY, todo!!.kind)
        assertTrue(todo.expiresAt == null)
    }

    @Test
    fun missedCallUsesThePerson() {
        val todo = TodoDetector.detect(
            signal(app = "Phone", title = "Missed call", text = "Missed call from Alex", person = "Alex", category = "call"),
        )
        assertEquals(TodoKind.MISSED_CALL, todo!!.kind)
        assertEquals("Missed call · Alex", todo.title)
    }

    @Test
    fun questionFromAPerson() {
        val todo = TodoDetector.detect(
            signal(
                app = "Messages",
                text = "Can you grab oat milk?",
                person = "Sam",
                conversation = true,
                tags = setOf(TagIds.MESSAGES),
                category = "msg",
            ),
        )
        assertEquals(TodoKind.QUESTION, todo!!.kind)
        assertEquals("Sam asked", todo.title)
    }

    @Test
    fun marketingQuestionIsNotATodo() {
        val todo = TodoDetector.detect(
            signal(
                app = "Shop",
                text = "Ready for a deal?",
                conversation = true,
                tags = setOf(TagIds.PROMOTIONS),
                category = "promo",
            ),
        )
        assertNull(todo)
    }

    @Test
    fun calendarEvent() {
        val todo = TodoDetector.detect(
            signal(app = "Calendar", title = "Shift handoff", text = "Meeting starts in 30 min", category = "event"),
        )
        assertEquals(TodoKind.CALENDAR, todo!!.kind)
        assertEquals("Shift handoff", todo.title)
    }

    @Test
    fun reminder() {
        val todo = TodoDetector.detect(
            signal(app = "Slack", title = "Reminder", text = "Don't forget the inventory count", category = "reminder"),
        )
        assertEquals(TodoKind.REMINDER, todo!!.kind)
    }

    @Test
    fun actionRequired() {
        val todo = TodoDetector.detect(
            signal(app = "Work", text = "Action required: approve the timesheet"),
        )
        assertEquals(TodoKind.ACTION, todo!!.kind)
    }

    @Test
    fun hiddenContentIsNotATodo() {
        assertNull(TodoDetector.detect(signal(app = "Bank", title = null, text = null)))
    }

    @Test
    fun systemChargingIsNotATodo() {
        assertNull(
            TodoDetector.detect(
                signal(app = "Android System", text = "USB debugging connected", tags = setOf(TagIds.SYSTEM)),
            ),
        )
    }

    private fun signal(
        app: String,
        packageName: String = "com.example.app",
        title: String? = null,
        text: String? = null,
        category: String? = null,
        person: String? = null,
        conversation: Boolean = false,
        ongoing: Boolean = false,
        tags: Set<String> = emptySet(),
        postedAt: Long = 5_000,
    ) = TodoSignal(
        packageName = packageName,
        appName = app,
        title = title,
        text = text,
        bigText = null,
        category = category,
        personName = person,
        conversation = conversation,
        ongoing = ongoing,
        tags = tags,
        postedAt = postedAt,
    )
}
