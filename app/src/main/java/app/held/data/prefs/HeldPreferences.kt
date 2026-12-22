package app.held.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { DARK, LIGHT, SYSTEM }

private val Context.heldStore by preferencesDataStore(name = "held")

class HeldPreferences(context: Context) {
    private val store = context.applicationContext.heldStore

    val onboarded: Flow<Boolean> = store.data.map { it[ONBOARDED] ?: false }
    val overlayEnabled: Flow<Boolean> = store.data.map { it[OVERLAY] ?: false }
    val focusEnabled: Flow<Boolean> = store.data.map { it[FOCUS] ?: false }
    val focusSince: Flow<Long> = store.data.map { it[FOCUS_SINCE] ?: 0L }
    val theme: Flow<ThemeMode> = store.data.map { prefs ->
        when (prefs[THEME]) {
            "light" -> ThemeMode.LIGHT
            "system" -> ThemeMode.SYSTEM
            else -> ThemeMode.DARK
        }
    }
    val bubbleX: Flow<Int> = store.data.map { it[BUBBLE_X] ?: -1 }
    val bubbleY: Flow<Int> = store.data.map { it[BUBBLE_Y] ?: 280 }
    val digestHour: Flow<Int> = store.data.map { it[DIGEST_HOUR] ?: 20 }
    val quietStart: Flow<Int> = store.data.map { it[QUIET_START] ?: 22 }
    val quietEnd: Flow<Int> = store.data.map { it[QUIET_END] ?: 7 }
    val retentionDays: Flow<Int> = store.data.map { it[RETENTION_DAYS] ?: 90 }
    val carName: Flow<String> = store.data.map { it[CAR_NAME] ?: "" }
    val dynamicColor: Flow<Boolean> = store.data.map { it[DYNAMIC] ?: false }

    // v3 preferences (additive, safe defaults)
    val quietEnabled: Flow<Boolean> = store.data.map { it[QUIET_ENABLED] ?: true }
    val digestEnabled: Flow<Boolean> = store.data.map { it[DIGEST_ENABLED] ?: true }
    val drivingTtsEnabled: Flow<Boolean> = store.data.map { it[DRIVING_TTS] ?: true }
    val autoExpireOtps: Flow<Boolean> = store.data.map { it[AUTO_EXPIRE_OTPS] ?: true }
    val bubbleCompact: Flow<Boolean> = store.data.map { it[BUBBLE_COMPACT] ?: false }
    val bubbleOpacity: Flow<Int> = store.data.map { it[BUBBLE_OPACITY] ?: 96 }
    val bubblePeekEnabled: Flow<Boolean> = store.data.map { it[BUBBLE_PEEK] ?: true }
    val activeShiftId: Flow<Long> = store.data.map { it[ACTIVE_SHIFT_ID] ?: 0L }
    val lastBriefingAt: Flow<Long> = store.data.map { it[LAST_BRIEFING_AT] ?: 0L }
    val captureOngoingSystem: Flow<Boolean> = store.data.map { it[CAPTURE_ONGOING_SYSTEM] ?: false }

    // v4 local on-device AI preferences (Gemma / LiteRT-LM)
    val aiModelPath: Flow<String> = store.data.map { it[AI_MODEL_PATH] ?: "" }
    val aiBackend: Flow<String> = store.data.map { it[AI_BACKEND] ?: "AUTO" }
    val aiAutopilotEnabled: Flow<Boolean> = store.data.map { it[AI_AUTOPILOT] ?: false }
    val aiCustomDirective: Flow<String> = store.data.map {
        it[AI_DIRECTIVE] ?: "Pin real human messages, client quotes, active security codes, and delivery offers over \$2/mi. Auto-sweep promo ads and newsletters."
    }

    suspend fun setOnboarded(value: Boolean) = store.edit { it[ONBOARDED] = value }
    suspend fun setOverlay(value: Boolean) = store.edit { it[OVERLAY] = value }
    suspend fun setTheme(mode: ThemeMode) = store.edit {
        it[THEME] = when (mode) {
            ThemeMode.LIGHT -> "light"
            ThemeMode.SYSTEM -> "system"
            ThemeMode.DARK -> "dark"
        }
    }

    suspend fun setFocus(enabled: Boolean, since: Long) = store.edit {
        it[FOCUS] = enabled
        it[FOCUS_SINCE] = since
    }

