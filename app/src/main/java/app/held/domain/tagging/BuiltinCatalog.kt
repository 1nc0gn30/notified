package app.held.domain.tagging

import app.held.domain.model.RuleField
import app.held.domain.model.TagIds
import app.held.domain.model.TagRule

object BuiltinCatalog {
    fun rules(): List<TagRule> {
        val rules = mutableListOf<TagRule>()
        packages.forEach { (tag, pkgs) -> pkgs.forEach { rules += pkg(tag, it) } }
        prefixes.forEach { (tag, prefix) -> rules += prefix(tag, prefix) }
        categories.forEach { (category, tag) -> rules += category(tag, category) }
        rules += channel(TagIds.PROMOTIONS, "promo")
        rules += channel(TagIds.MESSAGES, "mail")
        rules += channel(TagIds.MESSAGES, "inbox")
        keywords.forEach { (tag, phrases) ->
            phrases.forEach { phrase -> rules += keyword(tag, phrase) }
        }
        return rules
    }

    private fun pkg(tag: String, packageName: String) = TagRule(
        id = "pkg:$packageName",
        tagId = tag,
        field = RuleField.PACKAGE,
        pattern = packageName,
        priority = 60,
        builtin = true,
    )

    private fun prefix(tag: String, prefix: String) = TagRule(
        id = "pre:$prefix",
        tagId = tag,
        field = RuleField.PACKAGE_PREFIX,
        pattern = prefix,
        priority = 55,
        builtin = true,
    )

    private fun category(tag: String, category: String) = TagRule(
        id = "cat:$category",
        tagId = tag,
        field = RuleField.CATEGORY,
        pattern = category,
        priority = 40,
        builtin = true,
    )

    private fun channel(tag: String, pattern: String) = TagRule(
        id = "ch:$tag:$pattern",
        tagId = tag,
        field = RuleField.CHANNEL,
        pattern = pattern,
        priority = 45,
        builtin = true,
    )

    private fun keyword(tag: String, phrase: String) = TagRule(
        id = "kw:$tag:$phrase",
        tagId = tag,
        field = RuleField.KEYWORD,
        pattern = phrase,
        priority = 30,
        builtin = true,
    )

    private val packages = mapOf(
        TagIds.MESSAGES to listOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms",
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "org.thunderdog.challegram",
            "com.facebook.orca",
            "org.thoughtcrime.securesms",
            "com.viber.voip",
            "jp.naver.line.android",
            "com.kakao.talk",
            "com.discord",
            "com.google.android.gm",
            "email.titan.app",
            "com.microsoft.office.outlook",
            "ch.protonmail.android",
            "net.thunderbird.android",
            "com.fsck.k9",
            "me.bluemail.mail",
            "com.readdle.spark",
            "com.google.android.apps.googlevoice",
            "chat.simplex.app",
        ),
        TagIds.WORK to listOf(
            "com.slack",
            "com.microsoft.teams",
            "com.google.android.apps.dynamite",
            "us.zoom.videomeetings",
            "com.asana.app",
            "com.todoist",
        ),
        TagIds.FINANCE to listOf(
            "com.paypal.android.p2pmobile",
            "com.venmo",
            "com.squareup.cash",
            "com.chase.sig.android",
            "com.infonow.bofa",
            "com.wf.wellsfargo",
            "com.citi.citimobile",
            "com.coinbase.android",
            "com.robinhood.android",
            "com.google.android.apps.walletnfcrel",
        ),
        TagIds.DELIVERY to listOf(
            "com.doordash.driver",
            "com.dd.doordash",
            "com.ubercab.driver",
            "com.ubercab.eats",
            "com.ubercab",
            "com.instacart.client",
            "com.instacart.shopper",
            "com.grubhub.android",
            "com.postmates.android",
            "com.amazon.rabbit",
        ),
        TagIds.SOCIAL to listOf(
            "com.instagram.android",
            "com.facebook.katana",
            "com.twitter.android",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.reddit.frontpage",
            "com.snapchat.android",
            "com.pinterest",
            "com.linkedin.android",
            "com.instagram.barcelona",
            "com.google.android.youtube",
        ),
        TagIds.SYSTEM to listOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.google.android.gms",
            "com.android.vending",
            "com.google.android.apps.wellbeing",
            "com.tailscale.ipn",
            "org.fdroid.fdroid",
        ),
        TagIds.SECURITY to listOf(
            "com.google.android.apps.authenticator2",
            "com.authy.authy",
            "com.azure.authenticator",
            "com.duosecurity.duomobile",
        ),
        TagIds.CALENDAR to listOf(
            "com.google.android.calendar",
            "com.samsung.android.calendar",
        ),
    )

    private val prefixes = listOf(
        TagIds.DELIVERY to "com.doordash.",
        TagIds.MESSAGES to "com.whatsapp",
        TagIds.SYSTEM to "tech.nullai.",
    )

    private val categories = listOf(
        "msg" to TagIds.MESSAGES,
        "email" to TagIds.MESSAGES,
        "social" to TagIds.SOCIAL,
        "promo" to TagIds.PROMOTIONS,
        "recommendation" to TagIds.PROMOTIONS,
        "event" to TagIds.CALENDAR,
        "alarm" to TagIds.SYSTEM,
        "transport" to TagIds.DELIVERY,
    )

    private val keywords = mapOf(
        TagIds.SECURITY to listOf(
            "verification code",
            "security code",
            "one-time password",
            "one time password",
            "one-time code",
            "one time code",
            "login code",
            "passcode",
            "auth code",
            "authentication code",
            "your code is",
            "otp",
            "2fa",
        ),
        TagIds.DELIVERY to listOf(
            "doordash",
            "door dash",
            "dasher",
            "uber eats",
            "grubhub",
            "instacart",
            "out for delivery",
            "delivery offer",
            "picked up",
        ),
        TagIds.PROMOTIONS to listOf(
            "% off",
            "sale",
            "limited time",
            "unsubscribe",
            "shop now",
            "exclusive offer",
            "promo",
        ),
        TagIds.CALENDAR to listOf(
            "meeting",
            "appointment",
            "starts in",
            "event reminder",
        ),
        TagIds.FINANCE to listOf(
            "direct deposit",
            "transaction",
            "your balance",
            "payment received",
            "statement",
        ),
        TagIds.WORK to listOf(
            "pull request",
            "standup",
        ),
    )
}
