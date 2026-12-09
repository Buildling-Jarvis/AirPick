package com.personal.voiceanswer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Exists only while the phone is ringing. Its job is to put the app in the foreground state
 * (type = microphone) so Android lets the PhraseListener record audio from the background.
 */
class VoiceListenerService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Listening during incoming calls", NotificationManager.IMPORTANCE_LOW)
        )
        val lang = Prefs.lang(this)
        val text = buildString {
            append("Say \"${Prefs.answerPhrase(this@VoiceListenerService, lang)}\" to answer")
            if (Prefs.rejectEnabled(this@VoiceListenerService))
                append(" or \"${Prefs.rejectPhrase(this@VoiceListenerService, lang)}\" to reject")
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AirPick is listening")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF0E9F6E.toInt())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } catch (e: Exception) {
            // Android 14+ may refuse a microphone FGS started from the background.
            EventLog.add(this, "startForeground refused: ${e.javaClass.simpleName} ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!CallStateHub.isRinging && !ListeningSession.isActive()) stopSelf()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "listening"
        private const val NOTIFICATION_ID = 101
    }
}
