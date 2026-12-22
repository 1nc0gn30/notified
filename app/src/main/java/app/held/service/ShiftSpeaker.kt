package app.held.service

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Properly initialized, self-cleaning TextToSpeech speaker for Driving / Shift summaries.
 * Fixes the v2 CarReceiver bug where speak() was called synchronously before engine init.
 */
object ShiftSpeaker {
    fun speak(context: Context, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val appContext = context.applicationContext
        var engineRef: TextToSpeech? = null
        engineRef = TextToSpeech(appContext) { status ->
            val tts = engineRef ?: return@TextToSpeech
            if (status == TextToSpeech.SUCCESS) {
                try { tts.language = Locale.getDefault() } catch (_: Throwable) {}
                tts.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            try { tts.shutdown() } catch (_: Throwable) {}
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            try { tts.shutdown() } catch (_: Throwable) {}
                        }
                    },
                )
                try {
                    tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "held-shift-${System.currentTimeMillis()}")
                } catch (_: Throwable) {}
            } else {
                try { tts.shutdown() } catch (_: Throwable) {}
            }
        }
    }
}
