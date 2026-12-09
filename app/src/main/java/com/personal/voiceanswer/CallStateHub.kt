package com.personal.voiceanswer

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/** Manifest receiver: works even when the accessibility service is off. */
class CallStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        intent.getStringExtra(TelephonyManager.EXTRA_STATE)?.let {
            CallStateHub.onState(context.applicationContext, it, "receiver")
        }
    }
}

/**
 * Single place that reacts to call-state changes. Fed by both the manifest receiver and the
 * accessibility service's telephony listener (whichever arrives first wins; duplicates are ignored).
 */
object CallStateHub {
    @Volatile var state: String = TelephonyManager.EXTRA_STATE_IDLE
        private set

    /** Set when we triggered the answer, so speaker routing runs once the call connects. */
    @Volatile var answeredByVoice = false

    private val main = Handler(Looper.getMainLooper())

    fun onState(c: Context, newState: String, source: String) {
        main.post {
            if (newState == state) return@post
            val old = state
            state = newState
            EventLog.add(c, "Call state $old → $newState ($source)")
            when (newState) {
                TelephonyManager.EXTRA_STATE_RINGING -> {
                    if (old == TelephonyManager.EXTRA_STATE_IDLE) ListeningSession.start(c)
                }
                TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                    ListeningSession.stop(c)
                    if (answeredByVoice) {
                        answeredByVoice = false
                        SpeakerRouter.start(c)
                    }
                }
                else -> {
                    ListeningSession.stop(c)
                    SpeakerRouter.stop()
                    answeredByVoice = false
                }
            }
        }
    }

    val isRinging get() = state == TelephonyManager.EXTRA_STATE_RINGING
}

/** One listening session per ringing call. */
object ListeningSession {
    private var listener: PhraseListener? = null
    private val main = Handler(Looper.getMainLooper())

    fun isActive() = listener != null

    fun start(c: Context) {
        if (listener != null) return
        if (!Prefs.enabled(c)) { EventLog.add(c, "Disabled in app — not listening"); return }
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) { EventLog.add(c, "No microphone permission — not listening"); return }

        // Foreground service keeps the process alive and grants background mic access.
        try {
            ContextCompat.startForegroundService(c, Intent(c, VoiceListenerService::class.java))
        } catch (e: Exception) {
            EventLog.add(c, "Could not start foreground service: ${e.javaClass.simpleName} ${e.message}")
        }

        val lang = Prefs.lang(c)
        val phrases = linkedMapOf(Prefs.answerPhrase(c, lang) to CallAction.ANSWER)
        if (Prefs.rejectEnabled(c)) phrases[Prefs.rejectPhrase(c, lang)] = CallAction.REJECT

        listener = PhraseListener(
            c, lang, phrases,
            onMatch = { action ->
                stop(c)
                CallController.perform(c, action)
            },
            onError = { stop(c) },
        ).also { it.start() }

        main.removeCallbacksAndMessages(null)
        main.postDelayed({ EventLog.add(c, "Listening timed out"); stop(c) }, 120_000)
    }

    fun stop(c: Context) {
        main.removeCallbacksAndMessages(null)
        listener?.stop()
        listener = null
        c.stopService(Intent(c, VoiceListenerService::class.java))
    }
}
