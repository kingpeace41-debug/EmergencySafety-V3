package com.example.emergencysafety

import android.content.Context
import de.connect2x.trixnity.client.media
import de.connect2x.trixnity.client.room.message.MessageBuilder
import de.connect2x.trixnity.core.model.events.m.room.EncryptedFile
import de.connect2x.trixnity.core.model.events.m.room.ImageInfo
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.collect
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.key
import de.connect2x.trixnity.client.key.KeyTrustService
import de.connect2x.trixnity.client.store.KeyStore
import de.connect2x.trixnity.core.model.keys.Key.Ed25519Key
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.client.room.message.text
import de.connect2x.trixnity.core.ClientEventEmitter.Priority
import de.connect2x.trixnity.core.subscribeAsFlow
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.InitialStateEvent
import de.connect2x.trixnity.core.model.events.m.room.EncryptedMessageEventContent.MegolmEncryptedMessageEventContent
import de.connect2x.trixnity.core.model.events.m.room.EncryptionEventContent
import de.connect2x.trixnity.core.model.events.m.room.HistoryVisibilityEventContent
import de.connect2x.trixnity.core.model.events.m.room.MemberEventContent
import de.connect2x.trixnity.core.model.events.m.room.Membership
import de.connect2x.trixnity.crypto.key.DeviceTrustLevel
import de.connect2x.trixnity.client.store.TimelineEvent
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

// Pilot only. The caller maintains Matrix sync.
// Never falls back to the legacy plaintext transport.
internal object MatrixChatManager {
    private val lock = Mutex()
    private val notifications = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    internal data class ChatRoom(val roomId: RoomId, val peer: ConnectionApi.MatrixPeer)

    private data class RecentMapping(
        val session: String,
        val connection: String,
        val room: ChatRoom,
        val expiresAt: Long
    )

    private val mappingLock = Mutex()
    private var recentMapping: RecentMapping? = null

    // Used by receipts, typing and the event observer. Message sends resolve their recipient afresh.
    private suspend fun signalRoom(app: Context, session: String, connectionId: String): ChatRoom =
        mappingLock.withLock {
            checkSession(app, session)
            val cached = recentMapping
            if (cached != null && cached.session == session && cached.connection == connectionId &&
                android.os.SystemClock.elapsedRealtime() < cached.expiresAt) {
                return@withLock cached.room
            }
            recentMapping = null
            val currentPeer = peer(app, connectionId)
            val id = requireNotNull(ConnectionApi.getMatrixRoom(app, connectionId).data?.roomId) { "ROOM_MAPPING_UNAVAILABLE" }
            checkSession(app, session)
            val room = ChatRoom(RoomId(id), currentPeer)
            recentMapping = RecentMapping(session, connectionId, room, android.os.SystemClock.elapsedRealtime() + 8_000L)
            room
        }

    private fun checkSession(app: Context, session: String) {
        check(SecureSessionStore.getSessionId(app) == session) { "SESSION_CHANGED" }
    }

    private fun peer(app: Context, connectionId: String): ConnectionApi.MatrixPeer =
        requireNotNull(ConnectionApi.getMatrixPeer(app, connectionId).data) { "PEER_UNAVAILABLE" }

    private suspend fun checkTrust(
        app: Context,
        session: String,
        connectionId: String,
        client: MatrixClient,
        expected: ConnectionApi.MatrixPeer
    ) {
        checkSession(app, session)
        val user = UserId(expected.userId)
        check(client.userId != user) { "INVALID_PEER" }
        val key = requireNotNull(expected.publicKey) { "PEER_KEY_PENDING" }
        val level = client.key.getTrustLevel(user, expected.deviceId).first()
        val verified = when (level) {
            is DeviceTrustLevel.Valid -> level.verified
            is DeviceTrustLevel.CrossSigned -> level.verified
            else -> error("PEER_NOT_VERIFIED")
        }
        val signingKey = peerSigningKey(client, expected)
        check(signingKey.value.value == key) { "PEER_CHANGED" }
        if (verified) {
            checkSession(app, session)
            return
        }

        // A confirmed connection and its active device binding authorize new device keys.
        // Recheck the directory before granting trust to avoid enrolling a stale lookup.
        withContext(Dispatchers.IO) {
            checkSession(app, session)
            check(peer(app, connectionId) == expected) { "PEER_MAPPING_CHANGED" }
            checkSession(app, session)
        }
        client.di.get<KeyTrustService>().trustAndSignKeys(setOf(signingKey), user)
        val confirmed = client.key.getTrustLevel(user, expected.deviceId).first()
        check(when (confirmed) {
            is DeviceTrustLevel.Valid -> confirmed.verified
            is DeviceTrustLevel.CrossSigned -> confirmed.verified
            else -> false
        }) { "PEER_NOT_VERIFIED" }
        checkSession(app, session)
    }

