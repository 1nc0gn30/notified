package app.held.domain.extract

/**
 * Distinguishes real human contacts from automated company senders, newsletters,
 * credit bureaus, and transactional notification bots so People Constellation,
 * Catch-Up Briefing, and Question detection stay focused on real people.
 */
object SenderFilter {
    private val exactAutomated = setOf(
        "reddit",
        "experian",
        "equifax",
        "transunion",
        "credit karma",
        "amazon",
        "amazon.com",
        "link",
        "haro",
        "happen",
        "lendingclub",
        "coastalcurb",
        "google",
        "apple",
        "microsoft",
        "paypal",
        "stripe",
        "github",
        "linkedin",
        "doordash",
        "uber",
        "uber eats",
        "instacart",
        "grubhub",
        "netflix",
        "spotify",
        "youtube",
        "instagram",
        "tiktok",
        "facebook",
        "x",
        "twitter",
        "discord",
        "slack",
        "chase",
        "bank of america",
        "wells fargo",
        "capital one",
        "american express",
        "coinbase",
        "robinhood",
        "product hunt",
        "substack",
        "medium",
        "openai",
        "anthropic",
        "netlify",
        "vercel",
        "cloudflare",
        "digitalocean",
        "aws",
        "android system",
        "google play",
        "play protect",
    )

    private val automatedFragments = listOf(
        "no-reply",
        "noreply",
        "do-not-reply",
        "donotreply",
        "newsletter",
        "digest",
        "notifications",
        "notification",
        "alert",
        "alerts",
        "billing",
        "invoice",
        "receipt",
        "support",
        "customer service",
        "helpdesk",
        "security",
        "account",
        "verify",
        "verification",
        "foundation",
        "formerly ",
        "lending",
        "credit",
        "bank",
        "insurance",
        "rewards",
        "deals",
        "offers",
        "marketing",
        "promotions",
        "promo",
        "team ",
        " team",
        " news",
        "weekly",
        "daily",
        "updates",
        "mailer",
        "automated",
        ".com",
        ".org",
        ".net",
        ".io",
        ".co",
        ".ai",
        ".tech",
    )

    fun isAutomatedSender(name: String?): Boolean {
        val clean = name?.trim().orEmpty()
        if (clean.length < 2) return true
        val lower = clean.lowercase()
        if (lower in exactAutomated) return true
        if (lower.startsWith("the ") && (lower.contains("foundation") || lower.contains("team") || lower.contains("times") || lower.contains("post"))) {
            return true
        }
        if (automatedFragments.any { lower.contains(it) }) return true
        if (clean.contains('@') && (lower.startsWith("info@") || lower.startsWith("hello@") || lower.startsWith("support@") || lower.startsWith("news@"))) {
            return true
        }
        return false
    }
}
