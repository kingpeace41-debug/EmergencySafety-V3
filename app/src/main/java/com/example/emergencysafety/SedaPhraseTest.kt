package com.example.emergencysafety

import android.content.res.AssetManager
import android.media.AudioRecord
import android.os.PowerManager
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.OnlineLMConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

internal object SedaPhraseTest {
    private const val SAMPLE_RATE = 16_000
    private const val TEST_MS = 30_000L

    fun measure(
        assets: AssetManager,
        input: AudioRecord,
        power: PowerManager,
        phrase: String,
        stopped: () -> Boolean,
        status: (String) -> Unit
    ): String {
        status("Seda yükleniyor. Mikrofon hazır yazısını bekle.")
        input.stop()
        val recognizer = OnlineRecognizer(
            assets,
            OnlineRecognizerConfig(
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = "seda/encoder.int8.onnx",
                        decoder = "seda/decoder.onnx",
                        joiner = "seda/joiner.int8.onnx"
                    ),
                    tokens = "seda/tokens.txt",
                    modelType = "zipformer2"
                ),
                lmConfig = OnlineLMConfig(model = "seda/rnnlm.int8.onnx", scale = 0.6f),
                decodingMethod = "modified_beam_search",
                maxActivePaths = 4
            )
        )
        try {
            val stream = recognizer.createStream()
            try {
                if (stopped()) return "Seda testi durduruldu."
                input.startRecording()
                if (input.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    return "Seda: Mikrofon yeniden başlatılamadı."
                }
                status("Mikrofon hazır. Ekranı kilitle ve şifreyi arada yaklaşık iki saniye durarak iki kez söyle.")
                val frame = ShortArray(SAMPLE_RATE / 10)
                val lockDeadline = SystemClock.elapsedRealtime() + TEST_MS
                var startedAt = 0L
                var firstMatch = 0L
                var matched = 0
                var lastText = ""
                var decodeMs = 0L

                while (!stopped()) {
                    val now = SystemClock.elapsedRealtime()
                    if (startedAt == 0L && now >= lockDeadline) return "Seda: Ekran kilitlenmedi."
                    if (startedAt != 0L && (now - startedAt >= TEST_MS || power.isInteractive)) break
                    val count = input.read(frame, 0, frame.size, AudioRecord.READ_NON_BLOCKING)
                    if (count < 0) return "Seda: Mikrofon okuma hatası ($count)."
                    if (count == 0) {
                        SystemClock.sleep(20)
                        continue
                    }
                    if (power.isInteractive) continue
                    if (startedAt == 0L) startedAt = now

                    stream.acceptWaveform(FloatArray(count) { frame[it] / 32768f }, SAMPLE_RATE)
                    val decodeStarted = SystemClock.elapsedRealtime()
                    while (recognizer.isReady(stream) && !stopped()) recognizer.decode(stream)
                    decodeMs += SystemClock.elapsedRealtime() - decodeStarted
                    if (!recognizer.isEndpoint(stream)) continue

                    val text = recognizer.getResult(stream).text.trim()
                    if (text.isNotEmpty()) lastText = text
                    recognizer.reset(stream)
                    val matches = SedaPhraseMatcher.countMatches(phrase, text)
                    if (matches == 0) continue
                    val nowMatched = SystemClock.elapsedRealtime()
                    if (matched + matches >= 2) {
                        val timing = if (matched == 0) "İki eşleşme aynı tanıma metninde."
                            else "İki onay arası: ${nowMatched - firstMatch} ms."
                        return "Seda: 2/2 eşleşti. $timing Tanıma işlem süresi: $decodeMs ms."
                    }
                    firstMatch = nowMatched
                    matched += matches
                }
                return "Seda: $matched/2 eşleşti. Son tanınan: ${lastText.ifEmpty { "—" }}. Tanıma işlem süresi: $decodeMs ms."
            } finally {
                stream.release()
            }
        } finally {
            recognizer.release()
        }
    }
}
