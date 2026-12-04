package com.example.emergencysafety

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

class ShareToEsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = SecureSessionStore.getSessionId(this)
        if (intent.action != Intent.ACTION_SEND || session == null) {
            exit("ES ile paylaşmak için önce hesabına giriş yap.")
            return
        }
        val uri = sharedUri()?.takeIf { it.scheme == "content" }
        val text = if (uri == null && intent.type == "text/plain")
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf(String::isNotBlank) else null
        if (uri == null && text == null) {
            exit("Paylaşılacak dosya veya metin bulunamadı.")
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { ConnectionApi.getConnections(applicationContext) }
            val contacts = result.data.orEmpty()
            if (contacts.isEmpty() || session != SecureSessionStore.getSessionId(this@ShareToEsActivity)) {
                exit("Paylaşabileceğin bir ES kişisi bulunamadı.")
                return@launch
            }
            val names = contacts.map { ContactNames.getDisplayName(this@ShareToEsActivity, it.email) }
            AlertDialog.Builder(this@ShareToEsActivity, R.style.YellowPhotoDialog)
                .setTitle("ES ile paylaş")
                .setItems(names.toTypedArray()) { _, index ->
                    AlertDialog.Builder(this@ShareToEsActivity, R.style.YellowPhotoDialog)
                        .setTitle("${names[index]} kişisine gönder?")
                        .setNegativeButton("Vazgeç") { _, _ -> finish() }
                        .setPositiveButton("Gönder") { _, _ -> send(contacts[index].id, session, uri, text) }
                        .setOnCancelListener { finish() }.showMenuDialog()
                }
                .setNegativeButton("Vazgeç") { _, _ -> finish() }
                .setOnCancelListener { finish() }.showMenuDialog()
        }
    }

    @Suppress("DEPRECATION")
    private fun sharedUri(): Uri? = if (Build.VERSION.SDK_INT >= 33)
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM)

    private fun send(connection: String, session: String, uri: Uri?, text: String?) {
        lifecycleScope.launch {
            val progress = AlertDialog.Builder(this@ShareToEsActivity, R.style.YellowPhotoDialog)
                .setMessage("Şifreli gönderim hazırlanıyor…").setCancelable(false).show()
            val message = try {
                val app = applicationContext
                check(session == SecureSessionStore.getSessionId(app))
                val file = if (uri != null) withContext(Dispatchers.IO) { read(uri) } else null
                MatrixSyncManager.start(app)
                MatrixChatManager.prepare(app, connection)
                MatrixChatManager.join(app, connection)
                if (file != null) MatrixChatManager.enqueueDocument(app, connection, file, session)
                else MatrixChatManager.enqueueText(app, connection, requireNotNull(text), session)
                "Şifreli gönderim kuyruğuna alındı."
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                "Şifreli gönderim zaman aşımına uğradı."
            } catch (error: CancellationException) {
                throw error
            } catch (_: TooLarge) {
                "En fazla 8 MiB büyüklüğünde dosya gönderebilirsin."
            } catch (_: Exception) {
                "Gönderilemedi. Kişinin şifreli sohbetini ve dosyayı kontrol et."
            } finally {
                progress.dismiss()
            }
            exit(message)
        }
    }

    private class TooLarge : Exception()

    private fun read(uri: Uri): ChatDocument {
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
        val out = ByteArrayOutputStream()
        requireNotNull(contentResolver.openInputStream(uri)).use { stream ->
            val buffer = ByteArray(16384)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (out.size() + count > 8 * 1024 * 1024) throw TooLarge()
                out.write(buffer, 0, count)
            }
        }
        return ChatDocument(ChatDocument.safeName(name), out.toByteArray())
    }

    private fun exit(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }
}
