package com.example.emergencysafety

import android.content.Context
import android.os.SystemClock
import androidx.annotation.Keep
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import java.io.File

@Keep
internal object VoiceRecognitionComparison {
    private const val MODEL = "ggml-base-q5_1.bin"

    fun run(context: Context, samples: ShortArray): String {
        return listOf(
            measure("Vosk") { runVosk(context, samples) },
            measure("Whisper") {
                System.loadLibrary("es_whisper")
                val model = File(context.filesDir, MODEL)
                if (!model.isFile) {
                    val temporary = File(context.filesDir, "$MODEL.part")
                    context.assets.open(MODEL).use { input ->
                        temporary.outputStream().use { output -> input.copyTo(output) }
                    }
                    check(temporary.renameTo(model))
                }
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
                checkNotNull(transcribe(model.absolutePath, samples, threads)).toString(Charsets.UTF_8)
            }
        ).joinToString("\n")
    }

    private fun measure(label: String, recognize: () -> String): String {
        val start = SystemClock.elapsedRealtime()
        return try {
            val text = recognize().trim().ifBlank { "Konuşma tanınmadı." }
            "$label (${SystemClock.elapsedRealtime() - start} ms): $text"
        } catch (_: LinkageError) {
            "$label: Bu cihazda tanıma motoru yüklenemedi."
        } catch (_: Exception) {
            "$label: Tanıma tamamlanamadı."
        }
    }

    private fun runVosk(context: Context, samples: ShortArray): String {
        val model = Model(StorageService.sync(context, "model", "model"))
        try {
            val recognizer = Recognizer(model, 16_000f)
            try {
                val text = mutableListOf<String>()
                for (offset in samples.indices step 1600) {
                    val frame = samples.copyOfRange(offset, minOf(offset + 1600, samples.size))
                    if (recognizer.acceptWaveForm(frame, frame.size)) {
                        text.add(JSONObject(recognizer.result).optString("text"))
                    }
                }
                text.add(JSONObject(recognizer.finalResult).optString("text"))
                return text.joinToString(" ")
            } finally {
                recognizer.close()
            }
        } finally {
            model.close()
        }
    }

    private external fun transcribe(path: String, audio: ShortArray, threads: Int): ByteArray?
}