    suspend fun setBubble(x: Int, y: Int) = store.edit {
        it[BUBBLE_X] = x
        it[BUBBLE_Y] = y
    }

    suspend fun setDigestHour(hour: Int) = store.edit { it[DIGEST_HOUR] = hour.coerceIn(0, 23) }
    suspend fun setQuiet(start: Int, end: Int) = store.edit {
        it[QUIET_START] = start.coerceIn(0, 23)
        it[QUIET_END] = end.coerceIn(0, 23)
    }
    suspend fun setRetentionDays(days: Int) = store.edit { it[RETENTION_DAYS] = days.coerceIn(7, 3650) }
    suspend fun setCarName(name: String) = store.edit { it[CAR_NAME] = name.trim() }

    suspend fun setQuietEnabled(enabled: Boolean) = store.edit { it[QUIET_ENABLED] = enabled }
    suspend fun setDigestEnabled(enabled: Boolean) = store.edit { it[DIGEST_ENABLED] = enabled }
    suspend fun setDrivingTtsEnabled(enabled: Boolean) = store.edit { it[DRIVING_TTS] = enabled }
    suspend fun setAutoExpireOtps(enabled: Boolean) = store.edit { it[AUTO_EXPIRE_OTPS] = enabled }
    suspend fun setBubbleCompact(compact: Boolean) = store.edit { it[BUBBLE_COMPACT] = compact }
    suspend fun setBubbleOpacity(percent: Int) = store.edit { it[BUBBLE_OPACITY] = percent.coerceIn(50, 100) }
    suspend fun setBubblePeekEnabled(enabled: Boolean) = store.edit { it[BUBBLE_PEEK] = enabled }
    suspend fun setActiveShiftId(id: Long) = store.edit { it[ACTIVE_SHIFT_ID] = id }
    suspend fun setLastBriefingAt(at: Long) = store.edit { it[LAST_BRIEFING_AT] = at }
    suspend fun setCaptureOngoingSystem(enabled: Boolean) = store.edit { it[CAPTURE_ONGOING_SYSTEM] = enabled }
    suspend fun setAiModelPath(path: String) = store.edit { it[AI_MODEL_PATH] = path.trim() }
    suspend fun setAiBackend(backend: String) = store.edit { it[AI_BACKEND] = backend.trim().uppercase() }
    suspend fun setAiAutopilotEnabled(enabled: Boolean) = store.edit { it[AI_AUTOPILOT] = enabled }
    suspend fun setAiCustomDirective(directive: String) = store.edit { it[AI_DIRECTIVE] = directive.trim() }

    private companion object {
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val OVERLAY = booleanPreferencesKey("overlay")
        val FOCUS = booleanPreferencesKey("focus")
        val FOCUS_SINCE = longPreferencesKey("focus_since")
        val THEME = stringPreferencesKey("theme")
        val BUBBLE_X = intPreferencesKey("bubble_x")
        val BUBBLE_Y = intPreferencesKey("bubble_y")
        val DIGEST_HOUR = intPreferencesKey("digest_hour")
        val QUIET_START = intPreferencesKey("quiet_start")
        val QUIET_END = intPreferencesKey("quiet_end")
        val RETENTION_DAYS = intPreferencesKey("retention_days")
        val CAR_NAME = stringPreferencesKey("car_name")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")

        val QUIET_ENABLED = booleanPreferencesKey("quiet_enabled")
        val DIGEST_ENABLED = booleanPreferencesKey("digest_enabled")
        val DRIVING_TTS = booleanPreferencesKey("driving_tts")
        val AUTO_EXPIRE_OTPS = booleanPreferencesKey("auto_expire_otps")
        val BUBBLE_COMPACT = booleanPreferencesKey("bubble_compact")
        val BUBBLE_OPACITY = intPreferencesKey("bubble_opacity")
        val BUBBLE_PEEK = booleanPreferencesKey("bubble_peek")
        val ACTIVE_SHIFT_ID = longPreferencesKey("active_shift_id")
        val LAST_BRIEFING_AT = longPreferencesKey("last_briefing_at")
        val CAPTURE_ONGOING_SYSTEM = booleanPreferencesKey("capture_ongoing_system")
        val AI_MODEL_PATH = stringPreferencesKey("ai_model_path")
        val AI_BACKEND = stringPreferencesKey("ai_backend")
        val AI_AUTOPILOT = booleanPreferencesKey("ai_autopilot")
        val AI_DIRECTIVE = stringPreferencesKey("ai_directive")
    }
}
