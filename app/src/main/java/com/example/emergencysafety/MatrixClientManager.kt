package com.example.emergencysafety

import android.content.Context
import de.connect2x.trixnity.clientserverapi.client.ClassicMatrixClientAuthProviderData
import io.ktor.http.Url
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import de.connect2x.trixnity.core.model.keys.Key.Ed25519Key
import de.connect2x.trixnity.crypto.sign.SignService
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject
import java.security.MessageDigest
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.create
import de.connect2x.trixnity.client.RepositoriesModule
import de.connect2x.trixnity.client.MediaStoreModule
import de.connect2x.trixnity.client.CryptoDriverModule
import de.connect2x.trixnity.client.store.repository.room.TrixnityRoomDatabase
import de.connect2x.trixnity.client.store.repository.room.room
import de.connect2x.trixnity.client.media.okio.okio
import de.connect2x.trixnity.client.cryptodriver.vodozemac.vodozemac
import okio.Path.Companion.toPath
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object MatrixClientManager {
    private val clientLock = Mutex()
    private var activeClient: MatrixClient? = null
    private var activeSessionId: String? = null

    private val uuidPattern = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    private fun deviceStorage(context: Context) =
        context.applicationContext.getSharedPreferences("matrix_device_storage", Context.MODE_PRIVATE)

    internal fun rememberStorage(context: Context, userId: String, session: String) {
        val prefs = deviceStorage(context)
        val storageId = prefs.getString("session_$session", null) ?: session
        if (File(context.noBackupFilesDir, "matrix/$storageId/matrix.db").isFile) {
            check(prefs.edit().putString("user_$userId", storageId).commit())
        }
    }

    internal suspend fun buildResumeProof(context: Context, userId: String, bootstrap: String): JSONObject? =
        withContext(Dispatchers.IO) {
            clientLock.withLock {
                val app = context.applicationContext
                val storageId = deviceStorage(app).getString("user_$userId", null) ?: return@withLock null
                check(uuidPattern.matches(storageId))
                check(File(app.noBackupFilesDir, "matrix/$storageId/matrix.db").isFile)
                val client = reopenExisting(app, storageId).getOrThrow()
                try {
                    val tokenHash = MessageDigest.getInstance("SHA-256").digest(bootstrap.toByteArray(Charsets.UTF_8))
                        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    val signature = client.di.get<SignService>().signatures(buildJsonObject {
                        put("deviceId", client.deviceId)
                        put("purpose", "emergency-safety.matrix-resume.v1")
                        put("tokenHash", tokenHash)
                    })[client.userId].orEmpty().filterIsInstance<Ed25519Key>().single { it.id == client.deviceId }
                    JSONObject().put("deviceId", client.deviceId).put("signature", signature.value.value)
                } finally {
                    client.closeSuspending()
                }
            }
        }

    internal fun bindResumedStorage(context: Context, userId: String, session: String) {
        check(uuidPattern.matches(session))
        val prefs = deviceStorage(context)
        val storageId = requireNotNull(prefs.getString("user_$userId", null))
        check(prefs.edit().putString("session_$session", storageId)
            .putBoolean("reauth_$session", true).commit())
    }

    internal suspend fun resumeOnSignIn(context: Context, userId: String, accessToken: String) {
        val app = context.applicationContext
        val session = SecureSessionStore.getSessionId(app) ?: return
        if (SecureSessionStore.getUserId(app) == userId &&
            SecureSessionStore.getAccessToken(app) == accessToken &&
            deviceStorage(app).getBoolean("reauth_$session", false)
        ) {
            openForCurrentSession(app).getOrThrow()
        }
    }

    // Test-only entry point. Server-side test allowlist applies.
    suspend fun openForCurrentSession(context: Context): Result<MatrixClient> =
        withContext(Dispatchers.IO) {
            clientLock.withLock {
                runCatching {
                    val app = context.applicationContext
                    val sessionId = requireNotNull(SecureSessionStore.getSessionId(app))
                    require(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$").matches(sessionId))
                    if (activeSessionId != null && activeSessionId != sessionId) closeLocked()
                    activeClient?.let { return@runCatching it }
                    val storage = deviceStorage(app)
                    val storageId = storage.getString("session_$sessionId", null) ?: sessionId
                    check(uuidPattern.matches(storageId))
                    val database = File(app.noBackupFilesDir, "matrix/$storageId/matrix.db")
                    val client = if (storage.getBoolean("reauth_$sessionId", false)) {
                        check(database.isFile)
                        val credentials = requireNotNull(ConnectionApi.requestMatrixSession(app).data) {
                            "Matrix session unavailable"
                        }
                        check(SecureSessionStore.getSessionId(app) == sessionId)
                        val reauthenticated = reopenExisting(app, storageId, credentials).getOrThrow()
                        try {
                            check(reauthenticated.userId.toString() == credentials.userId)
                            check(reauthenticated.deviceId == credentials.deviceId)
                            // Tokens are persisted by the SDK before the server delivery is confirmed.
                            check(storage.edit().remove("reauth_$sessionId").commit())
                            reauthenticated
                        } catch (error: Throwable) {
                            reauthenticated.closeSuspending()
                            throw error
                        }
                    } else if (database.exists()) {
                        reopenExisting(app, storageId).getOrThrow()
                    } else {
                        check(storageId == sessionId)
                        val credentials = requireNotNull(ConnectionApi.requestMatrixSession(app).data) {
                            "Matrix session unavailable"
                        }
                        check(SecureSessionStore.getSessionId(app) == sessionId)
                        val initial = initializeNew(app, sessionId, credentials.accessToken,
                            credentials.refreshToken, credentials.expiresInMs).getOrThrow()
                        try {
                            check(initial.userId.toString() == credentials.userId)
                            check(initial.deviceId.toString() == credentials.deviceId)
                            val identity = initial.identityKey
                            val signing = initial.signingKey
                            initial.closeSuspending()
                            val reopened = reopenExisting(app, sessionId).getOrThrow()
                            try {
                                check(reopened.userId == initial.userId)
                                check(reopened.deviceId == initial.deviceId)
                                check(reopened.identityKey == identity)
                                check(reopened.signingKey == signing)
                                reopened
                            } catch (error: Throwable) {
                                reopened.closeSuspending()
                                throw error
                            }
                        } catch (error: Throwable) {
                            runCatching { initial.closeSuspending() }
                            throw error
                        }
                    }
                    if (SecureSessionStore.getSessionId(app) != sessionId) {
                        client.closeSuspending()
                        error("EmergencySafety session changed")
                    }
                    // Confirm only after persistent storage has been opened successfully.
                    // The server endpoint is idempotent; retry on the next open if it fails.
                    try {
                        check(ConnectionApi.confirmMatrixSessionDelivery(app, client.deviceId.toString())) {
                            "Matrix delivery confirmation failed"
                        }
                        check(SecureSessionStore.getSessionId(app) == sessionId)
                        rememberStorage(app, requireNotNull(SecureSessionStore.getUserId(app)), sessionId)
                    } catch (error: Throwable) {
                        runCatching { client.closeSuspending() }
                        throw error
                    }
                    activeClient = client
                    activeSessionId = sessionId
                    client
                }
            }
        }

    suspend fun close(session: String): Unit = withContext(Dispatchers.IO) {
        clientLock.withLock { if (activeSessionId == session) closeLocked() }
    }

    private suspend fun closeLocked() {
        val previous = activeClient
        activeClient = null
        activeSessionId = null
        previous?.let { withTimeoutOrNull(15000L) { it.closeSuspending() } }
    }

    internal data class StorageModules(
        val repositories: RepositoriesModule,
        val media: MediaStoreModule,
        val crypto: CryptoDriverModule
    )

    // Reopen only an existing local Matrix account. Initial provisioning is separate.
    suspend fun reopenExisting(
        context: Context,
        sessionId: String,
        credentials: ConnectionApi.MatrixSessionCredentials? = null
    ): Result<MatrixClient> =
        runCatching {
            val storage = prepareStorage(context, sessionId)
            MatrixClient.create(
                repositoriesModule = storage.repositories,
                mediaStoreModule = storage.media,
                cryptoDriverModule = storage.crypto,
                authProviderData = credentials?.let {
                    ClassicMatrixClientAuthProviderData(
                        baseUrl = Url("https://emergency-safety.com"),
                        accessToken = it.accessToken,
                        accessTokenExpiresInMs = it.expiresInMs,
                        refreshToken = it.refreshToken
                    )
                },
                configuration = {
                    storeTimelineEventContentUnencrypted = false
                    defaultKeyBackupEnabled = false
                    modulesFactories += ::createMatrixSecurityModule
                }
            ).getOrThrow()
        }

    // Initial provisioning only; never overwrite an existing crypto database.
    suspend fun initializeNew(
        context: Context,
        sessionId: String,
        accessToken: String,
        refreshToken: String?,
        expiresInMs: Long?
    ): Result<MatrixClient> = runCatching {
        require(accessToken.isNotBlank())
        val storage = prepareStorage(context, sessionId)
        val database = File(context.applicationContext.noBackupFilesDir, "matrix/$sessionId/matrix.db")
        check(!database.exists()) { "Existing Matrix storage must be reopened" }
        MatrixClient.create(
            repositoriesModule = storage.repositories,
            mediaStoreModule = storage.media,
            cryptoDriverModule = storage.crypto,
            authProviderData = ClassicMatrixClientAuthProviderData(
                baseUrl = Url("https://emergency-safety.com"),
                accessToken = accessToken,
                accessTokenExpiresInMs = expiresInMs,
                refreshToken = refreshToken
            ),
            configuration = {
                storeTimelineEventContentUnencrypted = false
                defaultKeyBackupEnabled = false
                modulesFactories += ::createMatrixSecurityModule
            }
        ).getOrThrow()
    }

    fun prepareStorage(context: Context, sessionId: String): StorageModules {
        require(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$").matches(sessionId))
        val root = File(context.applicationContext.noBackupFilesDir, "matrix/$sessionId")
        check(root.isDirectory || root.mkdirs())
        val media = File(root, "media")
        check(media.isDirectory || media.mkdirs())
        val builder = Room.databaseBuilder<TrixnityRoomDatabase>(
            name = File(root, "matrix.db").absolutePath
        ).setDriver(BundledSQLiteDriver())
        return StorageModules(
            repositories = RepositoriesModule.room(builder),
            media = MediaStoreModule.okio(media.absolutePath.toPath()),
            crypto = CryptoDriverModule.vodozemac()
        )
    }
}
