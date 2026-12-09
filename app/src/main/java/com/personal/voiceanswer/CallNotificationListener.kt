package com.personal.voiceanswer

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.Locale

/**
 * Gives access to the calling app's ongoing-call notification, which (in Google Phone, Samsung Phone
 * and most other dialers) carries a "Speaker" action button. Pressing that action is a plain API call:
 * it works while the phone is locked or unlocked, with the call screen minimised, and with any dialer.
 */
class CallNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {}

    companion object {
        @Volatile var instance: CallNotificationListener? = null
            private set

        private val SPEAKER_WORDS = listOf("speaker", "loudspeaker", "స్పీకర్", "स्पीकर")
        // Labels for the opposite direction (some dialers rename the action once the speaker is on)
        private val OFF_WORDS = listOf("off", "earpiece", "handset", "phone", "ఆఫ్", "बंद")

        fun hasAccess(c: Context): Boolean {
            val flat = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
            val me = ComponentName(c, CallNotificationListener::class.java)
            return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** Returns a short description of what happened, starting with "ok" on success. */
        fun pressSpeakerAction(c: Context): String {
            if (!hasAccess(c)) return "notification access not allowed"
            val svc = instance ?: run {
                // Ask the system to (re)bind us; next attempt will have it
                try { requestRebind(ComponentName(c, CallNotificationListener::class.java)) } catch (_: Exception) {}
                return "notification listener not connected"
            }
            val sbns = try { svc.activeNotifications ?: emptyArray() } catch (e: Exception) {
                return "cannot read notifications: ${e.message}"
            }
            val calls = sbns.filter { sbn ->
                val n = sbn.notification
                n.category == Notification.CATEGORY_CALL ||
                    (sbn.isOngoing && n.actions?.any { a -> isSpeaker(a.title) } == true)
            }
            if (calls.isEmpty()) return "no call notification found"
            for (sbn in calls) {
                val action = sbn.notification.actions?.firstOrNull { isSpeaker(it.title) } ?: continue
                return try {
                    action.actionIntent.send()
                    "ok (pressed \"${action.title}\" in ${sbn.packageName})"
                } catch (e: Exception) {
                    "pressing \"${action.title}\" failed: ${e.message}"
                }
            }
            val seen = calls.flatMap { s -> s.notification.actions?.map { "${s.packageName}:${it.title}" } ?: emptyList() }
            return "call notification has no Speaker action (actions: ${seen.joinToString()})"
        }

        private fun isSpeaker(title: CharSequence?): Boolean {
            val t = title?.toString()?.lowercase(Locale.ROOT) ?: return false
            return SPEAKER_WORDS.any { t.contains(it) } && OFF_WORDS.none { t.contains(it) }
        }
    }
}
