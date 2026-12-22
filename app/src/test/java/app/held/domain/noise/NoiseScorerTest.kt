package app.held.domain.noise

import app.held.domain.model.TagIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoiseScorerTest {
    @Test
    fun emptyWindowScoresZero() {
        val score = NoiseScorer.score(input(count = 0))
        assertEquals(0, score.score)
        assertNull(score.suggestion)
    }

    @Test
    fun muteLineForFortyTwoUnopenedSocialNotifications() {
        val score = NoiseScorer.score(
            input(
                app = "Instagram",
                count = 42,
                opened = 0,
                dismissed = 40,
                promo = 30,
                quiet = 5,
                dominant = TagIds.SOCIAL,
            ),
        )
        assertEquals(40, score.parts.volume)
        assertEquals(28, score.parts.dismiss)
        assertEquals(14, score.parts.promo)
        assertEquals(1, score.parts.quiet)
        assertEquals(83, score.score)
        assertEquals("Mute Instagram, 42 notifications this week, opened 0", score.suggestion)
    }

    @Test
    fun deliveryAppIsNotToldToMute() {
        val score = NoiseScorer.score(
            input(
                app = "DoorDash Driver",
                count = 42,
                opened = 0,
                dismissed = 40,
                dominant = TagIds.DELIVERY,
            ),
        )
        assertTrue(score.suggestion?.startsWith("Mute") != true)
        assertTrue(score.suggestion!!.contains("instead of muting"))
    }

    @Test
    fun openedNotificationsDoNotGetAMuteLine() {
        val score = NoiseScorer.score(
            input(app = "Instagram", count = 20, opened = 20, dominant = TagIds.SOCIAL),
        )
        assertEquals(26, score.score)
        assertNull(score.suggestion)
    }

    @Test
    fun aHandfulOfNotificationsStaysQuiet() {
        val score = NoiseScorer.score(input(count = 5, opened = 0, dismissed = 5, dominant = TagIds.SOCIAL))
        assertNull(score.suggestion)
    }

    @Test
    fun scoreCapsAtOneHundred() {
        val score = NoiseScorer.score(
            input(count = 30, opened = 0, dismissed = 30, promo = 30, quiet = 30, dominant = TagIds.SOCIAL),
        )
        assertEquals(100, score.score)
    }

    @Test
    fun ongoingStatusDoesNotInflateVolume() {
        val score = NoiseScorer.score(input(count = 30, ongoing = 30, dominant = TagIds.SYSTEM))
        assertEquals(0, score.parts.volume)
        assertEquals(0, score.score)
    }

    @Test
    fun promoHeavyAppSuggestsThePromoChannel() {
        val score = NoiseScorer.score(
            input(app = "Shop", count = 10, opened = 1, promo = 10, dominant = TagIds.PROMOTIONS),
        )
        assertEquals("Shop looks mostly like promotions. Mute its promo channel.", score.suggestion)
    }

    private fun input(
        app: String = "Instagram",
        count: Int,
        opened: Int = 0,
        dismissed: Int = 0,
        promo: Int = 0,
        quiet: Int = 0,
        ongoing: Int = 0,
        dominant: String? = TagIds.SOCIAL,
    ) = AppNoiseInput(
        packageName = "com.example",
        appName = app,
        windowLabel = "this week",
        notificationCount = count,
        openedCount = opened,
        dismissedWithoutOpenCount = dismissed,
        promoCount = promo,
        quietHoursCount = quiet,
        ongoingCount = ongoing,
        dominantTag = dominant,
    )
}
