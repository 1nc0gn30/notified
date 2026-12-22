package app.held.ui.ai

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.held.ai.AiEngineState
import app.held.ai.AiRuntimeStatus
import app.held.ai.AiToolReceipt
import app.held.ai.HeldTaskActions
import app.held.ai.LocalAiModel
import app.held.ai.LocalModelStore
import app.held.ai.UndoKind
import app.held.graph.AppGraph
import app.held.ui.components.ActionPill
import app.held.ui.components.HeldCard
import app.held.ui.components.HeldIcons
import app.held.ui.components.LiveDot
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.readableTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class AiChatEntry(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val engineLabel: String? = null,
    val latencyMs: Long = 0L,
    val receipts: List<AiToolReceipt> = emptyList(),
    val undoneReceiptIds: Set<String> = emptySet(),
    val streaming: Boolean = false,
)

class AiAgentViewModel(private val graph: AppGraph) : ViewModel() {
    val engineState: StateFlow<AiEngineState> = graph.aiEngine.state

    private val _messages = MutableStateFlow<List<AiChatEntry>>(emptyList())
    val messages: StateFlow<List<AiChatEntry>> = _messages.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    init {
        viewModelScope.launch { graph.aiEngine.refreshCatalog() }
    }

    fun loadModel() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            graph.aiEngine.loadModel()
            _busy.value = false
        }
    }

    fun unloadModel() {
        viewModelScope.launch { graph.aiEngine.unload() }
    }

    fun newChat() {
        _messages.value = emptyList()
        viewModelScope.launch { graph.aiEngine.resetConversation() }
    }

    fun selectModel(model: LocalAiModel) {
        viewModelScope.launch { graph.aiEngine.selectModel(model) }
    }

    fun deleteModel(context: android.content.Context, model: LocalAiModel, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            if (engineState.value.activeModel?.path == model.path) {
                graph.aiEngine.unload()
            }
            val deleted = withContext(Dispatchers.IO) { LocalModelStore.deleteModel(context, model.path) }
            graph.aiEngine.refreshCatalog()
            onDone(deleted)
        }
    }

    fun importModel(context: android.content.Context, uri: android.net.Uri, onResult: (Result<LocalAiModel>) -> Unit) {
        viewModelScope.launch {
            graph.aiEngine.setImporting(0.02f)
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    LocalModelStore.importFromUri(context, uri) { p ->
                        launch { graph.aiEngine.setImporting(p) }
                    }
                }
            }
            graph.aiEngine.setImporting(null)
            res.onSuccess { model ->
                graph.aiEngine.selectModel(model)
            }
            onResult(res)
        }
    }

    fun send(prompt: String) {
        val clean = prompt.trim()
        if (clean.isEmpty() || _busy.value) return
        val assistantId = UUID.randomUUID().toString()
        _messages.update {
            it + AiChatEntry(isUser = true, text = clean) + AiChatEntry(
                id = assistantId,
                isUser = false,
                text = "Thinking locally…",
                streaming = true,
            )
        }
        viewModelScope.launch {
            _busy.value = true
            val result = graph.aiEngine.runCommand(
                prompt = clean,
                onPartialText = { partial ->
                    _messages.update { list ->
                        list.map { item ->
                            if (item.id == assistantId) item.copy(text = partial) else item
                        }
                    }
                },
                onReceipt = { receipt ->
                    _messages.update { list ->
                        list.map { item ->
                            if (item.id == assistantId) item.copy(receipts = item.receipts + receipt) else item
                        }
                    }
                },
            )
            _messages.update { list ->
                list.map { item ->
                    if (item.id == assistantId) {
                        item.copy(
                            text = result.replyText,
                            engineLabel = result.engineLabel,
                            latencyMs = result.latencyMs,
                            receipts = result.receipts,
                            streaming = false,
                        )
                    } else {
                        item
                    }
                }
            }
            _busy.value = false
        }
    }

    fun undo(entryId: String, receipt: AiToolReceipt, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { HeldTaskActions.undoReceipt(graph, receipt) }
            if (ok) {
                _messages.update { list ->
                    list.map { entry ->
                        if (entry.id == entryId) entry.copy(undoneReceiptIds = entry.undoneReceiptIds + receipt.id) else entry
                    }
                }
            }
            onDone(ok)
        }
    }

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { AiAgentViewModel(graph) }
        }
    }
}

