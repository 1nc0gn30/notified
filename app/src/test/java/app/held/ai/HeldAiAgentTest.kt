package app.held.ai

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.held.data.db.NotificationEntity
import app.held.domain.extract.ContentExtract
import app.held.domain.extract.SenderFilter
import app.held.domain.model.TodoSignal
import app.held.domain.smart.BriefingBuilder
import app.held.domain.todo.TodoDetector
import app.held.graph.AppGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HeldAiAgentTest {

    @Test
    fun localModelStoreDetectsGemmaFamiliesAndTensorNpuPreference() {
        assertEquals("Gemma 4 · Tensor NPU", LocalModelStore.detectFamily("gemma-4-E2B-it_Google_Tensor_G5.litertlm"))
        assertTrue(LocalModelStore.prefersTensorNpu("gemma-4-E2B-it_Google_Tensor_G5.litertlm"))
        assertEquals("FunctionGemma 270M", LocalModelStore.detectFamily("tiny_garden.litertlm"))
        assertEquals("Gemma 3n", LocalModelStore.detectFamily("gemma-3n-E2B-it-int4.litertlm"))
        assertEquals("Qwen Local", LocalModelStore.detectFamily("Qwen2.5-1.5B-Instruct.litertlm"))
        assertTrue(LocalModelStore.isSupportedModelFile("gemma-4-E2B-it_Google_Tensor_G5.litertlm"))
        assertFalse(LocalModelStore.isSupportedModelFile("readme.txt"))
        assertTrue(HeldAiEngine.looksLikeCorruptTokens("<unused19>[multimodal]<unused5><mask>"))
        assertFalse(HeldAiEngine.looksLikeCorruptTokens("Pinned 2 urgent tasks and swept shade noise."))
        assertEquals(
            "Model formatted an invalid tool call; completed via Offline Planner.",
            HeldAiEngine.friendlyRuntimeError("Status Code: 3. Failed to parse tool calls from code block"),
        )
    }

    @Test
    fun heldTaskToolSetExecutesAndUndoesRealDatabaseActions() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val graph = AppGraph(app)
        graph.db.wipeVaultHistory()

        val tools = HeldTaskActions(graph)
        val created = tools.createTask("Reply to Billy quote", "Client wants estimate by 5 PM", true)
        assertTrue(created.contains("pinned"))

        val listed = tools.listWaitingTasks()
        assertTrue(listed.contains("Reply to Billy quote"))
        val todoId = graph.todos.observeAttentionWithSource().first().first().id.toInt()

        val snoozed = tools.snoozeTask(todoId, 60)
        assertTrue(snoozed.contains("1h"))
        val snoozeReceipt = tools.receipts().last()
        assertTrue(HeldTaskActions.undoReceipt(graph, snoozeReceipt))

        val completed = tools.completeTask(todoId)
        assertTrue(completed.contains("Completed"))
        assertEquals(0, graph.todos.observeAttentionCount().first())
        val doneReceipt = tools.receipts().last()
        assertTrue(HeldTaskActions.undoReceipt(graph, doneReceipt))
        assertEquals(1, graph.todos.observeAttentionCount().first())

        val ruleMsg = tools.createSmartRule("Sweep promos", "com.uber", "active hour", "AUTO_DISMISS_SHADE")
        assertTrue(ruleMsg.contains("AUTO_DISMISS_SHADE"))
        assertTrue(graph.db.smartRules().all().any { it.name == "Sweep promos" })
        val ruleReceipt = tools.receipts().last()
        assertTrue(HeldTaskActions.undoReceipt(graph, ruleReceipt))
        assertFalse(graph.db.smartRules().all().any { it.name == "Sweep promos" })

        val vipMsg = tools.promoteVipSender("Billy Lovrearan")
        assertTrue(vipMsg.contains("VIP"))
        assertTrue(graph.db.vips().all().any { it.id == "billy lovrearan" })
        val vipReceipt = tools.receipts().last()
        assertTrue(HeldTaskActions.undoReceipt(graph, vipReceipt))
        assertFalse(graph.db.vips().all().any { it.id == "billy lovrearan" })

        graph.db.close()
    }

    @Test
    fun localTaskPlannerTriagesLeadsAndPromosCleanly() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val graph = AppGraph(app)
        graph.db.wipeVaultHistory()
        val now = System.currentTimeMillis()
        graph.todos.addManual(null, "Billy Lovrearan asked", "Yes Interested Quote.? ??", now)
        graph.todos.addManual(null, "Equifax asked", "Putting off checking your credit score?", now + 1)

        val outcome = LocalTaskPlanner.execute(graph, "Auto-triage my waiting tasks")
        assertTrue(outcome.reply.contains("pinned 1"))
        assertTrue(outcome.reply.contains("cleared 1"))
        val remaining = graph.todos.observeAttentionWithSource().first()
        assertEquals(1, remaining.size)
        assertEquals("Billy Lovrearan asked", remaining.first().title)
        assertTrue(remaining.first().pinned)

        val summary = LocalTaskPlanner.execute(graph, "Summarize what I missed")
        assertTrue(summary.reply.contains("Local summary:"))
        assertTrue(summary.reply.contains("Billy Lovrearan"))

        val muted = LocalTaskPlanner.execute(graph, "Mute TikTok")
        assertTrue(muted.reply.contains("Mute TikTok"))
        assertTrue(graph.db.smartRules().all().any { it.name == "Mute TikTok" })

        val sysPrompt = HeldAiEngine.buildSystemPrompt("Pin quotes", "1. Billy")
        assertTrue(sysPrompt.contains("Pin quotes"))
        assertTrue(sysPrompt.contains("1. Billy"))
        graph.db.close()
    }

    @Test
    fun realWorldProductionFiltersRejectSpamUrgencyExpiredOtpsAndBotSenders() {
        // 1. Spaced 6-digit OTP extraction
        val spaced = ContentExtract.extract("Your Link verification code: 612 379")
        assertEquals(listOf("612379"), spaced.codes)

        // 2. Loan promo using "Open ASAP" must NOT trigger high urgency
        val loanPromo = ContentExtract.extract("Open ASAP: don't miss our limited time rate drop. Rates as low as 5.99% APR. Just in time for the holidays.")
        assertTrue(loanPromo.isMarketingPromo)
        assertEquals(0, loanPromo.urgencyScore)

        // 3. Automated corporate/brand senders filtered out of People & Questions
        assertTrue(SenderFilter.isAutomatedSender("The Linux Foundation"))
        assertTrue(SenderFilter.isAutomatedSender("Experian"))
        assertTrue(SenderFilter.isAutomatedSender("Amazon.com"))
        assertTrue(SenderFilter.isAutomatedSender("Happen (formerly Lendingclub)"))
        assertTrue(SenderFilter.isAutomatedSender("Reddit"))
        assertTrue(SenderFilter.isAutomatedSender("HARO"))
        assertFalse(SenderFilter.isAutomatedSender("Billy Lovrearan"))
        assertFalse(SenderFilter.isAutomatedSender("Sam"))

        // 4. Linux Foundation CFP email must NOT create a "The Linux Foundation asked" question todo
        val cfpTodo = TodoDetector.detect(
            TodoSignal(
                packageName = "email.titan.app",
                appName = "Titan",
                title = "The Linux Foundation",
                text = "Submit to Speak at AGNTCon + MCPCon North America? Apply now",
                bigText = null,
                category = "email",
                personName = "The Linux Foundation",
                conversation = true,
                ongoing = false,
                postedAt = 10_000L,
                tags = setOf("messages"),
            ),
        )
        assertEquals(null, cfpTodo)

        // 5. BriefingBuilder must exclude expired OTPs (>10m) and marketing ASAP ads from Urgent
        val now = 2_000_000_000L
        val oldOtp = NotificationEntity(
            id = 1, sbnKey = "k1", sbnId = 1, sbnTag = null,
            packageName = "com.google.android.gm", appName = "Gmail",
            title = "Link", text = "Your Link verification code: 612 379", bigText = null,
            subText = null, category = "email", channelId = null, channelName = null,
            postedAt = now - 62 * 60_000L, updatedAt = now - 62 * 60_000L,
            removedAt = null, removalReason = null,
            ongoing = false, clearable = true, conversation = false,
            personName = "Link", groupKey = null, hiddenContent = false,
            updateCount = 0, contentHash = "h1", openedAt = null,
        )
        val loanAd = oldOtp.copy(
            id = 2, sbnKey = "k2", packageName = "email.titan.app", appName = "Titan",
            title = "Happen (formerly Lendingclub)",
            text = "Open ASAP: don't miss our limited time rate drop 5.99% APR.",
            postedAt = now - 30 * 60_000L, personName = "Happen (formerly Lendingclub)",
        )
        val freshOtp = oldOtp.copy(
            id = 3, sbnKey = "k3", text = "Your Link verification code: 987 654",
            postedAt = now - 2 * 60_000L,
        )
        val briefing = BriefingBuilder.build(
            notifications = listOf(oldOtp, loanAd, freshOtp),
            tagsByNotification = mapOf(1L to setOf("messages"), 2L to setOf("messages"), 3L to setOf("security")),
            vipIdsLower = emptySet(),
            now = now,
        )
        assertEquals(1, briefing.urgentItems.size)
        assertEquals("987654", briefing.urgentItems.first().code)
        assertTrue(briefing.people.isEmpty())
    }
}
