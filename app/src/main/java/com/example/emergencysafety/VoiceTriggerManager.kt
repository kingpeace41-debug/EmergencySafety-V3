package com.example.emergencysafety

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import com.k2fsa.sherpa.onnx.OnlineLMConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class VoiceTriggerManager(private val context: Context) {
    private val prefs = context.getSharedPreferences(VoiceCommand.PREFS, Context.MODE_PRIVATE)
    private var worker: Job? = null

    private companion object {
        const val TAG = "VoiceTriggerManager"
        const val SAMPLE_RATE = 16_000
        const val MICROPHONE_START_TIMEOUT_MS = 5_000L
        const val CONFIRMATION_WINDOW_MS = 5_000L
        val microphoneLock = Mutex()
    }

    fun startListening(
        scope: CoroutineScope,
        onReady: () -> Unit,
        onCommand: (VoiceCommand) -> Unit,
        onError: () -> Unit,
        onAudio: (ShortArray, Int) -> Unit
    ) {
        if (worker?.isActive == true) return

        worker = scope.launch(Dispatchers.Default) {
            try {
                microphoneLock.withLock { listen(onReady, onCommand, onAudio) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Sesli komut dinlemesi durdu.", error)
                withContext(Dispatchers.Main.immediate) { onError() }
            } catch (error: LinkageError) {
                Log.e(TAG, "Seda sesli komut motoru yüklenemedi.", error)
                withContext(Dispatchers.Main.immediate) { onError() }
            }
        }
    }

    fun stopListening() {
        worker?.cancel()
        worker = null
    }

    @SuppressLint("MissingPermission", "WakelockTimeout")
    private suspend fun listen(onReady: () -> Unit, onCommand: (VoiceCommand) -> Unit, onAudio: (ShortArray, Int) -> Unit) {
        val recognizer = createRecognizer()
        try {
            currentCoroutineContext().ensureActive()
            val stream = recognizer.createStream()
            try {
                val minimum = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                check(minimum > 0) { "Mikrofon ses biçimi desteklenmiyor ($minimum)." }
                val input = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minimum, SAMPLE_RATE)
                )
                val power = context.getSystemService(PowerManager::class.java)
                val wakeLock = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EmergencySafety:VoiceCommands")
                try {
                    check(input.state == AudioRecord.STATE_INITIALIZED) { "Mikrofon hazırlanamadı." }
                    wakeLock?.acquire()
                    input.startRecording()
                    check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Mikrofon başlatılamadı." }

                    val startedAt = SystemClock.elapsedRealtime()
                    val frame = ShortArray(SAMPLE_RATE / 10)
                    val confirmation = CommandConfirmation()
                    var ready = false
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(frame, 0, frame.size, AudioRecord.READ_NON_BLOCKING)
                        check(count >= 0) { "Mikrofon okuma hatası ($count)." }
                        if (!ready) {
                            ready = (0 until count).any { frame[it] != 0.toShort() }
                            if (ready) {
                                withContext(Dispatchers.Main.immediate) { onReady() }
                            } else {
                                check(SystemClock.elapsedRealtime() - startedAt < MICROPHONE_START_TIMEOUT_MS) {
                                    "Mikrofondan ses verisi alınamadı."
                                }
                            }
                        }
                        if (count == 0) {
                            delay(20)
                            continue
                        }
                        if (!ready) continue
                        onAudio(frame, count)

                        stream.acceptWaveform(FloatArray(count) { frame[it] / 32768f }, SAMPLE_RATE)
                        while (recognizer.isReady(stream)) {
                            currentCoroutineContext().ensureActive()
                            recognizer.decode(stream)
                        }
                        if (!recognizer.isEndpoint(stream)) continue
                        val text = recognizer.getResult(stream).text
                        recognizer.reset(stream)
                        confirmation.process(text, onCommand)
                    }
                } finally {
                    try {
                        if (input.recordingState == AudioRecord.RECORDSTATE_RECORDING) input.stop()
                    } finally {
                        try {
                            input.release()
                        } finally {
                            if (wakeLock?.isHeld == true) wakeLock.release()
                        }
                    }
                }
            } finally {
                stream.release()
            }
        } finally {
            recognizer.release()
        }
    }

    private fun createRecognizer() = OnlineRecognizer(
        context.assets,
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

    private inner class CommandConfirmation {
        private var activePhrases: List<String> = emptyList()
        private var pending: VoiceCommand? = null
        private var pendingAt = 0L

        suspend fun process(text: String, onCommand: (VoiceCommand) -> Unit) {
            val words = SedaPhraseMatcher.words(text)
            if (words.isEmpty()) return

            val phrases = VoiceCommand.entries.map { it.read(prefs) }
            if (phrases != activePhrases) {
                pending = null
                activePhrases = phrases
            }
            val commands = VoiceCommand.entries.zip(phrases.map { SedaPhraseMatcher.Phrase(it) })
            val now = SystemClock.elapsedRealtime()
            var index = 0
            while (index < words.size) {
                val lengths = commands.map { it.second.matchLength(words, index) }
                val length = lengths.maxOrNull() ?: 0
                val matchIndex = lengths.indexOf(length)
                if (length == 0 || lengths.lastIndexOf(length) != matchIndex) {
                    index++
                    continue
                }

                val command = commands[matchIndex].first
                if (pending == command && now - pendingAt <= CONFIRMATION_WINDOW_MS) {
                    pending = null
                    withContext(Dispatchers.Main.immediate) {
                        if (command.read(prefs) == phrases[matchIndex]) {
                            try {
                                onCommand(command)
                                vibrate()
                            } catch (error: RuntimeException) {
                                Log.e(TAG, "Sesli komut çalıştırılamadı: ${command.key}", error)
                            }
                        }
                    }
                    return
                }
                pending = command
                pendingAt = now
                index += length
            }
        }
    }

    private fun vibrate() {
        val vibrator = context.getSystemService(Vibrator::class.java) ?: return
        if (!vibrator.hasVibrator()) return
        val pattern = longArrayOf(0, 100, 70, 100)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, -1)
        }
    }
}
