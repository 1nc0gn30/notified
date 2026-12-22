package app.held.ai

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet

/**
 * Thin LiteRT-LM ToolSet reflection adapter exposing HeldTaskActions as native @Tool calls
 * for on-device Gemma 4 / FunctionGemma / Gemma 3 / Qwen models.
 */
class HeldTaskToolSet(
    private val actions: HeldTaskActions,
) : ToolSet {
    @Tool(description = "List open waiting tasks with IDs.")
    fun listWaitingTasks(): String = actions.listWaitingTasks()

    @Tool(description = "Mark task done by todoId.")
    fun completeTask(
        @ToolParam(description = "Task ID.")
        todoId: Int,
    ): String = actions.completeTask(todoId)

    @Tool(description = "Snooze a task for minutes.")
    fun snoozeTask(
        @ToolParam(description = "Task ID.")
        todoId: Int,
        @ToolParam(description = "Duration in minutes, e.g. 60.")
        minutes: Int,
    ): String = actions.snoozeTask(todoId, minutes)

    @Tool(description = "Pin or unpin a task.")
    fun pinTask(
        @ToolParam(description = "Task ID.")
        todoId: Int,
        @ToolParam(description = "True to pin.")
        pinned: Boolean,
    ): String = actions.pinTask(todoId, pinned)

    @Tool(description = "Create a new task.")
    fun createTask(
        @ToolParam(description = "Short title.")
        title: String,
        @ToolParam(description = "Short notes.")
        detail: String,
        @ToolParam(description = "Pin at top.")
        pin: Boolean,
    ): String = actions.createTask(title, detail, pin)

    @Tool(description = "Clear promo and noise alerts from shade.")
    fun sweepNoiseFromShade(): String = actions.sweepNoiseFromShade()

    @Tool(description = "Create smart rule. Actions: AUTO_DISMISS_SHADE, AUTO_TODO, PIN_TODO, AUTO_SNOOZE_1H, PRIORITY_BOOST, MUTE_BUBBLE.")
    fun createSmartRule(
        @ToolParam(description = "Rule name.")
        name: String,
        @ToolParam(description = "App filter or empty.")
        appPattern: String,
        @ToolParam(description = "Keyword filter or empty.")
        keyword: String,
        @ToolParam(description = "Rule action.")
        action: String,
    ): String = actions.createSmartRule(name, appPattern, keyword, action)

    @Tool(description = "Mark contact name as VIP.")
    fun promoteVipSender(
        @ToolParam(description = "Sender name.")
        senderName: String,
    ): String = actions.promoteVipSender(senderName)

    @Tool(description = "Toggle Driving Shift Mode.")
    fun setShiftMode(
        @ToolParam(description = "True=on, false=off.")
        enabled: Boolean,
    ): String = actions.setShiftMode(enabled)
}
