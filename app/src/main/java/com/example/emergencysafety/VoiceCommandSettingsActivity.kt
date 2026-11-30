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
    private val requestTestPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startMicrophoneTest()
        else Toast.makeText(this, "Mikrofon izni verilmedi.", Toast.LENGTH_SHORT).show()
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
            startMicrophoneTest()
        }
        findViewById<Button>(R.id.btnCompareVoiceModels).setOnClickListener {
            compareModels = true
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

    private fun startMicrophoneTest() {
        if (getSharedPreferences("AppSettings", MODE_PRIVATE).getBoolean("is_voice_active", false)) {
            Toast.makeText(this, "Test için önce acil durum dinlemesini durdur.", Toast.LENGTH_LONG).show()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestTestPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        try {
            val intent = Intent(this, MicrophoneContinuityService::class.java)
                .putExtra(MicrophoneContinuityService.COMPARE, compareModels)
            ContextCompat.startForegroundService(this, intent)
        } catch (_: IllegalStateException) {
            Toast.makeText(this, "Mikrofon testi başlatılamadı.", Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, "Mikrofon testi için erişim sağlanamadı.", Toast.LENGTH_LONG).show()
        }
    }
}
