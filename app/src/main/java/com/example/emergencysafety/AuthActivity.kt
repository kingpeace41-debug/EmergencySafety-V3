
package com.example.emergencysafety

import android.app.AlertDialog
import android.content.Intent
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputFilter
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.CustomCredential
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AuthActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FORCE_SHOW_ACCOUNT =
            "com.example.emergencysafety.FORCE_SHOW_ACCOUNT"

        private const val API_BASE_URL =
            "https://emergency-safety.com/api"

        internal const val GOOGLE_WEB_CLIENT_ID =
            "570778658948-8v7l8t4vsprfmfn4gdbh8jfu2c2q0f2d.apps.googleusercontent.com"

        private const val REQUEST_INITIAL_PERMISSIONS = 301
    }

    private lateinit var googleButton: Button

    private lateinit var wolfTouchArea: FrameLayout
    private lateinit var angryWolfImage: ImageView

    private val networkExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val wolfHandler = Handler(Looper.getMainLooper())

    private var wolfPlayer: MediaPlayer? = null
    private var wolfReactionActive = false
    private var wolfPressStartedAt = 0L

    private var sessionRestoreDialog: AlertDialog? = null

    private val wolfFadeInDuration = 3000L

    private val accountPreferences by lazy {
        getSharedPreferences("AccountSettings", MODE_PRIVATE)
    }

    private val wolfFadeRunnable = object : Runnable {
        override fun run() {
            if (!wolfReactionActive) return

            val elapsed =
                SystemClock.elapsedRealtime() - wolfPressStartedAt

            val progress =
                (elapsed.toFloat() / wolfFadeInDuration)
                    .coerceIn(0f, 1f)

            angryWolfImage.alpha = progress

            if (progress < 1f) {
                wolfHandler.postDelayed(this, 16L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val onboardingCompleted =
            accountPreferences.getBoolean(
                "onboarding_completed",
                false
            )

        val forceShowAccount =
            intent.getBooleanExtra(
                EXTRA_FORCE_SHOW_ACCOUNT,
                false
            )

        if (onboardingCompleted && !forceShowAccount) {
            val isGuest = accountPreferences.getBoolean(
                "guest_mode",
                true
            )

            val savedUserId = accountPreferences.getString(
                "api_user_id",
                ""
            ).orEmpty()

            if (!isGuest && savedUserId.isNotBlank()) {
                // Acil durum ana ekranini ag yanitina baglama.
                // Korumali API istekleri gecersiz tokeni 401 uzerinden yeniler.
                openMainActivity()
                return
            }

            // Onceki surumde misafir girisi yapanlar artik
            // hesap dogrulamadan ana ekrana gecemez.
            showAuthenticationScreen()
            return
        }

        showAuthenticationScreen()
    }

    /**
     * Google ile giriş ekranını hazırlar.
     */
    private fun showAuthenticationScreen() {
        setContentView(R.layout.activity_auth)

        googleButton = findViewById(R.id.btnAuthGoogle)

        wolfTouchArea =
            findViewById(R.id.authWolfTouchArea)

        angryWolfImage =
            findViewById(R.id.authWolfAngryImage)

        angryWolfImage.alpha = 0f

        wolfTouchArea.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startWolfReaction()
                    true
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    stopWolfReaction()
                    true
                }

                else -> true
            }
        }

        resetGoogleButton()

        googleButton.setOnClickListener {
            startGoogleLogin()
        }

        val requestInitialPermissions =
            intent.getBooleanExtra(
                PermissionGateActivity.EXTRA_REQUEST_INITIAL_PERMISSIONS,
                false
            )

        if (requestInitialPermissions) {
            window.decorView.post {
                requestInitialPermissions()
            }
        }
    }

    /**
     * Kayıtlı kullanıcı ana ekrana geçmeden önce
     * sunucu oturumunu yeniler.
     *
     * Refresh token sunucu tarafından döndürüldüğünde
     * iki yeni token birlikte güvenli alana kaydedilir.
     */
    private fun restoreRegisteredSession(userId: String) {
        val progressDialog = AlertDialog.Builder(this)
            .setMessage("Güvenli oturum kontrol ediliyor...")
            .setCancelable(false)
            .create()

        sessionRestoreDialog = progressDialog
        progressDialog.show()

        networkExecutor.execute {
            var restored = false
            var newAccessToken = ""
            var errorMessage =
                "Oturum yenilenemedi. Lütfen tekrar giriş yap."

            try {
                val savedSession = SecureSessionStore.getSessionId(applicationContext)
                val savedRefreshToken =
                    SecureSessionStore.getRefreshToken(
                        applicationContext
                    )

                if (savedSession == null || savedRefreshToken.isNullOrBlank() ||
                    SecureSessionStore.getSessionId(applicationContext) != savedSession) {
                    errorMessage =
                        "Kayıtlı oturum anahtarı bulunamadı. Lütfen tekrar giriş yap."
                } else {
                    val refreshResult = postJson(
                        "/auth/session/refresh",
                        JSONObject().put(
                            "refreshToken",
                            savedRefreshToken
                        )
                    )

                    if (!refreshResult.success) {
                        errorMessage = refreshResult.message
                    } else {
                        newAccessToken =
                            refreshResult.data.optString(
                                "accessToken",
                                ""
                            )

                        val newRefreshToken =
                            refreshResult.data.optString(
                                "refreshToken",
                                ""
                            )

                        if (
                            newAccessToken.isBlank() ||
                            newRefreshToken.isBlank()
                        ) {
                            errorMessage =
                                "Sunucu oturum yenileme bilgilerini eksik gönderdi."
                        } else {
                            restored = SecureSessionStore.updateTokens(
                                applicationContext,
                                newAccessToken,
                                newRefreshToken,
                                savedSession
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                errorMessage =
                    "Oturum kontrolünde bağlantı hatası oluştu. İnternet bağlantını kontrol et."
            }

            mainHandler.post {
                if (isFinishing || isDestroyed) return@post

                sessionRestoreDialog?.dismiss()
                sessionRestoreDialog = null

                if (restored) {
                    initializeMatrixInBackground(
                        userId,
                        newAccessToken
                    )

                    openMainActivity()
                } else {
                    Toast.makeText(
                        this,
                        errorMessage,
                        Toast.LENGTH_LONG
                    ).show()

                    showAuthenticationScreen()
                }
            }
        }
    }

    /**
     * İlk açılışta bütün normal izinleri ortak
     * izin yöneticisi üzerinden topluca ister.
     */
    private fun requestInitialPermissions() {
        val permissions =
            AppPermissionManager.getInitialPermissions()

        val missingPermissions =
            AppPermissionManager.getMissingPermissions(
                this,
                permissions
            )

        if (missingPermissions.isNotEmpty()) {
            androidx.core.app.ActivityCompat.requestPermissions(
                this,
                missingPermissions,
                REQUEST_INITIAL_PERMISSIONS
            )
        }
    }

    /**
     * İlk açılışta verilen veya reddedilen bütün
     * izin yanıtlarını ortak yöneticide kaydeder.
     */
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == REQUEST_INITIAL_PERMISSIONS) {
            AppPermissionManager.recordPermissionResults(
                this,
                permissions,
                grantResults
            )

            val deniedPermissions =
                permissions.filterIndexed { index, _ ->
                    index < grantResults.size &&
                        grantResults[index] !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                }

            if (deniedPermissions.isNotEmpty()) {
                Toast.makeText(
                    this,
                    "Bazı izinler verilmedi. İlgili özellikleri kullanırken tekrar isteyebiliriz.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun startWolfReaction() {
        if (wolfReactionActive) return

        wolfReactionActive = true
        wolfHandler.removeCallbacks(wolfFadeRunnable)

        angryWolfImage.animate().cancel()
        angryWolfImage.alpha = 0f

        try {
            wolfPlayer = MediaPlayer.create(
                this,
                R.raw.kangal_growl
            )

            wolfPlayer?.let { player ->
                player.isLooping = false
                player.start()
            }
        } catch (e: Exception) {
            wolfPlayer?.release()
            wolfPlayer = null
        }

        wolfPressStartedAt = SystemClock.elapsedRealtime()
        wolfHandler.post(wolfFadeRunnable)
    }

    private fun stopWolfReaction() {
        if (!wolfReactionActive) return

        wolfReactionActive = false
        wolfHandler.removeCallbacks(wolfFadeRunnable)

        try {
            wolfPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
            }
        } catch (e: Exception) {
        }

        wolfPlayer = null

        angryWolfImage.animate().cancel()
        angryWolfImage.animate()
            .alpha(0f)
            .setDuration(200L)
            .start()
    }

    /**
     * Google hesap secimi. Sunucu yalnizca onceden baglanmis
     * Google hesaplariyla oturum acilmasina izin verir.
     */
    private fun startGoogleLogin() {
        googleButton.isEnabled = false
        googleButton.text = "GOOGLE HESABI AÇILIYOR..."
        wolfTouchArea.isEnabled = false
        stopWolfReaction()
        angryWolfImage.animate().cancel()
        angryWolfImage.animate().alpha(1f).setDuration(wolfFadeInDuration).start()

        val googleOption = GetGoogleIdOption.Builder()
            .setServerClientId(GOOGLE_WEB_CLIENT_ID)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleOption)
            .build()

        CoroutineScope(Dispatchers.Main).launch {
            var sessionRequestStarted = false
            try {
                val result = CredentialManager.create(this@AuthActivity)
                    .getCredential(this@AuthActivity, request)

                val credential = result.credential
                if (credential !is CustomCredential ||
                    credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    showMessage("Google hesabı doğrulanamadı.")
                    return@launch
                }

                val idToken = GoogleIdTokenCredential
                    .createFrom(credential.data).idToken

                networkExecutor.execute {
                    val loginResult = postJson(
                        "/auth/google/login",
                        JSONObject().put("idToken", idToken)
                    )

                    if (!loginResult.success) {
                        mainHandler.post {
                            if (!isFinishing && !isDestroyed) {
                                showMessage(loginResult.message)
                                resetGoogleButton()
                            }
                        }
                        return@execute
                    }

                    val user = loginResult.data.optJSONObject("user")
                    val userId = user?.optString("id", "").orEmpty()
                    val username = user?.optString("username", "").orEmpty()
                    val email = user?.optString("email", "").orEmpty()
                    val bootstrap = loginResult.data.optString("accessToken", "")

                    if (userId.isBlank() || username.isBlank() ||
                        email.isBlank() || bootstrap.isBlank()
                    ) {
                        mainHandler.post {
                            if (!isFinishing && !isDestroyed) {
                                showMessage("Google oturum bilgileri eksik.")
                                resetGoogleButton()
                            }
                        }
                        return@execute
                    }

                    val session = startDeviceSession(userId, bootstrap)
                    val sessionId = session.data.optString("sessionId", "")
                    val accessToken = session.data.optString("accessToken", "")
                    val refreshToken = session.data.optString("refreshToken", "")
                    val authCheck = if (session.success && accessToken.isNotBlank()) {
                        getJson("/auth/me", accessToken)
                    } else null
                    val confirmed = authCheck?.data?.optJSONObject("user")
                    val confirmedEmail = confirmed?.optString("email", "").orEmpty()
                    val confirmedId = confirmed?.optString("id", "").orEmpty()
                    val verified = confirmed?.optBoolean("emailVerified", false) ?: false

                    var saved = false
                    if (session.success && sessionId.isNotBlank() &&
                        accessToken.isNotBlank() && refreshToken.isNotBlank() &&
                        authCheck?.success == true && verified &&
                        confirmedId == userId &&
                        confirmedEmail.equals(email, ignoreCase = true)
                    ) {
                        try {
                            SecureSessionStore.saveSession(
                                applicationContext, accessToken,
                                refreshToken, sessionId, userId
                            )
                            saved = accountPreferences.edit()
                                .remove("api_access_token")
                                .putString("api_user_id", userId)
                                .putString("api_username", username)
                                .putString("account_email", confirmedEmail)
                                .putBoolean("onboarding_completed", true)
                                .putBoolean("guest_mode", false)
                                .commit()
                        } catch (_: Exception) {
                            saved = false
                        }
                    }

                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        if (saved) {
                            getSharedPreferences("GoogleLoginHistory", MODE_PRIVATE).edit()
                                .putBoolean("registered", true).apply()
                            initializeMatrixInBackground(userId, accessToken)
                            openMainActivity()
                        } else {
                            showMessage(
                                if (!session.success) session.message
                                else "Google oturumu güvenli biçimde açılamadı."
                            )
                            resetGoogleButton()
                        }
                    }
                }
                sessionRequestStarted = true
            } catch (_: GetCredentialException) {
                showMessage("Google hesap seçimi tamamlanamadı.")
            } catch (_: Exception) {
                showMessage("Google girişinde bir hata oluştu.")
            } finally {
                if (!sessionRequestStarted && !isFinishing && !isDestroyed) resetGoogleButton()
            }
        }
    }

    private fun resetGoogleButton() {
        if (::googleButton.isInitialized) {
            if (!googleButton.isEnabled) {
                angryWolfImage.animate().cancel()
                angryWolfImage.animate().alpha(0f).setDuration(200L).start()
                wolfTouchArea.isEnabled = true
            }
            googleButton.isEnabled = true
            googleButton.text = if (getSharedPreferences("GoogleLoginHistory", MODE_PRIVATE)
                    .getBoolean("registered", false)) "Google ile giriş yap" else "Google ile kayıt ol"
        }
    }

    private data class ApiResult(
        val success: Boolean,
        val message: String,
        val data: JSONObject,
        val httpStatus: Int? = null
    )

    private fun startDeviceSession(userId: String, bootstrap: String): ApiResult {
        val proof = try {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeout(15_000L) {
                    MatrixClientManager.buildResumeProof(applicationContext, userId, bootstrap)
                }
            }
        } catch (_: Exception) {
            null
        }
        if (proof == null) return postJson("/auth/session/start", JSONObject(), bootstrap)

        return try {
            val response = postJson("/auth/session/resume", proof, bootstrap)
            // A rejected proof leaves the one-use login credential available for regular sign-in.
            if (response.httpStatus == 409) return postJson("/auth/session/start", JSONObject(), bootstrap)
            if (response.success) {
                check(response.data.optBoolean("matrixDeviceResumed"))
                MatrixClientManager.bindResumedStorage(applicationContext, userId,
                    response.data.getString("sessionId"))
            }
            response
        } catch (_: Exception) {
            ApiResult(false, "Bu cihazın şifreli oturumu doğrulanamadı. Tekrar dene.", JSONObject())
        }
    }

    /**
     * POST istekleri.
     */
    private fun postJson(
        path: String,
        body: JSONObject,
        bearerToken: String? = null
    ): ApiResult {
        return requestJson(
            path = path,
            method = "POST",
            body = body,
            bearerToken = bearerToken
        )
    }

    /**
     * Korumalı GET isteği.
     */
    private fun getJson(
        path: String,
        bearerToken: String
    ): ApiResult {
        return requestJson(
            path = path,
            method = "GET",
            body = null,
            bearerToken = bearerToken
        )
    }

    /**
     * Ortak HTTP istek yöneticisi.
     */
    private fun requestJson(
        path: String,
        method: String,
        body: JSONObject?,
        bearerToken: String? = null
    ): ApiResult {
        var connection: HttpURLConnection? = null

        return try {
            connection =
                (URL(API_BASE_URL + path).openConnection()
                    as HttpURLConnection).apply {

                    requestMethod = method
                    connectTimeout = 15000
                    readTimeout = 15000

                    if (method == "POST") {
                        doOutput = true
                    }

                    setRequestProperty(
                        "Accept",
                        "application/json"
                    )

                    if (body != null) {
                        setRequestProperty(
                            "Content-Type",
                            "application/json; charset=utf-8"
                        )
                    }

                    if (!bearerToken.isNullOrBlank()) {
                        setRequestProperty(
                            "Authorization",
                            "Bearer $bearerToken"
                        )
                    }
                }

            if (body != null) {
                connection.outputStream.use { output ->
                    output.write(
                        body.toString().toByteArray(StandardCharsets.UTF_8)
                    )
                }
            }

            val status = connection.responseCode

            val stream =
                if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

            val responseText = stream?.use { input ->
                BufferedReader(
                    InputStreamReader(
                        input,
                        StandardCharsets.UTF_8
                    )
                ).readText()
            }.orEmpty()

            val json =
                if (responseText.isNotBlank()) {
                    JSONObject(responseText)
                } else {
                    JSONObject()
                }

            ApiResult(
                success = status in 200..299 &&
                    json.optBoolean("success", false),

                message = json.optString(
                    "message",
                    "Sunucu isteği tamamlayamadı. Tekrar deneyin."
                ),

                data = json,
                httpStatus = status
            )

        } catch (e: Exception) {
            ApiResult(
                success = false,
                message = "Sunucuya bağlanılamadı. İnternet bağlantını kontrol et.",
                data = JSONObject()
            )
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Matrix hesabını arka planda hazırlar.
     *
     * Bu metot artık oturum yenilemez.
     * Oturum yenilemesi AuthActivity tarafından tamamlanır.
     * Buraya hazır access token verilir.
     */
    private fun initializeMatrixInBackground(
        userId: String,
        accessToken: String
    ) {
        if (userId.isBlank() || accessToken.isBlank()) return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val matrixResult = postJson(
                    "/matrix/initialize",
                    JSONObject(),
                    accessToken
                )

                if (matrixResult.success) {
                    MatrixClientManager.prepareOnSignIn(applicationContext, userId, accessToken)
                    accountPreferences.edit()
                        .putString(
                            "matrix_initialized_user_id",
                            userId
                        )
                        .apply()

                    android.util.Log.i(
                        "EmergencySafety",
                        "Matrix hesabı hazırlandı."
                    )
                } else {
                    android.util.Log.w(
                        "EmergencySafety",
                        "Matrix hesabı simdilik hazirlanamadi."
                    )
                }

            } catch (e: Exception) {
                android.util.Log.e(
                    "EmergencySafety",
                    "Matrix hazırlığı sırasında beklenmeyen hata.",
                    e
                )
            }
        }
    }

    private fun showMessage(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }

    private fun openMainActivity() {
        val intent = Intent(this, MainActivity::class.java)
        startActivity(intent)
        finish()
    }

    override fun onDestroy() {
        sessionRestoreDialog?.dismiss()
        sessionRestoreDialog = null

        stopWolfReaction()
        wolfHandler.removeCallbacksAndMessages(null)

        networkExecutor.shutdownNow()

        super.onDestroy()
    }
}

object MatrixSession {
    var accessToken: String? = null
    var userId: String? = null
    var deviceId: String? = null
}
