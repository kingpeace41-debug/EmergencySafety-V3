package com.example.emergencysafety

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlin.math.abs
import kotlin.math.log10

class MicrophoneContinuityService : Service() {

    companion object {
        @Volatile var running = false
            private set

        const val PREFS = "microphone_continuity_test"
        const val RESULT = "result"
        const val COMPARE = "compare_models"
        const val SEDA_PHRASE = "seda_phrase"
        private const val CHANNEL = "microphone_continuity_test"
        private const val NOTIFICATION_ID = 6104
        private const val DURATION_MS = 120_000L
        private const val SAMPLE_RATE = 16_000
    }

    @Volatile private var stopped = false
    private var worker: Thread? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (worker != null) return START_NOT_STICKY
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (getSharedPreferences("AppSettings", MODE_PRIVATE).getBoolean("is_voice_active", false)) {
            preferences.edit().putString(RESULT, "Test için önce acil durum dinlemesini durdur.").apply()
            stopSelf()
            return START_NOT_STICKY
        }

        val compare = intent?.getBooleanExtra(COMPARE, false) == true
        val phrase = intent?.getStringExtra(SEDA_PHRASE)
        val notifications = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notifications?.createNotificationChannel(
                NotificationChannel(CHANNEL, "Mikrofon testi", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("Emergency Safety · Mikrofon testi")
            .setContentText(if (compare) "Ekranı kilitle ve test cümleni söyle." else "Ekranı kilitleyebilirsin. Test iki dakika sürer.")
            .setSmallIcon(R.drawable.ic_app_logo)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (error: RuntimeException) {
            setStatus("Mikrofon servisi açılamadı (${error.javaClass.simpleName}).")
            stopSelf()
            return START_NOT_STICKY
        }

        running = true
        setStatus("Mikrofondan ilk ses verisi bekleniyor…")
        worker = Thread({
            val result = try {
                measure(compare, phrase)
            } catch (_: LinkageError) {
                "Seda motoru bu APK’da yüklenemedi."
            } catch (error: Exception) {
                "Test tamamlanamadı: ${error.javaClass.simpleName}."
            }
            if (!stopped) preferences.edit().putString(RESULT, result).apply()
            stopSelf()
        }, "ES-microphone-test").apply { start() }
        return START_NOT_STICKY
    }

    private fun setStatus(message: String) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(RESULT, message).apply()
    }