@Composable
fun AiAgentScreen(
    graph: AppGraph,
    vm: AiAgentViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val engine by vm.engineState.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    val savedBackend by graph.preferences.aiBackend.collectAsStateWithLifecycle("AUTO")
    val autopilot by graph.preferences.aiAutopilotEnabled.collectAsStateWithLifecycle(false)
    val savedDirective by graph.preferences.aiCustomDirective.collectAsStateWithLifecycle("")
    var directiveDraft by remember(savedDirective) { mutableStateOf(savedDirective) }
    var showConfig by remember { mutableStateOf(false) }

    val promptState = rememberTextFieldState()
    val listState = rememberLazyListState()

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.importModel(context, uri) { result ->
            result.onSuccess { model ->
                Toast.makeText(context, "Imported ${model.family} (${model.sizeLabel})", Toast.LENGTH_LONG).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "Model import failed", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size)
        }
    }

    val statusColor = when (engine.status) {
        AiRuntimeStatus.LOADED -> HeldPalette.Sage
        AiRuntimeStatus.LOADING, AiRuntimeStatus.RUNNING -> HeldPalette.Sky
        AiRuntimeStatus.ERROR -> HeldPalette.Coral
        else -> HeldPalette.Amber
    }
    val statusLabel = when (engine.status) {
        AiRuntimeStatus.LOADED -> if (engine.contextTokens > 0) "${engine.activeBackend} · ${engine.contextTokens / 1024}K ctx" else engine.activeBackend
        AiRuntimeStatus.LOADING -> "Loading ${engine.activeModel?.family ?: "Gemma"}…"
        AiRuntimeStatus.RUNNING -> "Running ${engine.activeBackend}…"
        AiRuntimeStatus.READY_TO_LOAD -> "${engine.activeModel?.family ?: "Model"} ready to load"
        AiRuntimeStatus.ERROR -> "Engine error · Planner fallback ready"
        AiRuntimeStatus.NO_MODEL -> "Offline Planner · Import .litertlm"
    }

    Column(
        modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. Compact Engine Status & Model Control Card
            item(key = "engine-card") {
                HeldCard(borderColor = statusColor.copy(alpha = 0.45f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LiveDot(statusColor, size = 9.dp)
                            Column(Modifier.weight(1f)) {
                                Text("Local Gemma Task Agent", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    statusLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = readableTone(statusColor),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { showConfig = !showConfig }) {
                                Text(if (showConfig) "Hide setup" else "Model & Policy")
                            }
                        }

                        engine.importingProgress?.let { progress ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Importing local model (${(progress * 100).toInt()}%)…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                )
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        engine.errorMessage?.let { err ->
                            Text(
                                err,
                                style = MaterialTheme.typography.labelSmall,
                                color = readableTone(HeldPalette.Coral),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (engine.status == AiRuntimeStatus.LOADED || engine.status == AiRuntimeStatus.RUNNING) {
                                ActionPill("Unload RAM", tone = HeldPalette.Coral) { vm.unloadModel() }
                            } else if (engine.activeModel != null) {
                                ActionPill(
                                    label = if (engine.status == AiRuntimeStatus.LOADING) "Loading…" else "Load Model",
                                    icon = HeldIcons.AiSpark,
                                    emphasized = true,
                                    tone = HeldPalette.Sage,
                                    onClick = { vm.loadModel() },
                                )
                            }
                            ActionPill(
                                label = "Import .litertlm",
                                emphasized = engine.activeModel == null,
                                tone = HeldPalette.Amber,
                                onClick = { importPicker.launch(arrayOf("*/*")) },
                            )
                            ActionPill(
                                label = "Auto-Triage Now",
                                icon = HeldIcons.BoltRules,
                                emphasized = true,
                                tone = HeldPalette.Amber,
                                onClick = { vm.send("Auto-triage my waiting tasks, pin real leads, clear promos, and sweep shade noise.") },
                            )
                            if (messages.isNotEmpty()) {
                                ActionPill(
                                    label = "New chat",
                                    onClick = { vm.newChat() },
                                )
                            }
                        }

                        if (showConfig) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "100% offline via LiteRT-LM (zero INTERNET permission). Supports Gemma 4 E2B Tensor G5, FunctionGemma, Gemma 3, and Qwen .litertlm files.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )

                            // Backend selector
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("AUTO" to "Auto", "TENSOR" to "Tensor NPU", "GPU" to "GPU", "CPU" to "CPU").forEach { (id, label) ->
                                    FilterChip(
                                        selected = savedBackend.equals(id, ignoreCase = true),
                                        onClick = {
                                            scope.launch {
                                                graph.preferences.setAiBackend(id)
                                                if (engine.status == AiRuntimeStatus.LOADED) {
                                                    vm.unloadModel()
                                                }
                                            }
                                        },
                                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                    )
                                }
                            }

                            // Installed local models
                            if (engine.availableModels.isNotEmpty()) {
                                Text("Local models on device:", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                                engine.availableModels.forEach { model ->
                                    val selected = engine.activeModel?.path == model.path
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) scheme.primaryContainer.copy(alpha = 0.35f) else scheme.surfaceContainerHigh,
                                        border = BorderStroke(1.dp, if (selected) HeldPalette.Amber.copy(alpha = 0.6f) else scheme.outlineVariant),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(model.family, style = MaterialTheme.typography.labelLarge)
                                                Text(
                                                    "${model.name} · ${model.sizeLabel}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (!selected) {
                                                ActionPill("Select") { vm.selectModel(model) }
                                            } else {
                                                Text("Selected", style = MaterialTheme.typography.labelSmall, color = readableTone(HeldPalette.Sage))
                                            }
                                            IconButton(
                                                onClick = {
                                                    vm.deleteModel(context, model) { ok ->
                                                        Toast.makeText(context, if (ok) "Removed ${model.name}" else "Could not remove file", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                modifier = Modifier.size(28.dp),
                                            ) {
                                                Icon(Icons.Filled.Delete, contentDescription = "Delete model", tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            // Standing AI Task Policy
                            OutlinedTextField(
                                value = directiveDraft,
                                onValueChange = { directiveDraft = it },
                                label = { Text("Task Handling Policy (injected into local Gemma)") },
                                placeholder = { Text("e.g. Pin client quotes & >\$2/mi offers; auto-sweep promos") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 2,
                                maxLines = 4,
                                shape = RoundedCornerShape(14.dp),
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("AI Autopilot on new alerts", style = MaterialTheme.typography.bodySmall)
                                    Switch(
                                        checked = autopilot,
                                        onCheckedChange = { scope.launch { graph.preferences.setAiAutopilotEnabled(it) } },
                                    )
                                }
                                ActionPill("Save policy", emphasized = true, tone = HeldPalette.Sage) {
                                    scope.launch { graph.preferences.setAiCustomDirective(directiveDraft) }
                                    Toast.makeText(context, "Saved AI task policy", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }
            }

            // 2. Quick Command Chips
            item(key = "quick-chips") {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "Summarize" to "Summarize what I missed and my top waiting tasks",
                        "Pin real leads" to "Pin real leads and urgent alerts",
                        "Sweep noise" to "Sweep noisy promo and social alerts from shade",
                        "Start Shift" to "Start Shift mode",
                        "Rule: Sweep promos" to "Create a rule to sweep promo ads",
                        "List tasks" to "List all my waiting tasks right now",
                    ).forEach { (label, cmd) ->
                        ActionPill(label = label, onClick = { vm.send(cmd) })
                    }
                }
            }

            // 3. Empty Welcome State or Conversation Feed
            if (messages.isEmpty()) {
                item(key = "empty-guide") {
                    HeldCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Control Notified in Plain English", style = MaterialTheme.typography.headlineSmall)
                            Text(
                                "Ask Notified AI to triage waiting notifications, pin real client messages, snooze distractions, build Smart Rules, promote VIP contacts, or sweep your notification shade — every tool call appears with 1-tap Undo.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                            )
                            val starters = listOf(
                                "Auto-triage my tasks, pin leads & sweep noise." to "Triage waiting queue",
                                "Create a rule to sweep promo ads from my shade." to "Build a Smart Rule",
                                "Promote Sam to VIP and pin their messages." to "Promote a VIP contact",
                                "Start Shift mode to hold non-VIP alerts quietly." to "Control Shift Focus",
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                starters.forEach { (prompt, heading) ->
                                    Surface(
                                        onClick = { vm.send(prompt) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = scheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(heading, style = MaterialTheme.typography.labelMedium, color = readableTone(HeldPalette.Amber))
                                            Text("\"$prompt\"", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                            Text(
                                "Offline runtime: tap \"Import .litertlm\" above to load Gemma 4, FunctionGemma, Gemma 3n, or Qwen weights locally on this device (zero network permission).",
                                style = MaterialTheme.typography.labelMedium,
                                color = readableTone(HeldPalette.Sage),
                            )
                        }
                    }
                }
            } else {
                items(messages, key = { it.id }) { entry ->
                    AiMessageCard(
                        entry = entry,
                        onUndo = { receipt ->
                            vm.undo(entry.id, receipt) { ok ->
                                Toast.makeText(context, if (ok) "Undone: ${receipt.summary}" else "Nothing to undo", Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
            }
        }

        // 4. Bottom Command Input Bar (rememberTextFieldState — zero deprecation warnings!)
        Surface(
            color = scheme.surfaceContainer,
            contentColor = scheme.onSurface,
            tonalElevation = 2.dp,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (promptState.text.isEmpty()) {
                                Text(
                                    "Tell Notified AI how to handle your tasks…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                state = promptState,
                                lineLimits = TextFieldLineLimits.SingleLine,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                                cursorBrush = SolidColor(HeldPalette.Amber),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (promptState.text.isNotEmpty()) {
                            IconButton(onClick = { promptState.clearText() }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear", tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                Surface(
                    onClick = {
                        val text = promptState.text.toString().trim()
                        if (text.isNotEmpty() && !busy) {
                            promptState.clearText()
                            vm.send(text)
                        }
                    },
                    enabled = !busy && promptState.text.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (!busy && promptState.text.isNotBlank()) HeldPalette.Amber else scheme.surfaceContainerHigh,
                    modifier = Modifier.size(46.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = scheme.primary,
                            )
                        } else {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send command",
                                tint = if (promptState.text.isNotBlank()) scheme.onPrimary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiMessageCard(
    entry: AiChatEntry,
    onUndo: (AiToolReceipt) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    if (entry.isUser) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                color = scheme.primaryContainer,
                contentColor = scheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth(0.86f),
            ) {
                Text(
                    entry.text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    } else {
        HeldCard(borderColor = scheme.outlineVariant.copy(alpha = 0.7f)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(HeldIcons.AiSpark, contentDescription = null, tint = readableTone(HeldPalette.Amber), modifier = Modifier.size(16.dp))
                    Text(
                        entry.engineLabel ?: "Notified AI",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = readableTone(HeldPalette.Amber),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.latencyMs > 0L) {
                        Text("${entry.latencyMs}ms", style = MaterialTheme.typography.labelSmall, color = scheme.outline)
                    }
                }

                if (entry.receipts.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        entry.receipts.forEach { receipt ->
                            val undone = receipt.id in entry.undoneReceiptIds
                            val tone = if (undone) scheme.outline else if (receipt.success) HeldPalette.Sage else HeldPalette.Coral
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = tone.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, tone.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = readableTone(tone),
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            if (undone) "Undone · ${receipt.summary}" else receipt.summary,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = scheme.onSurface,
                                        )
                                        Text(
                                            receipt.toolName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                    if (!undone && receipt.undoKind != UndoKind.NONE) {
                                        TextButton(
                                            onClick = { onUndo(receipt) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        ) {
                                            Text("Undo", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Text(
                    entry.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface,
                )
            }
        }
    }
}
