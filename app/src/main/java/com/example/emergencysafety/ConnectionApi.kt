
package com.example.emergencysafety

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

internal data class ContactNameApiItem(
    val contactUserId: String,
    val email: String,
    val displayName: String?,
    val updatedAt: String?
)

internal data class ConnectionApiItem(
    val id: String,
    val email: String,
    val createdAt: String,
    val contactUserId: String = ""
)

internal data class MessageApiItem(
    val id: String,
    val senderUsername: String,
    val recipientUsername: String,
    val body: String,
    val messageType: String,
    val createdAt: String,
    val deliveredAt: String?,
    val readAt: String?,
    val connectionId: String = "",
    val isOutgoing: Boolean = false
)

internal data class UnreadConnectionCount(
    val connectionId: String,
    val count: Int
)

internal data class MessageSummaryApiItem(
    val unreadTotal: Int,
    val unreadByConnection: List<UnreadConnectionCount>,
    val pendingInvitations: Int
)

internal data class ConnectionApiResult<T>(
    val success: Boolean,
    val message: String,
    val data: T? = null
)

internal object ConnectionApi {

    private const val TAG = "ES_SESSION_DIAG"

    private const val API_BASE_URL =
        "https://emergency-safety.com/api"

    private val refreshLock = Any()

    private data class HttpResult(
        val statusCode: Int,
        val json: JSONObject
    )

    // Credentials are kept in memory and never included in diagnostic output.
    internal class MatrixSessionCredentials(
        val userId: String,
        val deviceId: String,
        val accessToken: String,
        val refreshToken: String?,
        val expiresInMs: Long?
    )

    internal data class MatrixPeer(val userId: String, val deviceId: String, val publicKey: String? = null)

    fun getMatrixPeer(context: Context, connectionId: String): ConnectionApiResult<MatrixPeer> {
        if (!Regex("^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}$").matches(connectionId)) {
            return ConnectionApiResult(false, "Geçersiz bağlantı.")
        }
        val session = SecureSessionStore.getSessionId(context.applicationContext)
            ?: return ConnectionApiResult(false, "Oturum gerekli.")
        val response = request(context, "/matrix/peer/$connectionId", "GET")
        if (SecureSessionStore.getSessionId(context.applicationContext) != session) {
            return ConnectionApiResult(false, "Oturum değişti.")
        }
        if (!response.optBoolean("success", false)) {
            return ConnectionApiResult(false, "Şifreli iletişim için kişi hazır değil.")
        }
        val peer = response.optJSONObject("peer")
            ?: return ConnectionApiResult(false, "Kişi bilgisi eksik.")
        val userId = peer.optString("userId")
        val deviceId = peer.optString("deviceId")
        if (!Regex("^@es[a-f0-9]{32}:emergency-safety[.]com$").matches(userId) ||
            !Regex("^ES[a-f0-9]{24}$").matches(deviceId)) {
            return ConnectionApiResult(false, "Geçersiz Matrix kimliği.")
        }
        val publicKey = (peer.opt("publicKey") as? String)
            ?.takeIf { Regex("^[A-Za-z0-9+/]{43}$").matches(it) }
        return ConnectionApiResult(true, "Kişi eşleştirildi.", MatrixPeer(userId, deviceId, publicKey))
    }

    internal data class MatrixRoomMapping(val roomId: String?)

    fun getMatrixRoom(context: Context, connectionId: String): ConnectionApiResult<MatrixRoomMapping> =
        matrixRoomRequest(context, connectionId, null)

    fun registerMatrixRoom(context: Context, connectionId: String, roomId: String): ConnectionApiResult<MatrixRoomMapping> =
        matrixRoomRequest(context, connectionId, roomId)

