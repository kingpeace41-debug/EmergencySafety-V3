package com.example.emergencysafety

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

internal object ContactAvatar {
    suspend fun load(context: Context, connection: String): Bitmap? = withContext(Dispatchers.IO) {
        val id = context.getSharedPreferences("EmergencySafetyConnectionEmails", Context.MODE_PRIVATE)
            .getString("user:$connection", null) ?: return@withContext null
        loadUser(context, id)
    }

    suspend fun loadUser(context: Context, id: String): Bitmap? = withContext(Dispatchers.IO) {
        if (!id.matches(Regex("[a-fA-F0-9-]{36}"))) return@withContext null
        val token = SecureSessionStore.getAccessToken(context) ?: return@withContext null
        runCatching {
            val request = URL("https://emergency-safety.com/api/profile-photos/$id").openConnection() as HttpURLConnection
            try {
                request.instanceFollowRedirects = false
                request.connectTimeout = 1200
                request.readTimeout = 1200
                request.setRequestProperty("Authorization", "Bearer $token")
                request.setRequestProperty("Accept", "image/webp")
                if (request.responseCode != 200) return@runCatching null
                val bytes = request.inputStream.use { stream ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (out.size() + count > 2 * 1024 * 1024) return@runCatching null
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                }
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                val side = maxOf(options.outWidth, options.outHeight)
                if (side !in 1..8192) return@runCatching null
                options.inSampleSize = maxOf(1, Integer.highestOneBit(side / 192))
                options.inJustDecodeBounds = false
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            } finally {
                request.disconnect()
            }
        }.getOrNull()
    }
}
