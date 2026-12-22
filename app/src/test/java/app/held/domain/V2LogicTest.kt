package app.held.domain

import app.held.domain.access.PermissionId
import app.held.domain.access.PermissionPlan
import app.held.domain.access.PermissionSnapshot
import app.held.domain.access.SettingsDestination
import app.held.domain.backup.BackupCrypto
import app.held.domain.extract.ContentExtract
import app.held.domain.priority.PriorityScorer
import app.held.domain.priority.PriorityInput
import app.held.domain.smart.AutoGroup
import app.held.domain.smart.BubbleMotion
import app.held.domain.smart.BurstSummary
import app.held.domain.smart.Cooldown
import app.held.domain.smart.QuietHours
import app.held.domain.smart.RuleSuggester
import app.held.domain.smart.Streaks
import app.held.domain.smart.WeeklyTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V2LogicTest {
    @Test
    fun sideloadWithoutRestrictedSettingsSendsUserToAppInfo() {
        val snapshot = pixel(restricted = false, listener = false)
        val steps = PermissionPlan.steps(snapshot)
        val listener = steps.first { it.id == PermissionId.NOTIFICATION_LISTENER }
        assertTrue(listener.blockedByRestrictedSettings)
        assertEquals(SettingsDestination.APP_INFO, PermissionPlan.destination(listener, snapshot))
        assertFalse(steps.first { it.id == PermissionId.RESTRICTED_SETTINGS }.granted)
    }

    @Test
    fun listenerEnabledButDisconnectedAsksForRebind() {
        val snapshot = pixel(restricted = true, listener = true, connected = false)
        assertTrue(PermissionPlan.listenerNeedsRebind(snapshot))
        val step = PermissionPlan.steps(snapshot).first { it.id == PermissionId.NOTIFICATION_LISTENER }
        assertFalse(step.granted)
        assertEquals(SettingsDestination.NONE, PermissionPlan.destination(step, snapshot))
    }

    @Test
    fun olderThanAndroid13DoesNotAskForRestrictedSettings() {
        val snapshot = pixel(sdk = 29, restricted = false, listener = true, connected = true, notifications = true)
        assertTrue(PermissionPlan.steps(snapshot).none { it.id == PermissionId.RESTRICTED_SETTINGS })
    }

    @Test
    fun extractsCodeLinkDateAndAddress() {
        val bits = ContentExtract.extract(
            "Your code is 482193. Track at https://track.example/abc . Pickup 12/9 at 10 Main Street.",
        )
        assertEquals(listOf("482193"), bits.codes)
        assertEquals(listOf("https://track.example/abc"), bits.links)
        assertTrue(bits.dates.any { it.contains("12/9") })
        assertEquals(listOf("10 Main Street"), bits.addresses)
    }

    @Test
    fun orderNumberIsNotTreatedAsACode() {
        val bits = ContentExtract.extract("Order 123456 is out for delivery")
        assertTrue(bits.codes.isEmpty())
    }

    @Test
    fun priorityRisesWhenTheUserOpensAndFallsForIgnoredPromos() {
        val opened = PriorityScorer.score(
            PriorityInput(openedCount = 8, dismissedWithoutOpen = 2, total = 10, tags = setOf("messages"), hasCode = false, isQuestion = true),
        )
        val promo = PriorityScorer.score(
            PriorityInput(openedCount = 0, dismissedWithoutOpen = 40, total = 42, tags = setOf("promotions"), hasCode = false, isQuestion = false),
        )
        assertTrue(opened.score > promo.score)
        assertEquals(2, PriorityScorer.level(opened.score))
        assertTrue(promo.reason.contains("ignored"))
    }

    @Test
    fun bubbleSnapsToTheNearestEdgeAndDismissesAtTheBottom() {
        val left = BubbleMotion.snap(40, 200, 1000, 2000, 64)
        assertEquals(0, left.x)
        assertFalse(left.dismiss)
        val right = BubbleMotion.snap(800, 200, 1000, 2000, 64)
        assertEquals(936, right.x)
        val gone = BubbleMotion.snap(100, 1800, 1000, 2000, 64)
        assertTrue(gone.dismiss)
        assertTrue(BubbleMotion.inDismissZone(1800, 64, 2000))
    }

    @Test
    fun quietHoursWrapPastMidnight() {
        assertTrue(QuietHours.contains(23, 22, 7))
        assertTrue(QuietHours.contains(6, 22, 7))
        assertFalse(QuietHours.contains(12, 22, 7))
        assertFalse(QuietHours.contains(9, 9, 9))
    }

    @Test
    fun cooldownSuppressesRepeatsButNotCodes() {
        assertTrue(Cooldown.suppress(1_000, 1_000 + 5 * 60_000, 15, urgent = false))
        assertFalse(Cooldown.suppress(1_000, 1_000 + 5 * 60_000, 15, urgent = true))
        assertFalse(Cooldown.suppress(1_000, 1_000 + 20 * 60_000, 15, urgent = false))
    }

    @Test
    fun suggestsAKeywordWhenAnAppIsAlwaysCleared() {
        val suggestion = RuleSuggester.suggest("Instagram", opened = 0, dismissed = 20, sampleText = "Limited flash sale today")
        assertNotNull(suggestion)
        assertEquals("promotions", suggestion!!.tagId)
        assertTrue(suggestion.keyword.length >= 4)
    }

    @Test
    fun burstSummaryNeedsThreeLines() {
        assertNull(BurstSummary.summarize("Sam", listOf("hey", "you there")))
        val text = BurstSummary.summarize("Sam", listOf("hey", "you there", "grab milk"))
        assertTrue(text!!.contains("Sam sent 3 messages"))
        assertTrue(text.contains("grab milk"))
    }

    @Test
    fun streakAndTrend() {
        assertEquals(3, Streaks.current(setOf(5, 4, 3, 1), 5))
        assertEquals(0, Streaks.current(setOf(4), 5))
        assertEquals(50, WeeklyTrend.quieterPercent(10, 20))
        assertNull(WeeklyTrend.quieterPercent(20, 10))
    }

    @Test
    fun conversationsGroupSeparatelyFromTheApp() {
        val chat = AutoGroup.key("com.whatsapp", "Sam", conversation = true)
        val app = AutoGroup.key("com.whatsapp", "Sam", conversation = false)
        assertEquals("Sam", chat.person)
        assertNull(app.person)
    }

    @Test
    fun backupRoundTripAndWrongPassphraseFails() {
        val secret = "Held history".toByteArray()
        val sealed = BackupCrypto.encrypt("shift-key".toCharArray(), secret)
        assertEquals("Held history", BackupCrypto.decrypt("shift-key".toCharArray(), sealed).decodeToString())
        try {
            BackupCrypto.decrypt("nope".toCharArray(), sealed)
            throw AssertionError("wrong passphrase should fail")
        } catch (_: Exception) {
            // AES-GCM rejects a bad key.
        }
    }

    private fun pixel(
        sdk: Int = 36,
        restricted: Boolean,
        listener: Boolean,
        connected: Boolean = listener,
        notifications: Boolean = true,
    ) = PermissionSnapshot(
        sdk = sdk,
        restrictedSettingsAllowed = restricted,
        listenerEnabled = listener,
        listenerConnected = connected,
        notificationsGranted = notifications,
        overlayGranted = false,
        batteryUnrestricted = false,
        exactAlarmGranted = false,
        bluetoothGranted = false,
    )
}