    private fun measure(compare: Boolean, phrase: String?): String {
        val power = getSystemService(PowerManager::class.java) ?: return "Test başarısız: ekran durumu okunamadı."
        val wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EmergencySafety:MicTest")
        var recorder: AudioRecord? = null
        try {
            val minimum = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minimum <= 0) return "Test başarısız: bu ses biçimi kullanılamadı."

            val input = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimum, SAMPLE_RATE / 2)
            )
            recorder = input
            if (input.state != AudioRecord.STATE_INITIALIZED) return "Test başarısız: mikrofon hazırlanamadı."
            wakeLock.acquire(DURATION_MS + 5_000)
            input.startRecording()
            if (input.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                return "Test başarısız: mikrofon okumaya başlamadı."
            }

            val probe = ShortArray(SAMPLE_RATE / 10)
            val probeDeadline = SystemClock.elapsedRealtime() + 5_000L
            var hasAudio = false
            while (!stopped && SystemClock.elapsedRealtime() < probeDeadline) {
                val count = input.read(probe, 0, probe.size, AudioRecord.READ_NON_BLOCKING)
                if (count < 0) return "Test kesildi: mikrofon okuma hatası ($count)."
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    input.activeRecordingConfiguration?.isClientSilenced == true
                ) {
                    return "Android bu testin mikrofon girişini susturdu."
                }
                if ((0 until count).any { probe[it] != 0.toShort() }) {
                    hasAudio = true
                    break
                }
                SystemClock.sleep(20)
            }
            if (!hasAudio) return "Mikrofondan ses verisi gelmedi. Mikrofon erişimini kontrol et."
            if (phrase != null) {
                val settings = getSharedPreferences("AppSettings", MODE_PRIVATE)
                return SedaPhraseTest.measure(
                    assets, input, power, phrase,
                    stopped = { stopped || settings.getBoolean("is_voice_active", false) },
                    status = ::setStatus
                )
            }
            setStatus(if (compare) "Mikrofon açık. Ekranı kilitle ve test cümleni söyle."
                else "Mikrofon açık. Ekranı kilitle ve birkaç kez konuş.")

            if (compare) return compareModels(input, power)

            val buffer = ShortArray(SAMPLE_RATE / 10)
            val deadline = SystemClock.elapsedRealtime() + DURATION_MS
            var lockedSamples = 0L
            var nonZeroLockedSamples = 0L
            var longestLockedGap = 0L
            var previousRead = SystemClock.elapsedRealtime()
            var previousReadLocked = false
            var lockedPeak = 0

            val appSettings = getSharedPreferences("AppSettings", MODE_PRIVATE)
            while (!stopped && SystemClock.elapsedRealtime() < deadline) {
                if (appSettings.getBoolean("is_voice_active", false)) {
                    return "Acil durum dinlemesi açıldığı için test durdu."
                }
                val count = input.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
                val now = SystemClock.elapsedRealtime()
                if (count < 0) return "Test kesildi: mikrofon okuma hatası ($count)."
                if (count == 0) {
                    SystemClock.sleep(20)
                    continue
                }
                val locked = !power.isInteractive
                if (locked) {
                    if (previousReadLocked) longestLockedGap = maxOf(longestLockedGap, now - previousRead)
                    lockedSamples += count
                    for (index in 0 until count) {
                        val level = abs(buffer[index].toInt())
                        if (level > 0) nonZeroLockedSamples++
                        lockedPeak = maxOf(lockedPeak, level)
                    }
                }
                previousRead = now
                previousReadLocked = locked
            }
            if (lockedSamples == 0L) return "Ekran kapalıyken alınan ses örneği yok."
            val lockedSeconds = lockedSamples / SAMPLE_RATE
            val peak = if (lockedPeak == 0) "tamamen sıfır" else {
                "${(20 * log10(lockedPeak / 32768.0)).toInt()} dBFS"
            }
            val nonZeroPercent = nonZeroLockedSamples * 100 / lockedSamples
            return "Ekran kapalı: $lockedSeconds sn ses verisi. " +
                "En uzun okuma aralığı: $longestLockedGap ms. " +
                "Sıfır olmayan örnek: %$nonZeroPercent. En yüksek seviye: $peak."
        } catch (_: SecurityException) {
            return "Test başarısız: mikrofon izni veya erişimi yok."
        } catch (_: IllegalStateException) {
            return "Test başarısız: mikrofon kullanılamadı."
        } finally {
            recorder?.let {
                if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) runCatching { it.stop() }
                it.release()
            }
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun compareModels(input: AudioRecord, power: PowerManager): String {
        val samples = ShortArray(8 * SAMPLE_RATE)
        val frame = ShortArray(SAMPLE_RATE / 10)
        val deadline = SystemClock.elapsedRealtime() + 30_000L
        val preferences = getSharedPreferences("AppSettings", MODE_PRIVATE)
        var filled = 0
        while (!stopped && SystemClock.elapsedRealtime() < deadline && filled < samples.size) {
            if (preferences.getBoolean("is_voice_active", false)) return "Acil durum dinlemesi açıldığı için test durdu."
            val count = input.read(frame, 0, frame.size, AudioRecord.READ_NON_BLOCKING)
            if (count < 0) return "Karşılaştırma kesildi: mikrofon okuma hatası ($count)."
            if (count == 0) {
                SystemClock.sleep(20)
                continue
            }
            if (power.isInteractive) {
                if (filled > 0) return "Ekran erken açıldı. Kilitledikten sonra en az 8 saniye bekle."
                continue
            }
            val copied = minOf(count, samples.size - filled)
            frame.copyInto(samples, filled, 0, copied)
            filled += copied
        }
        if (filled != samples.size || stopped) return "Ekran kapalıyken 8 saniyelik ses alınamadı."
        input.stop()
        setStatus("Ses alındı. Vosk ve Whisper karşılaştırılıyor…")
        return VoiceRecognitionComparison.run(this, samples)
    }

    override fun onDestroy() {
        stopped = true
        if (worker != null) running = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