    private fun matrixRoomRequest(context: Context, connectionId: String, roomId: String?): ConnectionApiResult<MatrixRoomMapping> {
        fun validRoom(id: String): Boolean = id.length in 2..255 && id.startsWith("!") && id.none { it.isWhitespace() || it.isISOControl() }
        if (!Regex("^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}$").matches(connectionId) ||
            (roomId != null && !validRoom(roomId))) {
            return ConnectionApiResult(false, "Geçersiz sohbet kimliği.")
        }
        val app = context.applicationContext
        val session = SecureSessionStore.getSessionId(app)
            ?: return ConnectionApiResult(false, "Oturum gerekli.")
        val response = request(app, "/matrix/room/$connectionId",
            if (roomId == null) "GET" else "POST",
            roomId?.let { JSONObject().put("roomId", it) })
        if (SecureSessionStore.getSessionId(app) != session || !response.optBoolean("success", false)) {
            return ConnectionApiResult(false, "Güvenli sohbet kaydı alınamadı.")
        }
        if (!response.has("roomId")) return ConnectionApiResult(false, "Sohbet yanıtı eksik.")
        val mapped = if (response.isNull("roomId")) null else response.optString("roomId")
        if ((mapped != null && !validRoom(mapped)) || (roomId != null && mapped == null)) {
            return ConnectionApiResult(false, "Geçersiz sohbet yanıtı.")
        }
        return ConnectionApiResult(true, "Sohbet kaydı alındı.", MatrixRoomMapping(mapped))
    }

    fun wakeMatrixPeer(context: Context, connectionId: String, deviceId: String, roomId: String,
        eventId: String, callAlert: CallSignal?, observedAt: Long) {
        val body = JSONObject().put("deviceId", deviceId).put("roomId", roomId).put("eventId", eventId)
        if (callAlert != null) {
            body.put("callId", callAlert.id).put("callKind", callAlert.kind).put("callObservedAt", observedAt)
        }
        request(context, "/matrix/wake/$connectionId", "POST", body)
    }

    fun sendMatrixTestReport(context: Context, body: JSONObject): Boolean =
        request(context, "/matrix/test-report", "POST", body).optBoolean("success", false)

    fun confirmMatrixSessionDelivery(
        context: Context,
        deviceId: String,
        publicKey: String? = null
    ): Boolean {
        if (!Regex("^ES[a-f0-9]{24}$").matches(deviceId)) return false
        val response = request(
            context = context,
            path = "/matrix/session/confirm",
            method = "POST",
            body = JSONObject().put("deviceId", deviceId).apply {
                if (publicKey != null) put("publicKey", publicKey)
            }
        )
        return response.optBoolean("success", false)
    }

    fun requestMatrixSession(context: Context): ConnectionApiResult<MatrixSessionCredentials> {
        val response = request(context, "/matrix/session", "POST", JSONObject())
        if (!response.optBoolean("success", false)) {
            return ConnectionApiResult(false, "Matrix oturumu şu anda alınamadı.")
        }
        val matrix = response.optJSONObject("matrix")
            ?: return ConnectionApiResult(false, "Matrix oturum yanıtı eksik.")
        val userId = matrix.optString("userId", "")
        val deviceId = matrix.optString("deviceId", "")
        val token = matrix.optString("accessToken", "")
        if (matrix.optString("homeserver") != "https://emergency-safety.com" ||
            !Regex("^@es[a-f0-9]{32}:emergency-safety[.]com$").matches(userId) ||
            !Regex("^ES[a-f0-9]{24}$").matches(deviceId) ||
            token.isBlank()) {
            return ConnectionApiResult(false, "Matrix oturum yanıtı geçersiz.")
        }
        val refresh = if (matrix.isNull("refreshToken")) null
            else matrix.optString("refreshToken", "").takeIf { it.isNotBlank() }
        val expires = matrix.optLong("expiresInMs", -1L).takeIf { it > 0 }
        return ConnectionApiResult(true, "Matrix oturumu alındı.",
            MatrixSessionCredentials(userId, deviceId, token, refresh, expires))
    }

