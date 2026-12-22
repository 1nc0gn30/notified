package app.held.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.held.MainActivity
import app.held.data.capture.ActiveIntentCache
import app.held.data.prefs.ThemeMode
import app.held.domain.extract.ContentExtract
import app.held.domain.priority.PriorityScorer
import app.held.domain.smart.BubbleMotion
import app.held.domain.smart.QuietHours
import app.held.graph.AppGraph
import app.held.ui.access.appNotificationSettingsIntent
import app.held.ui.access.safeStart
import app.held.ui.components.ActionPill
import app.held.ui.components.AppAvatar
import app.held.ui.components.HeldIcons
import app.held.ui.components.LiveDot
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.HeldTheme
import app.held.ui.theme.readableTone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

data class BubbleRow(
    val todoId: Long?,
    val title: String,
    val detail: String,
    val packageName: String?,
    val appName: String,
    val sbnKey: String?,
    val notificationId: Long?,
    val channelId: String?,
    val kind: String,
    val code: String?,
    val offerBadge: String?,
    val urgent: Boolean,
    val liveInShade: Boolean,
    val postedAt: Long = 0L,
)

data class AttentionSnapshot(
    val visible: Boolean = false,
    val theme: ThemeMode = ThemeMode.DARK,
    val count: Int = 0,
    val priority: Int = 0,
    val focusOn: Boolean = false,
    val focusSince: Long = 0L,
    val compact: Boolean = false,
    val opacity: Float = 0.96f,
    val peekEnabled: Boolean = true,
    val latestPeek: BubbleRow? = null,
    val todos: List<BubbleRow> = emptyList(),
    val recent: List<BubbleRow> = emptyList(),
)

private data class HudStylePrefs(
    val compact: Boolean,
    val opacity: Float,
    val peekOn: Boolean,
    val focusSince: Long,
    val theme: ThemeMode,
)

