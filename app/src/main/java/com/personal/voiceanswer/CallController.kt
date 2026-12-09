package com.personal.voiceanswer

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

/**
 * Answer / reject with layered fallbacks:
 *  1. TelecomManager (official API, works on every brand, no UI scraping)
 *  2. Accessibility: click the dialer's Answer/Decline button (or its accessibility action)
 *  3. Accessibility: swipe gestures (vertical, then horizontal) for slide-to-answer screens
 */
object CallController {
    private val main = Handler(Looper.getMainLooper())

    fun perform(c: Context, action: CallAction) {
        when (action) {
            CallAction.ANSWER -> answer(c)
            CallAction.REJECT -> reject(c)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun answer(c: Context) {
        CallStateHub.answeredByVoice = true
        if (hasAnswerPermission(c)) {
            try {
                c.getSystemService(TelecomManager::class.java).acceptRingingCall()
                EventLog.add(c, "Answer: TelecomManager.acceptRingingCall()")
            } catch (e: Exception) {
                EventLog.add(c, "acceptRingingCall failed: ${e.message}")
            }
        } else {
            EventLog.add(c, "Answer: no ANSWER_PHONE_CALLS permission, using accessibility")
        }
        // Fallbacks if the call is still ringing
        main.postDelayed({
            if (!CallStateHub.isRinging) return@postDelayed
            val svc = CallAutoAnswerService.instance
            if (svc == null) { EventLog.add(c, "Still ringing and accessibility service is OFF"); return@postDelayed }
            if (!svc.clickCallButton(answer = true)) svc.swipe(vertical = true)
        }, 1200)
        main.postDelayed({
            if (CallStateHub.isRinging) CallAutoAnswerService.instance?.swipe(vertical = false)
        }, 2600)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun reject(c: Context) {
        CallStateHub.answeredByVoice = false
        var done = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && hasAnswerPermission(c)) {
            try {
                done = c.getSystemService(TelecomManager::class.java).endCall()
                EventLog.add(c, "Reject: TelecomManager.endCall() = $done")
            } catch (e: Exception) {
                EventLog.add(c, "endCall failed: ${e.message}")
            }
        }
        if (!done) CallAutoAnswerService.instance?.clickCallButton(answer = false)
        main.postDelayed({
            if (CallStateHub.isRinging) CallAutoAnswerService.instance?.clickCallButton(answer = false)
        }, 1200)
    }

    fun hasAnswerPermission(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.ANSWER_PHONE_CALLS) ==
            PackageManager.PERMISSION_GRANTED
}

/**
 * Turns on the loudspeaker after a voice-answered call connects, unless a Bluetooth / wired headset
 * is connected. Android does not let ordinary apps change a phone call's audio route directly
 * (only the default dialer can), so we ask the dialer to do it, in this order:
 *   1. press the "Speaker" action on the dialer's ongoing-call notification (no UI needed)
 *   2. bring the dialer's in-call screen to the front and press its Speaker button
 * Before every attempt the real route is checked, so we never toggle the speaker back off.
 */
object SpeakerRouter {
    private val main = Handler(Looper.getMainLooper())
    private var attempt = 0
    private val plan = listOf("notification", "screen", "notification", "screen", "screen")

    fun start(c: Context) {
        if (headsetConnected(c)) {
            EventLog.add(c, "Headset connected — keeping audio on headset")
            return
        }
        main.removeCallbacksAndMessages(null)
        attempt = 0
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) legacySpeaker(c) // works on Android 8–11
        main.postDelayed({ step(c) }, 400)
    }

    fun stop() = main.removeCallbacksAndMessages(null)

    private fun step(c: Context) {
        if (!CallStateHub.isOffhook() || headsetConnected(c)) return
        if (isSpeakerOn(c)) {
            EventLog.add(c, "Speaker is ON ✅ (${routeInfo(c)})")
            return
        }
        if (attempt >= plan.size) {
            EventLog.add(c, "Speaker: gave up after $attempt attempts (${routeInfo(c)})")
            return
        }
        val method = plan[attempt++]
        val result = when (method) {
            "notification" -> CallNotificationListener.pressSpeakerAction(c)
            else -> viaInCallScreen(c)
        }
        EventLog.add(c, "Speaker attempt $attempt [$method]: $result (${routeInfo(c)})")
        // If a method isn't available, move on quickly; otherwise give the route time to switch.
        val delay = if (result.startsWith("ok")) 1500L else 150L
        main.postDelayed({ step(c) }, delay)
    }

    @SuppressLint("MissingPermission")
    private fun viaInCallScreen(c: Context): String {
        val svc = CallAutoAnswerService.instance ?: return "accessibility service off"
        try {
            c.getSystemService(TelecomManager::class.java).showInCallScreen(false)
        } catch (e: Exception) {
            return "showInCallScreen failed: ${e.message}"
        }
        // Give the dialer's screen a moment to appear, then press Speaker (only if still off)
        main.postDelayed({
            if (CallStateHub.isOffhook() && !isSpeakerOn(c) && !headsetConnected(c)) {
                EventLog.add(c, "Speaker screen button: ${svc.pressSpeakerButton()}")
            }
        }, 900)
        return "ok (in-call screen opened)"
    }

    @Suppress("DEPRECATION")
    private fun legacySpeaker(c: Context) {
        try {
            c.getSystemService(AudioManager::class.java).isSpeakerphoneOn = true
        } catch (_: Exception) {}
    }

    /** The route actually in use for the call (we never request a route ourselves on 12+, so this is the dialer's). */
    @Suppress("DEPRECATION")
    fun isSpeakerOn(c: Context): Boolean {
        val am = c.getSystemService(AudioManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        } else am.isSpeakerphoneOn
    }

    @Suppress("DEPRECATION")
    private fun routeInfo(c: Context): String {
        val am = c.getSystemService(AudioManager::class.java)
        val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.communicationDevice?.type?.toString() ?: "none" else "-"
        return "route=$dev spk=${am.isSpeakerphoneOn}"
    }

    fun headsetConnected(c: Context): Boolean {
        val am = c.getSystemService(AudioManager::class.java)
        val headsetTypes = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, // any Bluetooth device that can carry calls (HFP)
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            23, // TYPE_HEARING_AID (API 28)
            26, // TYPE_BLE_HEADSET (API 31)
        )
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in headsetTypes }
    }
}

fun CallStateHub.isOffhook() = state == android.telephony.TelephonyManager.EXTRA_STATE_OFFHOOK