    fun sendRequest(
        context: Context,
        email: String
    ): ConnectionApiResult<ConnectionApiItem> {

        val body = JSONObject().put(
            "email",
            email.trim().lowercase()
        )

        val response = request(
            context = context,
            path = "/connections/request",
            method = "POST",
            body = body
        )

        if (!response.optBoolean("success", false)) {
            return failure(response)
        }

        val connection = response.optJSONObject("connection")
            ?: return ConnectionApiResult(
                false,
                "Sunucu bağlantı bilgilerini döndürmedi."
            )

        val item = ConnectionApiItem(
            id = connection.optString("id", ""),
            email = response.optString("recipientEmail", ""),
            createdAt = connection.optString("created_at", "")
        )

        return ConnectionApiResult(
            success = true,
            message = response.optString(
                "message",
                "Bağlantı isteği gönderildi."
            ),
            data = item
        )
    }

    fun getRequests(
        context: Context
    ): ConnectionApiResult<List<ConnectionApiItem>> {

        val response = request(
            context = context,
            path = "/connections/requests",
            method = "GET"
        )

        if (!response.optBoolean("success", false)) {
            return failure(response)
        }

        val array = response.optJSONArray("requests")
            ?: JSONArray()

        val items = mutableListOf<ConnectionApiItem>()

        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            items.add(parseItem(item, "email"))
        }

