package com.example.emergencysafety

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput

internal object UnseenActivity {
    private const val SUMMARY = 796013
    private const val CHANNEL = "emergency_safety_messages"
    private const val MIGRATED = "combined_notification_v1"
    private var avatar: Pair<String, Bitmap>? = null

    fun prefs(ctx: Context) = ctx.getSharedPreferences("yellow_activity_counts", Context.MODE_PRIVATE)
    fun count(ctx: Context): Int {
        val session = SecureSessionStore.getSessionId(ctx) ?: return 0
        return unread(ctx, session).size
    }

    private fun unread(ctx: Context, session: String) =
        prefs(ctx).getStringSet("unread:$session", emptySet()).orEmpty()

    private fun owner(ctx: Context, session: String, id: String) =
        prefs(ctx).getString("owner:$session:$id", null)?.takeIf(String::isNotBlank)

    fun chatCount(ctx: Context): Int {
        val session = SecureSessionStore.getSessionId(ctx) ?: return 0
        return unread(ctx, session).count { !it.startsWith("invite:") }
    }

    fun rowCount(ctx: Context, connection: String): Int {
        val session = SecureSessionStore.getSessionId(ctx) ?: return 0
        return unread(ctx, session).count { !it.startsWith("invite:") && owner(ctx, session, it) == connection }
    }

    @Synchronized
    fun update(
        ctx: Context,
        ids: Collection<String>,
        seen: Boolean,
        session: String? = SecureSessionStore.getSessionId(ctx),
        connection: String? = null,
        alert: Boolean = false,
        photo: Bitmap? = null,
        name: String? = null
    ) {
        if (session == null || ids.isEmpty() || session != SecureSessionStore.getSessionId(ctx)) return
        val prefs = prefs(ctx)
        val key = "unread:$session"
        val unread = unread(ctx, session).toMutableSet()
        val edit = prefs.edit()
        var changed = false
        for (id in ids.distinct()) {
            val marker = "seen:$session:$id"
            val ownerKey = "owner:$session:$id"
            if (seen) {
                edit.remove(ownerKey).remove("name:$session:$id").remove("reply:$session:$id")
                if (!prefs.contains(marker)) edit.putBoolean(marker, true)
                if (unread.remove(id)) changed = true
                if (avatar?.first == "$session:$id") avatar = null
            } else if (!prefs.contains(marker)) {
                if (!connection.isNullOrBlank() && connection != prefs.getString(ownerKey, null)) {
                    edit.putString(ownerKey, connection)
                    changed = true
                }
                if (!name.isNullOrBlank()) edit.putString("name:$session:$id", name)
                if (unread.add(id)) changed = true
                if (photo != null) avatar = "$session:$id" to photo
            }
        }
        if (changed) edit.putStringSet(key, unread)
        edit.apply()
        if (changed) render(ctx, session, alert && !seen, showWhenHidden = alert && !seen)
    }

    @Synchronized
    fun publish(ctx: Context) {
        render(ctx, SecureSessionStore.getSessionId(ctx), alert = false, showWhenHidden = false)
    }

    @Synchronized
    fun clearNotifications(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.cancel(SUMMARY)
        nm.activeNotifications.forEach { note ->
            if (note.tag?.startsWith("activity:") == true ||
                (Build.VERSION.SDK_INT >= 26 && note.notification.channelId == "es_ringing_calls_v1")
            ) nm.cancel(note.tag, note.id)
        }
        avatar = null
    }

    @Synchronized
    fun beginReply(ctx: Context, session: String, id: String): String? {
        if (!id.startsWith("matrix:") || id !in unread(ctx, session) ||
            SecureSessionStore.getSessionId(ctx) != session ||
            prefs(ctx).getString("reply:$session:$id", null) == "pending"
        ) return null
        val connection = owner(ctx, session, id) ?: return null
        prefs(ctx).edit().putString("reply:$session:$id", "pending").apply()
        render(ctx, session, alert = false, showWhenHidden = true)
        return connection
    }

