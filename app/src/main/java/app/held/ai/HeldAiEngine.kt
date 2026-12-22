package app.held.ai

import android.content.Context
import android.os.Build
import android.util.Log
import app.held.domain.model.CapturedNotification
import app.held.graph.AppGraph
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

enum class AiRuntimeStatus {
    NO_MODEL,
    READY_TO_LOAD,
    LOADING,
    LOADED,
    RUNNING,
    ERROR,
}

data class AiEngineState(
    val status: AiRuntimeStatus = AiRuntimeStatus.NO_MODEL,
    val availableModels: List<LocalAiModel> = emptyList(),
    val activeModel: LocalAiModel? = null,
    val activeBackend: String = "Offline Planner",
    val contextTokens: Int = 0,
    val lastLatencyMs: Long = 0L,
    val errorMessage: String? = null,
    val importingProgress: Float? = null,
)

data class AiTurnResult(
    val replyText: String,
    val receipts: List<AiToolReceipt>,
    val engineLabel: String,
    val latencyMs: Long,
)

/**
 * Pure on-device LiteRT-LM engine running Gemma 4 / FunctionGemma / Gemma 3 / Qwen (.litertlm)
 * locally on Pixel Tensor G5 / GPU / CPU with zero network permissions and native @Tool execution.
 */
