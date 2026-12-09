package com.personal.voiceanswer

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import kotlin.math.abs

enum class CallAction { ANSWER, REJECT }

/**
 * Offline phrase spotter: Vosk restricted to a tiny grammar (just the user's phrases + [unk]),
 * so it can only ever output one of those phrases. Runs on its own thread.
 */
class PhraseListener(
    private val context: Context,
    private val lang: Lang,
    private val phrases: Map<String, CallAction>,
    private val onHeard: (String) -> Unit = {},
    private val onMatch: (CallAction) -> Unit,
    private val onError: (String) -> Unit = {},
) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        if (running) return
        running = true
        thread = Thread({ runLoop() }, "PhraseListener").also { it.start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    @SuppressLint("MissingPermission")
    private fun runLoop() {
        var model: Model? = null
        var rec: Recognizer? = null
        var audio: AudioRecord? = null
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS)
            val t0 = System.currentTimeMillis()
            model = Model(ModelManager.ensure(context, lang).absolutePath)
            if (!running) return

            val grammar = JSONArray().apply {
                phrases.keys.forEach { put(it) }
                put("[unk]")
            }.toString()
            rec = Recognizer(model, SAMPLE_RATE.toFloat(), grammar)
            EventLog.add(context, "Listening (${lang.code}) model load ${System.currentTimeMillis() - t0} ms")

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            audio = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, SAMPLE_RATE) // >= 0.5 s buffer
            )
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                fail("Microphone could not be opened (busy or permission denied)")
                return
            }
            audio.startRecording()

            val buf = ShortArray(SAMPLE_RATE / 10) // 100 ms chunks
            var samplesRead = 0L
            var peak = 0
            var silenceReported = false

            while (running && !Thread.currentThread().isInterrupted) {
                val n = audio.read(buf, 0, buf.size)
                if (n <= 0) {
                    if (n < 0) { fail("Microphone read error $n"); return }
                    continue
                }
                samplesRead += n
                for (i in 0 until n) { val a = abs(buf[i].toInt()); if (a > peak) peak = a }
                if (!silenceReported && samplesRead >= SAMPLE_RATE * 2 && peak == 0) {
                    silenceReported = true
                    EventLog.add(context, "WARNING: mic returns pure silence — Android is blocking background mic access")
                }

                val final = rec.acceptWaveForm(buf, n)
                val text = if (final) {
                    JSONObject(rec.result).optString("text")
                } else {
                    JSONObject(rec.partialResult).optString("partial")
                }
                val norm = normalizePhrase(text.replace("[unk]", " "))
                if (norm.isEmpty()) continue
                if (final) main.post { onHeard(norm) }

                val match = phrases.entries.firstOrNull { (p, _) ->
                    val np = normalizePhrase(p)
                    // Partial must equal the full phrase; final result may contain it
                    if (final) " $norm ".contains(" $np ") else norm == np
                }
                if (match != null) {
                    running = false
                    EventLog.add(context, "Heard \"${match.key}\" → ${match.value}")
                    main.post { onMatch(match.value) }
                    return
                }
            }
        } catch (e: Throwable) {
            if (running) fail("Listener error: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            try { audio?.stop() } catch (_: Throwable) {}
            audio?.release()
            rec?.close()
            model?.close()
        }
    }

    private fun fail(msg: String) {
        running = false
        EventLog.add(context, msg)
        main.post { onError(msg) }
    }

    companion object {
        const val SAMPLE_RATE = 16000
    }
}
