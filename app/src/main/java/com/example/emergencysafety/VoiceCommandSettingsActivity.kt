package com.example.emergencysafety

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class VoiceCommandSettingsActivity : AppCompatActivity() {

    private data class CommandRow(val color: Spinner, val word: EditText, val number: Spinner)

    private lateinit var rows: Map<VoiceCommand, CommandRow>
    private var customMode = false

    private val emergencyCameraPermission = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        AppPermissionManager.recordPermissionResults(this, arrayOf(android.Manifest.permission.CAMERA),
            intArrayOf(if (granted) android.content.pm.PackageManager.PERMISSION_GRANTED
                else android.content.pm.PackageManager.PERMISSION_DENIED))
        refreshEmergencyMediaButton()
    }

    override fun onResume() {
        super.onResume()
        refreshEmergencyMediaButton()
    }

    private fun refreshEmergencyMediaButton() {
        val enabled = EmergencyMediaConsent.isEnabled(this)
        val camera = AppPermissionManager.isGranted(this, android.Manifest.permission.CAMERA)
        findViewById<Button>(R.id.btnEmergencyMedia).text = when {
            !enabled -> "Acil durumda ses ve fotoğraf · Kapalı"
            !camera -> "Acil durumda ses ve fotoğraf · Yalnızca ses"
            else -> "Acil durumda ses ve fotoğraf · Açık"
        }
    }

    private fun showEmergencyMediaChoice() {
        val account = SecureSessionStore.getUserId(this)
        if (account == null) {
            AlertDialog.Builder(this, R.style.RedSafetyDialog)
                .setTitle("Acil durumda ses ve fotoğraf")
                .setMessage("Kayıtları seçtiğin kişilere gönderebilmek için önce hesabına giriş yap.")
                .setPositiveButton("Tamam", null)
                .show()
            return
        }
        if (EmergencyMediaConsent.isEnabled(this)) {
            val dialog = AlertDialog.Builder(this, R.style.RedSafetyDialog)
                .setTitle("Acil durumda ses ve fotoğraf")
                .setMessage("Bu cihazdaki rızanı geri alabilirsin. Kapatınca yeni kayıt alınmaz ve devam eden kayıt işlemi durur. Acil durum mesajı ve canlı konum paylaşımı devam eder. Daha önce gönderilmiş veya gönderim kuyruğuna alınmış kayıtlar alıcıların sohbetine ulaşabilir ve orada kalabilir.")
                .setNegativeButton("Geri", null)
                .setPositiveButton("Rızamı geri al") { _, _ ->
                    EmergencyMediaConsent.revoke(this)
                    refreshEmergencyMediaButton()
                }
            if (!AppPermissionManager.isGranted(this, android.Manifest.permission.CAMERA)) {
                dialog.setNeutralButton("Kamera izni") { _, _ -> requestEmergencyCamera() }
            }
            dialog.show()
            return
        }

        AlertDialog.Builder(this, R.style.RedSafetyDialog)
            .setTitle("Acil durumda ses ve fotoğraf için açık rıza")
            .setMessage("""
                Bu seçenek başlangıçta kapalıdır. Onay verirsen, sesli komutla acil durumu başlattığında uygulama ekran kapalıyken veya arka plandayken de kayıt almayı dener. Sesli komutu tanımak için dinlenen ses cihazda işlenir. Acil durum kaydı, protokolden önce başlamaz.

                Acil durum mesajından yaklaşık bir dakika sonra 30 saniyelik ortam sesi kaydedilir. Kamera izni ve cihaz desteği varsa ön ve arka kameradan birer fotoğraf alınır. Kayıtlarda çevrendeki kişilerin sesi veya görüntüsü de yer alabilir. Protokol sürerken kayıt yaklaşık beş dakikada bir tekrarlanır. Kayıt seçeneği, aktif durumu gösteren Emergency Safety bildirimine izin verildiğinde çalışır.

                Amaç, acil durumun çevresine ilişkin bilgileri yardım isteğinde seçtiğin kişilere ulaştırmaktır. Kayıtlar bu kişilerin şifreli sohbetlerine gönderilmeye çalışılır. Alıcılar kendilerine ulaşan kayıtları kaydedebilir veya ilgili kişilere iletebilir.

                Onay vermezsen acil durum mesajı ve canlı konum paylaşımını kullanabilirsin. Daha sonra bu menüden rızanı geri alabilirsin. Acil durum sırasında dinleme bildirimindeki “Bu kaydı durdur” seçeneği o protokol için kaydı durdurur. Daha önce gönderilmiş veya gönderim kuyruğuna alınmış kayıtlar alıcıların sohbetine ulaşabilir ve orada kalabilir.

                Dinleme zaten açıksa fotoğraf seçeneğinin ilk sonraki tetiklemede hazır olması için ana sayfadaki güç tuşuyla dinlemeyi kapatıp tekrar aç.
            """.trimIndent())
            .setNegativeButton("Kapalı kalsın", null)
            .setPositiveButton("Onayla ve etkinleştir") { _, _ ->
                if (EmergencyMediaConsent.accept(this, account)) {
                    refreshEmergencyMediaButton()
                    if (!AppPermissionManager.isGranted(this, android.Manifest.permission.CAMERA) &&
                        packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)
                    ) requestEmergencyCamera()
                }
            }.show()
    }

    private fun requestEmergencyCamera() {
        val permission = android.Manifest.permission.CAMERA
        if (AppPermissionManager.shouldOpenSettings(this, permission)) {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", packageName, null)))
        } else {
            emergencyCameraPermission.launch(permission)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voice_command_settings)

        val prefs = getSharedPreferences(VoiceCommand.PREFS, MODE_PRIVATE)
        val savedPhrases = VoiceCommand.entries.associateWith { SedaPhraseMatcher.words(it.read(prefs)) }
        val needsCustom = savedPhrases.values.any { words ->
            words.firstOrNull() !in VoiceCommand.colors || words.getOrNull(1) == "10"
        }
        customMode = savedInstanceState?.getBoolean("custom_mode")
            ?: prefs.getBoolean("custom_mode", needsCustom)
        val table = findViewById<LinearLayout>(R.id.voiceCommandTable)
        val colorAdapter = spinnerAdapter(listOf("Seç") + VoiceCommand.colors.map { color ->
            color.replaceFirstChar { it.titlecase(SedaPhraseMatcher.turkish) }
        })
        val colorNumbers = VoiceCommand.numbers
        val customNumbers = 10..colorNumbers.last
        val colorNumberAdapter = spinnerAdapter(listOf("Seç") + colorNumbers.map(Int::toString))
        val customNumberAdapter = spinnerAdapter(listOf("Seç") + customNumbers.map(Int::toString))

        rows = VoiceCommand.entries.associateWith { command ->
            val row = LayoutInflater.from(this).inflate(R.layout.row_voice_command, table, false)
            row.isSaveFromParentEnabled = false
            row.findViewById<TextView>(R.id.voiceCommandLabel).text = command.label
            val color = row.findViewById<Spinner>(R.id.voiceCommandColor)
            val word = row.findViewById<EditText>(R.id.voiceCommandWord)
            val number = row.findViewById<Spinner>(R.id.voiceCommandNumber)
            val saved = savedPhrases.getValue(command)
            color.adapter = colorAdapter
            color.contentDescription = "${command.label}, renk"
            word.contentDescription = "${command.label}, kelime"
            number.contentDescription = "${command.label}, sayı"
            color.setSelection(savedInstanceState?.getInt(command.key + "_color")
                ?: (VoiceCommand.colors.indexOf(saved.firstOrNull()) + 1))
            word.setText(savedInstanceState?.getString(command.key + "_word") ?: saved.firstOrNull())
            val range = if (customMode) customNumbers else colorNumbers
            number.adapter = if (customMode) customNumberAdapter else colorNumberAdapter
            val selected = savedInstanceState?.getInt(command.key + "_number")
                ?: saved.getOrNull(1)?.toIntOrNull()
            number.setSelection(selected?.takeIf { it in range }?.let { it - range.first + 1 } ?: 0)
            table.addView(row)
            CommandRow(color, word, number)
        }

        val modeButton = findViewById<Button>(R.id.btnCustomVoiceCommands)
        fun showMode() {
            findViewById<TextView>(R.id.voiceCommandMethodLabel).text = if (customMode) "Kelime" else "Renk"
            findViewById<TextView>(R.id.voiceCommandInstructions).text = if (customMode)
                "Her komut için bir kelime yaz ve 10–99 arasından sayı seç. Dinleme açıkken komutunu kısa arayla iki kez söyle."
            else "Her komut için bir renk ve 11–99 arasından sayı seç. Dinleme açıkken komutunu kısa arayla iki kez söyle."
            modeButton.text = if (customMode) "RENK VE SAYIYA DÖN" else "ŞİFREMİ KENDİM BELİRLEYECEĞİM"
            rows.values.forEach { row ->
                row.color.visibility = if (customMode) View.GONE else View.VISIBLE
                row.word.visibility = if (customMode) View.VISIBLE else View.GONE
            }
        }
        showMode()
        modeButton.setOnClickListener {
            val nextCustomMode = !customMode
            val range = if (nextCustomMode) customNumbers else colorNumbers
            rows.values.forEach { row ->
                val selected = selectedNumber(row)
                row.number.adapter = if (nextCustomMode) customNumberAdapter else colorNumberAdapter
                row.number.setSelection(selected?.takeIf { it in range }?.let { it - range.first + 1 } ?: 0)
            }
            customMode = nextCustomMode
            showMode()
        }

        findViewById<Button>(R.id.btnSaveVoiceCommands).setOnClickListener {
            val selectedCommands = mutableMapOf<VoiceCommand, String>()
            for ((command, row) in rows) {
                val word = if (customMode) {
                    val normalized = SedaPhraseMatcher.normalize(row.word.text.toString().trim())
                    if (!normalized.matches(Regex("""[\p{L}]{1,32}"""))) {
                        row.word.error = "Yalnızca harflerden oluşan bir kelime yaz."
                        row.word.requestFocus()
                        return@setOnClickListener
                    }
                    normalized
                } else {
                    VoiceCommand.colors.getOrNull(row.color.selectedItemPosition - 1) ?: run {
                        Toast.makeText(this, "${command.label} için renk seç.", Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                }
                val number = selectedNumber(row) ?: run {
                    Toast.makeText(this, "${command.label} için sayı seç.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val phrase = "$word $number"
                if (phrase in selectedCommands.values) {
                    Toast.makeText(this, "Her komut için farklı bir şifre belirle.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                selectedCommands[command] = phrase
            }

            val editor = prefs.edit().putBoolean("custom_mode", customMode)
            selectedCommands.forEach { (command, phrase) -> editor.putString(command.key, phrase) }
            editor.apply()
            Toast.makeText(this, "Sesli komutlar kaydedildi.", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnEmergencyMedia).setOnClickListener { showEmergencyMediaChoice() }
        findViewById<Button>(R.id.btnBackVoiceCommands).setOnClickListener { finish() }
        if (!prefs.getBoolean("phrase_guidance_read", false)) {
            AlertDialog.Builder(this, R.style.RedSafetyDialog)
                .setTitle("Sesli şifreni belirle")
                .setMessage("Günlük konuşmanda az geçen ve rahat söyleyebildiğin bir kelime ile iki haneli bir sayı kullan. Kaydettikten sonra farklı uzaklıklardan dene. Her denemede komutunu kısa bir arayla iki kez söyle.")
                .setPositiveButton("Anladım") { _, _ ->
                    prefs.edit().putBoolean("phrase_guidance_read", true).apply()
                }.show()
        }
    }

    private fun selectedNumber(row: CommandRow) = row.number.selectedItem?.toString()?.toIntOrNull()

    private fun spinnerAdapter(values: List<String>) = object : ArrayAdapter<String>(
        this, android.R.layout.simple_spinner_item, values
    ) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            (super.getView(position, convertView, parent) as TextView).apply {
                setTextColor(Color.WHITE)
                textSize = 15f
            }
    }.apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("custom_mode", customMode)
        rows.forEach { (command, row) ->
            outState.putInt(command.key + "_color", row.color.selectedItemPosition)
            outState.putString(command.key + "_word", row.word.text.toString())
            outState.putInt(command.key + "_number", selectedNumber(row) ?: 0)
        }
    }
}