    internal suspend fun peerSigningKey(client: MatrixClient, peer: ConnectionApi.MatrixPeer): Ed25519Key {
        val user = UserId(peer.userId)
        val record = client.di.get<KeyStore>().getDeviceKeys(user).first()
            ?.get(peer.deviceId)?.value?.signed
        check(record != null && record.userId == user && record.deviceId == peer.deviceId) {
            "PEER_NOT_VERIFIED"
        }
        return requireNotNull(record.keys.filterIsInstance<Ed25519Key>()
            .singleOrNull { it.id == peer.deviceId }) { "PEER_NOT_VERIFIED" }
    }

    // Called only after the user compares the numbers and the SAS exchange completes.
    suspend fun saveVerifiedPeer(
        context: Context,
        session: String,
        connectionId: String,
        client: MatrixClient,
        expected: ConnectionApi.MatrixPeer,
        comparedKey: Ed25519Key
    ) = withContext(Dispatchers.IO) {
        withTimeout(15_000L) {
            lock.withLock {
                val app = context.applicationContext
                checkSession(app, session)
                check(client.userId.toString() != expected.userId) { "INVALID_PEER" }
                check(peer(app, connectionId) == expected) { "PEER_CHANGED" }
                check(peerSigningKey(client, expected) == comparedKey) { "PEER_CHANGED" }
                if (expected.publicKey != null) {
                    check(expected.publicKey == comparedKey.value.value) { "PEER_CHANGED" }
                }
                val trust = client.key.getTrustLevel(UserId(expected.userId), expected.deviceId).first()
                check(when (trust) {
                    is DeviceTrustLevel.Valid -> trust.verified
                    is DeviceTrustLevel.CrossSigned -> trust.verified
                    else -> false
                }) { "PEER_NOT_VERIFIED" }
                checkSession(app, session)
                val pins = app.getSharedPreferences("matrix_peer_signing_keys", Context.MODE_PRIVATE)
                val pinId = "${client.userId}|${expected.userId}"
                if (expected.publicKey != null) {
                    val binding = "${expected.deviceId}|${comparedKey.value.value}"
                    check(pins.edit().putString(pinId, binding).commit()) { "PEER_PIN_WRITE_FAILED" }
                } else {
                    // A previously pinned contact must publish the replacement signing key.
                    check(!pins.contains(pinId)) { "PEER_KEY_PENDING" }
                }
                mappingLock.withLock {
                    if (recentMapping?.session == session && recentMapping?.connection == connectionId) {
                        recentMapping = null
                    }
                }
            }
        }
    }

