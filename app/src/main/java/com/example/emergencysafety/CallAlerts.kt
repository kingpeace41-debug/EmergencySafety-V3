package com.example.emergencysafety

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat

internal object CallAlerts {
    const val RING_WINDOW_MS = 50_000L
    private const val CHANNEL_ID = "es_ringing_calls_v1"
    internal const val OPEN_SYSTEM_CALL = "com.example.emergencysafety.OPEN_INCOMING_CALL"

    private var inAppCall: String? = null
    fun name(context: Context, connection: String): String {
        val email = context.getSharedPreferences("EmergencySafetyConnectionEmails", 0).getString(connection, null)
        return email?.let { ContactNames.getDisplayName(context, it) } ?: "EmergencySafety kişisi"
    }
    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val tone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val config = NotificationChannel(CHANNEL_ID, "Gelen aramalar", NotificationManager.IMPORTANCE_HIGH)
        config.setSound(tone, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
        config.enableVibration(true)
        manager(context).createNotificationChannel(config)
    }

    private fun cancelNotifications(context: Context, id: String) {
        manager(context).cancel(id, 1)
        // Firebase sends tagged fallback notifications with ID 0.
        manager(context).cancel("es-call-$id", 0)
    }
    @Synchronized fun claimInApp(context: Context, id: String): Boolean {
        if (context.getSharedPreferences("handled_calls", 0).contains(id)) return false
        inAppCall = id
        cancelNotifications(context, id)
        return true
    }

    @Synchronized fun releaseInApp(id: String) {
        if (inAppCall == id) inAppCall = null
    }

    @Synchronized fun silence(context: Context, id: String) {
        releaseInApp(id)
        context.getSharedPreferences("handled_calls", 0).edit().putBoolean(id, true).apply()
        cancelNotifications(context, id)
    }
    @Synchronized fun show(context: Context, connection: String, id: String, kind: String, remaining: Long, avatar: Bitmap? = null): Boolean {
        val incoming = kind == "invite" || kind == "videoInvite"
        val prefs = context.getSharedPreferences("handled_calls", 0)
        if (incoming && (remaining <= 0 || prefs.contains(id) || inAppCall == id)) return false
        if (!incoming) {
            silence(context, id)
            return false
        }
        val video = kind.startsWith("video")
        ensureChannel(context)
        val tone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val intent = Intent(context, YellowSafetyActivity::class.java)
            .putExtra("connectionId", connection).putExtra("matrixNotification", true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        fun action(value: String): PendingIntent = PendingIntent.getActivity(context, 0,
            Intent(intent).setData(android.net.Uri.parse("es-call://notification/$id/$value"))
                .putExtra("callId", id).putExtra("callAction", value)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val pending = action("open")
        val type = if (video) "görüntülü arama" else "sesli arama"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(name(context, connection)).setSmallIcon(R.drawable.ic_notification_wolf)
            .setContentText("Gelen $type · Yanıtlamak için dokun")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(pending).setAutoCancel(true).setOnlyAlertOnce(true)
        val person = Person.Builder().setName(name(context, connection))
            .setIcon(avatar?.let { IconCompat.createWithBitmap(it) }
                ?: IconCompat.createWithResource(context, R.drawable.ic_app_logo))
            .build()
        if (avatar != null) notification.setLargeIcon(avatar)
        notification
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(person, action("decline"), action("answer"))
                .setIsVideo(video))
            .setOngoing(true).setAutoCancel(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(tone).setTimeoutAfter(remaining)
        val built = notification.build()
        built.flags = built.flags or Notification.FLAG_INSISTENT
        return try {
            manager(context).notify(id, 1, built)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
