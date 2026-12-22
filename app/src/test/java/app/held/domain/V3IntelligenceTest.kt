package app.held.domain

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.held.data.db.HeldDatabase
import app.held.data.db.SmartRuleEntity
import app.held.data.export.BackupImporter
import app.held.domain.backup.BackupCrypto
import app.held.domain.export.ExportFormatter
import app.held.domain.export.ExportTodo
import app.held.domain.extract.ContentExtract
import app.held.domain.model.CapturedNotification
import app.held.domain.model.ExportNotification
import app.held.domain.model.TagIds
import app.held.domain.model.TodoKind
import app.held.domain.model.TodoSignal
import app.held.domain.noise.AppNoiseInput
import app.held.domain.noise.DeliveryShiftMetrics
import app.held.domain.noise.NoiseIntelligence
import app.held.domain.noise.NoiseScorer
import app.held.domain.priority.DetailedPriorityInput
import app.held.domain.priority.PriorityScorer
import app.held.domain.smart.SmartRuleEngine
import app.held.domain.todo.TodoDetector
import app.held.service.FocusController
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V3IntelligenceTest {
    @Test
    fun extractsDeliveryOfferEconomicsAndTracking() {
        val bits = ContentExtract.extract("Delivery offer · \$8.50 for 2.1 mi · UPS 1Z999AA10123456784 · Call 757-555-0199")
        assertEquals(listOf(8.5), bits.amounts)
        assertEquals(listOf(2.1), bits.distancesMiles)
        assertEquals(4.05, bits.dollarsPerMile!!, 0.02)
        assertEquals(listOf("1Z999AA10123456784"), bits.trackingNumbers)
        assertEquals(listOf("757-555-0199"), bits.phones)
        assertTrue(bits.formattedOfferSummary()!!.contains("\$4.05/mi"))
    }

    @Test
    fun questionTodoUsesMessageBodyNotSenderTitle() {
        val candidate = TodoDetector.detect(
            TodoSignal(
                packageName = "com.google.android.apps.messaging",
                appName = "Messages",
                title = "Sam",
                text = "Can you grab oat milk on the way home?",
                bigText = null,
                category = "msg",
                personName = "Sam",
                conversation = true,
                ongoing = false,
                tags = setOf(TagIds.MESSAGES),
                postedAt = 10_000L,
            ),
        )
        assertNotNull(candidate)
        assertEquals(TodoKind.QUESTION, candidate!!.kind)
        assertEquals("Sam asked", candidate.title)
        assertEquals("Can you grab oat milk on the way home?", candidate.detail)
    }

    @Test
    fun detailedPriorityBoostsVipAndDecaysExpiredCodes() {
        val vip = PriorityScorer.scoreDetailed(
            DetailedPriorityInput(openedCount = 1, dismissedWithoutOpen = 0, total = 1, tags = setOf(TagIds.MESSAGES), hasCode = false, isVip = true),
        )
        val expiredOtp = PriorityScorer.scoreDetailed(
            DetailedPriorityInput(openedCount = 0, dismissedWithoutOpen = 0, total = 1, tags = setOf(TagIds.SECURITY), hasCode = true, codeExpired = true),
        )
        assertTrue(vip.score >= 80)
        assertTrue(vip.reason.contains("VIP"))
        assertTrue(expiredOtp.score < 50)
        assertTrue(expiredOtp.reason.contains("expired"))
    }

    @Test
    fun confidenceWeightingPreventsSinglePromoFromBeatingVolumeNoise() {
        val ig = NoiseScorer.score(AppNoiseInput("com.ig", "Instagram", "this week", 42, 0, 42, 30, 5, 0, TagIds.SOCIAL))
        val singleGmail = NoiseScorer.score(AppNoiseInput("com.gm", "Gmail", "this week", 1, 0, 1, 1, 0, 0, TagIds.PROMOTIONS))
        val summary = NoiseIntelligence.summarize(listOf(singleGmail, ig), List(7) { IntArray(24) })
        assertEquals("Instagram", summary.topMuteCandidate?.appName)
        assertTrue(NoiseIntelligence.confidenceScore(ig) > NoiseIntelligence.confidenceScore(singleGmail))
    }

    @Test
    fun deliveryShiftAnalyticsAndSpokenBriefingWork() {
        val metrics = NoiseIntelligence.analyzeDeliveries(
            listOf(
                "Delivery offer · \$8.50 · 2.1 mi",
                "Delivery offer · \$11.50 · 4.0 mi",
            ),
        )
        assertEquals(2, metrics.offerCount)
        assertEquals(20.0, metrics.totalValueDollars, 0.01)
        assertEquals(10.0, metrics.averageOfferDollars, 0.01)
        assertNotNull(metrics.averageDollarsPerMile)

        val spoken = FocusController.buildSpokenBriefing(9, 2, listOf("DoorDash Driver" to 5, "Messages" to 2), metrics)
        assertTrue(spoken.contains("9 notifications"))
        assertTrue(spoken.contains("2 delivery offers"))
        assertTrue(spoken.contains("per mile"))
    }

    @Test
    fun smartRuleEngineMatchesRegexAndGuards() {
        val rule = SmartRuleEntity(
            id = "r1",
            name = "Sweep high-volume sales",
            enabled = true,
            packagePattern = "instagram",
            channelPattern = "promo",
            keywordPattern = "\\d+%\\s*off",
            regexMode = true,
            tagId = TagIds.PROMOTIONS,
            action = "AUTO_DISMISS_SHADE",
            quietHoursOnly = false,
            drivingOnly = true,
            cooldownMinutes = 0,
            hitCount = 0,
            lastHitAt = null,
            createdAt = 1L,
        )
        val cap = CapturedNotification(
            sbnKey = "k1",
            sbnId = 1,
            sbnTag = null,
            packageName = "com.instagram.android",
            appName = "Instagram",
            title = "Flash Sale",
            text = "Get 40% off tonight!",
            bigText = null,
            subText = null,
            category = "promo",
            channelId = "promotions",
            channelName = "Promotions",
            postedAt = 100_000L,
            ongoing = false,
            clearable = true,
            conversation = false,
            personName = null,
            groupKey = null,
            groupSummary = false,
            hiddenContent = false,
        )
        val whileNotDriving = SmartRuleEngine.evaluate(cap, listOf(rule), 100_000L, inQuietHours = false, inDrivingMode = false)
        assertFalse(whileNotDriving.autoDismissShade)

        val whileDriving = SmartRuleEngine.evaluate(cap, listOf(rule), 100_000L, inQuietHours = false, inDrivingMode = true)
        assertTrue(whileDriving.autoDismissShade)
        assertEquals(listOf("r1"), whileDriving.matchedRuleIds)
    }

    @Test
    fun backupExportAndEncryptedRestoreRoundTripDeduplicates() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = HeldDatabase.memory(context)
        val importer = BackupImporter(db)

        val json = ExportFormatter.toJson(
            exportedAt = 1_700_000_000_000L,
            rows = listOf(
                ExportNotification(
                    id = 10,
                    packageName = "com.chase.sig.android",
                    appName = "Chase",
                    title = "Alert",
                    text = "Deposit received",
                    bigText = "Deposit received \$450.00",
                    category = null,
                    channelId = "alerts",
                    channelName = "Alerts",
                    postedAt = 1_700_000_000_000L,
                    removedAt = null,
                    removalReason = null,
                    ongoing = false,
                    conversation = false,
                    personName = null,
                    openedAt = null,
                    tags = listOf("finance"),
                    updateCount = 0,
                ),
            ),
            todos = listOf(
                ExportTodo(1, 10, "ACTION", "Review deposit", "Deposit received \$450.00", 1_700_000_000_000L, null, "OPEN", true, null),
            ),
        )
        val sealed = BackupCrypto.encrypt("my-pass".toCharArray(), json.toByteArray())
        val first = importer.restoreEncrypted("my-pass".toCharArray(), sealed)
        assertEquals(1, first.importedNotifications)
        assertEquals(1, first.importedTodos)

        // Second restore skips duplicate cleanly without wiping or duplicating!
        val second = importer.restoreJson(json)
        assertEquals(0, second.importedNotifications)
        assertEquals(1, second.skippedDuplicates)
        assertEquals(1, db.notifications().totalCount())

        // Verify Obsidian Markdown output
        val md = ExportFormatter.toObsidianMarkdown(1_700_000_000_000L, emptyList(), emptyList(), emptyList())
        assertTrue(md.contains("---"))
        assertTrue(md.contains("# Held Digest"))
        db.close()
    }

    @Test
    fun insightRepositoryLoadsFullMapAndDeliveryMetrics() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = HeldDatabase.memory(context)
        val tags = app.held.data.repo.TagRepository(db)
        val notifications = app.held.data.repo.NotificationRepository(db)
        val todos = app.held.data.repo.TodoRepository(db, context)
        val pipeline = app.held.data.repo.CapturePipeline(notifications, tags, todos, db, null)
        val seeder = app.held.data.repo.SampleSeeder(pipeline, notifications)
        val now = System.currentTimeMillis()
        seeder.load(now)

        val repo = app.held.data.repo.InsightRepository(db)
        val bundle = repo.load(app.held.domain.model.DateRange.WEEK, now, java.time.ZoneId.systemDefault())
        assertTrue("Expected scores, got ${bundle.scores.size}", bundle.scores.isNotEmpty())
        assertTrue("Expected edges, got ${bundle.edges.size}", bundle.edges.isNotEmpty())
        assertTrue("Expected channels", bundle.channels.isNotEmpty())
        assertTrue("Expected people", bundle.people.isNotEmpty())
        assertTrue("Expected hourly signal", bundle.hourlySignal.isNotEmpty())
        assertTrue("Expected delivery offers", bundle.deliveryMetrics.offerCount > 0)
        assertTrue("Expected top mute candidate", bundle.snr.topMuteCandidate != null)

        // Verify Live Rule Dry-Run Simulator against seeded database
        val pool = db.notifications().recentForPreview(250)
        val igRule = SmartRuleEntity(
            id = "sim",
            name = "Sim IG",
            enabled = true,
            packagePattern = "instagram",
            channelPattern = null,
            keywordPattern = null,
            regexMode = false,
            tagId = TagIds.PROMOTIONS,
            action = "AUTO_DISMISS_SHADE",
            quietHoursOnly = false,
            drivingOnly = false,
            cooldownMinutes = 0,
            hitCount = 0,
            lastHitAt = null,
            createdAt = now,
        )
        val simHits = SmartRuleEngine.previewMatches(igRule, pool, now)
        assertEquals(42, simHits.size)

        // Verify FTS4 Rebuild Index restores exact full-text search
        val indexed = db.rebuildSearchIndex()
        assertTrue("Expected >= 60 indexed rows, got $indexed", indexed >= 60)
        db.close()
    }

    @Test
    fun burstDetectorCatchesRapidUnopenedSpikes() {
        val now = 2_000_000_000L
        val spike = (0 until 6).map { idx ->
            app.held.data.db.NotificationEntity(
                id = idx.toLong() + 1,
                sbnKey = "ig-$idx",
                sbnId = idx,
                sbnTag = null,
                packageName = "com.instagram.android",
                appName = "Instagram",
                title = "New post",
                text = "Promo $idx",
                bigText = null,
                subText = null,
                category = "promo",
                channelId = "promo",
                channelName = "Promo",
                postedAt = now - idx * 60_000L,
                updatedAt = now - idx * 60_000L,
                removedAt = null,
                removalReason = null,
                ongoing = false,
                clearable = true,
                conversation = false,
                personName = null,
                groupKey = null,
                hiddenContent = false,
                updateCount = 0,
                contentHash = "h$idx",
                openedAt = null,
            )
        }
        val alerts = app.held.domain.smart.BurstDetector.detect(spike, now)
        assertEquals(1, alerts.size)
        assertEquals("Instagram", alerts.first().appName)
        assertEquals(6, alerts.first().countInWindow)
    }

    @Test
    fun calendarDeadlineParserExtractsRelativeAndExplicitTimes() {
        val zone = java.time.ZoneId.of("America/New_York")
        val base = java.time.ZonedDateTime.of(2026, 12, 9, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        val inThirty = ContentExtract.parseCalendarTimeMillis("Shift handoff starts in 30 min", base, zone)
        assertEquals(base + 30 * 60_000L, inThirty)

        val tomorrowMorning = ContentExtract.parseCalendarTimeMillis("Dentist tomorrow at 9:30 AM", base, zone)
        assertNotNull(tomorrowMorning)
        val zdt = java.time.Instant.ofEpochMilli(tomorrowMorning!!).atZone(zone)
        assertEquals(10, zdt.dayOfMonth)
        assertEquals(9, zdt.hour)
        assertEquals(30, zdt.minute)
    }

    @Test
    fun offerGradingClassifiesEconomicsTiers() {
        val gradeS = ContentExtract.extract("DoorDash offer \$12.00 for 3.2 mi")
        val gradeA = ContentExtract.extract("DoorDash offer \$8.40 for 4.0 mi")
        val gradeB = ContentExtract.extract("DoorDash offer \$6.40 for 4.0 mi")
        val gradeC = ContentExtract.extract("DoorDash offer \$4.00 for 5.0 mi")

        assertEquals("S", gradeS.offerGrade())
        assertEquals("A", gradeA.offerGrade())
        assertEquals("B", gradeB.offerGrade())
        assertEquals("C", gradeC.offerGrade())
        assertTrue(gradeS.formattedOfferSummary()!!.startsWith("S · "))
    }

    @Test
    fun vaultQueryEngineParsesNaturalLanguageAndOperators() {
        val q1 = app.held.domain.search.VaultQueryEngine.parse("unread messages from sam")
        assertTrue(q1.onlyUnread)
        assertEquals("messages", q1.tagFilter)
        assertEquals("sam", q1.fromFilter)
        assertTrue(q1.hasStructuredFilters())

        val q2 = app.held.domain.search.VaultQueryEngine.parse("app:doordash min:\$2/mi over \$8")
        assertEquals("doordash", q2.appFilter)
        assertEquals(2.0, q2.minDollarsPerMile!!, 0.01)
        assertEquals(8.0, q2.minDollars!!, 0.01)
        assertTrue(q2.requireOffer)

        val now = 2_000_000_000L
        val samMsg = app.held.data.db.NotificationEntity(
            id = 1, sbnKey = "m1", sbnId = 1, sbnTag = null,
            packageName = "com.google.android.apps.messaging", appName = "Messages",
            title = "Sam", text = "Can you grab oat milk?", bigText = null, subText = null,
            category = "msg", channelId = "msg", channelName = "Messages",
            postedAt = now, updatedAt = now, removedAt = null, removalReason = null,
            ongoing = false, clearable = true, conversation = true, personName = "Sam",
            groupKey = null, hiddenContent = false, updateCount = 0, contentHash = "c1", openedAt = null,
        )
        val goodOffer = app.held.data.db.NotificationEntity(
            id = 2, sbnKey = "d1", sbnId = 2, sbnTag = null,
            packageName = "com.doordash.driverapp", appName = "DoorDash Driver",
            title = "New Offer", text = "Earn \$11.50 for 3.0 mi", bigText = null, subText = null,
            category = null, channelId = "offers", channelName = "Offers",
            postedAt = now, updatedAt = now, removedAt = null, removalReason = null,
            ongoing = false, clearable = true, conversation = false, personName = null,
            groupKey = null, hiddenContent = false, updateCount = 0, contentHash = "c2", openedAt = null,
        )
        val weakOffer = goodOffer.copy(id = 3, sbnKey = "d2", text = "Earn \$5.00 for 4.5 mi", contentHash = "c3")

        val tags = mapOf(1L to setOf(TagIds.MESSAGES), 2L to setOf(TagIds.DELIVERY), 3L to setOf(TagIds.DELIVERY))
        val hits1 = app.held.domain.search.VaultQueryEngine.filter(q1, listOf(samMsg, goodOffer, weakOffer), tags, setOf("sam"))
        assertEquals(listOf(1L), hits1.map { it.id })

        val hits2 = app.held.domain.search.VaultQueryEngine.filter(q2, listOf(samMsg, goodOffer, weakOffer), tags, setOf("sam"))
        assertEquals(listOf(2L), hits2.map { it.id })
    }

    @Test
    fun briefingBuilderCompilesUrgentPeopleDeliveryAndNoise() {
        val now = 2_000_000_000L
        val otp = app.held.data.db.NotificationEntity(
            id = 1, sbnKey = "k1", sbnId = 1, sbnTag = null,
            packageName = "com.chase.sig.android", appName = "Chase",
            title = "Verification code", text = "Your one-time code is 492817", bigText = null, subText = null,
            category = null, channelId = "sec", channelName = "Security",
            postedAt = now - 60_000L, updatedAt = now - 60_000L, removedAt = null, removalReason = null,
            ongoing = false, clearable = true, conversation = false, personName = null,
            groupKey = null, hiddenContent = false, updateCount = 0, contentHash = "h1", openedAt = null,
        )
        val sam = otp.copy(
            id = 2, sbnKey = "k2", packageName = "com.google.android.apps.messaging", appName = "Messages",
            title = "Sam", text = "Are you near the store?", personName = "Sam", conversation = true, contentHash = "h2",
        )
        val promo = otp.copy(
            id = 3, sbnKey = "k3", packageName = "com.instagram.android", appName = "Instagram",
            title = "Flash deal", text = "40% off tonight", personName = null, conversation = false, contentHash = "h3",
        )
        val dd = otp.copy(
            id = 4, sbnKey = "k4", packageName = "com.doordash.driverapp", appName = "DoorDash Driver",
            title = "Delivery offer", text = "\$10.50 for 2.8 mi", personName = null, conversation = false, contentHash = "h4",
        )
        val tags = mapOf(
            1L to setOf(TagIds.SECURITY),
            2L to setOf(TagIds.MESSAGES),
            3L to setOf(TagIds.PROMOTIONS),
            4L to setOf(TagIds.DELIVERY),
        )
        val briefing = app.held.domain.smart.BriefingBuilder.build(
            notifications = listOf(otp, sam, promo, dd),
            tagsByNotification = tags,
            vipIdsLower = setOf("sam"),
            now = now,
        )
        assertEquals(4, briefing.totalUnread)
        assertEquals(3, briefing.importantCount)
        assertEquals(1, briefing.noiseCount)
        assertTrue(briefing.urgentItems.any { it.code == "492817" })
        assertEquals("Sam", briefing.people.first().personName)
        assertTrue(briefing.people.first().isVip)
        assertEquals(1, briefing.delivery.offerCount)
        assertEquals("Instagram", briefing.noiseBuckets.first().appName)
        assertTrue(briefing.spokenText.contains("3 important alerts"))
    }

    @Test
    fun databaseDiagnosticsAndVaultWipeWorkCleanly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = HeldDatabase.memory(context)
        val tags = app.held.data.repo.TagRepository(db)
        val notifications = app.held.data.repo.NotificationRepository(db)
        val todos = app.held.data.repo.TodoRepository(db, context)
        val pipeline = app.held.data.repo.CapturePipeline(notifications, tags, todos, db, null)
        val seeder = app.held.data.repo.SampleSeeder(pipeline, notifications)
        seeder.load(System.currentTimeMillis())

        val diag = db.diagnosticJson("3.3.0", 7, "play")
        assertTrue(diag.contains("\"networkPermission\": false"))
        assertTrue(diag.contains("\"schemaVersion\": 3"))

        val wiped = db.wipeVaultHistory()
        assertTrue("Expected > 50 wiped rows, got $wiped", wiped > 50)
        assertEquals(0, db.notifications().totalCount())
        assertEquals(0, db.todos().totalCount())
        db.close()
    }

    @Test
    fun rejectsPeakPayAndHourlyPromosAsDeliveryOffersAndTodos() {
        val peakPay = ContentExtract.extract("New Peak Pay in your area\n\$1.50 extra per delivery was just added in VA: Mt. Trashmore. Start a dash before it ends.")
        assertTrue(peakPay.isDeliveryPromo)
        assertFalse(peakPay.hasRealOffer)
        assertEquals(null, peakPay.formattedOfferSummary())

        val hourlyPromo = ContentExtract.extract("Make your time count\nCouriers could earn \$22 per active hour in Hampton Roads.* Find busy areas near you.")
        assertTrue(hourlyPromo.isDeliveryPromo)
        assertFalse(hourlyPromo.hasRealOffer)
        assertEquals(null, hourlyPromo.formattedOfferSummary())

        val realOffer = ContentExtract.extract("New Delivery Offer\n\$11.25 · 3.1 mi total")
        assertFalse(realOffer.isDeliveryPromo)
        assertTrue(realOffer.hasRealOffer)
        assertEquals("S", realOffer.offerGrade())

        val metrics = NoiseIntelligence.analyzeDeliveries(
            listOf(
                "New Peak Pay in your area: \$1.50 extra per delivery",
                "Couriers could earn \$22 per active hour in Hampton Roads",
                "Delivery offer · \$11.25 · 3.1 mi",
            ),
        )
        assertEquals(1, metrics.offerCount)
        assertEquals(11.25, metrics.averageOfferDollars, 0.01)

        val peakTodo = TodoDetector.detect(
            TodoSignal(
                packageName = "com.doordash.driver",
                appName = "Dasher",
                title = "New Peak Pay in your area",
                text = "\$1.50 extra per delivery was just added. Start a dash before it ends.",
                bigText = null,
                category = "reminder",
                personName = null,
                conversation = false,
                ongoing = false,
                tags = setOf(TagIds.DELIVERY),
                postedAt = 10_000L,
            ),
        )
        assertEquals(null, peakTodo)

        val hourlyTodo = TodoDetector.detect(
            TodoSignal(
                packageName = "com.ubercab.driver",
                appName = "Uber Driver",
                title = "Make your time count",
                text = "Couriers could earn \$22 per active hour in Hampton Roads. Find busy areas near you.",
                bigText = null,
                category = null,
                personName = null,
                conversation = false,
                ongoing = false,
                tags = setOf(TagIds.DELIVERY),
                postedAt = 10_000L,
            ),
        )
        assertEquals(null, hourlyTodo)

        val newsletterCalendar = TodoDetector.detect(
            TodoSignal(
                packageName = "com.google.android.gm",
                appName = "Gmail",
                title = "Product Hunt Daily",
                text = "Claude, meet Grok — meeting notes inside",
                bigText = null,
                category = "email",
                personName = "Product Hunt Daily",
                conversation = true,
                ongoing = false,
                tags = setOf(TagIds.MESSAGES, TagIds.CALENDAR),
                postedAt = 10_000L,
            ),
        )
        assertEquals(null, newsletterCalendar)
    }

    @Test
    fun extractsEmailSendersAndTagsTitanMailAndFiltersOngoingSystemNoise() {
        val sender = app.held.data.capture.NotificationExtractor.inferEmailSender(
            packageName = "email.titan.app",
            appName = "Titan",
            category = null,
            title = "Kathleen Mercer (2)",
        )
        assertEquals("Kathleen Mercer", sender)

        val titanTagged = app.held.domain.tagging.TaggingEngine.tag(
            input = app.held.domain.model.TagInput(
                packageName = "email.titan.app",
                appName = "Titan",
                title = "Kathleen Mercer",
                text = "Proposal attached",
                bigText = null,
                category = null,
                channelId = "New Mail",
                channelName = "New Mail",
                conversation = true,
            ),
            rules = app.held.domain.tagging.BuiltinCatalog.rules(),
            appDefaults = emptyList(),
        )
        assertTrue(titanTagged.any { it.tagId == TagIds.MESSAGES })

        val vpnBanner = CapturedNotification(
            sbnKey = "0|com.tailscale.ipn|1|null|10383",
            sbnId = 1,
            sbnTag = null,
            packageName = "com.tailscale.ipn",
            appName = "Tailscale",
            title = "Connected",
            text = "VPN active",
            bigText = null,
            subText = null,
            category = null,
            channelId = "tailscale-status",
            channelName = "Status",
            postedAt = 10_000L,
            ongoing = true,
            clearable = false,
            conversation = false,
            personName = null,
            groupKey = null,
            groupSummary = false,
            hiddenContent = false,
        )
        assertTrue(app.held.data.capture.NotificationExtractor.isOngoingSystemNoise(vpnBanner))
    }

    @Test
    fun rapidIdenticalRepostsDeduplicateAndTodosJoinSourceApp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = HeldDatabase.memory(context)
        val notifications = app.held.data.repo.NotificationRepository(db)
        val todos = app.held.data.repo.TodoRepository(db, context)
        val now = 2_000_000_000L

        val first = CapturedNotification(
            sbnKey = "k-play-1", sbnId = 1, sbnTag = null,
            packageName = "com.android.vending", appName = "Google Play Protect Service",
            title = "Running checks on apps", text = "Play Protect is checking your apps",
            bigText = null, subText = null, category = "status", channelId = "pp", channelName = "Play Protect",
            postedAt = now, ongoing = false, clearable = true, conversation = false,
            personName = null, groupKey = null, groupSummary = false, hiddenContent = false,
        )
        val r1 = notifications.upsert(first)
        notifications.markRemoved("k-play-1", now + 2_000L, 8)
        val r2 = notifications.upsert(first.copy(sbnKey = "k-play-2", postedAt = now + 5_000L))
        assertEquals(r1.id, r2.id)
        assertEquals(1, db.notifications().totalCount())

        todos.addManual(r1.id, "Check security scan", "Play Protect check", now + 5_000L)
        val joined = db.todos().observeAttentionWithSource()
        val list = joined.first()
        assertEquals(1, list.size)
        assertEquals("com.android.vending", list.first().packageName)
        assertEquals("Google Play Protect Service", list.first().appName)
        assertEquals("k-play-2", list.first().sbnKey)
        db.close()
    }
}