    private suspend fun checkRoom(
        client: MatrixClient, id: RoomId, peer: ConnectionApi.MatrixPeer,
        joined: Boolean, allowPeerInvite: Boolean = false
    ): Membership {
        val room = requireNotNull(client.room.getById(id).first()) { "ROOM_SYNC_PENDING" }
        check(room.encrypted) { "ROOM_NOT_ENCRYPTED" }
        check(room.membership == Membership.JOIN || (!joined && room.membership == Membership.INVITE)) { "ROOM_MEMBERSHIP_INVALID" }
        val members = client.room.getAllState(id, MemberEventContent::class).first()
        val active = members.mapNotNull { (key, flow) ->
            val membership = flow.first()?.content?.membership
            if (membership == Membership.JOIN || membership == Membership.INVITE) key else null
        }.toSet()
        val expected = setOf(client.userId.toString(), peer.userId)
        check(active.all { it in expected }) { "ROOM_MEMBERS_MISMATCH" }
        check(active == expected) { "ROOM_MEMBERS_PENDING" }
        val peerMembership = requireNotNull(members[peer.userId]?.first()?.content?.membership) {
            "ROOM_MEMBERS_PENDING"
        }
        if (joined && !allowPeerInvite) check(peerMembership == Membership.JOIN) { "PEER_NOT_JOINED" }
        return peerMembership
    }

    private val invitedHistory = HistoryVisibilityEventContent(
        HistoryVisibilityEventContent.HistoryVisibility.INVITED
    )

    private suspend fun allowInvitedHistory(client: MatrixClient, id: RoomId) {
        withTimeout(12_000L) {
            val state = client.room.getState(id, HistoryVisibilityEventContent::class)
            if (state.first()?.content?.historyVisibility != invitedHistory.historyVisibility) {
                client.api.room.sendStateEvent(id, invitedHistory).getOrThrow()
                state.first { it?.content?.historyVisibility == invitedHistory.historyVisibility }
            }
        }
    }

    suspend fun prepare(context: Context, connectionId: String): ChatRoom = withContext(Dispatchers.IO) {
        withTimeout(60000L) {
            lock.withLock {
                val app = context.applicationContext
                val session = requireNotNull(SecureSessionStore.getSessionId(app))
                val client = MatrixClientManager.openForCurrentSession(app).getOrThrow()
                val peer = peer(app, connectionId)
                checkSession(app, session)
                checkTrust(app, session, connectionId, client, peer)
                val mapping = requireNotNull(ConnectionApi.getMatrixRoom(app, connectionId).data) { "ROOM_MAPPING_UNAVAILABLE" }
                checkSession(app, session)
                val id = if (mapping.roomId != null) RoomId(mapping.roomId) else {
                    val created = client.api.room.createRoom(
                        invite = setOf(UserId(peer.userId)),
                        initialState = listOf(
                            InitialStateEvent(EncryptionEventContent(rotationPeriodMsgs = 1L), ""),
                            InitialStateEvent(invitedHistory, "")
                        ),
                        isDirect = true
                    ).getOrThrow()
                    checkSession(app, session)
                    check(peer(app, connectionId) == peer) { "PEER_CHANGED" }
                    val registered = requireNotNull(ConnectionApi.registerMatrixRoom(app, connectionId, created.toString()).data)
                    RoomId(requireNotNull(registered.roomId))
                }
                checkSession(app, session)
                ChatRoom(id, peer)
            }
        }
    }

    suspend fun join(context: Context, connectionId: String): Unit = withContext(Dispatchers.IO) {
        withTimeout(60000L) {
            lock.withLock {
                val app = context.applicationContext
                val session = requireNotNull(SecureSessionStore.getSessionId(app))
                val client = MatrixClientManager.openForCurrentSession(app).getOrThrow()
                val peer = peer(app, connectionId)
                val id = RoomId(requireNotNull(ConnectionApi.getMatrixRoom(app, connectionId).data?.roomId))
                checkTrust(app, session, connectionId, client, peer)
                joinApprovedRoom(app, session, connectionId, client, id, peer)
            }
        }
    }


    private suspend fun joinApprovedRoom(
        app: Context, session: String, connectionId: String, client: MatrixClient,
        id: RoomId, peer: ConnectionApi.MatrixPeer
    ) {
        // Wait for room summary and membership state before accepting an invitation.
        withTimeout(20_000L) {
            while (true) {
                try {
                    checkRoom(client, id, peer, joined = false)
                    break
                } catch (error: RuntimeException) {
                    if (error.message !in setOf("ROOM_SYNC_PENDING", "ROOM_NOT_ENCRYPTED", "ROOM_MEMBERS_PENDING")) throw error
                    kotlinx.coroutines.delay(500L)
                }
            }
        }
        checkSession(app, session)
        if (client.room.getById(id).first()?.membership == Membership.INVITE) {
            check(peer(app, connectionId) == peer) { "PEER_CHANGED" }
            checkSession(app, session)
            client.api.room.joinRoom(id).getOrThrow()
            withTimeout(20_000L) { client.room.getById(id).first { it?.membership == Membership.JOIN } }
        }
    }