        return ConnectionApiResult(
            success = true,
            message = response.optString(
                "message",
                "İstekler alındı."
            ),
            data = items
        )
    }

    fun getConnections(
        context: Context
    ): ConnectionApiResult<List<ConnectionApiItem>> {

        val response = request(
            context = context,
            path = "/connections",
            method = "GET"
        )

        if (!response.optBoolean("success", false)) {
            return failure(response)
        }

        val array = response.optJSONArray("connections")
            ?: JSONArray()

        val items = mutableListOf<ConnectionApiItem>()

        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            items.add(parseItem(item, "email"))
        }

        // Bildirimler yalnizca baglanti kimligi tasidiginda da
        // gonderenin kayitli adini bulabilmek icin yerel esleme tut.
        val cache = context.getSharedPreferences(
            "EmergencySafetyConnectionEmails",
            Context.MODE_PRIVATE
        )
        val editor = cache.edit().clear()
        items.forEach { connection ->
            if (connection.id.isNotBlank() && connection.email.isNotBlank()) {
                editor.putString(connection.id, connection.email)
                editor.putString("user:" + connection.id, connection.contactUserId)
            }
        }
        editor.apply()

        return ConnectionApiResult(
            success = true,
            message = response.optString(
                "message",
                "Bağlantılar alındı."
            ),
            data = items
        )
    }

    fun getContactNames(
        context: Context
    ): ConnectionApiResult<List<ContactNameApiItem>> {

        val response = request(
            context = context,
            path = "/contact-names",
            method = "GET"
        )

        if (!response.optBoolean("success", false)) {
            return failure(response)
        }

        val array = response.optJSONArray("contacts")
            ?: JSONArray()

        val items = mutableListOf<ContactNameApiItem>()

        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val contactUserId = item.optString("contactUserId", "")
            val email = item.optString("email", "")
            if (contactUserId.isBlank() || email.isBlank()) continue

            items.add(
                ContactNameApiItem(
                    contactUserId = contactUserId,
                    email = email,
                    displayName = if (item.isNull("displayName")) null
                        else item.optString("displayName", ""),
                    updatedAt = if (item.isNull("updatedAt")) null
                        else item.optString("updatedAt", "")
                )
            )
        }

        return ConnectionApiResult(
            success = true,
            message = "Kişi isimleri alındı.",
            data = items
        )
    }

    /**
     * Sunucuda kayitli kisi adini olusturur veya gunceller.
     * Yalnizca onayli baglantilar icin gecerlidir.
     */
    fun updateContactName(
        context: Context,
        contactUserId: String,
        displayName: String
    ): ConnectionApiResult<Boolean> {
        val id = contactUserId.trim()
        if (!isValidContactUserId(id)) {
            return ConnectionApiResult(false, "Gecersiz kisi kimligi.")
        }

        val name = displayName.trim()
        if (
            name.isBlank() ||
            name.codePointCount(0, name.length) > 100 ||
            name.any { it.code < 32 || it.code == 127 }
        ) {
            return ConnectionApiResult(
                false,
                "Isim 1-100 karakter arasinda olmali."
            )
        }

        val response = request(
            context = context,
            path = "/contact-names/$id",
            method = "PUT",
            body = JSONObject().put("displayName", name)
        )

        if (!response.optBoolean("success", false)) {
            return failure(response)
        }

        return ConnectionApiResult(true, "Kisi adi guncellendi.", true)
    }

    /**
     * Sunucudaki kisiye ozel adi siler.
     * Baglantinin kendisini silmez.
     */
    fun deleteContactName(
        context: Context,
        contactUserId: String
    ): ConnectionApiResult<Boolean> {
        val id = contactUserId.trim()
        if (!isValidContactUserId(id)) {
            return ConnectionApiResult(false, "Gecersiz kisi kimligi.")
        }

        val response = request(
            context = context,
            path = "/contact-names/$id",
            method = "DELETE"
        )

        if (!response.optBoolean("success", false)) {
            return failure(response)
        }

        return ConnectionApiResult(true, "Kisi adi silindi.", true)
    }

    private fun isValidContactUserId(id: String): Boolean =
        Regex(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"
        ).matches(id)

    fun respond(
        context: Context,
        connectionId: String,
        action: String
    ): ConnectionApiResult<Boolean> {

        if (action !in listOf("accept", "reject", "block")) {
            return ConnectionApiResult(
                false,
                "Geçersiz işlem."
            )
        }

        val body = JSONObject().put("action", action)

        val response = request(
            context = context,
            path = "/connections/$connectionId/respond",
            method = "POST",
            body = body
        )

        return ConnectionApiResult(
            success = response.optBoolean("success", false),
            message = response.optString(
                "message",
                "İşlem tamamlanamadı."
            ),
            data = response.optBoolean("success", false)
        )
    }

    fun removeConnection(
        context: Context,
        connectionId: String
    ): ConnectionApiResult<Boolean> {

        val response = request(
            context = context,
            path = "/connections/$connectionId",
            method = "DELETE"
        )

        return ConnectionApiResult(
            success = response.optBoolean("success", false),
            message = response.optString(
                "message",
                "Bağlantı kaldırılamadı."
            ),
            data = response.optBoolean("success", false)
        )
    }

    fun sendMessage(
        context: Context,
        connectionId: String,
        message: String,
        messageType: String = "text"
    ): ConnectionApiResult<MessageApiItem> {

        if (connectionId.isBlank()) {
            return ConnectionApiResult(
                false,
                "Bağlantı bilgisi bulunamadı."
            )
        }

        val cleanMessage = message.trim()

        if (cleanMessage.isEmpty() || cleanMessage.length > 4000) {
            return ConnectionApiResult(
                false,
                "Mesaj 1-4000 karakter arasında olmalı."
            )
        }

        if (messageType !in listOf("text", "emergency", "location")) {
            return ConnectionApiResult(
                false,
                "Geçersiz mesaj türü."
            )
        }

        val body = JSONObject()
            .put("connectionId", connectionId)
            .put("body", cleanMessage)
            .put("messageType", messageType)

        val response = request(
            context = context,
            path = "/messages",
            method = "POST",
            body = body
        )

        if (!response.optBoolean("success", false)) {
            return failure(response)
        }

        val messageObject = response.optJSONObject("message")
            ?: return ConnectionApiResult(
                false,
                "Sunucu mesaj bilgilerini döndürmedi."
            )

        val item = parseMessage(
            item = messageObject,
            recipientUsername = messageObject.optString(
                "recipientUsername",
                ""
            ),
            connectionId = connectionId,
            isOutgoing = true
        )

        return ConnectionApiResult(
            success = true,
            message = "Mesaj gönderildi.",
            data = item
        )
    }

    fun getInbox(
        context: Context,
        limit: Int = 50
    ): ConnectionApiResult<List<MessageApiItem>> {

        val safeLimit = limit.coerceIn(1, 50)

        val response = request(
            context = context,
            path = "/messages/inbox?limit=$safeLimit",
            method = "GET"
        )

        if (!response.optBoolean("success", false)) {
            return failure(response)
        }

        val array = response.optJSONArray("messages")
            ?: JSONArray()

        val items = mutableListOf<MessageApiItem>()

        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue

            items.add(
                parseMessage(
                    item = item,
                    recipientUsername = item.optString(
                        "recipientUsername",
                        ""
                    ),
                    connectionId = item.optString(
                        "connectionId",
                        ""
                    ),
                    isOutgoing = item.optBoolean(
                        "isOutgoing",
                        false
                    )
                )
            )
        }

        return ConnectionApiResult(
            success = true,
            message = response.optString(
                "message",
                "Mesajlar alındı."
            ),
            data = items
        )
    }

    fun getMessageSummary(
        context: Context
    ): ConnectionApiResult<MessageSummaryApiItem> {

        val response = request(
            context = context,
            path = "/messages/summary",
            method = "GET"
        )

        if (!response.optBoolean("success", false)) {
            return failure(response)
        }

        val unreadArray = response.optJSONArray("unreadByConnection")
            ?: JSONArray()

        val unreadByConnection = mutableListOf<UnreadConnectionCount>()

        for (index in 0 until unreadArray.length()) {
            val item = unreadArray.optJSONObject(index) ?: continue

            unreadByConnection.add(
                UnreadConnectionCount(
                    connectionId = item.optString("connectionId", ""),
                    count = item.optInt("count", 0).coerceAtLeast(0)
                )
            )
        }

        val summary = MessageSummaryApiItem(
            unreadTotal = response.optInt(
                "unreadTotal",
                0
            ).coerceAtLeast(0),
            unreadByConnection = unreadByConnection,
            pendingInvitations = response.optInt(
                "pendingInvitations",
                0
            ).coerceAtLeast(0)
        )

        return ConnectionApiResult(
            success = true,
            message = "Mesaj ve davet sayıları alındı.",
            data = summary
        )
    }

    fun markMessageRead(
        context: Context,
        messageId: String
    ): ConnectionApiResult<Boolean> {

        if (messageId.isBlank()) {
            return ConnectionApiResult(
                false,
                "Mesaj kimliği bulunamadı."
            )
        }

        val response = request(
            context = context,
            path = "/messages/$messageId/read",
            method = "PATCH"
        )

        return ConnectionApiResult(
            success = response.optBoolean("success", false),
            message = response.optString(
                "message",
                "Okundu bilgisi güncellenemedi."
            ),
            data = response.optBoolean("success", false)
        )
    }

    fun markMessageDelivered(
        context: Context,
        messageId: String
    ): ConnectionApiResult<Boolean> {

        val cleanMessageId = messageId.trim()

        if (cleanMessageId.isEmpty()) {
            return ConnectionApiResult(
                false,
                "Mesaj kimliği bulunamadı."
            )
        }

        val response = request(
            context = context,
            path = "/messages/$cleanMessageId/delivered",
            method = "PATCH"
        )

        val success = response.optBoolean("success", false)

        return ConnectionApiResult(
            success = success,
            message = if (success) {
                "Teslim bilgisi güncellendi."
            } else {
                response.optString(
                    "message",
                    "Teslim bilgisi güncellenemedi."
                )
            },
            data = success
        )
    }

    // CANLI ACIL DURUM KONUM API
    fun startEmergencyLocation(
        context: Context,
        connectionIds: List<String>
    ): ConnectionApiResult<String> {
        if (connectionIds.isEmpty()) {
            return ConnectionApiResult(false, "Acil durum alicisi secilmedi.")
        }

        val recipients = JSONArray()
        connectionIds.distinct().forEach { recipients.put(it) }

        val response = request(
            context = context,
            path = "/emergency-location/start",
            method = "POST",
            body = JSONObject().put("connectionIds", recipients)
        )

        if (!response.optBoolean("success", false)) return failure(response)

        val sessionId = response.optString("sessionId", "")
        if (sessionId.isBlank()) {
            return ConnectionApiResult(false, "Konum oturumu kimligi eksik.")
        }
        return ConnectionApiResult(true, "Konum paylasimi baslatildi.", sessionId)
    }

    fun updateEmergencyLocation(
        context: Context,
        sessionId: String,
        latitude: Double,
        longitude: Double,
        accuracy: Float
    ): ConnectionApiResult<Boolean> {
        val body = JSONObject()
            .put("latitude", latitude)
            .put("longitude", longitude)
            .put("accuracy", accuracy.toDouble().coerceAtLeast(0.0))

        val response = request(
            context = context,
            path = "/emergency-location/$sessionId/update",
            method = "POST",
            body = body
        )
        return ConnectionApiResult(
            response.optBoolean("success", false),
            response.optString("message", "Konum guncellenemedi."),
            response.optBoolean("success", false)
        )
    }

    fun stopEmergencyLocation(
        context: Context,
        sessionId: String
    ): ConnectionApiResult<Boolean> {
        val response = request(
            context = context,
            path = "/emergency-location/$sessionId/stop",
            method = "POST"
        )
        return ConnectionApiResult(
            response.optBoolean("success", false),
            response.optString("message", "Konum paylasimi durdurulamadi."),
            response.optBoolean("success", false)
        )
    }

    fun createEmergencyLocationShare(context: Context, sessionId: String): ConnectionApiResult<String> {
        val result = request(context, "/emergency-location/$sessionId/share", "POST", JSONObject())
        if (!result.optBoolean("success")) return failure(result)

        val url = result.optString("url")
        val expected = Regex(Regex.escape("$API_BASE_URL/emergency-location/share#") + "[A-Za-z0-9_-]{43}")
        if (!expected.matches(url)) {
            return ConnectionApiResult(false, "Geçerli bir canlı konum bağlantısı alınamadı.")
        }
        return ConnectionApiResult(true, "Canlı konum bağlantısı hazır.", url)
    }

    fun revokeEmergencyLocationShares(context: Context, sessionId: String): ConnectionApiResult<Int> {
        val result = request(context, "/emergency-location/$sessionId/share", "DELETE")
        if (!result.optBoolean("success")) return failure(result)
        return ConnectionApiResult(true, "Canlı konum bağlantıları iptal edildi.", result.optInt("revoked"))
    }

    fun getEmergencyLocation(
        context: Context,
        sessionId: String
    ): ConnectionApiResult<JSONObject> {
        val response = request(
            context = context,
            path = "/emergency-location/$sessionId",
            method = "GET"
        )
        if (!response.optBoolean("success", false)) return failure(response)
        val session = response.optJSONObject("session")
            ?: response.optJSONObject("location")
            ?: response.optJSONObject("data")
            ?: response.takeIf {
                it.has("latitude") || it.has("longitude")
            }
            ?: return ConnectionApiResult(false, "Konum verisi bulunamadi.")
        return ConnectionApiResult(true, "Konum alindi.", session)
    }

    // FIREBASE BILDIRIM TOKENINI SUNUCUYA KAYDET
    fun registerFcmToken(
        context: Context,
        token: String
    ): ConnectionApiResult<Boolean> {

        val cleanToken = token.trim()

        if (cleanToken.isEmpty() || cleanToken.length > 4096) {
            return ConnectionApiResult(
                false,
                "Geçersiz bildirim tokenı."
            )
        }

        val body = JSONObject().put(
            "token",
            cleanToken
        )

        val response = request(
            context = context,
            path = "/notifications/register-token",
            method = "POST",
            body = body
        )

        return ConnectionApiResult(
            success = response.optBoolean("success", false),
            message = response.optString(
                "message",
                "Bildirim kaydedilemedi."
            ),
            data = response.optBoolean("success", false)
        )
    }

    private fun parseMessage(
        item: JSONObject,
        recipientUsername: String,
        connectionId: String = "",
        isOutgoing: Boolean = false
    ): MessageApiItem {

        return MessageApiItem(
            id = item.optString("id", ""),
            senderUsername = item.optString("senderUsername", ""),
            recipientUsername = recipientUsername,
            body = item.optString("body", ""),
            messageType = item.optString("messageType", "text"),
            createdAt = item.optString("createdAt", ""),
            deliveredAt = nullableString(item, "deliveredAt"),
            readAt = nullableString(item, "readAt"),
            connectionId = connectionId,
            isOutgoing = isOutgoing
        )
    }

    private fun nullableString(
        item: JSONObject,
        key: String
    ): String? {
        return if (item.isNull(key)) {
            null
        } else {
            item.optString(key, "").takeIf { it.isNotBlank() }
        }
    }

    private fun parseItem(
        item: JSONObject,
        emailField: String
    ): ConnectionApiItem {

        return ConnectionApiItem(
            id = item.optString("id", ""),
            email = item.optString(emailField, ""),
            createdAt = item.optString("createdAt", ""),
            contactUserId = item.optString("contactUserId", "")
        )
    }

    fun deletionChallenge(context: Context): JSONObject =
        request(context, "/auth/account/deletion-challenge", "POST", JSONObject())

    fun deleteAccount(context: Context, googleIdToken: String): JSONObject =
        request(context, "/auth/account/delete", "POST", JSONObject().put("idToken", googleIdToken))

    private fun request(
        context: Context,
        path: String,
        method: String,
        body: JSONObject? = null
    ): JSONObject {

        val appContext = context.applicationContext

        val session = SecureSessionStore.getSessionId(appContext)
            ?: return errorResponse("Yeniden giriş yapman gerekiyor.")
        var token = try {
            SecureSessionStore.getAccessToken(appContext)
        } catch (_: Exception) {
            null
        }

        if (token.isNullOrBlank()) {
            Log.w(TAG, "İstek öncesi access token boş; yenileme deneniyor.")
            token = refreshAccessToken(
                appContext,
                "",
                session
            )
        }

        if (token.isNullOrBlank()) {
            return errorResponse(
                "Oturum yenilenemedi. Yeniden giriş yapman gerekebilir."
            )
        }

        if (SecureSessionStore.getSessionId(appContext) != session) return errorResponse("Oturum değişti.")
        val firstAttempt = executeAuthorizedRequest(
            path = path,
            method = method,
            body = body,
            accessToken = token
        )

        if (SecureSessionStore.getSessionId(appContext) != session) return errorResponse("Oturum değişti.")
        if (firstAttempt.statusCode != 401) {
            return firstAttempt.json
        }

        Log.w(TAG, "Korumalı istek HTTP 401 döndürdü; token yenileme deneniyor.")

        val newToken = refreshAccessToken(
            appContext,
            token,
            session
        )

        if (newToken.isNullOrBlank()) {
            Log.e(TAG, "Token yenileme başarısız; korumalı istek tekrarlanmadı.")
            return errorResponse(
                "Oturum süresi doldu. Oturum yenilenemedi."
            )
        }

        Log.i(TAG, "Token yenilendi; korumalı istek bir kez tekrarlanıyor.")

        if (SecureSessionStore.getSessionId(appContext) != session) return errorResponse("Oturum değişti.")
        val secondAttempt = executeAuthorizedRequest(
            path = path,
            method = method,
            body = body,
            accessToken = newToken
        )

        return if (SecureSessionStore.getSessionId(appContext) == session) secondAttempt.json
        else errorResponse("Oturum değişti.")
    }

    private fun refreshAccessToken(
        context: Context,
        rejectedAccessToken: String,
        expectedSession: String
    ): String? {

        synchronized(refreshLock) {

            try {
                if (SecureSessionStore.getSessionId(context) != expectedSession) return null
                val currentAccessToken =
                    SecureSessionStore.getAccessToken(context)

                if (
                    !currentAccessToken.isNullOrBlank() &&
                    currentAccessToken != rejectedAccessToken
                ) {
                    return currentAccessToken
                }

                val refreshToken =
                    SecureSessionStore.getRefreshToken(context)

                if (SecureSessionStore.getSessionId(context) != expectedSession) return null
                if (refreshToken.isNullOrBlank()) {
                    Log.e(TAG, "Refresh token cihazda bulunamadı veya çözülemedi.")
                    return null
                }

                Log.i(TAG, "Refresh token mevcut; /auth/session/refresh çağrılıyor.")

                val body = JSONObject().put(
                    "refreshToken",
                    refreshToken
                )

                val result = executePublicRequest(
                    path = "/auth/session/refresh",
                    method = "POST",
                    body = body
                )

                if (
                    result.statusCode !in 200..299 ||
                    !result.json.optBoolean("success", false)
                ) {
                    Log.e(
                        TAG,
                        "Refresh yanıtı başarısız. HTTP=" + result.statusCode +
                            ", success=" + result.json.optBoolean("success", false) +
                            ", message=" + result.json.optString("message", "yok")
                    )
                    return null
                }

                val newAccessToken =
                    result.json.optString("accessToken", "")

                val newRefreshToken =
                    result.json.optString("refreshToken", "")

                if (
                    newAccessToken.isBlank() ||
                    newRefreshToken.isBlank()
                ) {
                    Log.e(
                        TAG,
                        "Refresh yanıtında token alanlarından biri eksik. access=" +
                            newAccessToken.isNotBlank() +
                            ", refresh=" + newRefreshToken.isNotBlank()
                    )
                    return null
                }

                if (!SecureSessionStore.updateTokens(
                    context,
                    newAccessToken,
                    newRefreshToken,
                    expectedSession
                )) return null

                Log.i(TAG, "Yeni tokenlar güvenli alana kaydedildi.")

                return newAccessToken

            } catch (error: Exception) {
                Log.e(
                    TAG,
                    "Refresh sırasında Android tarafında hata: " +
                        error.javaClass.simpleName + ": " +
                        (error.localizedMessage ?: "mesaj yok")
                )
                return null
            }
        }
    }

    private fun executeAuthorizedRequest(
        path: String,
        method: String,
        body: JSONObject?,
        accessToken: String
    ): HttpResult {

        return executeHttpRequest(
            path = path,
            method = method,
            body = body,
            accessToken = accessToken
        )
    }

    private fun executePublicRequest(
        path: String,
        method: String,
        body: JSONObject?
    ): HttpResult {

        return executeHttpRequest(
            path = path,
            method = method,
            body = body,
            accessToken = null
        )
    }

    private fun executeHttpRequest(
        path: String,
        method: String,
        body: JSONObject?,
        accessToken: String?
    ): HttpResult {

        var connection: HttpURLConnection? = null

        return try {
            connection = (
                URL(API_BASE_URL + path).openConnection()
                    as HttpURLConnection
                ).apply {

                requestMethod = method
                connectTimeout = 15000
                readTimeout = 15000

                setRequestProperty(
                    "Accept",
                    "application/json"
                )

                setRequestProperty(
                    "Cache-Control",
                    "no-store"
                )

                if (!accessToken.isNullOrBlank()) {
                    setRequestProperty(
                        "Authorization",
                        "Bearer $accessToken"
                    )
                }

                if (body != null) {
                    doOutput = true

                    setRequestProperty(
                        "Content-Type",
                        "application/json; charset=utf-8"
                    )
                }
            }

            if (body != null) {
                connection.outputStream.use { output ->
                    output.write(
                        body.toString().toByteArray(
                            StandardCharsets.UTF_8
                        )
                    )
                }
            }

            val status = connection.responseCode

            val stream = if (status in 200..299) {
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

            val json = if (responseText.isNotBlank()) {
                JSONObject(responseText)
            } else {
                JSONObject()
            }

            if (status !in 200..299) {
                json.put("success", false)

                if (json.optString("message").isBlank()) {
                    json.put(
                        "message",
                        "Sunucu isteği reddetti. HTTP $status"
                    )
                }
            }

            HttpResult(
                statusCode = status,
                json = json
            )

        } catch (error: Exception) {

            HttpResult(
                statusCode = -1,
                json = errorResponse(
                    error.localizedMessage
                        ?: "Sunucu bağlantısı kurulamadı."
                )
            )

        } finally {
            connection?.disconnect()
        }
    }

    private fun errorResponse(
        message: String
    ): JSONObject {

        return JSONObject()
            .put("success", false)
            .put("message", message)
    }

    private fun <T> failure(
        response: JSONObject
    ): ConnectionApiResult<T> {

        return ConnectionApiResult(
            success = false,
            message = response.optString(
                "message",
                "İşlem tamamlanamadı."
            )
        )
    }
}
