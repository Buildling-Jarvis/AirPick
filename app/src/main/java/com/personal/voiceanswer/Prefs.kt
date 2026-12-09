package com.personal.voiceanswer

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val TAG = "VoiceAnswer"

/** Supported offline languages. Each needs a Vosk model in assets/models/<code>. */
enum class Lang(val code: String, val label: String, val defaultAnswer: String, val defaultReject: String) {
    EN("en", "English", "phone pick the call", "phone reject the call"),
    TE("te", "తెలుగు (Telugu)", "ఫోన్ కాల్ ఎత్తు", "ఫోన్ కాల్ కట్ చెయ్");

    companion object {
        fun of(code: String?) = entries.firstOrNull { it.code == code } ?: EN
    }
}

object Prefs {
    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("voiceanswer", Context.MODE_PRIVATE)

    fun enabled(c: Context) = sp(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("enabled", v).apply()

    fun rejectEnabled(c: Context) = sp(c).getBoolean("reject_enabled", true)
    fun setRejectEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("reject_enabled", v).apply()

    fun lang(c: Context) = Lang.of(sp(c).getString("lang", Lang.EN.code))
    fun setLang(c: Context, l: Lang) = sp(c).edit().putString("lang", l.code).apply()

    fun answerPhrase(c: Context, l: Lang = lang(c)) =
        sp(c).getString("answer_${l.code}", null) ?: l.defaultAnswer

    fun rejectPhrase(c: Context, l: Lang = lang(c)) =
        sp(c).getString("reject_${l.code}", null) ?: l.defaultReject

    fun setPhrases(c: Context, l: Lang, answer: String, reject: String) =
        sp(c).edit().putString("answer_${l.code}", answer).putString("reject_${l.code}", reject).apply()
}

/** Small persistent event log shown in the app, so problems can be diagnosed without a computer. */
object EventLog {
    private const val KEY = "log"
    private const val MAX_LINES = 60
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun add(c: Context, msg: String) {
        Log.i(TAG, msg)
        val sp = c.applicationContext.getSharedPreferences("voiceanswer_log", Context.MODE_PRIVATE)
        val lines = (sp.getString(KEY, "") ?: "").lines().filter { it.isNotBlank() }.toMutableList()
        lines.add("${fmt.format(Date())}  $msg")
        while (lines.size > MAX_LINES) lines.removeAt(0)
        sp.edit().putString(KEY, lines.joinToString("\n")).apply()
    }

    fun read(c: Context): String =
        c.applicationContext.getSharedPreferences("voiceanswer_log", Context.MODE_PRIVATE)
            .getString(KEY, "") ?: ""

    fun clear(c: Context) =
        c.applicationContext.getSharedPreferences("voiceanswer_log", Context.MODE_PRIVATE)
            .edit().clear().apply()
}

/** Lower-case, strip punctuation, collapse whitespace. Used for both phrases and recognizer output. */
fun normalizePhrase(s: String): String =
    s.lowercase(Locale.ROOT)
        .replace(Regex("[\\p{Punct}।॥]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