    private const val RECEIPT_PREFIX = "com.emergencysafety.receipt.v1"

    internal enum class Receipt { DELIVERED, READ }

    internal data class IncomingText(
        val eventId: String,
        val body: String,
        val outgoing: Boolean,
        val receipt: Receipt? = null,
        val acknowledgedIds: List<String> = emptyList(),
        val timestamp: Long = 0L,
        val transactionId: String? = null,
        val document: EncryptedFile? = null,
        val photo: EncryptedFile? = null,
        val voice: EncryptedFile? = null,
        val call: CallSignal? = null
    )

    private fun validEventId(id: String): Boolean =
        id.startsWith("$") && id.length in 2..255 && id.none { it.isWhitespace() }

    private fun TimelineEvent.toChatText(roomId: RoomId, ownUserId: String, peerUserId: String): IncomingText? {
        if (event.roomId != roomId || event.content !is MegolmEncryptedMessageEventContent) return null
        val sender = event.sender.toString()
        if (sender != peerUserId && sender != ownUserId) return null
        return when (val decoded = content?.getOrNull()) {
            is RoomMessageEventContent.FileBased.File -> decoded.file?.let { file ->
                IncomingText(event.id.toString(), ChatDocument.safeName(decoded.fileName ?: decoded.body), sender == ownUserId,
                    timestamp = event.originTimestamp, transactionId = event.unsigned?.transactionId, document = file)
            }
            is RoomMessageEventContent.FileBased.Audio -> decoded.file?.let { file ->
                IncomingText(event.id.toString(), "▶ Sesli mesajı dinle", sender == ownUserId,
                    timestamp = event.originTimestamp, transactionId = event.unsigned?.transactionId, voice = file)
            }
            is RoomMessageEventContent.FileBased.Image -> decoded.file?.let { file ->
                IncomingText(event.id.toString(), "📷 Fotoğrafı aç", sender == ownUserId,
                    timestamp = event.originTimestamp, transactionId = event.unsigned?.transactionId, photo = file)
            }
            is RoomMessageEventContent.TextBased.Text ->
                IncomingText(event.id.toString(), decoded.body, sender == ownUserId,
                    timestamp = event.originTimestamp, transactionId = event.unsigned?.transactionId)
            is RoomMessageEventContent.TextBased.Notice -> {
                CallSignal.parse(decoded.body)?.let { signal ->
                    return IncomingText(event.id.toString(), "", sender == ownUserId,
                        timestamp = event.originTimestamp, call = signal)
                }
                val lines = decoded.body.split('\n', limit = 53)
                if (lines.size !in 3..52 || lines[0] != RECEIPT_PREFIX) return null
                val receipt = Receipt.entries.firstOrNull { it.name == lines[1] } ?: return null
                val ids = lines.drop(2)
                if (!ids.all(::validEventId)) return null
                IncomingText(event.id.toString(), "", sender == ownUserId, receipt, ids)
            }
            else -> null
        }
    }

