
package com.example.emergencysafety

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import android.hardware.camera2.CameraCharacteristics
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

class VoiceTriggerService : Service() {

    private lateinit var sirenManager: SirenManager
    private lateinit var voiceTriggerManager: VoiceTriggerManager

    private val serviceScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Main.immediate
        )

    private var redCodeInProgress = false
    private var foregroundReady = false
    private var safeZonePaused = false
    private var zoneUpdates: LocationCallback? = null
    private var staleZone: Job? = null
    private var captureJob: Job? = null
    private var cameraArmed = false
    private var mediaApprovedForEmergency = false
    private val mediaConsentListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (mediaApprovedForEmergency && !EmergencyMediaConsent.isEnabled(this)) stopEmergencyMedia()
    }
    private val audio = EmergencyAudio()
    private val preferences by lazy { getSharedPreferences("AppSettings", Context.MODE_PRIVATE) }
    private val location by lazy { LocationServices.getFusedLocationProviderClient(this) }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED


    override fun onCreate() {
        super.onCreate()

        sirenManager = SirenManager(this)
        voiceTriggerManager = VoiceTriggerManager(this)

        setSirenActive(false)
        EmergencyMediaConsent.prefs(this).registerOnSharedPreferenceChangeListener(mediaConsentListener)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        when (intent?.action) {
            "ACTION_STOP_SIREN" -> stopSirenCode()
            "ACTION_STOP_EMERGENCY_MEDIA" -> {
                if (redCodeInProgress) stopEmergencyMedia()
                else if (!foregroundReady) stopSelf()
                return if (foregroundReady) START_STICKY else START_NOT_STICKY
            }
            "ACTION_STOP_RED" -> {
                stopRedCode()
                return START_NOT_STICKY
            }
        }

        val settings = getSharedPreferences("AppSettings", MODE_PRIVATE)
        if (!settings.getBoolean("is_voice_active", false)) {
            if (!redCodeInProgress) stopSelf()
            return START_NOT_STICKY
        }
        if (!foregroundReady) startForegroundMonitoring()
        return START_STICKY
    }

    private var startingOrListening = false

    private fun startForegroundMonitoring() {
        val zones = SafeZone.load(this)
        val trackZones = zones.isNotEmpty() && granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val enableCamera = EmergencyMediaConsent.isEnabled(this) && granted(Manifest.permission.CAMERA)
        val notification = listeningNotification("Sesli komut motoru hazırlanıyor…")
        createVoiceChannel()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val microphone = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                val extraLocation = if (trackZones) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
                val extraCamera = if (enableCamera)
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0
                try {
                    startForeground(1, notification, microphone or extraLocation or extraCamera)
                    cameraArmed = extraCamera != 0
                } catch (error: SecurityException) {
                    startForeground(1, notification, microphone)
                }
            } else {
                startForeground(1, notification)
                cameraArmed = enableCamera
            }
        } catch (error: RuntimeException) {
            Log.e("EmergencySafety", "Mikrofon servisi başlatılamadı.", error)
            handleListeningError()
            return
        }
        foregroundReady = true
        preferences.edit().putBoolean("voice_safe_zone_paused", false).apply()
        startVoiceCommands()
        if (trackZones) watchZones()
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun watchZones() {
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val fix = result.lastLocation ?: return
                if (redCodeInProgress || !fix.hasAccuracy() || fix.accuracy > 75f) return
                val maxDistance = SafeZone.RADIUS + if (safeZonePaused) 35 else 0
                val inside = SafeZone.load(this@VoiceTriggerService).any {
                    it.distance(fix) + fix.accuracy <= maxDistance
                }
                updatePaused(inside)
                staleZone?.cancel()
                if (inside) staleZone = serviceScope.launch {
                    delay(120_000)
                    updatePaused(false)
                }
            }
        }
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 20_000)
                .setMinUpdateIntervalMillis(10_000).build()
            location.requestLocationUpdates(request, callback, Looper.getMainLooper())
            zoneUpdates = callback
        } catch (_: SecurityException) {
            updatePaused(false)
        }
    }

    private fun updatePaused(paused: Boolean) {
        if (paused == safeZonePaused) return
        safeZonePaused = paused
        preferences.edit().putBoolean("voice_safe_zone_paused", paused).apply()
        if (paused) {
            voiceTriggerManager.stopListening()
            startingOrListening = false
            updateListeningNotification("Güvenli bölgedesin · Sesli dinleme duraklatıldı.")
        } else if (foregroundReady && !startingOrListening) {
            startVoiceCommands()
        }
    }

    private fun startVoiceCommands() {
        startingOrListening = true
        voiceTriggerManager.startListening(
            serviceScope,
            onReady = { updateListeningNotification("Ses komutları dinleniyor.") },
            onCommand = { command ->
                when (command) {
                    VoiceCommand.RED_START -> triggerRedCode()
                    VoiceCommand.RED_STOP -> stopRedCode()
                    VoiceCommand.SIREN_START -> triggerSirenCode()
                    VoiceCommand.SIREN_STOP -> stopSirenCode()
                }
            },
            onError = ::handleListeningError,
            onAudio = audio::append
        )
    }

    private fun handleListeningError() {
        startingOrListening = false
        getSharedPreferences("AppSettings", MODE_PRIVATE).edit()
            .putBoolean("is_voice_active", false)
            .apply()
        createVoiceChannel()
        val message = "Sesli komut dinlemesi durdu. Ana ekrandan yeniden aç."
        reportStatus(message)
        if (redCodeInProgress || getSharedPreferences("AppSettings", MODE_PRIVATE)
                .getBoolean("is_siren_active", false)
        ) {
            updateListeningNotification(message)
        } else {
            stopSelf()
        }
    }

    private fun triggerRedCode() {
        if (redCodeInProgress) return

        redCodeInProgress = true
        mediaApprovedForEmergency = EmergencyMediaConsent.isEnabled(this) && mediaNotificationAvailable()
        updateListeningNotification(if (mediaApprovedForEmergency) {
            if (cameraArmed) "Acil durum etkin · Ses ve fotoğraf gönderimi açık."
            else "Acil durum etkin · Ses kaydı açık."
        } else "Acil durum etkin.")

        startSosLocationService()

        sendEmergencyMessages()

        val screenIntent = Intent(
            this,
            FakeDeadActivity::class.java
        ).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }

        try {
            startActivity(screenIntent)
        } catch (e: Exception) {
            Log.e(
                "EmergencySafety",
                "Siyah ekran başlatılamadı.",
                e
            )
        }
    }

    private fun startSosLocationService() {
        val serviceIntent = Intent(
            this,
            SosLocationService::class.java
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
        } catch (e: Exception) {
            Log.e(
                "EmergencySafety",
                "Konum servisi başlatılamadı.",
                e
            )
        }
    }

    private fun stopSosLocationService() {
        val serviceIntent = Intent(
            this,
            SosLocationService::class.java
        )

        try {
            stopService(serviceIntent)

            Log.i(
                "EmergencySafety",
                "SOS konum servisi durdurma istendi."
            )
        } catch (e: Exception) {
            Log.e(
                "EmergencySafety",
                "SOS konum servisi durdurulamadı.",
                e
            )
        }
    }

    private fun sendEmergencyMessages() {
        serviceScope.launch {
            try {
                val summary = EsEmergencySender.send(
                    applicationContext
                )

                val acceptedCount = summary.acceptedCount
                val failedCount = summary.failedCount

                val status = when {
                    summary.error != null -> {
                        summary.error
                    }

                    acceptedCount > 0 && failedCount == 0 -> {
                        "ES acil durum mesajı gönderim isteği " +
                            "$acceptedCount kişi için kabul edildi."
                    }

                    acceptedCount > 0 -> {
                        "ES acil durum mesajı: " +
                            "$acceptedCount kabul edildi, " +
                            "$failedCount başarısız."
                    }

                    else -> {
                        "ES acil durum mesajı gönderilemedi. " +
                            "Bağlantı ve kişi ayarlarını kontrol edin."
                    }
                }

                Log.i(
                    "EmergencySafety",
                    "Sesli acil durum: $status"
                )

                summary.results
                    .filter { !it.accepted }
                    .take(3)
                    .forEach { result ->
                        Log.e(
                            "EmergencySafety",
                            "${result.contactName}: " +
                                (
                                    result.error
                                        ?: "Gönderim başarısız."
                                )
                        )
                    }

                reportStatus(status)
                startEmergencyMedia(summary.results.filter { it.accepted }.map { it.connectionId })

            } catch (error: CancellationException) {
                throw error
            } catch (e: Exception) {
                Log.e(
                    "EmergencySafety",
                    "ES acil durum gönderim hatası.",
                    e
                )

                reportStatus(
                    "ES acil durum mesajı gönderilemedi. " +
                        "Lütfen bağlantıyı kontrol edin."
                )
            }
        }
    }

    private fun mediaNotificationAvailable(): Boolean {
        if (!androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            getSystemService(NotificationManager::class.java).getNotificationChannel("voice_trigger_channel")
                ?.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun stopEmergencyMedia() {
        mediaApprovedForEmergency = false
        captureJob?.cancel()
        captureJob = null
        audio.discard()
        if (redCodeInProgress) updateListeningNotification("Acil durum etkin · Ses ve fotoğraf durduruldu.")
    }

    private fun startEmergencyMedia(recipients: List<String>) {
        if (!redCodeInProgress || !mediaApprovedForEmergency || !EmergencyMediaConsent.isEnabled(this)) return
        if (recipients.isEmpty()) {
            stopEmergencyMedia()
            return
        }
        val app = applicationContext
        val session = SecureSessionStore.getSessionId(app) ?: return
        captureJob?.cancel()
        captureJob = serviceScope.launch {
            delay(60_000)
            while (isActive && redCodeInProgress && mediaApprovedForEmergency &&
                EmergencyMediaConsent.isEnabled(app) && session == SecureSessionStore.getSessionId(app)) {
                if (!mediaNotificationAvailable()) {
                    stopEmergencyMedia()
                    return@launch
                }
                val started = android.os.SystemClock.elapsedRealtime()
                val media = coroutineScope {
                    val sound = async {
                        audio.start()
                        try {
                            delay(30_000)
                            withContext(Dispatchers.Default) { audio.finish() }
                        } finally {
                            audio.discard()
                        }
                    }
                    val photos = if (cameraArmed && granted(Manifest.permission.CAMERA)) {
                        listOf(CameraCharacteristics.LENS_FACING_FRONT, CameraCharacteristics.LENS_FACING_BACK)
                            .mapNotNull { facing ->
                                try { captureEmergencyPhoto(app, facing) } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) { null }
                            }
                    } else emptyList()
                    sound.await() to photos
                }
                for (recipient in recipients) {
                    if (!EmergencyMediaConsent.isEnabled(app) || !mediaNotificationAvailable()) {
                        stopEmergencyMedia()
                        return@launch
                    }
                    try {
                        withTimeout(45_000) {
                            MatrixSyncManager.start(app)
                            MatrixChatManager.prepare(app, recipient)
                            MatrixChatManager.join(app, recipient)
                            media.first?.let { bytes ->
                                MatrixChatManager.enqueueDocument(app, recipient, ChatDocument("Acil durum ses kaydı.wav", bytes), session)
                            }
                            media.second.forEach { bytes ->
                                MatrixChatManager.enqueuePhoto(app, recipient, bytes, session)
                            }
                        }
                    } catch (_: TimeoutCancellationException) {
                        Log.w("EmergencySafety", "Acil durum medyası gönderimi zaman aşımına uğradı.")
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        Log.w("EmergencySafety", "Acil durum medyası şifreli odaya gönderilemedi.")
                    }
                }
                delay((300_000 - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(0))
            }
        }
    }

    private fun reportStatus(message: String) {
        Log.i("EmergencySafety", message)

        Toast.makeText(
            applicationContext,
            message,
            Toast.LENGTH_LONG
        ).show()

        val notificationManager =
            getSystemService(NOTIFICATION_SERVICE)
                as NotificationManager

        val notification = NotificationCompat.Builder(
            this,
            "voice_trigger_channel"
        )
            .setContentTitle("Emergency Safety")
            .setContentText(message)
            .setSmallIcon(R.drawable.ic_app_logo)
            .setAutoCancel(true)
            .build()

        try {
            notificationManager.notify(2, notification)
        } catch (e: SecurityException) {
            Log.w(
                "EmergencySafety",
                "Durum bildirimi izni yok.",
                e
            )
        }
    }

    private fun stopRedCode() {
        redCodeInProgress = false
        stopEmergencyMedia()

        stopSosLocationService()

        getSharedPreferences(
            "AppSettings",
            MODE_PRIVATE
        ).edit()
            .putBoolean("is_voice_active", false)
            .apply()

        val stopBroadcast = Intent(
            "com.example.emergencysafety.CLOSE_FAKE_DEAD"
        ).apply {
            setPackage(packageName)
        }

        sendBroadcast(stopBroadcast)

        val closeIntent = Intent(
            this,
            FakeDeadActivity::class.java
        ).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )

            putExtra("EXTRA_CLOSE", true)
        }

        try {
            startActivity(closeIntent)
        } catch (e: Exception) {
            Log.e(
                "EmergencySafety",
                "Siyah ekran kapatılamadı.",
                e
            )
        }

        stopSelf()
    }

    private fun triggerSirenCode() {
        sirenManager.startSiren()
        setSirenActive(true)
    }

    private fun stopSirenCode() {
        sirenManager.stopSiren()
        setSirenActive(false)
    }

    private fun setSirenActive(active: Boolean) {
        getSharedPreferences(
            "AppSettings",
            MODE_PRIVATE
        ).edit()
            .putBoolean("is_siren_active", active)
            .apply()
    }

    private fun createVoiceChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "voice_trigger_channel",
                "Ses Algılama Servisi",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun listeningNotification(message: String): Notification =
        NotificationCompat.Builder(this, "voice_trigger_channel")
            .setContentTitle("Emergency Safety")
            .setContentText(message)
            .setSmallIcon(R.drawable.ic_app_logo)
            .setOngoing(true)
            .apply {
                if (mediaApprovedForEmergency) {
                    val stop = Intent(this@VoiceTriggerService, VoiceTriggerService::class.java)
                        .setAction("ACTION_STOP_EMERGENCY_MEDIA")
                    addAction(R.drawable.ic_app_logo, "Bu kaydı durdur",
                        PendingIntent.getService(this@VoiceTriggerService, 73, stop, PendingIntent.FLAG_IMMUTABLE))
                }
            }
            .build()

    private fun updateListeningNotification(message: String) {
        try {
            getSystemService(NotificationManager::class.java).notify(1, listeningNotification(message))
        } catch (error: SecurityException) {
            Log.w("EmergencySafety", "Dinleme bildirimi izni yok.", error)
        }
    }

    override fun onDestroy() {
        EmergencyMediaConsent.prefs(this).unregisterOnSharedPreferenceChangeListener(mediaConsentListener)
        zoneUpdates?.let { location.removeLocationUpdates(it) }
        preferences.edit().putBoolean("voice_safe_zone_paused", false).apply()
        captureJob?.cancel()
        if (::voiceTriggerManager.isInitialized) {
            voiceTriggerManager.stopListening()
        }

        if (::sirenManager.isInitialized) {
            sirenManager.stopSiren()
        }

        if (redCodeInProgress) {
            stopSosLocationService()
            redCodeInProgress = false
        }

        setSirenActive(false)

        serviceScope.cancel()

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
