package com.example.emergencysafety

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AppCompatActivity

class VoiceCommandSettingsActivity : AppCompatActivity() {

    private val prefsName = "VoiceCommandSettings"
    private val testPreferences by lazy {
        getSharedPreferences(MicrophoneContinuityService.PREFS, MODE_PRIVATE)
    }
    private val testListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == MicrophoneContinuityService.RESULT) showTestResult()
    }
    private var compareModels = false
    private var sedaPhrase: String? = null
    private val requestTestPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startMicrophoneTest()
        else setTestStatus("Mikrofon izni verilmedi. Test başlamadı.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voice_command_settings)

        val fields = listOf(
            R.id.etRedStart,
            R.id.etRedStop,
            R.id.etSirenStart,
            R.id.etSirenStop
        )

        val keys = listOf(
            "red_start",
            "red_stop",
            "siren_start",
            "siren_stop"
        )

        val defaults = listOf(
            "kırmızı 41",
            "kırmızı 42",
            "siren aç",
            "siren kapat"
        )

        val prefs = getSharedPreferences(prefsName, MODE_PRIVATE)
        val inputs = fields.map { findViewById<EditText>(it) }

        inputs.forEachIndexed { index, input ->
            input.setText(prefs.getString(keys[index], defaults[index]))
        }

        findViewById<Button>(R.id.btnSaveVoiceCommands).setOnClickListener {
            val commands = inputs.map { it.text.toString().trim() }

            if (commands.any { it.isBlank() }) {
                Toast.makeText(
                    this,
                    "Lütfen dört komutun tamamını doldurun.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            if (commands.map { it.lowercase() }.distinct().size != commands.size) {
                Toast.makeText(
                    this,
                    "Her komut birbirinden farklı olmalı.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            val editor = prefs.edit()
            commands.forEachIndexed { index, command ->
                editor.putString(keys[index], command)
            }
            editor.apply()

            Toast.makeText(
                this,
                "Sesli komutlar kaydedildi.",
                Toast.LENGTH_SHORT
            ).show()
        }

        findViewById<Button>(R.id.btnMicrophoneContinuityTest).setOnClickListener {
            compareModels = false
            sedaPhrase = null
            startMicrophoneTest()
        }
        findViewById<Button>(R.id.btnCompareVoiceModels).setOnClickListener {
            compareModels = true
            sedaPhrase = null
            startMicrophoneTest()
        }

        findViewById<Button>(R.id.btnSedaTest).setOnClickListener {
            val phrase = findViewById<EditText>(R.id.etSedaTestPhrase).text.toString().trim()
            if (!SedaPhraseMatcher.isValid(phrase)) {
                setTestStatus("Bir kelime ve 10–99 arasında bir sayı yaz. Örnek: meşe 51.")
                return@setOnClickListener
            }
            compareModels = false
            sedaPhrase = phrase
            startMicrophoneTest()
        }

        findViewById<Button>(R.id.btnBackVoiceCommands).setOnClickListener {
            finish()
        }
    }

    override fun onStart() {
        super.onStart()
        testPreferences.registerOnSharedPreferenceChangeListener(testListener)
        showTestResult()
    }

    override fun onStop() {
        testPreferences.unregisterOnSharedPreferenceChangeListener(testListener)
        super.onStop()
    }

    private fun showTestResult() {
        findViewById<TextView>(R.id.microphoneContinuityResult).text =
            testPreferences.getString(MicrophoneContinuityService.RESULT, "").orEmpty()
    }

    private fun setTestStatus(message: String) {
        testPreferences.edit().putString(MicrophoneContinuityService.RESULT, message).apply()
        showTestResult()
    }

    private fun startMicrophoneTest() {
        if (MicrophoneContinuityService.running) {
            showTestResult()
            return
        }
        if (getSharedPreferences("AppSettings", MODE_PRIVATE).getBoolean("is_voice_active", false)) {
            setTestStatus("Test başlamadı. Ana ekrandan acil durum dinlemesini kapat ve tekrar dene.")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setTestStatus("Test için mikrofon izni bekleniyor.")
            requestTestPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        setTestStatus("Mikrofon servisi başlatılıyor…")
        try {
            val intent = Intent(this, MicrophoneContinuityService::class.java)
                .putExtra(MicrophoneContinuityService.COMPARE, compareModels)
                .putExtra(MicrophoneContinuityService.SEDA_PHRASE, sedaPhrase)
            ContextCompat.startForegroundService(this, intent)
        } catch (_: IllegalStateException) {
            setTestStatus("Android mikrofon servisinin başlatılmasına izin vermedi. Bu ekran açıkken tekrar dene.")
        } catch (_: SecurityException) {
            setTestStatus("Mikrofon erişimi reddedildi. Emergency Safety mikrofon iznini kontrol et.")
        }
    }
}
