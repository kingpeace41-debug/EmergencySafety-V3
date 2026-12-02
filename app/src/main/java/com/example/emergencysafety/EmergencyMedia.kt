package com.example.emergencysafety

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume

internal class EmergencyAudio {
    private val samples = ShortArray(16_000 * 30)
    private var position = 0
    private var recording = false

    @Synchronized fun start() {
        position = 0
        recording = true
    }

    @Synchronized fun append(frame: ShortArray, count: Int) {
        if (!recording || position == samples.size) return
        val length = minOf(count, samples.size - position)
        frame.copyInto(samples, position, 0, length)
        position += length
    }

    @Synchronized fun finish(): ByteArray? {
        recording = false
        val length = position
        position = 0
        try {
            if (length < 16_000 || (0 until length).all { samples[it] == 0.toShort() }) return null
            return ByteBuffer.allocate(44 + length * 2).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray()).putInt(36 + length * 2)
                .put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                .putInt(16_000).putInt(32_000).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(length * 2).apply {
                    for (index in 0 until length) putShort(samples[index])
                }.array()
        } finally {
            samples.fill(0, 0, length)
        }
    }

    @Synchronized fun discard() {
        recording = false
        samples.fill(0, 0, position)
        position = 0
    }
}

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
internal suspend fun captureEmergencyPhoto(context: Context, facing: Int): ByteArray? =
    withTimeoutOrNull(8_000) {
        val cameras = context.getSystemService(CameraManager::class.java)
        val id = cameras.cameraIdList.firstOrNull {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing
        } ?: return@withTimeoutOrNull null
        val sizes = cameras.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.JPEG).orEmpty()
        val size = sizes.filter { it.width.toLong() * it.height <= 2_100_000 }.maxByOrNull { it.width * it.height }
            ?: return@withTimeoutOrNull null
        val handler = Handler(Looper.getMainLooper())
        suspendCancellableCoroutine { continuation ->
            val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 1)
            var camera: CameraDevice? = null
            var session: CameraCaptureSession? = null
            fun close() {
                runCatching { session?.close() }
                runCatching { camera?.close() }
                runCatching { reader.close() }
            }
            fun complete(bytes: ByteArray?) {
                close()
                if (continuation.isActive) continuation.resume(bytes)
            }
            continuation.invokeOnCancellation { handler.post { close() } }
            reader.setOnImageAvailableListener({ source ->
                if (!continuation.isActive) return@setOnImageAvailableListener
                val bytes = runCatching {
                    source.acquireLatestImage()?.use { image ->
                        val data = image.planes[0].buffer
                        if (data.remaining() <= 8 * 1024 * 1024) ByteArray(data.remaining()).also { data.get(it) } else null
                    }
                }.getOrNull()
                complete(bytes)
            }, handler)
            try {
                cameras.openCamera(id, object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        camera = device
                        if (!continuation.isActive) { close(); return }
                        try {
                            device.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(value: CameraCaptureSession) {
                                    session = value
                                    if (!continuation.isActive) { close(); return }
                                    try {
                                        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                                        request.addTarget(reader.surface)
                                        request.set(android.hardware.camera2.CaptureRequest.CONTROL_MODE,
                                            android.hardware.camera2.CaptureRequest.CONTROL_MODE_AUTO)
                                        value.capture(request.build(), null, handler)
                                    } catch (_: Exception) { complete(null) }
                                }
                                override fun onConfigureFailed(value: CameraCaptureSession) {
                                    value.close()
                                    complete(null)
                                }
                            }, handler)
                        } catch (_: Exception) { complete(null) }
                    }
                    override fun onDisconnected(device: CameraDevice) { device.close(); complete(null) }
                    override fun onError(device: CameraDevice, error: Int) { device.close(); complete(null) }
                }, handler)
            } catch (_: Exception) { complete(null) }
        }
    }