@OptIn(ExperimentalCoroutinesApi::class)
class OverlayController(
    private val service: android.app.Service,
    private val graph: AppGraph,
) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var owner: OverlayOwner? = null
    private var bubble: View? = null
    private var panel: View? = null
    private var peekView: View? = null
    private var peekJob: Job? = null
    private var lastPeekedId: Long = -1L
    private var attachedAt: Long = 0L
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelOpen = false
    private var snapshot by mutableStateOf(AttentionSnapshot())
    private var session: Job? = null
    private var posX = -1
    private var posY = dp(220)
    private var dismissTarget: View? = null
    private var draggingOverDismiss by mutableStateOf(false)
    private var wasInDismissZone = false

    fun attach() {
        if (session != null) return
        owner = OverlayOwner()
        attachedAt = System.currentTimeMillis()
        session = scope.launch {
            // Load saved orb coordinates BEFORE first ensureBubble() so position never jumps
            val savedX = runCatching { graph.preferences.bubbleX.first() }.getOrDefault(-1)
            val savedY = runCatching { graph.preferences.bubbleY.first() }.getOrDefault(dp(220))
            if (savedX >= 0) posX = savedX
            if (savedY > 0) posY = savedY
            launch {
                observe().collect {
                    snapshot = it
                    render()
                }
            }
        }
    }

    fun detach() {
        session?.cancel()
        session = null
        removeAll()
        owner?.destroy()
        owner = null
    }

    fun requestRefresh() {
        scope.launch { render() }
    }

    fun shutdown() {
        detach()
        scope.cancel()
    }

    private fun observe(): Flow<AttentionSnapshot> {
        val windowTicker = flow {
            while (coroutineContext.isActive) {
                emit(System.currentTimeMillis() - DAY)
                delay(15 * 60 * 1000)
            }
        }
        val minuteClock = flow {
            while (coroutineContext.isActive) {
                emit(java.time.LocalTime.now().hour)
                delay(60_000L)
            }
        }
        val quietGate = combine(
            graph.preferences.quietEnabled,
            graph.preferences.quietStart,
            graph.preferences.quietEnd,
            minuteClock,
        ) { quietEnabled, start, end, hour ->
            quietEnabled && QuietHours.contains(hour, start, end)
        }
        val overlayPrefs = combine(
            graph.preferences.overlayEnabled,
            graph.preferences.focusEnabled,
            quietGate,
            AppForegroundTracker.inForeground,
        ) { overlay, focus, quietNow, inApp ->
            Pair(overlay && !quietNow && !inApp, focus)
        }
        val stylePrefs = combine(
            graph.preferences.bubbleCompact,
            graph.preferences.bubbleOpacity,
            graph.preferences.bubblePeekEnabled,
            graph.preferences.focusSince,
            graph.preferences.theme,
        ) { compact, opacityPct, peekOn, focusSince, theme ->
            HudStylePrefs(compact, opacityPct.coerceIn(50, 100) / 100f, peekOn, focusSince, theme)
        }

        return combine(
            overlayPrefs,
            stylePrefs,
            graph.todos.observeAttentionWithSource(),
            windowTicker.flatMapLatest { since -> graph.db.notifications().observeUnreviewed(since, 12) },
            windowTicker.flatMapLatest { since -> graph.db.notifications().observeUnreviewedCount(since) },
        ) { (show, focusOn), style, todos, recent, extra ->
            val todoRows = todos.take(8).map { todo ->
                val bits = ContentExtract.extract("${todo.title}\n${todo.detail}")
                val fallbackKindName = when (todo.kind) {
                    "OTP" -> "Code"
                    "MISSED_CALL" -> "Missed call"
                    "DELIVERY" -> "Delivery"
                    "QUESTION" -> "Message"
                    else -> "To-do"
                }
                BubbleRow(
                    todoId = todo.id,
                    title = todo.title,
                    detail = todo.detail,
                    packageName = todo.packageName,
                    appName = todo.appName?.takeIf { it.isNotBlank() } ?: fallbackKindName,
                    sbnKey = todo.sbnKey,
                    notificationId = todo.notificationId,
                    channelId = todo.channelId,
                    kind = todo.kind,
                    code = bits.codes.firstOrNull(),
                    offerBadge = bits.formattedOfferSummary(),
                    urgent = todo.kind == "OTP" || todo.kind == "MISSED_CALL" || todo.pinned || bits.urgencyScore >= 40,
                    liveInShade = todo.liveInShade,
                    postedAt = todo.createdAt,
                )
            }
            val recentRows = recent.map { item ->
                val body = item.bigText ?: item.text ?: item.appName
                val bits = ContentExtract.extract("${item.title.orEmpty()}\n$body")
                BubbleRow(
                    todoId = null,
                    title = item.title ?: item.personName ?: item.appName,
                    detail = body,
                    packageName = item.packageName,
                    appName = item.appName,
                    sbnKey = item.sbnKey,
                    notificationId = item.id,
                    channelId = item.channelId,
                    kind = "CAPTURE",
                    code = bits.codes.firstOrNull(),
                    offerBadge = bits.formattedOfferSummary(),
                    urgent = bits.codes.isNotEmpty() || bits.urgencyScore >= 40 || bits.hasRealOffer,
                    liveInShade = item.removedAt == null && item.clearable,
                    postedAt = item.postedAt,
                )
            }
            val priority = PriorityScorer.level(
                when {
                    todoRows.any { it.urgent } || recentRows.any { it.urgent } -> 85
                    todoRows.isNotEmpty() -> 55
                    else -> 20
                },
            )
            // Only peek genuinely fresh urgent alerts arriving AFTER listener attach (newest first)
            val peekRow = (recentRows + todoRows)
                .filter { it.postedAt >= attachedAt && (it.urgent || it.code != null || it.offerBadge != null) }
                .maxByOrNull { it.postedAt }
            AttentionSnapshot(
                visible = show,
                theme = style.theme,
                count = todos.size + extra,
                priority = priority,
                focusOn = focusOn,
                focusSince = style.focusSince,
                compact = style.compact,
                opacity = style.opacity,
                peekEnabled = style.peekOn,
                latestPeek = peekRow,
                todos = todoRows,
                recent = recentRows,
            )
        }
    }

    private fun render() {
        val show = snapshot.visible && Settings.canDrawOverlays(service) && owner != null
        if (!show) {
            panelOpen = false
            removeAll()
            return
        }
        ensureBubble()
        bubble?.visibility = if (panelOpen) View.GONE else View.VISIBLE
        if (!panelOpen) removePanel()
        maybeShowPeek()
    }

    private fun maybeShowPeek() {
        val row = snapshot.latestPeek ?: return
        val keyId = row.notificationId ?: row.todoId ?: return
        if (!snapshot.peekEnabled || panelOpen || snapshot.focusOn || keyId == lastPeekedId) return
        lastPeekedId = keyId
        removePeek()
        val life = owner ?: return
        val view = composeHost(life) {
            PeekTickerPill(
                row = row,
                onTap = {
                    removePeek()
                    panelOpen = true
                    ensurePanel()
                },
                onDismiss = { removePeek() },
            )
        }
        val params = bubbleLayoutParams(minOf(screenWidth() - dp(32), dp(310)), dp(58)).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(46)
        }
        try {
            windowManager.addView(view, params)
            peekView = view
            peekJob?.cancel()
            peekJob = scope.launch {
                delay(5200L)
                removePeek()
            }
        } catch (_: RuntimeException) {
            peekView = null
        }
    }

    private fun removePeek() {
        peekJob?.cancel()
        peekJob = null
        peekView?.let { try { windowManager.removeView(it) } catch (_: Throwable) {} }
        peekView = null
    }

    private fun ensureBubble() {
        if (bubble != null) return
        val life = owner ?: return
        val sizePx = dp(68)
        val view = composeHost(life) {
            BubbleOrb(
                count = snapshot.count,
                priority = snapshot.priority,
                focusOn = snapshot.focusOn,
                compact = snapshot.compact,
                opacity = snapshot.opacity,
                armed = draggingOverDismiss,
            )
        }
        val params = bubbleLayoutParams(sizePx, sizePx).apply {
            x = if (posX >= 0) posX else screenWidth() - sizePx - dp(6)
            y = posY
        }
        view.setOnTouchListener(dragListener(params, sizePx))
        try {
            windowManager.addView(view, params)
            bubble = view
            bubbleParams = params
        } catch (_: RuntimeException) {
            bubble = null
        }
    }

    private fun ensurePanel() {
        if (panel != null) return
        val life = owner ?: return
        val view = composeHost(life) {
            FloatingTriagePanel(
                snapshot = snapshot,
                onClose = {
                    panelOpen = false
                    removePanel()
                },
                onToggleFocus = {
                    scope.launch(Dispatchers.IO) { graph.focus.toggle(triggerSource = "OVERLAY") }
                },
                onSweepNoise = {
                    scope.launch(Dispatchers.IO) {
                        val swept = graph.sweepNoiseFromShade()
                        scope.launch(Dispatchers.Main) {
                            Toast.makeText(
                                service,
                                if (swept > 0) "Swept $swept noisy alerts from shade" else "Shade already clean",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                },
                onMarkAllRead = {
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        graph.notifications.markAllReviewedSince(now - DAY, now)
                        requestRefresh()
                    }
                },
                onDoneRow = { row ->
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        row.todoId?.let { graph.todos.markDone(it) }
                        row.notificationId?.let { graph.notifications.markOpened(it, now) }
                        requestRefresh()
                    }
                },
                onSnoozeRow = { row ->
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        val todoId = row.todoId ?: graph.todos.addManual(row.notificationId, row.title, row.detail, now)
                        graph.todos.snooze(todoId, now + 60 * 60_000L)
                        row.notificationId?.let { graph.notifications.markOpened(it, now) }
                        requestRefresh()
                    }
                },
                onClearShade = { row ->
                    row.sbnKey?.let { ListenerConnection.cancelNotification(it) }
                },
                onOpenHeld = {
                    panelOpen = false
                    removePanel()
                    service.startActivity(
                        Intent(service, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                onOpenBriefing = {
                    panelOpen = false
                    removePanel()
                    service.startActivity(
                        Intent(service, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_START, "briefing")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                onOpenAi = {
                    panelOpen = false
                    removePanel()
                    service.startActivity(
                        Intent(service, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_START, "ai")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                onAddQuickNote = { text ->
                    val cleaned = text.trim()
                    if (cleaned.isNotEmpty()) {
                        scope.launch(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            graph.todos.addManual(null, cleaned, "Quick note from Floating HUD", now)
                            scope.launch(Dispatchers.Main) {
                                Toast.makeText(service, "Saved to Action Queue", Toast.LENGTH_SHORT).show()
                            }
                            requestRefresh()
                        }
                    }
                },
                onOpenRow = { row ->
                    panelOpen = false
                    removePanel()
                    openRow(row)
                },
            )
        }
        val panelWidth = minOf(screenWidth() - dp(20), dp(368))
        val panelHeight = minOf((screenHeight() * 0.70f).toInt(), dp(600))
        // Focusable (without FLAG_NOT_FOCUSABLE) so search keyboard actually works in v3!
        val params = WindowManager.LayoutParams(
            panelWidth,
            panelHeight,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(76)
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                panelOpen = false
                removePanel()
                true
            } else {
                false
            }
        }
        try {
            windowManager.addView(view, params)
            panel = view
            bubble?.visibility = View.GONE
        } catch (_: RuntimeException) {
            panel = null
        }
    }

    private fun openRow(row: BubbleRow) {
        val key = row.sbnKey
        val pkg = row.packageName
        if (key != null && pkg != null) {
            ActiveIntentCache.open(service, key, pkg)
        } else {
            service.startActivity(
                Intent(service, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_START, "todos")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        val id = row.notificationId
        if (id != null) {
            scope.launch(Dispatchers.IO) {
                graph.notifications.markOpened(id, System.currentTimeMillis())
            }
        }
    }

    private fun composeHost(life: OverlayOwner, content: @Composable () -> Unit): ComposeView {
        return ComposeView(service).apply {
            setViewTreeLifecycleOwner(life)
            setViewTreeViewModelStoreOwner(life)
            setViewTreeSavedStateRegistryOwner(life)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setContent { HeldTheme(snapshot.theme) { content() } }
        }
    }

    private fun dragListener(params: WindowManager.LayoutParams, bubblePx: Int): View.OnTouchListener {
        return object : View.OnTouchListener {
            var downRawX = 0f
            var downRawY = 0f
            var startX = 0
            var startY = 0
            var moved = false
            var lastTapAt = 0L
            var pendingTapJob: Job? = null
            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = params.x
                        startY = params.y
                        moved = false
                        wasInDismissZone = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downRawX).toInt()
                        val dy = (event.rawY - downRawY).toInt()
                        if (kotlin.math.abs(dx) > dp(5) || kotlin.math.abs(dy) > dp(5)) moved = true
                        params.x = (startX + dx).coerceIn(0, screenWidth() - bubblePx)
                        params.y = (startY + dy).coerceIn(0, screenHeight() - bubblePx)
                        val armed = BubbleMotion.inDismissZone(params.y, bubblePx, screenHeight())
                        if (armed && !wasInDismissZone) {
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                        wasInDismissZone = armed
                        draggingOverDismiss = armed
                        bubble?.let { windowManager.updateViewLayout(it, params) }
                        if (moved) ensureDismissTarget() else removeDismissTarget()
                    }
                    MotionEvent.ACTION_UP -> {
                        removeDismissTarget()
                        val placement = BubbleMotion.snap(params.x, params.y, screenWidth(), screenHeight(), bubblePx)
                        if (!moved) {
                            val now = System.currentTimeMillis()
                            if (now - lastTapAt <= 260L) {
                                pendingTapJob?.cancel()
                                pendingTapJob = null
                                lastTapAt = 0L
                                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                panelOpen = false
                                removePanel()
                                scope.launch(Dispatchers.IO) {
                                    val swept = graph.sweepNoiseFromShade()
                                    scope.launch(Dispatchers.Main) {
                                        Toast.makeText(
                                            service,
                                            if (swept > 0) "Quick-swept $swept noisy alerts" else "Shade already clean",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                            } else {
                                lastTapAt = now
                                pendingTapJob?.cancel()
                                pendingTapJob = scope.launch {
                                    delay(210L)
                                    panelOpen = !panelOpen
                                    if (panelOpen) ensurePanel() else removePanel()
                                }
                            }
                        } else if (placement.dismiss) {
                            panelOpen = false
                            removePanel()
                            scope.launch(Dispatchers.IO) { graph.preferences.setOverlay(false) }
                            Toast.makeText(service, "Bubble hidden. Re-enable anytime in Settings.", Toast.LENGTH_SHORT).show()
                        } else {
                            animateTo(params, placement.x, placement.y)
                            posX = placement.x
                            posY = placement.y
                            scope.launch(Dispatchers.IO) { graph.preferences.setBubble(placement.x, placement.y) }
                        }
                        draggingOverDismiss = false
                    }
                }
                return true
            }
        }
    }

    private fun removePanel() {
        panel?.let { try { windowManager.removeView(it) } catch (_: Throwable) {} }
        panel = null
        if (snapshot.visible) {
            bubble?.visibility = View.VISIBLE
        }
    }

    private fun animateTo(params: WindowManager.LayoutParams, x: Int, y: Int) {
        val view = bubble ?: return
        val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280
            interpolator = android.view.animation.OvershootInterpolator(1.08f)
            val startX = params.x
            val startY = params.y
            addUpdateListener { value ->
                val t = value.animatedValue as Float
                params.x = (startX + (x - startX) * t).toInt()
                params.y = (startY + (y - startY) * t).toInt()
                try { windowManager.updateViewLayout(view, params) } catch (_: Throwable) {}
            }
        }
        animator.start()
    }

    private fun ensureDismissTarget() {
        if (dismissTarget != null) return
        val life = owner ?: return
        val view = composeHost(life) {
            DismissDropPill(draggingOverDismiss)
        }
        val params = bubbleLayoutParams(dp(220), dp(58)).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            this.x = 0
            this.y = dp(32)
        }
        try {
            windowManager.addView(view, params)
            dismissTarget = view
        } catch (_: Throwable) {}
    }

    private fun removeDismissTarget() {
        dismissTarget?.let { try { windowManager.removeView(it) } catch (_: Throwable) {} }
        dismissTarget = null
    }

    private fun removeAll() {
        removePeek()
        removeDismissTarget()
        removePanel()
        bubble?.let { try { windowManager.removeView(it) } catch (_: Throwable) {} }
        bubble = null
        bubbleParams = null
    }

    private fun bubbleLayoutParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width,
        height,
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun dp(value: Int): Int = (value * service.resources.displayMetrics.density).toInt()
    private fun screenWidth(): Int = service.resources.displayMetrics.widthPixels
    private fun screenHeight(): Int = service.resources.displayMetrics.heightPixels

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
    }
}

private class OverlayOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    init {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        if (registry.currentState != Lifecycle.State.DESTROYED) {
            registry.currentState = Lifecycle.State.DESTROYED
        }
        store.clear()
    }
}

@Composable
fun BubbleOrb(
    count: Int,
    priority: Int,
    focusOn: Boolean,
    compact: Boolean,
    opacity: Float,
    armed: Boolean,
) {
    val ringColor = when {
        armed -> HeldPalette.Coral
        focusOn -> HeldPalette.Sage
        priority >= 2 -> HeldPalette.Coral
        priority == 1 -> HeldPalette.Amber
        else -> HeldPalette.Teal
    }
    val orbSize = if (compact) 52.dp else 62.dp
    Box(
        Modifier
            .size(68.dp)
            .alpha(opacity.coerceIn(0.5f, 1f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(orbSize)
                .clip(CircleShape)
                .background(Color(0xF212150F))
                .border(1.dp, Color(0x55FFFFFF), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                val stroke = 3.5.dp.toPx()
                drawArc(
                    color = ringColor.copy(alpha = 0.24f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = stroke),
                )
                val sweep = when {
                    armed || focusOn -> 360f
                    count <= 0 -> 90f
                    else -> (90f + (count.coerceAtMost(15) / 15f) * 270f)
                }
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(0f, 0f),
                    size = Size(size.width, size.height),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (count > 99) "99+" else count.toString(),
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    color = Color(0xFFF5F2E8),
                    fontWeight = FontWeight.SemiBold,
                )
                if (!compact) {
                    Text(
                        text = if (focusOn) "SHIFT" else if (priority >= 2) "NOW" else "HELD",
                        style = MaterialTheme.typography.labelSmall,
                        color = ringColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun PeekTickerPill(
    row: BubbleRow,
    onTap: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val accent = if (row.code != null) HeldPalette.Coral else if (row.offerBadge != null) HeldPalette.Sage else HeldPalette.Amber
    Surface(
        onClick = onTap,
        shape = RoundedCornerShape(999.dp),
        color = Color(0xF5141812),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxSize().padding(2.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiveDot(accent, size = 8.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    row.offerBadge ?: row.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFFF5F2E8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${row.appName} · ${row.detail}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFB5B9A7),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (row.code != null) {
                ActionPill(label = "Copy ${row.code}", emphasized = true, tone = HeldPalette.Coral) {
                    val cb = context.getSystemService(ClipboardManager::class.java)
                    cb?.setPrimaryClip(ClipData.newPlainText("code", row.code))
                    Toast.makeText(context, "Copied ${row.code}", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            } else {
                IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = Color(0xFFB5B9A7), modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun DismissDropPill(armed: Boolean) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (armed) HeldPalette.Coral else Color(0xEC181C15),
        border = BorderStroke(1.dp, if (armed) HeldPalette.Coral else Color(0x55FFFFFF)),
        modifier = Modifier.padding(4.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = null,
                tint = if (armed) Color(0xFF3E0A03) else Color(0xFFEFECE2),
                modifier = Modifier.size(16.dp),
            )
            Text(
                if (armed) "Release to hide" else "Drag here to hide",
                style = MaterialTheme.typography.labelLarge,
                color = if (armed) Color(0xFF3E0A03) else Color(0xFFEFECE2),
            )
        }
    }
}

@Composable
private fun FloatingTriagePanel(
    snapshot: AttentionSnapshot,
    onClose: () -> Unit,
    onToggleFocus: () -> Unit,
    onSweepNoise: () -> Unit,
    onMarkAllRead: () -> Unit,
    onDoneRow: (BubbleRow) -> Unit,
    onSnoozeRow: (BubbleRow) -> Unit,
    onClearShade: (BubbleRow) -> Unit,
    onOpenHeld: () -> Unit,
    onOpenBriefing: () -> Unit,
    onOpenAi: () -> Unit,
    onAddQuickNote: (String) -> Unit,
    onOpenRow: (BubbleRow) -> Unit,
) {
    // Fixed v2 bug: use remember so search query and filter never reset on recomposition!
    val queryState = rememberTextFieldState()
    val query = queryState.text.toString()
    var filter by remember { mutableStateOf("All") }
    var showNoteInput by remember { mutableStateOf(false) }
    var quickNote by remember { mutableStateOf("") }
    var nowTick by remember { mutableStateOf(System.currentTimeMillis()) }

    androidx.compose.runtime.LaunchedEffect(snapshot.focusOn) {
        while (snapshot.focusOn) {
            nowTick = System.currentTimeMillis()
            delay(30_000L)
        }
    }

    val shiftElapsed = remember(snapshot.focusOn, snapshot.focusSince, nowTick) {
        if (!snapshot.focusOn || snapshot.focusSince <= 0L) {
            null
        } else {
            val mins = ((nowTick - snapshot.focusSince).coerceAtLeast(0L) / 60_000L)
            if (mins >= 60) "${mins / 60}h ${mins % 60}m" else if (mins > 0) "${mins}m" else "<1m"
        }
    }

    val allRows = remember(snapshot.todos, snapshot.recent) { snapshot.todos + snapshot.recent }
    val rows = remember(allRows, query, filter) {
        allRows.filter { row ->
            val matchesQuery = query.isBlank() ||
                row.title.contains(query, ignoreCase = true) ||
                row.detail.contains(query, ignoreCase = true) ||
                row.appName.contains(query, ignoreCase = true)
            val matchesFilter = when (filter) {
                "To-dos" -> row.kind != "CAPTURE"
                "Codes" -> row.code != null
                "Urgent" -> row.urgent
                "Offers" -> row.offerBadge != null
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    val scheme = MaterialTheme.colorScheme
    val urgentCount = remember(allRows) { allRows.count { it.urgent } }
    val todoCount = remember(allRows) { allRows.count { it.kind != "CAPTURE" } }
    val codeCount = remember(allRows) { allRows.count { it.code != null } }
    val offerCount = remember(allRows) { allRows.count { it.offerBadge != null } }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = scheme.surfaceContainerLow.copy(alpha = 0.97f),
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxSize().padding(4.dp),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiveDot(if (snapshot.focusOn) HeldPalette.Sage else HeldPalette.Amber, size = 9.dp)
                    Column {
                        Text("Notified HUD", style = MaterialTheme.typography.titleLarge, color = scheme.onSurface)
                        Text(
                            buildString {
                                append(if (snapshot.count == 0) "All clear" else "${snapshot.count} waiting")
                                append(" · ")
                                if (snapshot.focusOn) {
                                    append("Shift ON")
                                    shiftElapsed?.let { append(" ($it)") }
                                } else {
                                    append("Live · 2× tap orb sweeps")
                                }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (snapshot.focusOn) readableTone(HeldPalette.Sage) else scheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = scheme.onSurfaceVariant)
                }
            }

            // Top Command Strip
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ActionPill(
                    label = if (snapshot.focusOn) "End Shift" else "Start Shift",
                    icon = HeldIcons.DriveShift,
                    emphasized = snapshot.focusOn,
                    tone = HeldPalette.Sage,
                    onClick = onToggleFocus,
                )
                ActionPill(
                    label = "AI Agent",
                    icon = HeldIcons.AiSpark,
                    emphasized = true,
                    tone = HeldPalette.Amber,
                    onClick = onOpenAi,
                )
                ActionPill(
                    label = "Catch-Up",
                    icon = HeldIcons.BoltRules,
                    emphasized = false,
                    tone = HeldPalette.Amber,
                    onClick = onOpenBriefing,
                )
                ActionPill(
                    label = if (showNoteInput) "Cancel note" else "+ Note",
                    tone = HeldPalette.Sky,
                    emphasized = showNoteInput,
                    onClick = { showNoteInput = !showNoteInput },
                )
                ActionPill(
                    label = "Sweep noise",
                    icon = HeldIcons.SweepShade,
                    onClick = onSweepNoise,
                )
                ActionPill(
                    label = "Mark all read",
                    icon = Icons.Filled.Check,
                    onClick = onMarkAllRead,
                )
            }

            if (showNoteInput) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = quickNote,
                        onValueChange = { quickNote = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("Quick to-do (e.g. Gate code #4201)…", style = MaterialTheme.typography.bodySmall) },
                        shape = RoundedCornerShape(12.dp),
                    )
                    ActionPill(label = "Save", emphasized = true, tone = HeldPalette.Sage) {
                        if (quickNote.isNotBlank()) {
                            onAddQuickNote(quickNote)
                            quickNote = ""
                            showNoteInput = false
                        }
                    }
                }
            }

            // Sleek compact search capsule (saves vertical room inside HUD overlay)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = scheme.surfaceContainerHigh,
                contentColor = scheme.onSurface,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().height(42.dp),
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "Filter waiting alerts, codes, people…",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            state = queryState,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                            cursorBrush = SolidColor(HeldPalette.Amber),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { queryState.clearText() }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = scheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "All" to allRows.size,
                    "Urgent" to urgentCount,
                    "To-dos" to todoCount,
                    "Codes" to codeCount,
                    "Offers" to offerCount,
                ).forEach { (name, chipCount) ->
                    FilterChip(
                        selected = filter == name,
                        onClick = { filter = name },
                        label = {
                            Text(
                                if (chipCount > 0 && name != "All") "$name ($chipCount)" else name,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (rows.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (allRows.isEmpty()) "Inbox zero. Clear your tray worry-free." else "Nothing matches this filter.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    rows.forEach { row ->
                        HudItemCard(
                            row = row,
                            onOpen = { onOpenRow(row) },
                            onDone = { onDoneRow(row) },
                            onSnooze = { onSnoozeRow(row) },
                            onClearShade = { onClearShade(row) },
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onOpenHeld) {
                    Text("Open full app")
                }
                TextButton(onClick = onClose) {
                    Text("Hide panel")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HudItemCard(
    row: BubbleRow,
    onOpen: () -> Unit,
    onDone: () -> Unit,
    onSnooze: () -> Unit,
    onClearShade: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val accent = readableTone(if (row.urgent) HeldPalette.Coral else HeldPalette.Amber)
    val canReply = remember(row.sbnKey) { row.sbnKey != null && ActiveIntentCache.replyAction(row.sbnKey) != null }
    var showReply by remember(row.sbnKey) { mutableStateOf(false) }
    var replyText by remember(row.sbnKey) { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerHigh,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, if (row.urgent) HeldPalette.Coral.copy(alpha = 0.5f) else scheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (row.packageName != null) {
                    AppAvatar(row.packageName, row.appName, size = 26.dp)
                }
                Text(
                    row.appName,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                row.offerBadge?.let { offer ->
                    Text(
                        offer,
                        style = MaterialTheme.typography.labelSmall,
                        color = readableTone(HeldPalette.Sage),
                    )
                }
            }
            Text(
                row.title,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.detail.isNotBlank() && row.detail != row.title) {
                Text(
                    row.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showReply && canReply && row.sbnKey != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { replyText = it },
                        placeholder = { Text("Quick reply…", style = MaterialTheme.typography.bodySmall) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    ActionPill(label = "Send", emphasized = true, tone = HeldPalette.Sky) {
                        val sent = ActiveIntentCache.sendReply(context, row.sbnKey, replyText)
                        if (sent) {
                            replyText = ""
                            showReply = false
                            onDone()
                            Toast.makeText(context, "Reply sent", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Reply action expired", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                row.code?.let { code ->
                    ActionPill(
                        label = "Copy $code",
                        icon = HeldIcons.CopyDoc,
                        emphasized = true,
                        tone = HeldPalette.Coral,
                        onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("code", code))
                            Toast.makeText(context, "Copied $code", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
                if (canReply) {
                    ActionPill(label = "Reply", emphasized = true, tone = HeldPalette.Sky, onClick = { showReply = !showReply })
                }
                ActionPill(label = "Done", icon = Icons.Filled.Check, emphasized = row.code == null && !canReply, tone = HeldPalette.Sage, onClick = onDone)
                ActionPill(label = "1h", icon = HeldIcons.ClockSnooze, onClick = onSnooze)
                ActionPill(label = "Open", onClick = onOpen)
                if (row.liveInShade) {
                    ActionPill(label = "Clear", icon = HeldIcons.SweepShade, onClick = onClearShade)
                }
                row.packageName?.let { pkg ->
                    ActionPill(label = "Mute", onClick = { context.safeStart(context.appNotificationSettingsIntent(pkg)) })
                }
            }
        }
    }
}
