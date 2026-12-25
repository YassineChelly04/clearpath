package com.clearpath.blocker.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech

/** Speaks a rule's message. The engine starts on first use and shuts down after a quiet minute. */
class SpeechCuePlayer(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private val shutDown = Runnable { release() }

    fun say(text: String) {
        handler.removeCallbacks(shutDown)
        handler.postDelayed(shutDown, IDLE_MS)
        val engine = tts
        if (engine != null && ready) {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "cue")
            return
        }
        pending = text
        if (engine == null) {
            tts = runCatching {
                TextToSpeech(context.applicationContext) { status -> handler.post { onInit(status) } }
            }.getOrNull()
        }
    }

    private fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        val text = pending
        pending = null
        if (ready && text != null) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "cue")
    }

    fun stop() {
        pending = null
        if (ready) runCatching { tts?.stop() }
    }

    fun release() {
        handler.removeCallbacks(shutDown)
        pending = null
        ready = false
        runCatching { tts?.shutdown() }
        tts = null
    }

    private companion object {
        const val IDLE_MS = 60_000L
    }
}
