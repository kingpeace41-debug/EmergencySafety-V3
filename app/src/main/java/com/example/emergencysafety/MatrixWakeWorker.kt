package com.example.emergencysafety

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

class MatrixWakeWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val session = inputData.getString("session") ?: return Result.failure()
        val connection = inputData.getString("connectionId") ?: return Result.failure()
        val room = inputData.getString("roomId") ?: return Result.failure()
        val event = inputData.getString("eventId") ?: return Result.failure()
        if (SecureSessionStore.getSessionId(app) != session) return Result.success()
        try {
            if (inputData.getBoolean("receiptOnly", false)) {
                MatrixChatManager.sendReceipt(app, connection, MatrixChatManager.Receipt.DELIVERED, listOf(event), expectedSession = session)
                return Result.success()
            }
            val delivered = withTimeout(45_000L) {
                MatrixChatManager.receiveWake(app, session, connection, room, event)
            }
            if (delivered?.startsWith("call|") == true && SecureSessionStore.getSessionId(app) == session) {
                val parts = delivered.split('|')
                val kind = parts[2]
                val callId = parts[1]
                val deadline = parts[3].toLong() + CallAlerts.RING_WINDOW_MS
                fun remaining() = (deadline - System.currentTimeMillis()).coerceAtMost(CallAlerts.RING_WINDOW_MS)
                if (CallAlerts.show(app, connection, callId, kind, remaining())) {
                    val avatar = ContactAvatar.load(app, connection)
                    if (avatar != null && SecureSessionStore.getSessionId(app) == session) {
                        CallAlerts.show(app, connection, callId, kind, remaining(), avatar)
                    }
                }
                if (kind.endsWith("Missed")) UnseenActivity.update(app, listOf("missed:" + parts[1]),
                    false, session, connection, alert = !ActiveChatTracker.isChatVisible(connection))
                if (kind.endsWith("Connected") || kind.endsWith("Failed") || kind.endsWith("Missed"))
                    queueReceipt(session, event)
                return Result.success()
            }
            if (delivered == "message" && SecureSessionStore.getSessionId(app) == session) {
                queueReceipt(session, event)
                val photo = if (!ActiveChatTracker.isChatVisible(connection) && UnseenActivity.count(app) == 0)
                    ContactAvatar.load(app, connection) else null
                UnseenActivity.update(app, listOf("matrix:$event"), false, session, connection,
                    alert = !ActiveChatTracker.isChatVisible(connection), photo = photo)
            }
            return Result.success()
        } catch (_: TimeoutCancellationException) {
            return retryIfCurrent()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return retryIfCurrent()
        }
    }

    private fun queueReceipt(session: String, event: String) {
        val receipt = androidx.work.OneTimeWorkRequestBuilder<MatrixWakeWorker>()
            .setInputData(androidx.work.Data.Builder().putAll(inputData).putBoolean("receiptOnly", true).build())
            .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 10, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        androidx.work.WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            "receipt:$session:$event", androidx.work.ExistingWorkPolicy.KEEP, receipt)
    }

    private fun retryIfCurrent() = if (runAttemptCount < 5) Result.retry() else Result.failure()
}
