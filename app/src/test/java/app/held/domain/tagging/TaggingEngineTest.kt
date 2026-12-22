package app.held.domain.tagging

import app.held.domain.model.RuleField
import app.held.domain.model.TagIds
import app.held.domain.model.TagInput
import app.held.domain.model.TagRule
import app.held.domain.model.TagSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaggingEngineTest {
    private val rules = BuiltinCatalog.rules()

    @Test
    fun doorDashDriverIsDelivery() {
        val tags = TaggingEngine.tag(input(packageName = "com.doordash.driver", appName = "DoorDash Driver"), rules, emptyList())
        assertTrue(tags.any { it.tagId == TagIds.DELIVERY })
    }

    @Test
    fun whatsAppIsMessages() {
        val tags = TaggingEngine.tag(
            input(packageName = "com.whatsapp", appName = "WhatsApp", conversation = true, category = "msg"),
            rules,
            emptyList(),
        )
        assertTrue(tags.any { it.tagId == TagIds.MESSAGES })
    }

    @Test
    fun verificationCodeIsSecurity() {
        val tags = TaggingEngine.tag(
            input(packageName = "com.example.bank", appName = "Bank", text = "Your verification code is 044112"),
            rules,
            emptyList(),
        )
        assertTrue(tags.any { it.tagId == TagIds.SECURITY })
    }

    @Test
    fun percentOffIsPromotions() {
        val tags = TaggingEngine.tag(
            input(packageName = "com.example.shop", appName = "Shop", text = "50% off today only"),
            rules,
            emptyList(),
        )
        assertTrue(tags.any { it.tagId == TagIds.PROMOTIONS })
    }

    @Test
    fun saleDoesNotMatchSalesforce() {
        val tags = TaggingEngine.tag(
            input(packageName = "com.example.work", appName = "Work", title = "Salesforce login"),
            rules,
            emptyList(),
        )
        assertFalse(tags.any { it.tagId == TagIds.PROMOTIONS })
    }

    @Test
    fun eventCategoryIsCalendar() {
        val tags = TaggingEngine.tag(
            input(packageName = "com.example.cal", appName = "Cal", category = "event"),
            rules,
            emptyList(),
        )
        assertTrue(tags.any { it.tagId == TagIds.CALENDAR })
    }

    @Test
    fun slackIsWork() {
        val tags = TaggingEngine.tag(input(packageName = "com.slack", appName = "Slack"), rules, emptyList())
        assertTrue(tags.any { it.tagId == TagIds.WORK })
    }

    @Test
    fun instagramIsSocial() {
        val tags = TaggingEngine.tag(input(packageName = "com.instagram.android", appName = "Instagram"), rules, emptyList())
        assertTrue(tags.any { it.tagId == TagIds.SOCIAL })
    }

    @Test
    fun promoChannelMatches() {
        val tags = TaggingEngine.tag(
            input(packageName = "com.example.mail", appName = "Mail", channelName = "promo_offers"),
            rules,
            emptyList(),
        )
        assertTrue(tags.any { it.tagId == TagIds.PROMOTIONS })
    }

    @Test
    fun userKeywordRuleIsApplied() {
        val custom = TagRule(
            id = "user:route",
            tagId = "routes",
            field = RuleField.KEYWORD,
            pattern = "route",
            priority = 100,
            builtin = false,
        )
        val tags = TaggingEngine.tag(
            input(packageName = "com.example.nav", appName = "Nav", text = "New route available"),
            rules + custom,
            emptyList(),
        )
        val match = tags.first { it.tagId == "routes" }
        assertEquals(TagSource.USER_RULE, match.source)
    }

    @Test
    fun appDefaultIsAppliedWhenNoRuleHits() {
        val tags = TaggingEngine.tag(
            input(packageName = "com.example.creditunion", appName = "Credit Union"),
            rules,
            listOf(TagIds.FINANCE),
        )
        val match = tags.first { it.tagId == TagIds.FINANCE }
        assertEquals(TagSource.APP_DEFAULT, match.source)
    }

    @Test
    fun disabledPackageRuleDoesNotMatch() {
        val disabled = rules.map { rule ->
            if (rule.pattern == "com.instagram.android") rule.copy(enabled = false) else rule
        }
        val tags = TaggingEngine.tag(
            input(packageName = "com.instagram.android", appName = "Instagram"),
            disabled,
            emptyList(),
        )
        assertFalse(tags.any { it.tagId == TagIds.SOCIAL })
    }

    @Test
    fun slackMessageWithOtpGetsBothTags() {
        val tags = TaggingEngine.tag(
            input(packageName = "com.slack", appName = "Slack", text = "Your verification code is 991100"),
            rules,
            emptyList(),
        )
        assertTrue(tags.any { it.tagId == TagIds.WORK })
        assertTrue(tags.any { it.tagId == TagIds.SECURITY })
    }

    private fun input(
        packageName: String,
        appName: String,
        title: String? = null,
        text: String? = null,
        category: String? = null,
        channelName: String? = null,
        conversation: Boolean = false,
    ) = TagInput(
        packageName = packageName,
        appName = appName,
        title = title,
        text = text,
        bigText = null,
        category = category,
        channelId = null,
        channelName = channelName,
        conversation = conversation,
    )
}