    suspend fun observeText(
        context: Context,
        connectionId: String,
        onTyping: (Boolean) -> Unit = {},
        onHistory: (suspend (List<IncomingText>) -> Unit)? = null,
        onText: suspend (IncomingText) -> Unit
    ) {
        val app = context.applicationContext
        val session = requireNotNull(SecureSessionStore.getSessionId(app))
        val client = MatrixSyncManager.start(app)
        val (id, expected) = withContext(Dispatchers.IO) { signalRoom(app, session, connectionId) }
        checkSession(app, session)
        checkTrust(app, session, connectionId, client, expected)
        checkRoom(client, id, expected, joined = true, allowPeerInvite = true)

        suspend fun recheckAccess() = withContext(Dispatchers.IO) {
            checkSession(app, session)
            val mapped = signalRoom(app, session, connectionId)
            check(mapped.peer.userId == expected.userId && mapped.roomId == id) { "PEER_MAPPING_CHANGED" }
            checkTrust(app, session, connectionId, client, mapped.peer)
            checkRoom(client, id, mapped.peer, joined = true, allowPeerInvite = true)
            checkSession(app, session)
        }

        val ownUserId = client.userId.toString()
        coroutineScope {
            val typingJob = launch {
                client.room.usersTyping
                    .map { UserId(expected.userId) in it[id]?.users.orEmpty() }
                    .distinctUntilChanged()
                    .collect { active ->
                        checkSession(app, session)
                        onTyping(active)
                    }
            }
            // Subscribe first so messages received during history loading are still delivered.
            val live = Channel<IncomingText>(Channel.BUFFERED)
            val liveJob = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    client.room.getTimelineEventsFromNowOn().collect { event ->
                        checkSession(app, session)
                        event.toChatText(id, ownUserId, expected.userId)?.let { message ->
                            live.send(message)
                        }
                    }
                } finally {
                    live.close()
                }
            }
            try {
                launch {
                    recheckAccess()
                    val batch = mutableListOf<IncomingText>()
                    var previewShown = false
                    coroutineScope {
                        val historyScope = this
                        withTimeoutOrNull(10_000L) {
                            val lastId = client.room.getById(id).first()?.lastEventId
                            if (lastId != null) {
                                client.room.getTimelineEvents(id, lastId) { maxSize = 100 }.collect { item ->
                                    historyScope.launch {
                                        val message = withTimeoutOrNull(3_000L) {
                                            item.first { it.content != null }.toChatText(id, ownUserId, expected.userId)
                                        } ?: return@launch
                                        if (!previewShown && message.receipt == null) {
                                            previewShown = true
                                            recheckAccess()
                                            onText(message)
                                        } else {
                                            batch.add(message)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (batch.isNotEmpty()) {
                        recheckAccess()
                        val ordered = batch.sortedBy { it.timestamp }
                        if (onHistory != null) onHistory(ordered) else ordered.forEach { onText(it) }
                    }
                }
                for (message in live) {
                    recheckAccess()
                    onText(message)

                }
            } finally {
                typingJob.cancel()
                liveJob.cancel()
                live.cancel()
                onTyping(false)
            }
        }
    }

    suspend fun receiveWake(context: Context, session: String, connectionId: String, room: String, event: String): String? =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            checkSession(app, session)
            val client = MatrixSyncManager.start(app)
            val (roomId, expected) = signalRoom(app, session, connectionId)
            if (roomId.toString() != room) return@withContext null
            checkTrust(app, session, connectionId, client, expected)
            withTimeout(25_000L) {
                lock.withLock {
                    joinApprovedRoom(app, session, connectionId, client, roomId, expected)
                    checkRoom(client, roomId, expected, true)
                }
            }
            val timeline = client.room.getTimelineEvent(roomId, EventId(event)) {
                allowReplaceContent = false
                decryptionTimeout = 8.seconds
            }.first { candidate ->
                candidate != null && (candidate.event.content !is MegolmEncryptedMessageEventContent ||
                    candidate.event.sender.toString() != expected.userId || candidate.content != null)
            } ?: return@withContext null
            if (timeline.event.content !is MegolmEncryptedMessageEventContent ||
                timeline.event.sender.toString() != expected.userId) return@withContext null
            // A temporary decryption failure must make the wake worker retry.
            check(timeline.content?.isSuccess == true) { "WAKE_DECRYPTION_PENDING" }
            val decoded = timeline.toChatText(roomId, client.userId.toString(), expected.userId)
            if (decoded == null || decoded.eventId != event || decoded.outgoing || decoded.receipt != null) return@withContext null
            checkSession(app, session)
            decoded.call?.let {
                return@withContext if (it.invitation || it.outcome || it.kind == "end")
                    "call|${it.id}|${it.kind}|${decoded.timestamp}" else null
            }
            "message"
        }

    internal data class EventAudit(val isMegolm: Boolean, val hasCiphertext: Boolean)

    suspend fun auditIncomingEvent(context: Context, connectionId: String, eventId: String): EventAudit =
        withContext(Dispatchers.IO) {
            withTimeout(15_000L) {
                val app = context.applicationContext
                val session = requireNotNull(SecureSessionStore.getSessionId(app))
                val client = MatrixClientManager.openForCurrentSession(app).getOrThrow()
                val expected = peer(app, connectionId)
                val roomId = RoomId(requireNotNull(ConnectionApi.getMatrixRoom(app, connectionId).data?.roomId))
                checkSession(app, session)
                val id = EventId(eventId)
                val event = client.api.room.getEvent(roomId, id).getOrThrow()
                checkSession(app, session)
                check(event.roomId == roomId && event.id == id && event.sender.toString() == expected.userId)
                val encrypted = event.content as? MegolmEncryptedMessageEventContent
                EventAudit(encrypted != null, encrypted?.ciphertext?.value?.isNotBlank() == true)
            }
        }

    suspend fun sendReceipt(context: Context, connectionId: String, receipt: Receipt, ids: List<String>,
        expectedSession: String? = null) {
        require(ids.size in 1..50 && ids.all(::validEventId))
        withVerifiedRoom(context, connectionId, expectedSession) { client, roomId ->
            val payload = (listOf(RECEIPT_PREFIX, receipt.name) + ids).joinToString("\n")
            client.room.sendMessage(roomId) {
                content(RoomMessageEventContent.TextBased.Notice(payload))
            }
        }
    }

    suspend fun setTyping(context: Context, connectionId: String, active: Boolean) {
        withVerifiedRoom(context, connectionId) { client, roomId ->
            client.api.room.setTyping(roomId, client.userId, active, if (active) 5_000L else null).getOrThrow()
        }
    }

    private suspend fun withVerifiedRoom(
        context: Context,
        connectionId: String,
        expectedSession: String? = null,
        action: suspend (MatrixClient, RoomId) -> Unit
    ) = withContext(Dispatchers.IO) {
        withTimeout(12_000L) {
            val app = context.applicationContext
            val session = requireNotNull(SecureSessionStore.getSessionId(app))
            check(expectedSession == null || expectedSession == session) { "SESSION_CHANGED" }
            val client = MatrixClientManager.openForCurrentSession(app).getOrThrow()
            val (roomId, peer) = signalRoom(app, session, connectionId)
            checkTrust(app, session, connectionId, client, peer)
            checkRoom(client, roomId, peer, true)
            checkSession(app, session)
            action(client, roomId)
        }
    }

    // Returns an outbox transaction ID, not a delivery receipt.
    suspend fun enqueueText(context: Context, connectionId: String, body: String, expectedSession: String? = null): String {
        require(body.isNotBlank() && body.codePointCount(0, body.length) <= 4000)
        val silent = body.startsWith(ChatLocationService.PREFIX + "|") &&
            body.split('|', limit = 4).getOrNull(2) in setOf("update", "stop")
        return enqueue(context, connectionId, expectedSession, notifyPeer = !silent) { text(body) }
    }

    suspend fun sendCall(context: Context, connection: String, session: String, signal: CallSignal) =
        enqueue(context, connection, session,
            notifyPeer = signal.invitation || signal.outcome || signal.kind == "end",
            requirePeerJoined = true,
            callAlert = signal.takeIf { it.invitation || it.kind == "end" }) {
            content(RoomMessageEventContent.TextBased.Notice(signal.encode()))
        }

    suspend fun enqueuePhoto(context: Context, connectionId: String, bytes: ByteArray, session: String): String =
        enqueue(context, connectionId, session) {
            val file = mediaService.prepareUploadEncryptedMedia(flowOf(bytes))
            content(RoomMessageEventContent.FileBased.Image(body = "Fotoğraf", fileName = "fotograf.jpg",
                file = file, info = ImageInfo(mimeType = "image/jpeg", size = bytes.size.toLong())))
        }

    suspend fun enqueueDocument(context: Context, connectionId: String, document: ChatDocument, session: String): String =
        enqueue(context, connectionId, session) {
            val file = mediaService.prepareUploadEncryptedMedia(flowOf(document.bytes))
            content(RoomMessageEventContent.FileBased.File(body = document.name, fileName = document.name, file = file))
        }

    suspend fun enqueueVoice(context: Context, connectionId: String, bytes: ByteArray, session: String): String =
        enqueue(context, connectionId, session) {
            val file = mediaService.prepareUploadEncryptedMedia(flowOf(bytes))
            content(RoomMessageEventContent.FileBased.Audio(body = "Sesli mesaj", fileName = "ses.m4a",
                file = file, info = de.connect2x.trixnity.core.model.events.m.room.AudioInfo(
                    mimeType = "audio/mp4", size = bytes.size.toLong())))
        }

    suspend fun readAttachment(context: Context, file: EncryptedFile): ByteArray = withContext(Dispatchers.IO) {
        withTimeout(60000L) {
            val client = MatrixClientManager.openForCurrentSession(context).getOrThrow()
            val limit = 8 * 1024 * 1024
            val media = client.media.getEncryptedMedia(file, maxSize = limit.toLong()).getOrThrow()
            val output = java.io.ByteArrayOutputStream()
            media.collect { part ->
                require(part.size <= limit - output.size())
                output.write(part)
            }
            output.toByteArray()
        }
    }

    private suspend fun enqueue(context: Context, connectionId: String, expectedSession: String?,
        notifyPeer: Boolean = true, requirePeerJoined: Boolean = false, callAlert: CallSignal? = null,
        build: suspend MessageBuilder.() -> Unit): String = withContext(Dispatchers.IO) {
        withTimeout(60000L) {
            lock.withLock {
                val app = context.applicationContext
                val session = requireNotNull(SecureSessionStore.getSessionId(app))
                check(expectedSession == null || expectedSession == session) { "SESSION_CHANGED" }
                val client = MatrixClientManager.openForCurrentSession(app).getOrThrow()
                val (id, peer) = signalRoom(app, session, connectionId)
                checkTrust(app, session, connectionId, client, peer)
                val peerMembership = checkRoom(client, id, peer, joined = true,
                    allowPeerInvite = !requirePeerJoined)
                check(peer(app, connectionId) == peer) { "PEER_CHANGED" }
                checkSession(app, session)
                if (peerMembership == Membership.INVITE) allowInvitedHistory(client, id)
                checkSession(app, session)
                if (!notifyPeer) return@withLock client.room.sendMessage(id) { build.invoke(this) }
                val transaction = kotlinx.coroutines.CompletableDeferred<String>()
                val notify = notifications.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        withTimeoutOrNull(120_000) {
                            // The event ID is available in sync before timeline decryption.
                            val sent = client.api.sync.subscribeAsFlow(Priority.AFTER_DEFAULT)
                                .mapNotNull { response ->
                                    val tx = transaction.await()
                                    response.syncResponse.room?.join?.get(id)?.timeline?.events.orEmpty()
                                        .firstOrNull { event ->
                                            event.sender == client.userId &&
                                                event.content is MegolmEncryptedMessageEventContent &&
                                                event.unsigned?.transactionId == tx
                                        }
                                }.first()
                            checkSession(app, session)
                            ConnectionApi.wakeMatrixPeer(app, connectionId, peer.deviceId, id.toString(),
                                sent.id.toString(), callAlert, sent.originTimestamp)
                        }
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // Matrix delivery remains valid if the optional push fails.
                    }
                }
                try {
                    client.room.sendMessage(id) { build.invoke(this) }.also { transaction.complete(it) }
                } finally {
                    if (!transaction.isCompleted) notify.cancel()
                }
            }
        }
    }
}
