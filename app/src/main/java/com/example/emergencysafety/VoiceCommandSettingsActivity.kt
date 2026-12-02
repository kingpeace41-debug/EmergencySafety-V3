package com.example.emergencysafety

import android.os.Bundle
import android.app.AlertDialog
import android.widget.CheckBox
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class VoiceCommandSettingsActivity : AppCompatActivity() {

    private data class CommandRow(val color: Spinner, val number: EditText, val custom: CheckBox, val phrase: EditText)

    private lateinit var rows: Map<VoiceCommand, CommandRow>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voice_command_settings)

        val prefs = getSharedPreferences(VoiceCommand.PREFS, MODE_PRIVATE)
        val table = findViewById<LinearLayout>(R.id.voiceCommandTable)
        val colorNames = listOf("Seç") + VoiceCommand.colors.map { color ->
            color.replaceFirstChar { it.titlecase(SedaPhraseMatcher.turkish) }
        }
        val colorAdapter = object : ArrayAdapter<String>(
            this, android.R.layout.simple_spinner_item, colorNames
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(android.graphics.Color.WHITE)
                    textSize = 15f
                }
        }.apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        rows = VoiceCommand.entries.associateWith { command ->
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(android.graphics.Color.rgb(52, 16, 20))
            }
            val row = LayoutInflater.from(this).inflate(R.layout.row_voice_command, container, false)
            container.addView(row)
            row.isSaveFromParentEnabled = false
            row.findViewById<TextView>(R.id.voiceCommandLabel).text = command.label
            val color = row.findViewById<Spinner>(R.id.voiceCommandColor)
            val number = row.findViewById<EditText>(R.id.voiceCommandNumber)
            val saved = SedaPhraseMatcher.words(command.read(prefs))
            val savedColor = VoiceCommand.colors.indexOf(saved.getOrNull(0))
            val savedNumber = saved.getOrNull(1)?.toIntOrNull()
            color.contentDescription = "${command.label}, renk"
            color.adapter = colorAdapter
            number.contentDescription = "${command.label}, sayı (11–99)"
            val guided = saved.size == 2 && savedColor >= 0 &&
                savedNumber != null && savedNumber in VoiceCommand.numbers
            if (guided) {
                color.setSelection(savedColor + 1)
                number.setText(savedNumber.toString())
            }
            if (savedInstanceState?.containsKey(command.key + "_color") == true) {
                color.setSelection(savedInstanceState.getInt(command.key + "_color"))
                number.setText(savedInstanceState.getString(command.key + "_number"))
            }
            val custom = CheckBox(this).apply {
                text = "Kendi şifremi belirle"
                setTextColor(android.graphics.Color.WHITE)
                buttonTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(255, 179, 179))
            }
            val phrase = EditText(this).apply {
                hint = "Bir kelime ve iki haneli sayı"
                contentDescription = "${command.label}, özel şifre"
                setTextColor(android.graphics.Color.WHITE)
                setHintTextColor(android.graphics.Color.rgb(255, 185, 185))
                setSingleLine(true)
                filters = arrayOf(android.text.InputFilter.LengthFilter(40))
                setText(savedInstanceState?.getString(command.key + "_phrase")
                    ?: command.read(prefs).takeUnless { guided }.orEmpty())
            }
            container.isSaveFromParentEnabled = false
            container.addView(custom)
            container.addView(phrase)
            fun updateMode(enabled: Boolean) {
                color.isEnabled = !enabled
                number.isEnabled = !enabled
                phrase.visibility = if (enabled) View.VISIBLE else View.GONE
            }
            custom.isChecked = savedInstanceState?.getBoolean(command.key + "_custom") ?: !guided
            updateMode(custom.isChecked)
            custom.setOnCheckedChangeListener { _, enabled -> updateMode(enabled) }
            table.addView(container)
            CommandRow(color, number, custom, phrase)
        }

        findViewById<Button>(R.id.btnSaveVoiceCommands).setOnClickListener {
            val selectedCommands = mutableMapOf<VoiceCommand, String>()
            for ((command, row) in rows) {
                val phrase = if (row.custom.isChecked) {
                    val normalized = SedaPhraseMatcher.normalize(row.phrase.text.toString().trim())
                    if (!normalized.matches(Regex("""[\p{L}]{1,32}\s+[1-9][0-9]"""))) {
                        row.phrase.error = "Bir kelime ve 10–99 arasında bir sayı gir."
                        row.phrase.requestFocus()
                        return@setOnClickListener
                    }
                    SedaPhraseMatcher.words(normalized).joinToString(" ")
                } else {
                    val color = VoiceCommand.colors.getOrNull(row.color.selectedItemPosition - 1)
                    val number = row.number.text.toString().toIntOrNull()
                    if (color == null || number == null || number !in VoiceCommand.numbers) {
                        if (number == null || number !in VoiceCommand.numbers)
                            row.number.error = "11 ile 99 arasında bir sayı gir."
                        Toast.makeText(this, "${command.label} için renk ve sayı seç.", Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                    "$color $number"
                }
                if (phrase in selectedCommands.values) {
                    Toast.makeText(this, "Her komut için farklı bir şifre belirle.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                selectedCommands[command] = phrase
            }

            val editor = prefs.edit()
            selectedCommands.forEach { (command, phrase) -> editor.putString(command.key, phrase) }
            editor.apply()
            Toast.makeText(this, "Sesli komutlar kaydedildi.", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnBackVoiceCommands).setOnClickListener { finish() }
        if (!prefs.getBoolean("phrase_guidance_read", false)) {
            AlertDialog.Builder(this, R.style.RedSafetyDialog)
                .setTitle("Sesli şifreni belirle")
                .setMessage("Bir kelime ve iki haneli bir sayı seç. Günlük konuşmanda az geçen, rahat söyleyebildiğin bir kelime kullan. Kaydettikten sonra seçtiğin şifreyi farklı uzaklıklardan birkaç kez dene. Her denemede şifreyi kısa bir arayla iki kez söyle.")
                .setPositiveButton("Anladım") { _, _ ->
                    prefs.edit().putBoolean("phrase_guidance_read", true).apply()
                }.show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        rows.forEach { (command, row) ->
            outState.putInt(command.key + "_color", row.color.selectedItemPosition)
            outState.putString(command.key + "_number", row.number.text.toString())
            outState.putBoolean(command.key + "_custom", row.custom.isChecked)
            outState.putString(command.key + "_phrase", row.phrase.text.toString())
        }
    }
}
