package com.example.emergencysafety

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.webkit.ConsoleMessage
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Live emergency location viewer. The API verifies the logged-in recipient.
 * Map tiles are served by OpenStreetMap; location coordinates are used
 * only to position the marker in this WebView.
 */
class EmergencyLocationMapActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_SESSION_ID = "es_location_session_id"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var map: WebView
    private lateinit var status: TextView
    private var ready = false
    private var busy = false
    private var active = true
    private lateinit var openMapsButton: Button
    private lateinit var shareButton: Button
    private lateinit var liveShareButton: Button
    private lateinit var revokeButton: Button
    private var canShareLiveLocation = false
    private var shareRequestRunning = false
    private var latestLocation: LocationPoint? = null

    private data class LocationPoint(val latitude: Double, val longitude: Double, val updatedAt: String) {
        val mapsUri: Uri
            get() = Uri.Builder()
                .scheme("https")
                .authority("www.google.com")
                .path("/maps/search/")
                .appendQueryParameter("api", "1")
                .appendQueryParameter("query", "$latitude,$longitude")
                .build()
    }
    private var sessionId = ""

    private val poll: Runnable = object : Runnable {
        override fun run() {
            if (!active || busy) return
            busy = true
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        ConnectionApi.getEmergencyLocation(
                            applicationContext, sessionId
                        )
                    }
                    if (!active) return@launch
                    if (!result.success || result.data == null) {
                        canShareLiveLocation = false
                        updateShareButtons()
                        status.text = "Konum sorgulanamadi: ${result.message}"
                        // Network failures should not permanently disable tracking.
                        if (result.message.contains("sona erdi", true) ||
                            result.message.contains("yetki", true)) {
                            active = false
                        }
                        return@launch
                    }
                    canShareLiveLocation = true
                    updateShareButtons()
                    showLocation(result.data)
                } catch (_: Exception) {
                    if (active) status.text = "Konum baglantisi bekleniyor..."
                } finally {
                    busy = false
                    if (active) handler.postDelayed(this@EmergencyLocationMapActivity.poll, 10000L)
                }
            }
        }
    }

    private fun showLocation(data: JSONObject) {
        if (data.isNull("latitude") || data.isNull("longitude")) {
            status.text = "Gonderen telefonun sunucuya ilk konumu aktarmasi bekleniyor..."
            return
        }
        val lat = data.optDouble("latitude", Double.NaN)
        val lon = data.optDouble("longitude", Double.NaN)
        if (!lat.isFinite() || !lon.isFinite() ||
            lat !in -90.0..90.0 || lon !in -180.0..180.0) return
        val updated = data.optString("updatedAt", "")
        val accuracy = if (data.isNull("accuracy")) "?" else
            data.optDouble("accuracy", 0.0).toInt().toString()
        status.text = "Son konum: $updated  •  ±$accuracy m"
        val command = "window.esUpdate && window.esUpdate($lat,$lon);"
        if (ready) map.evaluateJavascript(command, null)
        else map.tag = command
        latestLocation = LocationPoint(lat, lon, updated)
        openMapsButton.isEnabled = true
        shareButton.isEnabled = true
    }

    private fun openGoogleMaps() {
        val point = latestLocation ?: return
        launchLocationAction(Intent(Intent.ACTION_VIEW, point.mapsUri))
    }

    private fun shareLocation() {
        val point = latestLocation ?: return
        val message = buildString {
            append("EmergencySafety • Acil durum bildirimi için son alınan konum\n")
            if (point.updatedAt.isNotBlank()) append("Konum zamanı: ${point.updatedAt}\n")
            append("Koordinatlar: ${point.latitude}, ${point.longitude}\n")
            append(point.mapsUri)
        }
        val share = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, message)
        launchLocationAction(Intent.createChooser(share, "Acil durum konumunu paylaş"))
    }

    private fun updateShareButtons() {
        liveShareButton.isEnabled = canShareLiveLocation && !shareRequestRunning
        revokeButton.isEnabled = canShareLiveLocation && !shareRequestRunning
    }

    private fun confirmLiveShare() {
        AlertDialog.Builder(this)
            .setTitle("Canlı konumu paylaş")
            .setMessage("Bağlantıyı alan herkes, oturum bitene veya bağlantı iptal edilene kadar güncel konumu görebilir. Bağlantıyı kolluk güçlerine veya seçtiğin kişiye iletebilirsin.")
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Bağlantı oluştur") { _, _ ->
                runShareRequest(
                    request = { ConnectionApi.createEmergencyLocationShare(applicationContext, sessionId) },
                    onSuccess = { url ->
                        val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "EmergencySafety • Canlı acil durum konumu\n$url")
                        launchLocationAction(Intent.createChooser(share, "Canlı konumu paylaş"))
                    }
                )
            }
            .show()
    }

    private fun confirmRevocation() {
        AlertDialog.Builder(this)
            .setTitle("Canlı bağlantıları iptal et")
            .setMessage("Bu oturum için oluşturduğun tüm canlı bağlantılar kapanır. Oturum sahibiysen bu oturumun tüm canlı bağlantıları kapanır.")
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("İptal et") { _, _ ->
                runShareRequest(
                    request = { ConnectionApi.revokeEmergencyLocationShares(applicationContext, sessionId) },
                    onSuccess = { count ->
                        val message = if (count == 0) "Açık canlı bağlantı bulunamadı."
                            else "Canlı konum bağlantıları iptal edildi."
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                    }
                )
            }
            .show()
    }

    private fun <T : Any> runShareRequest(
        request: () -> ConnectionApiResult<T>,
        onSuccess: (T) -> Unit
    ) {
        if (!canShareLiveLocation || shareRequestRunning) return
        shareRequestRunning = true
        updateShareButtons()
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { request() }
                val data = result.data
                if (result.success && data != null) onSuccess(data)
                else Toast.makeText(this@EmergencyLocationMapActivity, result.message, Toast.LENGTH_LONG).show()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                Toast.makeText(this@EmergencyLocationMapActivity, "Canlı bağlantı işlemi tamamlanamadı.", Toast.LENGTH_LONG).show()
            } finally {
                shareRequestRunning = false
                updateShareButtons()
            }
        }
    }

    private fun launchLocationAction(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Bu işlem için uygun uygulama bulunamadı.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        if (!Regex("^[0-9a-fA-F-]{36}$").matches(sessionId)) {
            finish()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(14, 22, 27))
        }
        status = TextView(this).apply {
            text = "Canlı konum bağlanıyor..."
            setTextColor(Color.WHITE)
            setPadding(20, 24, 20, 24)
            textSize = 14f
        }
        layout.addView(status)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        openMapsButton = Button(this).apply {
            text = "Google Haritalar’da aç"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { openGoogleMaps() }
        }
        shareButton = Button(this).apply {
            text = "Son noktayı paylaş"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { shareLocation() }
        }
        actions.addView(openMapsButton, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(shareButton, LinearLayout.LayoutParams(0, -2, 1f))
        layout.addView(actions)
        val liveActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        liveShareButton = Button(this).apply {
            text = "Canlı bağlantıyı paylaş"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { confirmLiveShare() }
        }
        revokeButton = Button(this).apply {
            text = "Canlı bağlantıları iptal et"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { confirmRevocation() }
        }
        liveActions.addView(liveShareButton, LinearLayout.LayoutParams(0, -2, 1f))
        liveActions.addView(revokeButton, LinearLayout.LayoutParams(0, -2, 1f))
        layout.addView(liveActions)
        map = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.userAgentString += " EmergencySafety (+https://emergency-safety.com/)"
            settings.domStorageEnabled = false
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
                    if (message != null) {
                        Log.d("ES_LOCATION_MAP", message.message())
                    }
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    handleMapAttribution(this@EmergencyLocationMapActivity, request)

                override fun onPageFinished(view: WebView?, url: String?) {
                    ready = true
                    (tag as? String)?.let {
                        evaluateJavascript(it, null)
                        tag = null
                    }
                }
            }
        }
        layout.addView(map, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(layout)
        map.loadDataWithBaseURL(
            "https://emergency-safety.com/",
            HTML, "text/html", "UTF-8", null
        )
        handler.post(poll)
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacks(poll)
        scope.cancel()
        if (::map.isInitialized) map.destroy()
        super.onDestroy()
    }

    private val HTML = """
        <!DOCTYPE html><html><head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <link rel="stylesheet"
          href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
        <style>html,body,#map{height:100%;margin:0;background:#14232c}</style>
        </head><body><div id="map"></div>
        <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
        <script>
        var map=L.map('map').setView([39,35],5),marker=null;
        L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',
          {maxZoom:19,attribution:'<a href="https://www.openstreetmap.org/copyright">&copy; OpenStreetMap contributors</a>'}).addTo(map);
        window.esUpdate=function(lat,lon){
          if(!marker){marker=L.marker([lat,lon]).addTo(map);map.setView([lat,lon],16)}
          else {marker.setLatLng([lat,lon]);map.panTo([lat,lon])}
        };
        </script></body></html>
    """.trimIndent()
}
