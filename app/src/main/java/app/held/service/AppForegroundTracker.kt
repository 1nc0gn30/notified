package app.held.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks whether Held's MainActivity is currently resumed in the foreground so
 * the Floating HUD Orb and Peek Ticker automatically step aside while the user
 * is already interacting inside Held.
 */
object AppForegroundTracker {
    private val _inForeground = MutableStateFlow(false)
    val inForeground: StateFlow<Boolean> = _inForeground.asStateFlow()

    fun setForeground(active: Boolean) {
        _inForeground.value = active
    }
}
