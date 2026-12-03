package com.example.emergencysafety

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.webkit.*
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class CallSignal(val id: String, val kind: String, val sdp: String = "", val durationSeconds: Long? = null) {
    val invitation get() = kind == "invite" || kind == "videoInvite"
    val outcome get() = kind in setOf("audioConnected", "videoConnected", "audioMissed", "videoMissed", "audioFailed", "videoFailed")
    val successful get() = kind.endsWith("Connected")
    fun encode() = "es.call.v1\n" + JSONObject().put("id", id).put("kind", kind).put("sdp", sdp).put("durationSeconds", durationSeconds)
    companion object {
        fun parse(body: String): CallSignal? {
            if (!body.startsWith("es.call.v1\n") || body.length > 60000) return null
            return runCatching {
                val json = JSONObject(body.substringAfter('\n'))
                val id = json.getString("id")
                require(UUID.fromString(id).toString() == id)
                val kind = json.getString("kind")
                require(kind in setOf("invite", "videoInvite", "accept", "offer", "answer", "end", "audioConnected", "videoConnected", "audioMissed", "videoMissed", "audioFailed", "videoFailed"))
                val sdp = json.optString("sdp")
                require(if (kind in setOf("offer", "answer")) sdp.startsWith("v=0") else sdp.isEmpty())
                CallSignal(id, kind, sdp, json.optLong("durationSeconds", -1).takeIf { it in 0..604800 })
            }.getOrNull()
        }
    }
}

