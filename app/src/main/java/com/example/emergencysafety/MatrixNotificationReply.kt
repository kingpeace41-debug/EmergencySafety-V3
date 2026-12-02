package com.example.emergencysafety

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

class MatrixNotificationReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val data = intent.data ?: return
        if (data.scheme != "es-notification" || data.authority != "reply" || data.pathSegments.size != 2) return
        val (session, id) = data.pathSegments
        val body = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(TEXT)?.toString()?.trim()
            ?.takeIf { it.isNotBlank() } ?: return
        val app = context.applicationContext
        val connection = UnseenActivity.beginReply(app, session, id) ?: return
        try {
            require(body.codePointCount(0, body.length) <= 4000 && body.toByteArray(Charsets.UTF_8).size <= 6000)
            val encrypted = requireNotNull(SecureSessionStore.protectNotificationReply(app, session, body))
            val request = OneTimeWorkRequestBuilder<MatrixNotificationReplyWorker>()
                .apply {
                    if (android.os.Build.VERSION.SDK_INT >= 31)
                        setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
                .setInputData(workDataOf("session" to session, "id" to id, "connection" to connection,
                    "encrypted_reply" to encrypted))
                .build()
            val operation = WorkManager.getInstance(app).enqueueUniqueWork(
                "matrix-reply:$session:$id", ExistingWorkPolicy.REPLACE, request
            )
            operation.result.addListener({
                try { operation.result.get() }
                catch (_: Exception) { UnseenActivity.replyFailed(app, session, id) }
            }, java.util.concurrent.Executor { it.run() })
        } catch (_: Exception) {
            UnseenActivity.replyFailed(app, session, id)
        }
    }

    internal companion object {
        const val ACTION = "com.example.emergencysafety.REPLY_TO_MATRIX_NOTIFICATION"
        const val TEXT = "matrix_notification_reply"
    }
}

class MatrixNotificationReplyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val session = inputData.getString("session") ?: return Result.failure()
        val id = inputData.getString("id")?.takeIf { it.startsWith("matrix:") } ?: return Result.failure()
        val connection = inputData.getString("connection") ?: return Result.failure()
        val encrypted = inputData.getString("encrypted_reply") ?: return Result.failure()
        if (SecureSessionStore.getSessionId(app) != session) return Result.success()

        try {
            check(runAttemptCount == 0)
            val body = requireNotNull(SecureSessionStore.openNotificationReply(app, session, encrypted))
            withTimeout(60000L) { MatrixSyncManager.start(app) }
            MatrixChatManager.enqueueText(app, connection, body, session)
        } catch (_: TimeoutCancellationException) {
            UnseenActivity.replyFailed(app, session, id)
            return Result.failure()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            UnseenActivity.replyFailed(app, session, id)
            return Result.failure()
        }

        UnseenActivity.update(app, listOf(id), true, session)
        try {
            MatrixChatManager.sendReceipt(app, connection, MatrixChatManager.Receipt.READ,
                listOf(id.removePrefix("matrix:")), expectedSession = session)
        } catch (_: TimeoutCancellationException) {
            // The reply has already been queued.
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A receipt failure must not resend the reply.
        }
        return Result.success()
    }
}
