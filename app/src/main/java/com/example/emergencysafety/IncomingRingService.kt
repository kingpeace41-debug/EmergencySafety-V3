package com.example.emergencysafety

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class IncomingRingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var callId: String? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (callId != null) return START_NOT_STICKY
        val id = intent?.getStringExtra("callId")
        val connection = intent?.getStringExtra("connectionId")
        val kind = intent?.getStringExtra("kind")
        val session = intent?.getStringExtra("session")
        val deadline = intent?.getLongExtra("deadline", 0L) ?: 0L
        val remaining = deadline - System.currentTimeMillis()
        if (id == null || connection == null || kind == null || session == null ||
            session != SecureSessionStore.getSessionId(this) || remaining <= 0L ||
            CallAlerts.isClosed(this, id) || CallAlerts.isQuieted(id)
        ) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val notification = CallAlerts.notification(this, connection, id, kind, remaining, service = true)
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0)
        } catch (_: SecurityException) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        callId = id
        activeId = id
        CallAlerts.cancelNotifications(this, id)
        startRinging()
        handler.postDelayed(object : Runnable {
            override fun run() {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0 || SecureSessionStore.getSessionId(this@IncomingRingService) != session ||
                    CallAlerts.isQuieted(id) || CallAlerts.isClosed(this@IncomingRingService, id)
                ) stopSelf()
                else handler.postDelayed(this, minOf(left, 1_000L))
            }
        }, minOf(remaining, 1_000L))
        scope.launch {
            val avatar = ContactAvatar.load(applicationContext, connection) ?: return@launch
            val left = deadline - System.currentTimeMillis()
            if (callId == id && left > 0 && !CallAlerts.isQuieted(id)) {
                runCatching {
                    NotificationManagerCompat.from(this@IncomingRingService).notify(NOTIFICATION_ID,
                        CallAlerts.notification(this@IncomingRingService, connection, id, kind, left, avatar, service = true))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startRinging() {
        val audio = getSystemService(AudioManager::class.java)
        val channel = CallAlerts.systemChannel(this)
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            val tone = if (Build.VERSION.SDK_INT >= 26) channel?.sound
                else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            if (tone != null) {
                val media = MediaPlayer()
                player = media
                runCatching {
                    media.setAudioAttributes(attributes)
                    media.setDataSource(this, tone)
                    media.isLooping = true
                    media.setOnPreparedListener { prepared -> if (player === prepared) prepared.start() }
                    media.prepareAsync()
                }.onFailure {
                    player = null
                    media.release()
                }
            }
        }
        if (audio.ringerMode != AudioManager.RINGER_MODE_SILENT &&
            (channel?.shouldVibrate() ?: (audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE))
        ) runCatching {
            val device = getSystemService(Vibrator::class.java)
            val pattern = longArrayOf(0L, 450L, 650L)
            if (Build.VERSION.SDK_INT >= 26) device.vibrate(VibrationEffect.createWaveform(pattern, 0), attributes)
            else {
                @Suppress("DEPRECATION")
                device.vibrate(pattern, 0, attributes)
            }
            vibrator = device
        }
    }

    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        val media = player
        player = null
        media?.release()
        vibrator?.cancel()
        if (activeId == callId) activeId = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 40821
        @Volatile private var activeId: String? = null

        internal fun isRinging(id: String) = activeId == id

        internal fun start(context: Context, connection: String, id: String, kind: String, remaining: Long): Boolean {
            val session = SecureSessionStore.getSessionId(context) ?: return false
            if (activeId != null) return false
            val intent = Intent(context, IncomingRingService::class.java)
                .putExtra("callId", id).putExtra("connectionId", connection).putExtra("kind", kind)
                .putExtra("session", session)
                .putExtra("deadline", System.currentTimeMillis() + remaining.coerceAtMost(CallAlerts.RING_WINDOW_MS))
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        internal fun stop(context: Context, id: String) {
            if (activeId == id) context.stopService(Intent(context, IncomingRingService::class.java))
        }
    }
}