    @Synchronized
    fun replyFailed(ctx: Context, session: String, id: String) {
        if (SecureSessionStore.getSessionId(ctx) != session || id !in unread(ctx, session)) return
        prefs(ctx).edit().putString("reply:$session:$id", "failed").apply()
        render(ctx, session, alert = false, showWhenHidden = true)
    }

    private fun render(ctx: Context, session: String?, alert: Boolean, showWhenHidden: Boolean) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val preferences = prefs(ctx)
        val migrate = !preferences.getBoolean(MIGRATED, false)
        val active = nm.activeNotifications
        if (migrate) {
            active.filter { it.tag?.startsWith("activity:") == true }.forEach { nm.cancel(it.tag, it.id) }
            preferences.edit().putBoolean(MIGRATED, true).apply()
        }
        val ids = session?.let { unread(ctx, it) }.orEmpty()
        if (session == null || ids.isEmpty()) {
            nm.cancel(SUMMARY)
            return
        }
        if (!showWhenHidden && !migrate && active.none { it.id == SUMMARY && it.tag == null }) return

        val target = Intent(ctx, YellowSafetyActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val only = ids.singleOrNull()
        val connection = only?.let { owner(ctx, session, it) }
        if (connection != null && only?.startsWith("invite:") != true) {
            target.putExtra("connectionId", connection).putExtra("matrixNotification", true)
        } else if (only?.startsWith("invite:") == true) {
            target.putExtra("messageRequestNotification", true)
        } else {
            target.putExtra("notificationConversationList", true)
        }
        val open = PendingIntent.getActivity(ctx, SUMMARY, target,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val counts = listOf(
            ids.count { it.startsWith("matrix:") || it.startsWith("legacy:") } to "mesaj",
            ids.count { it.startsWith("missed:") } to "cevapsız çağrı",
            ids.count { it.startsWith("invite:") } to "bağlantı isteği",
            ids.count { it.startsWith("accepted:") } to "kabul edilen bağlantı"
        ).filter { it.first > 0 }.joinToString(" · ") { "${it.first} ${it.second}" }
        val reply = only?.let { preferences.getString("reply:$session:$it", null) }
        val singleMessage = only?.startsWith("matrix:") == true && connection != null
        val title = if (connection != null) {
            val email = ctx.getSharedPreferences("EmergencySafetyConnectionEmails", Context.MODE_PRIVATE)
                .getString(connection, null)
            preferences.getString("name:$session:$only", null)
                ?: email?.let { ContactNames.getSavedName(ctx, it) }
                ?: "EmergencySafety kişisi"
        } else "EmergencySafety"
        val content = when {
            reply == "pending" -> "Yanıt gönderiliyor…"
            reply == "failed" -> "Yanıt gönderilemedi. Yeniden dene."
            singleMessage -> "Yeni şifreli mesaj"
            else -> counts.ifBlank { "EmergencySafety" }
        }

        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Emergency Safety Bildirimleri", NotificationManager.IMPORTANCE_HIGH)
                .apply { enableVibration(true) }
        )
        val builder = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_wolf)
            .setContentTitle(title)
            .setContentText(content)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setNumber(ids.size)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        avatar?.takeIf { it.first == "$session:$only" }?.let { builder.setLargeIcon(it.second) }
        if (alert) builder.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
        else builder.setSilent(true)

        if (singleMessage && reply != "pending" && only != null) {
            val uri = Uri.Builder().scheme("es-notification").authority("reply")
                .appendPath(session).appendPath(only).build()
            val intent = Intent(ctx, MatrixNotificationReplyReceiver::class.java)
                .setAction(MatrixNotificationReplyReceiver.ACTION).setData(uri)
            val pending = PendingIntent.getBroadcast(ctx, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            val input = RemoteInput.Builder(MatrixNotificationReplyReceiver.TEXT).setLabel("Mesajını yaz").build()
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_notification_wolf, "Yanıtla", pending)
                    .addRemoteInput(input).setAllowGeneratedReplies(false)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                    .setAuthenticationRequired(true).build()
            )
        }
        try { nm.notify(SUMMARY, builder.build()) } catch (_: SecurityException) {}
    }
}
