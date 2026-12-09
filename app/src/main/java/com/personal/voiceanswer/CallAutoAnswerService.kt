package com.personal.voiceanswer

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Always-on (while enabled in Accessibility settings) helper:
 *  - keeps the app process alive and watches call state directly (more reliable than the broadcast on OEM ROMs)
 *  - fallback answer/reject by clicking or swiping the dialer UI
 *  - taps the dialer's Speaker button when the audio API alone doesn't switch the route
 */
class CallAutoAnswerService : AccessibilityService() {

    companion object {
        @Volatile var instance: CallAutoAnswerService? = null
            private set

        private val ANSWER_WORDS = listOf(
            "answer", "accept", "pick up", "pickup", "receive",
            "సమాధానం", "ఆన్సర్", "స్వీకరించు", "ఎత్తు",
            "जवाब", "उत्तर", "स्वीकार",
        )
        private val DECLINE_WORDS = listOf(
            "decline", "reject", "dismiss", "end call", "hang up",
            "తిరస్కరించు", "తిరస్కరించండి", "కట్",
            "अस्वीकार", "काटें",
        )
        private val SPEAKER_WORDS = listOf("speaker", "loudspeaker", "స్పీకర్", "स्पीकर")
        // Buttons like "Decline with message" / "Reply with text" must never be clicked.
        private val NEVER_WORDS = listOf("message", "sms", "text", "reply", "సందేశం", "संदेश")
    }

    private var telephonyCallback: Any? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        EventLog.add(this, "Accessibility service connected")
        registerCallListener()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        unregisterCallListener()
        instance = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- call state

    fun registerCallListener() {
        if (telephonyCallback != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) return
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) = dispatch(state)
                }
                tm.registerTelephonyCallback(mainExecutor, cb)
                telephonyCallback = cb
            } else {
                @Suppress("DEPRECATION")
                val l = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) = dispatch(state)
                }
                @Suppress("DEPRECATION")
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                telephonyCallback = l
            }
        } catch (e: Exception) {
            EventLog.add(this, "Call listener registration failed: ${e.message}")
        }
    }

    private fun unregisterCallListener() {
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        val cb = telephonyCallback ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && cb is TelephonyCallback) {
                tm.unregisterTelephonyCallback(cb)
            } else if (cb is PhoneStateListener) {
                @Suppress("DEPRECATION")
                tm.listen(cb, PhoneStateListener.LISTEN_NONE)
            }
        } catch (_: Exception) {}
        telephonyCallback = null
    }

    private fun dispatch(state: Int) {
        val s = when (state) {
            TelephonyManager.CALL_STATE_RINGING -> TelephonyManager.EXTRA_STATE_RINGING
            TelephonyManager.CALL_STATE_OFFHOOK -> TelephonyManager.EXTRA_STATE_OFFHOOK
            else -> TelephonyManager.EXTRA_STATE_IDLE
        }
        CallStateHub.onState(applicationContext, s, "a11y")
    }

    // ---------------------------------------------------------------- UI helpers

    private fun roots(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        try { windows?.forEach { w -> w.root?.let(out::add) } } catch (_: Exception) {}
        rootInActiveWindow?.let { r -> if (out.none { it == r }) out.add(r) }
        return out.filter { it.packageName?.toString() != packageName }
    }

    private fun label(n: AccessibilityNodeInfo): String {
        val id = n.viewIdResourceName?.substringAfter('/')?.replace('_', ' ') ?: ""
        return "${n.text ?: ""} ${n.contentDescription ?: ""} $id".lowercase(Locale.ROOT)
    }

    private fun matches(s: String, words: List<String>, exclude: List<String>) =
        words.any { s.contains(it) } && exclude.none { s.contains(it) }

    /** Breadth-first search over all on-screen windows. */
    private fun find(pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        for (root in roots()) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < 2000) {
                val n = queue.removeFirst(); visited++
                if (n.isVisibleToUser && pred(n)) return n
                for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
            }
        }
        return null
    }

    private fun clickableAncestor(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var t: AccessibilityNodeInfo? = n
        var depth = 0
        while (t != null && depth < 6) {
            if (t.isClickable) return t
            t = t.parent; depth++
        }
        return null
    }

    private fun tap(n: AccessibilityNodeInfo) {
        val r = Rect().also(n::getBoundsInScreen)
        val p = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build(),
            null, null
        )
    }

    /** Click the incoming-call Answer or Decline control. Returns true if something was triggered. */
    fun clickCallButton(answer: Boolean): Boolean {
        val words = if (answer) ANSWER_WORDS else DECLINE_WORDS
        val exclude = NEVER_WORDS + if (answer) DECLINE_WORDS else ANSWER_WORDS
        val what = if (answer) "Answer" else "Decline"

        // 1) Custom accessibility actions (e.g. Google Dialer's glow-pad exposes "Answer"/"Decline" actions)
        val withAction = find { n ->
            n.actionList.any { a -> a.label?.toString()?.lowercase(Locale.ROOT)?.let { matches(it, words, exclude) } == true }
        }
        if (withAction != null) {
            val a = withAction.actionList.first { it.label?.toString()?.lowercase(Locale.ROOT)?.let { l -> matches(l, words, exclude) } == true }
            if (withAction.performAction(a.id)) {
                EventLog.add(this, "$what: accessibility action \"${a.label}\"")
                return true
            }
        }

        // 2) A visible button/label
        val node = find { matches(label(it), words, exclude) } ?: run {
            EventLog.add(this, "$what: no button found on screen")
            return false
        }
        val target = clickableAncestor(node)
        if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            EventLog.add(this, "$what: clicked \"${label(node).trim()}\"")
            return true
        }
        tap(node)
        EventLog.add(this, "$what: tapped \"${label(node).trim()}\"")
        return true
    }

    /** Slide-to-answer fallback. Vertical: swipe up from the bottom. Horizontal: Samsung-style left→right. */
    fun swipe(vertical: Boolean) {
        val m = resources.displayMetrics
        val w = m.widthPixels.toFloat(); val h = m.heightPixels.toFloat()
        val path = Path().apply {
            if (vertical) { moveTo(w / 2f, h * 0.82f); lineTo(w / 2f, h * 0.35f) }
            else { moveTo(w * 0.20f, h * 0.82f); lineTo(w * 0.70f, h * 0.82f) }
        }
        dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 300)).build(),
            null, null
        )
        EventLog.add(this, "Answer: ${if (vertical) "vertical" else "horizontal"} swipe gesture")
    }

    /**
     * Presses the in-call Speaker button. The caller has already checked (via the real audio route)
     * that the speaker is off, so one press turns it on. Never presses a toggle that reports "checked".
     */
    fun pressSpeakerButton(): String {
        val node = find { matches(label(it), SPEAKER_WORDS, NEVER_WORDS) } ?: run {
            val pk = roots().mapNotNull { it.packageName?.toString() }.distinct()
            return "no Speaker button on screen (windows: ${pk.joinToString()})"
        }
        val target = clickableAncestor(node)
        if (target != null && (target.isChecked || node.isChecked)) return "button already checked"
        if (target == null || !target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            tap(node)
            return "tapped \"${label(node).trim()}\""
        }
        return "clicked \"${label(node).trim()}\""
    }
}
