package com.example.emergencysafety

import android.os.Bundle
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

    private data class CommandRow(val color: Spinner, val number: EditText)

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
            val row = LayoutInflater.from(this).inflate(R.layout.row_voice_command, table, false)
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
            if (saved.size == 2 && savedColor >= 0 &&
                savedNumber != null && savedNumber in VoiceCommand.numbers
            ) {
                color.setSelection(savedColor + 1)
                number.setText(savedNumber.toString())
            }
            if (savedInstanceState?.containsKey(command.key + "_color") == true) {
                color.setSelection(savedInstanceState.getInt(command.key + "_color"))
                number.setText(savedInstanceState.getString(command.key + "_number"))
            }
            table.addView(row)
            CommandRow(color, number)
        }

        findViewById<Button>(R.id.btnSaveVoiceCommands).setOnClickListener {
            val selectedCommands = mutableMapOf<VoiceCommand, String>()
            for ((command, row) in rows) {
                val color = VoiceCommand.colors.getOrNull(row.color.selectedItemPosition - 1)
                val number = row.number.text.toString().toIntOrNull()
                if (color == null || number == null || number !in VoiceCommand.numbers) {
                    if (number == null || number !in VoiceCommand.numbers) {
                        row.number.error = "11 ile 99 arasında bir sayı gir."
                    }
                    Toast.makeText(this, "${command.label} için renk ve sayı seç.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val phrase = "$color $number"
                if (phrase in selectedCommands.values) {
                    Toast.makeText(this, "Her komut için farklı bir renk ve sayı birleşimi seç.", Toast.LENGTH_LONG).show()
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
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        rows.forEach { (command, row) ->
            outState.putInt(command.key + "_color", row.color.selectedItemPosition)
            outState.putString(command.key + "_number", row.number.text.toString())
        }
    }
}