class HeldAiEngine(
    private val context: Context,
    private val graph: AppGraph,
) {
    private val gate = Mutex()
    private var engine: Engine? = null
    private var activeConversation: Conversation? = null
    private var conversationTurns: Int = 0
    private var conversationDirective: String = ""
    private var turnReceipts: MutableList<AiToolReceipt> = mutableListOf()
    private var turnReceiptSink: ((AiToolReceipt) -> Unit)? = null
    private var loadedPath: String? = null
    private var loadedBackendLabel: String = "Offline Planner"
    private var loadedContextTokens: Int = 0

    private val _state = MutableStateFlow(AiEngineState())
    val state: StateFlow<AiEngineState> = _state.asStateFlow()

    suspend fun refreshCatalog() = withContext(Dispatchers.IO) {
        val models = LocalModelStore.scan(context)
        val savedPath = runCatching { graph.preferences.aiModelPath.first() }.getOrDefault("")
        val picked = models.firstOrNull { it.path == savedPath } ?: models.firstOrNull()
        if (picked != null && savedPath.isBlank()) {
            graph.preferences.setAiModelPath(picked.path)
        }
        val currentLoaded = engine != null && loadedPath != null && loadedPath == picked?.path
        _state.value = _state.value.copy(
            availableModels = models,
            activeModel = picked,
            status = when {
                currentLoaded -> AiRuntimeStatus.LOADED
                picked != null -> AiRuntimeStatus.READY_TO_LOAD
                else -> AiRuntimeStatus.NO_MODEL
            },
            activeBackend = if (currentLoaded) loadedBackendLabel else "Offline Planner",
            errorMessage = null,
        )
    }

    suspend fun selectModel(model: LocalAiModel) = withContext(Dispatchers.IO) {
        graph.preferences.setAiModelPath(model.path)
        if (loadedPath != model.path) {
            unload()
        }
        refreshCatalog()
    }

    suspend fun setImporting(progress: Float?) {
        _state.value = _state.value.copy(importingProgress = progress)
    }

    suspend fun loadModel(preferredPath: String? = null): Result<String> = withContext(Dispatchers.IO) {
        gate.withLock {
            val models = LocalModelStore.scan(context)
            val savedPath = preferredPath?.takeIf { it.isNotBlank() }
                ?: runCatching { graph.preferences.aiModelPath.first() }.getOrDefault("")
            val model = models.firstOrNull { it.path == savedPath } ?: models.firstOrNull()
            if (model == null || !File(model.path).exists()) {
                _state.value = _state.value.copy(
                    status = AiRuntimeStatus.NO_MODEL,
                    availableModels = models,
                    activeModel = null,
                    errorMessage = "No .litertlm model imported yet.",
                )
                return@withLock Result.failure(IllegalStateException("No local .litertlm model found."))
            }

            if (engine != null && loadedPath == model.path) {
                _state.value = _state.value.copy(
                    status = AiRuntimeStatus.LOADED,
                    activeModel = model,
                    activeBackend = loadedBackendLabel,
                    errorMessage = null,
                )
                return@withLock Result.success(loadedBackendLabel)
            }

            closeEngineUnlocked()
            _state.value = _state.value.copy(
                status = AiRuntimeStatus.LOADING,
                availableModels = models,
                activeModel = model,
                errorMessage = null,
            )

            val backendPref = runCatching { graph.preferences.aiBackend.first() }.getOrDefault("AUTO")
            val candidates = backendCandidates(backendPref, model)
            val cacheDir = File(context.cacheDir, "litertlm_cache").apply { mkdirs() }.absolutePath
            try {
                Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
            } catch (_: Throwable) {
            }

            var lastError: Throwable? = null
            val tokenLimit = if (isCompactModel(model)) 1024 else 4096
            for ((label, backend) in candidates) {
                try {
                    val cfg = EngineConfig(
                        modelPath = model.path,
                        backend = backend,
                        maxNumTokens = tokenLimit,
                        cacheDir = cacheDir,
                    )
                    val candidateEngine = Engine(cfg)
                    candidateEngine.initialize()
                    engine = candidateEngine
                    loadedPath = model.path
                    loadedBackendLabel = "${model.family} · $label"
                    loadedContextTokens = tokenLimit
                    _state.value = _state.value.copy(
                        status = AiRuntimeStatus.LOADED,
                        availableModels = models,
                        activeModel = model,
                        activeBackend = loadedBackendLabel,
                        contextTokens = tokenLimit,
                        errorMessage = null,
                    )
                    return@withLock Result.success(loadedBackendLabel)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (err: Throwable) {
                    Log.w(TAG, "LiteRT-LM backend $label failed for ${model.name}: ${err.message}")
                    lastError = err
                }
            }

            val errMsg = lastError?.message ?: "Failed to initialize LiteRT-LM engine."
            _state.value = _state.value.copy(
                status = AiRuntimeStatus.ERROR,
                availableModels = models,
                activeModel = model,
                activeBackend = "Offline Planner",
                errorMessage = errMsg,
            )
            Result.failure(lastError ?: IllegalStateException(errMsg))
        }
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        gate.withLock {
            closeEngineUnlocked()
            val models = LocalModelStore.scan(context)
            val current = _state.value.activeModel?.takeIf { File(it.path).exists() } ?: models.firstOrNull()
            _state.value = _state.value.copy(
                status = if (current != null) AiRuntimeStatus.READY_TO_LOAD else AiRuntimeStatus.NO_MODEL,
                availableModels = models,
                activeModel = current,
                activeBackend = "Offline Planner",
                contextTokens = 0,
                errorMessage = null,
            )
        }
    }

    suspend fun resetConversation() = withContext(Dispatchers.IO) {
        gate.withLock {
            closeConversationUnlocked()
        }
    }

    /**
     * Executes a user task-control command using local Gemma (via LiteRT-LM native @Tool calling)
     * when a model is loaded, or falls back transparently to LocalTaskPlanner when no weights
     * are loaded yet.
     */
    suspend fun runCommand(
        prompt: String,
        onPartialText: (String) -> Unit = {},
        onReceipt: (AiToolReceipt) -> Unit = {},
    ): AiTurnResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        var liveEngine = gate.withLock { engine }
        if (liveEngine == null && _state.value.activeModel != null) {
            loadModel(_state.value.activeModel?.path)
            liveEngine = gate.withLock { engine }
        }

        if (liveEngine == null) {
            val outcome = LocalTaskPlanner.execute(graph, prompt)
            outcome.receipts.forEach(onReceipt)
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            _state.value = _state.value.copy(lastLatencyMs = elapsed)
            return@withContext AiTurnResult(
                replyText = outcome.reply,
                receipts = outcome.receipts,
                engineLabel = "Offline Command Planner",
                latencyMs = elapsed,
            )
        }

        gate.withLock {
            val active = engine ?: return@withLock run {
                val outcome = LocalTaskPlanner.execute(graph, prompt)
                outcome.receipts.forEach(onReceipt)
                AiTurnResult(outcome.reply, outcome.receipts, "Offline Command Planner", 1L)
            }
            _state.value = _state.value.copy(status = AiRuntimeStatus.RUNNING, errorMessage = null)
            val directive = runCatching { graph.preferences.aiCustomDirective.first() }.getOrDefault("")
            val compact = _state.value.activeModel?.let { isCompactModel(it) } ?: false
            val maxTurnsPerConv = if (compact) 2 else 8
            val assembled = StringBuilder()

            turnReceipts = mutableListOf()
            turnReceiptSink = onReceipt

            try {
                // Reuse warm multi-turn conversation while within context budget & unchanged policy
                if (activeConversation == null || conversationTurns >= maxTurnsPerConv || conversationDirective != directive) {
                    closeConversationUnlocked()
                    val actions = HeldTaskActions(graph) { receipt ->
                        turnReceipts += receipt
                        turnReceiptSink?.invoke(receipt)
                    }
                    val toolSet = HeldTaskToolSet(actions)
                    val waitingSummary = actions.listWaitingTasks(
                        limit = if (compact) 6 else 14,
                        compact = compact,
                    )
                    val systemText = buildSystemPrompt(directive, waitingSummary, compact = compact)
                    val convConfig = ConversationConfig(
                        systemInstruction = Contents.of(systemText),
                        tools = listOf(tool(toolSet)),
                        samplerConfig = SamplerConfig(topK = 32, topP = 0.9, temperature = 0.25),
                        automaticToolCalling = true,
                    )
                    activeConversation = active.createConversation(convConfig)
                    conversationTurns = 0
                    conversationDirective = directive
                }

                val conv = activeConversation!!
                conv.sendMessageAsync(prompt).collect { chunk ->
                    val text = chunk.contents.contents
                        .filterIsInstance<Content.Text>()
                        .joinToString("") { it.text }
                        .ifEmpty { chunk.toString() }
                    if (text.isNotEmpty()) {
                        assembled.append(text)
                        onPartialText(assembled.toString())
                    }
                }
                conversationTurns += 1

                val rawReply = assembled.toString().trim()
                val rawReceipts = turnReceipts.toList()
                turnReceiptSink = null

                if (rawReceipts.isEmpty() && (rawReply.isBlank() || looksLikeCorruptTokens(rawReply))) {
                    closeConversationUnlocked()
                    val reason = if (looksLikeCorruptTokens(rawReply)) {
                        "Backend emitted malformed tokens (try CPU or Tensor NPU); handled via Offline Planner."
                    } else null
                    val fallback = LocalTaskPlanner.execute(graph, prompt)
                    fallback.receipts.forEach(onReceipt)
                    val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                    _state.value = _state.value.copy(
                        status = AiRuntimeStatus.LOADED,
                        lastLatencyMs = elapsed,
                        errorMessage = reason,
                    )
                    return@withLock AiTurnResult(
                        replyText = fallback.reply,
                        receipts = fallback.receipts,
                        engineLabel = if (fallback.receipts.isNotEmpty()) "$loadedBackendLabel + Planner" else loadedBackendLabel,
                        latencyMs = elapsed,
                    )
                }
                val finalReply = rawReply.ifBlank {
                    val count = rawReceipts.size
                    if (count > 0) "Executed $count local task action${if (count == 1) "" else "s"}."
                    else "Done."
                }
                val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                _state.value = _state.value.copy(
                    status = AiRuntimeStatus.LOADED,
                    lastLatencyMs = elapsed,
                    errorMessage = null,
                )
                AiTurnResult(
                    replyText = finalReply,
                    receipts = rawReceipts,
                    engineLabel = loadedBackendLabel,
                    latencyMs = elapsed,
                )
            } catch (cancelled: CancellationException) {
                turnReceiptSink = null
                closeConversationUnlocked()
                _state.value = _state.value.copy(status = AiRuntimeStatus.LOADED)
                throw cancelled
            } catch (err: Throwable) {
                val isTemplateError = err.message?.contains("Failed to apply template", ignoreCase = true) == true
                if (isTemplateError) {
                    // Some .litertlm templates (e.g. Qwen2.5-1.5B) fail Jinja rendering when
                    // structured tools or Content lists are attached to systemInstruction.
                    // Retry with plain single-string chat + optional LocalTaskPlanner action execution!
                    Log.w(TAG, "Chat template rejected structured tools/systemInstruction; retrying plain-chat mode")
                    closeConversationUnlocked()
                    val plainAssembled = StringBuilder()
                    val actions = HeldTaskActions(graph)
                    val waitingSummary = actions.listWaitingTasks(limit = 10, compact = false)
                    val inlinePrompt = buildString {
                        append("You are Notified AI, an offline Android notification & task assistant.\n")
                        if (directive.isNotBlank()) append("User policy: ${directive.take(240)}\n")
                        append("Current waiting tasks:\n${waitingSummary.take(900)}\n\n")
                        append("User request: $prompt\n")
                        append("Reply concisely in 2-4 crisp bullet points based only on the tasks above.")
                    }
                    try {
                        val plannerOutcome = LocalTaskPlanner.execute(graph, prompt)
                        plannerOutcome.receipts.forEach(onReceipt)
                        val plainCfg = ConversationConfig(
                            samplerConfig = SamplerConfig(topK = 32, topP = 0.9, temperature = 0.3),
                        )
                        active.createConversation(plainCfg).use { plainConv ->
                            plainConv.sendMessageAsync(inlinePrompt).collect { chunk ->
                                val text = chunk.contents.contents
                                    .filterIsInstance<Content.Text>()
                                    .joinToString("") { it.text }
                                    .ifEmpty { chunk.toString() }
                                if (text.isNotEmpty()) {
                                    plainAssembled.append(text)
                                    onPartialText(plainAssembled.toString())
                                }
                            }
                        }
                        val plainReply = plainAssembled.toString().trim()
                        if (plainReply.isNotBlank() && !looksLikeCorruptTokens(plainReply)) {
                            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                            turnReceiptSink = null
                            _state.value = _state.value.copy(
                                status = AiRuntimeStatus.LOADED,
                                lastLatencyMs = elapsed,
                                errorMessage = null,
                            )
                            return@withLock AiTurnResult(
                                replyText = plainReply,
                                receipts = plannerOutcome.receipts,
                                engineLabel = loadedBackendLabel,
                                latencyMs = elapsed,
                            )
                        }
                    } catch (plainErr: Throwable) {
                        Log.e(TAG, "Plain-chat retry also failed; falling back to local planner", plainErr)
                    }
                }
                Log.e(TAG, "LiteRT-LM inference failed; falling back to local planner", err)
                val priorReceipts = turnReceipts.toList()
                turnReceiptSink = null
                closeConversationUnlocked()
                val fallback = LocalTaskPlanner.execute(graph, prompt)
                fallback.receipts.forEach(onReceipt)
                val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                _state.value = _state.value.copy(
                    status = AiRuntimeStatus.LOADED,
                    lastLatencyMs = elapsed,
                    errorMessage = friendlyRuntimeError(err.message),
                )
                AiTurnResult(
                    replyText = fallback.reply,
                    receipts = priorReceipts + fallback.receipts,
                    engineLabel = "$loadedBackendLabel + Planner",
                    latencyMs = elapsed,
                )
            }
        }
    }

    /**
     * Optional AI Autopilot hook: when enabled AND local Gemma is already loaded in memory,
     * lets the local model decide how to handle an incoming notification using the user's policy.
     */
    suspend fun autoTriageIncoming(capture: CapturedNotification, notificationId: Long) {
        val autopilot = runCatching { graph.preferences.aiAutopilotEnabled.first() }.getOrDefault(false)
        if (!autopilot || engine == null) return
        if (capture.ongoing || capture.sbnKey.startsWith("sample-")) return
        val prompt = buildString {
            append("New notification arrived from ${capture.appName} (${capture.packageName}).\n")
            append("Title: ${capture.title.orEmpty()}\n")
            append("Body: ${(capture.bigText ?: capture.text).orEmpty().take(260)}\n")
            append("Follow my task policy strictly: call createTask(pin=true) only if truly urgent/actionable, or sweepNoiseFromShade() if obvious promo noise. Otherwise reply 'No action needed' without calling any tool.")
        }
        try {
            runCommand(prompt)
        } catch (_: Throwable) {
        }
    }

    private fun closeConversationUnlocked() {
        try {
            activeConversation?.close()
        } catch (_: Throwable) {
        }
        activeConversation = null
        conversationTurns = 0
        conversationDirective = ""
    }

    private fun closeEngineUnlocked() {
        closeConversationUnlocked()
        try {
            engine?.close()
        } catch (_: Throwable) {
        }
        engine = null
        loadedPath = null
        loadedBackendLabel = "Offline Planner"
        loadedContextTokens = 0
    }

    private fun backendCandidates(pref: String, model: LocalAiModel): List<Pair<String, Backend>> {
        val tensorHardware = isGoogleTensorDevice()
        val tensorBackend = "Tensor NPU" to Backend.GOOGLE_TENSOR()
        val gpuBackend = "GPU" to Backend.GPU()
        val cpuBackend = "CPU" to Backend.CPU(threadCount = 4)
        return when (pref.uppercase()) {
            "TENSOR", "NPU" -> listOf(tensorBackend, gpuBackend, cpuBackend)
            "GPU" -> listOf(gpuBackend, cpuBackend)
            "CPU" -> listOf(cpuBackend)
            else -> {
                if (model.prefersTensorNpu && tensorHardware) {
                    listOf(tensorBackend, cpuBackend, gpuBackend)
                } else if (tensorHardware) {
                    // Pixel Tensor G5 uses Imagination PowerVR GPU where OpenCL FP16 can corrupt
                    // small quantized Gemma logits; XNNPACK CPU runs ~1.1s cleanly by default.
                    listOf(cpuBackend, gpuBackend)
                } else {
                    listOf(gpuBackend, cpuBackend)
                }
            }
        }
    }

    companion object {
        private const val TAG = "NotifiedAI"

        fun isGoogleTensorDevice(): Boolean {
            val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.orEmpty() else ""
            val combined = "$soc ${Build.HARDWARE} ${Build.BOARD} ${Build.MODEL}".lowercase()
            return combined.contains("tensor") ||
                combined.contains("pixel") ||
                combined.contains("frankel") ||
                combined.contains("gs201") ||
                combined.contains("zuma")
        }

        private val corruptTokenRegex = Regex("""(<unused\d+>|\[multimodal\]|<mask>|⁇)""")

        fun looksLikeCorruptTokens(text: String): Boolean {
            if (text.isBlank()) return false
            val hits = corruptTokenRegex.findAll(text).count()
            return hits >= 3
        }

        fun friendlyRuntimeError(raw: String?): String {
            val msg = raw.orEmpty()
            return when {
                msg.contains("Input token ids are too long", ignoreCase = true) ->
                    "Prompt exceeded model context window; completed via Offline Planner."
                msg.contains("Failed to parse tool calls", ignoreCase = true) ->
                    "Model formatted an invalid tool call; completed via Offline Planner."
                msg.isBlank() ->
                    "Completed via Offline Planner."
                else ->
                    "Model note: ${msg.lineSequence().firstOrNull().orEmpty().take(96)}"
            }
        }

        fun isCompactModel(model: LocalAiModel): Boolean =
            model.sizeBytes < 600L * 1024L * 1024L || model.family.contains("270M", ignoreCase = true)

        fun buildSystemPrompt(
            userDirective: String,
            waitingTasks: String,
            compact: Boolean = false,
        ): String = buildString {
            if (compact) {
                append("You are Notified AI, an offline Android task-control agent. Use the provided tools for tasks, rules, VIPs, Shift mode, or shade sweep. Use exact numeric IDs only. Reply concisely.\n")
                if (userDirective.isNotBlank()) {
                    append("Policy: ${userDirective.take(180)}\n")
                }
                append("Tasks:\n${waitingTasks.take(360)}")
            } else {
                append("You are Notified AI, a 100% offline task-control agent running locally inside Notified. ")
                append("Control tasks, smart rules, VIP contacts, Shift mode, and notification shade via tools. ")
                append("Reply in 1-3 crisp sentences. Only use exact numeric task IDs listed below.\n")
                if (userDirective.isNotBlank()) {
                    append("Standing policy:\n${userDirective.take(360)}\n")
                }
                append("Waiting tasks:\n${waitingTasks.take(1200)}")
            }
        }
    }
}
