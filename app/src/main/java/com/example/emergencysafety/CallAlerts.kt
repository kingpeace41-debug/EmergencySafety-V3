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
    fun name(context: Context, connection: String): String {
        val email = context.getSharedPreferences("EmergencySafetyConnectionEmails", 0).getString(connection, null)
        return email?.let { ContactNames.getDisplayName(context, it) } ?: "EmergencySafety kişisi"
    }
    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
    @Synchronized fun silence(context: Context, id: String) {
        context.getSharedPreferences("handled_calls", 0).edit().putBoolean(id, true).apply()
        manager(context).cancel(id, 1)
    }
    @Synchronized fun show(context: Context, connection: String, id: String, kind: String, remaining: Long, avatar: Bitmap? = null) {
        val incoming = kind == "invite" || kind == "videoInvite"
        val prefs = context.getSharedPreferences("handled_calls", 0)
        if (incoming && (remaining <= 0 || prefs.contains(id))) return
        if (kind == "end") { silence(context, id); return }
        if (!incoming) silence(context, id)
        if (kind.endsWith("Connected") || kind.endsWith("Failed")) { manager(context).cancel(id, 2); return }
        val video = kind.startsWith("video")
        val channel = if (incoming) "es_ringing_calls_v1" else "es_missed_calls_v1"
        val tone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        if (Build.VERSION.SDK_INT >= 26) {
            val config = NotificationChannel(channel, if (incoming) "Gelen aramalar" else "Cevapsız aramalar",
                NotificationManager.IMPORTANCE_HIGH)
            if (incoming) config.setSound(tone, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
            manager(context).createNotificationChannel(config)
        }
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
        val notification = NotificationCompat.Builder(context, channel)
            .setContentTitle(name(context, connection)).setSmallIcon(R.drawable.ic_notification_wolf)
            .setContentText(if (incoming) "Gelen $type · Yanıtlamak için dokun" else "Cevapsız $type · Geri aramak için dokun")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(pending).setAutoCancel(true).setOnlyAlertOnce(true)
        val person = Person.Builder().setName(name(context, connection))
            .setIcon(avatar?.let { IconCompat.createWithBitmap(it) }
                ?: IconCompat.createWithResource(context, R.drawable.ic_app_logo))
            .build()
        if (avatar != null) notification.setLargeIcon(avatar)
        if (incoming) notification
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(person, action("decline"), action("answer"))
                .setIsVideo(video))
            .setOngoing(true).setAutoCancel(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(tone).setTimeoutAfter(remaining)
        val built = notification.build()
        if (incoming) built.flags = built.flags or Notification.FLAG_INSISTENT
        if (incoming) {
            try { manager(context).notify(id, 1, built) } catch (_: SecurityException) {}
        } else UnseenActivity.post(context, "missed:$id", built)
    }
}