internal class ChatCall(private val activity: AppCompatActivity, private val scope: () -> CoroutineScope,
    private val current: () -> Pair<String, String>?) {
    private var id: String? = null
    private var target: Pair<String, String>? = null
    private var phase = ""
    private var dialog: AlertDialog? = null
    private var web: WebView? = null
    private var ringtone: android.media.Ringtone? = null
    private var ringDeadline = 0L
    private var ringVibrator: android.os.Vibrator? = null
    private var timer: Job? = null
    private var permissionId: String? = null
    private val audio = CallAudio(activity)
    private var connectedAt: Long? = null
    private var muted = false
    private var answered = false
    private var invited = false
    private var offerer = false
    private var video = false
    private val closed = LinkedHashSet<String>()
    private val origin = "https://appassets.androidplatform.net"
    private val permissions = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        val pending = permissionId
        permissionId = null
        if (pending != null && pending == id && current() == target) {
            if (missingPermissions().isEmpty()) ready() else {
                toast(if (video) "Görüntülü arama için kamera ve mikrofon izni gerekli." else "Mikrofon izni gerekli.")
                end()
            }
        }
    }

    fun dial(withVideo: Boolean) {
        if (id != null || current() == null) return
        begin(UUID.randomUUID().toString(), true, withVideo)
        permission()
    }

    private fun begin(call: String, outgoing: Boolean, withVideo: Boolean) {
        connectedAt = null
        muted = false
        answered = false
        invited = false
        video = withVideo
        target = current()
        id = call
        offerer = outgoing
        phase = "ring"
        timeout()
    }

    private fun timeout(duration: Long = CallAlerts.RING_WINDOW_MS) {
        timer?.cancel()
        timer = scope().launch { delay(duration); fail("Arama zaman aşımına uğradı.") }
    }

    private fun missingPermissions(): List<String> {
        val required = if (video) listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            else listOf(Manifest.permission.RECORD_AUDIO)
        return required.filter { ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED }
    }

    private fun permission() {
        phase = "authorizing"
        stopLocalRinging()
        id?.let { CallAlerts.silence(activity, it) }
        val missing = missingPermissions()
        if (missing.isEmpty()) ready()
        else {
            permissionId = id
            permissions.launch(missing.toTypedArray())
        }
    }

    private fun ready() {
        phase = if (offerer) "dialing" else "waitingOffer"
        show(if (offerer) "Aranıyor…" else "Bağlanıyor…")
        invited = true
        signal(if (!offerer) "accept" else if (video) "videoInvite" else "invite")
    }

    private fun show(status: String, incoming: Boolean = false) {
        dialog?.dismiss()
        val builder = AlertDialog.Builder(activity, R.style.YellowPhotoDialog)
            .setTitle(if (video) "Görüntülü arama" else "Sesli arama").setMessage(status)
            .setNegativeButton(if (incoming) "Reddet" else "Aramayı bitir") { _, _ -> end() }
            .setOnCancelListener { end() }
        if (!incoming && web != null) {
            builder.setNeutralButton("Ses çıkışı", null)
            builder.setPositiveButton(muteLabel(), null)
        }
        if (incoming) {
            builder.setPositiveButton("Yanıtla") { _, _ -> permission() }
            builder.setIcon(R.drawable.ic_app_logo)
        }
        dialog = builder.show()
        if (incoming) {
            val shown = dialog
            val connection = target?.first
            if (connection != null) scope().launch {
                val avatar = ContactAvatar.load(activity.applicationContext, connection)
                if (avatar != null && shown === dialog && shown?.isShowing == true) {
                    shown?.setIcon(android.graphics.drawable.BitmapDrawable(activity.resources, avatar))
                }
            }
        }
        if (!incoming && web != null) bindAudioButtons()
        if (incoming) dialog?.window?.apply {
            setGravity(android.view.Gravity.TOP)
            setWindowAnimations(R.style.IncomingCallAnimation)
        }
        dialog?.setCanceledOnTouchOutside(false)
    }

    fun receive(signal: CallSignal, timestamp: Long) {
        if (signal.kind == "end") {
            remember(signal.id)
            if (signal.id == id) { finishCall(notifyPeer = false) }
            return
        }
        if (signal.id in closed || System.currentTimeMillis() - timestamp !in -5000L..CallAlerts.RING_WINDOW_MS) return
        if (signal.invitation && id == null && current() != null) {
            val remaining = (timestamp + CallAlerts.RING_WINDOW_MS - System.currentTimeMillis())
                .coerceAtMost(CallAlerts.RING_WINDOW_MS)
            if (remaining <= 0) return
            if (activity.hasWindowFocus() && !CallAlerts.claimInApp(activity, signal.id)) return
            begin(signal.id, false, signal.kind == "videoInvite")
            ringDeadline = System.currentTimeMillis() + remaining
            timeout(remaining)
            if (activity.hasWindowFocus()) startLocalRinging()
            val name = current()?.first?.let { CallAlerts.name(activity, it) }.orEmpty()
            show(name + if (video) " · Gelen görüntülü arama" else " · Gelen sesli arama", true)
            return
        }
        if (id != signal.id || target != current()) return
        when {
            signal.kind == "accept" && phase == "dialing" -> { answered = true; engine(null) }
            signal.kind == "offer" && phase == "waitingOffer" -> engine(signal.sdp)
            signal.kind == "answer" && phase == "waitingAnswer" ->
                web?.evaluateJavascript("answer(" + JSONObject.quote(signal.sdp) + ")", null)
        }
    }

    private fun startLocalRinging() {
        val audio = activity.getSystemService(android.media.AudioManager::class.java)
        when (audio.ringerMode) {
            android.media.AudioManager.RINGER_MODE_NORMAL -> runCatching {
                ringtone = android.media.RingtoneManager.getRingtone(
                    activity, android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE))
                if (android.os.Build.VERSION.SDK_INT >= 28) ringtone?.isLooping = true
                ringtone?.play()
            }
            android.media.AudioManager.RINGER_MODE_VIBRATE -> runCatching {
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    val vibrator = activity.getSystemService(android.os.Vibrator::class.java)
                    val pattern = android.os.VibrationEffect.createWaveform(longArrayOf(0L, 450L, 650L), 0)
                    val attributes = android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
                    vibrator.vibrate(pattern, attributes)
                    ringVibrator = vibrator
                }
            }
        }
    }

    private fun stopLocalRinging() {
        ringtone?.stop()
        ringtone = null
        ringVibrator?.cancel()
        ringVibrator = null
    }

    fun handleAction(call: String, action: String): Boolean {
        if (id != call || phase != "ring" || offerer) return call in closed
        when (action) {
            "answer" -> permission()
            "decline" -> end()
            else -> return false
        }
        return true
    }

    private fun muteLabel() = if (muted) "Mikrofonu aç" else "Mikrofonu kapat"

    private fun bindAudioButtons() {
        dialog?.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { audio.choose() }
        dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { button ->
            muted = !muted
            web?.evaluateJavascript("setMuted($muted)", null)
            (button as android.widget.Button).text = muteLabel()
        }
    }

    private fun signal(kind: String, sdp: String = "") {
        val call = id ?: return
        val dest = target ?: return
        scope().launch {
            try { MatrixChatManager.sendCall(activity.applicationContext, dest.first, dest.second, CallSignal(call, kind, sdp)) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (id == call) { clear(); toast("Arama isteği iletilemedi.") } }
        }
    }

    private suspend fun iceServers(): JSONArray {
        val servers = JSONArray()
        val body = withTimeoutOrNull(4500) {
            val client = MatrixClientManager.openForCurrentSession(activity.applicationContext).getOrThrow()
            val response = client.api.baseClient.baseClient.get("https://emergency-safety.com/_matrix/client/v3/voip/turnServer")
            if (response.status.value == 200) JSONObject(response.bodyAsText()) else null
        }
        val urls = body?.optJSONArray("uris")
        if (body != null && urls != null && urls.length() > 0) servers.put(JSONObject().put("urls", urls)
            .put("username", body.optString("username")).put("credential", body.optString("password")))
        return servers
    }

    private fun engine(offer: String?) {
        val call = id ?: return
        phase = if (offer == null) "waitingAnswer" else "connecting"
        show("Bağlanıyor…")
        timeout()
        scope().launch {
            val ice = withContext(Dispatchers.IO) {
                try { iceServers() } catch (e: CancellationException) { throw e } catch (_: Exception) { JSONArray() }
            }
            if (call != id || target != current()) return@launch
            audio.start(video)
            val page = WebView(activity)
            web = page
            val callPage = origin + "/call/index.html"
            var toggleFullscreen: (() -> Unit)? = null
            var fullscreen = false
            fun updateVideoTitle() {
                val title = when {
                    fullscreen -> "Emergency Safety"
                    phase == "connected" -> "Görüntülü arama"
                    else -> "Görüntülü arama · Bağlanıyor…"
                }
                dialog?.setTitle(title)
            }
            if (video) {
                dialog?.dismiss()
                val frame = android.widget.FrameLayout(activity)
                val height = (activity.resources.displayMetrics.heightPixels * 0.55f).toInt()
                frame.addView(page, android.widget.FrameLayout.LayoutParams(-1, height))
                dialog = AlertDialog.Builder(activity, R.style.YellowPhotoDialog)
                    .setTitle("Görüntülü arama · Bağlanıyor…").setView(frame)
                    .setNeutralButton("Bluetooth", null)
                    .setPositiveButton(muteLabel(), null)
                    .setNegativeButton("Aramayı bitir") { _, _ -> end() }
                    .setOnCancelListener { end() }.show()
                bindAudioButtons()
                dialog?.setCanceledOnTouchOutside(false)
                dialog?.window?.let { window ->
                    val normalWidth = window.attributes.width
                    val normalHeight = window.attributes.height
                    val normalBackground = window.decorView.background
                    val insets = WindowCompat.getInsetsController(window, window.decorView)
                    val initialBehavior = insets.systemBarsBehavior
                    toggleFullscreen = {
                        fullscreen = !fullscreen
                        updateVideoTitle()
                        page.layoutParams = android.widget.FrameLayout.LayoutParams(
                            -1, if (fullscreen) -1 else height
                        )
                        if (fullscreen) {
                            window.setBackgroundDrawableResource(android.R.color.black)
                            window.setLayout(-1, -1)
                            insets.systemBarsBehavior =
                                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                            insets.hide(WindowInsetsCompat.Type.systemBars())
                        } else {
                            insets.show(WindowInsetsCompat.Type.systemBars())
                            insets.systemBarsBehavior = initialBehavior
                            window.setBackgroundDrawable(normalBackground)
                            window.setLayout(normalWidth, normalHeight)
                        }
                        page.evaluateJavascript("setCallFullscreen(" + fullscreen + ")", null)
                    }
                }
            } else activity.findViewById<android.view.ViewGroup>(android.R.id.content).addView(page, 0, android.view.ViewGroup.LayoutParams(1, 1))
            page.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            page.settings.javaScriptEnabled = true
            page.settings.mediaPlaybackRequiresUserGesture = false
            page.settings.allowFileAccess = false
            page.settings.allowContentAccess = false
            fun active() = web === page && id == call && current() == target
            page.addJavascriptInterface(object {
                @JavascriptInterface fun toggleVideoFullscreen() = activity.runOnUiThread {
                    if (active() && video) toggleFullscreen?.invoke()
                }
                @JavascriptInterface fun mediaNotice(kind: String) = activity.runOnUiThread {
                    if (active()) toast(if (kind == "torch") "Fener kullanılamadı." else "Kamera değiştirilemedi.")
                }
                @JavascriptInterface fun description(type: String, sdp: String) = activity.runOnUiThread {
                    if (active() && type == (if (offer == null) "offer" else "answer") && sdp.length <= 50000) signal(type, sdp)
                }
                @JavascriptInterface fun state(value: String) = activity.runOnUiThread {
                    if (active()) when (value) {
                        "connected" -> { if (connectedAt == null) connectedAt = android.os.SystemClock.elapsedRealtime(); phase = "connected"; timer?.cancel(); if (video) updateVideoTitle() else show("Ses bağlantısı kuruldu") }
                        "captureFailed" -> fail(if (video) "Kamera veya mikrofon açılamadı." else "Mikrofon açılamadı.")
                        "networkFailed" -> fail(if (ice.length() == 0) "Telefonlar arasında ağ yolu bulunamadı. TURN bilgisi alınamadı." else "Telefonlar arasında ses bağlantısı kurulamadı (ICE).")
                        "setupFailed" -> fail("Telefonda WebRTC başlatılamadı.")
                        "negotiationFailed" -> fail("Karşı telefonun bağlantı bilgileri uygulanamadı.")
                        else -> Unit
                    }
                }
            }, "CallBridge")
            page.webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    val permitted = if (video) setOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE, PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                        else setOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                    if (active() && request.origin.scheme == "https" && request.origin.host == "appassets.androidplatform.net" &&
                        missingPermissions().isEmpty() && request.resources.isNotEmpty() && request.resources.all { it in permitted })
                        request.grant(request.resources)
                    else request.deny()
                }
            }
            page.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    if (request.url.toString() == callPage && request.isForMainFrame)
                        return WebResourceResponse("text/html", "utf-8", activity.assets.open("voice_call.html"))
                    return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), null)
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onPageFinished(view: WebView, url: String) {
                    if (active() && url == callPage) view.evaluateJavascript("start(" + ice + "," + (offer?.let { JSONObject.quote(it) } ?: "null") + "," + video + "," + muted + ")", null)
                }
            }
            page.loadUrl(callPage)
        }
    }

    private fun remember(call: String) {
        closed.add(call)
        if (closed.size > 256) closed.remove(closed.first())
    }
    private fun finishCall(notifyPeer: Boolean) {
        val call = id ?: return
        val destination = target ?: return
        val app = activity.applicationContext
        val connected = connectedAt
        val prefix = if (video) "video" else "audio"
        val report = if (offerer && invited) {
            when {
                connected != null -> CallSignal(call, prefix + "Connected", durationSeconds =
                    (android.os.SystemClock.elapsedRealtime() - connected) / 1000)
                answered -> CallSignal(call, prefix + "Failed")
                else -> CallSignal(call, prefix + "Missed")
            }
        } else null
        clear()
        // Ending the call and writing its report must outlive the chat window.
        finishScope.launch {
            if (notifyPeer) runCatching {
                MatrixChatManager.sendCall(app, destination.first, destination.second, CallSignal(call, "end"))
            }
            if (report != null) runCatching {
                MatrixChatManager.sendCall(app, destination.first, destination.second, report)
            }
        }
    }

    fun end() = finishCall(notifyPeer = true)

    private companion object {
        val finishScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
    fun onBackground() {
        if (web != null || offerer && id != null && permissionId == null) {
            end()
        } else if (!offerer && phase == "ring") {
            val call = id ?: return
            val connection = target?.first ?: return
            stopLocalRinging()
            CallAlerts.releaseInApp(call)
            CallAlerts.show(activity, connection, call, if (video) "videoInvite" else "invite",
                ringDeadline - System.currentTimeMillis())
        }
    }
    private fun clear() {
        audio.close()
        id?.let { CallAlerts.silence(activity, it) }
        stopLocalRinging()
        id?.let { remember(it) }
        id = null
        permissionId = null
        target = null
        timer?.cancel()
        dialog?.dismiss()
        dialog = null
        web?.apply { removeJavascriptInterface("CallBridge"); (parent as? android.view.ViewGroup)?.removeView(this); destroy() }
        web = null
    }
    private fun fail(message: String) { end(); toast(message) }
    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
}