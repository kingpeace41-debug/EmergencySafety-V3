package com.example.emergencysafety

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal data class SafeZone(val name: String, val latitude: Double, val longitude: Double) {
    fun distance(location: Location): Float = FloatArray(1).also {
        Location.distanceBetween(latitude, longitude, location.latitude, location.longitude, it)
    }[0]

    companion object {
        const val RADIUS = 75
        const val MAX = 4
        const val PREFS = "SafeZones"

        fun load(context: Context): List<SafeZone> {
            val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("zones", "[]")
            return runCatching {
                val values = JSONArray(saved)
                List(minOf(values.length(), MAX)) { i ->
                    val item = values.getJSONObject(i)
                    SafeZone(item.getString("name"), item.getDouble("lat"), item.getDouble("lon"))
                }
            }.getOrDefault(emptyList())
        }

        fun save(context: Context, zones: List<SafeZone>) {
            val json = JSONArray()
            zones.forEach { zone -> json.put(JSONObject().put("name", zone.name)
                .put("lat", zone.latitude).put("lon", zone.longitude)) }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("zones", json.toString()).apply()
        }
    }
}

class SafeZonesActivity : AppCompatActivity() {
    private lateinit var rows: LinearLayout
    private var obtainingLocation: CancellationTokenSource? = null
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true) add()
        else Toast.makeText(this, "Güvenli bölge için kesin konum izni gerekli.", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundResource(R.drawable.bg_red_gradient)
            addView(rows)
        })
        render()
    }

    private fun render() {
        rows.removeAllViews()
        val zones = SafeZone.load(this)
        rows.addView(TextView(this).apply {
            text = "GÜVENLİ BÖLGELER"
            textSize = 23f
            setTextColor(Color.WHITE)
        })
        rows.addView(TextView(this).apply {
            text = "Ana sayfadaki güç tuşuna basarak sesli dinlemeyi aç. Kayıtlı bir güvenli alanın 75 metre yarıçaplı alanına girdiğinde dinleme duraklar. Kayıtlı alanların dışına çıktığında kendiliğinden devam eder. İlk alanını eklediğinde dinleme zaten açıksa güç tuşuna basıp kapat ve tekrar aç. En fazla dört güvenli alan kaydedebilirsin."
            setTextColor(Color.WHITE)
            textSize = 15f
        })
        zones.forEachIndexed { index, zone ->
            addAction(zone.name + " · Kaldır") {
                AlertDialog.Builder(this, R.style.RedSafetyDialog)
                    .setTitle(zone.name + " kaldırılsın mı?")
                    .setNegativeButton("Vazgeç", null)
                    .setPositiveButton("Kaldır") { _, _ ->
                        SafeZone.save(this, zones.filterIndexed { i, _ -> i != index })
                        render()
                    }.show()
            }
        }
        if (zones.size < SafeZone.MAX) {
            addAction("Bulunduğum konum") { add() }
            addAction("Haritadan seç") { openMap() }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun redButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        minHeight = dp(48)
        setTextColor(Color.WHITE)
        setBackgroundResource(R.drawable.red_action_button)
        setOnClickListener { action() }
    }

    private fun addAction(label: String, action: () -> Unit) {
        rows.addView(redButton(label, action), LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(10)
        })
    }

    @SuppressLint("MissingPermission")
    private fun add() {
        if (obtainingLocation != null || SafeZone.load(this).size >= SafeZone.MAX) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        askName(::saveHere)
    }

    private fun askName(save: (String) -> Unit) {
        val input = EditText(this).apply {
            hint = "Örneğin Ev"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(255, 200, 204))
            setSingleLine()
            filters = arrayOf(android.text.InputFilter.LengthFilter(40))
        }
        val dialog = AlertDialog.Builder(this, R.style.RedSafetyDialog)
            .setTitle("Güvenli bölge adı")
            .setView(input)
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Kaydet", null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = input.text.toString().trim()
            if (name.isEmpty()) {
                input.error = "Bir ad yaz."
            } else {
                dialog.dismiss()
                save(name)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "MissingPermission")
    private fun openMap() {
        if (SafeZone.load(this).size >= SafeZone.MAX) return
        val centerRequest = CancellationTokenSource()
        val map = WebView(this).apply {
            setBackgroundColor(Color.rgb(35, 20, 23))
            settings.javaScriptEnabled = true
            settings.userAgentString += " EmergencySafety (+https://emergency-safety.com/)"
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    handleMapAttribution(this@SafeZonesActivity, request)

                override fun onPageFinished(view: WebView, url: String) {
                    val firstZone = SafeZone.load(this@SafeZonesActivity).firstOrNull()
                    if (firstZone != null) {
                        view.evaluateJavascript("window.centerMap && window.centerMap(${firstZone.latitude}, ${firstZone.longitude})", null)
                    } else if (AppPermissionManager.hasLocationPermission(this@SafeZonesActivity)) {
                        LocationServices.getFusedLocationProviderClient(this@SafeZonesActivity)
                            .getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, centerRequest.token)
                            .addOnSuccessListener { location ->
                                if (location != null && !centerRequest.token.isCancellationRequested) {
                                    view.evaluateJavascript("window.centerMap && window.centerMap(${location.latitude}, ${location.longitude})", null)
                                }
                            }
                    }
                }
            }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            addView(map, LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.51f).toInt()))
        }
        val dialog = AlertDialog.Builder(this, R.style.RedSafetyDialog)
            .setTitle("Haritadan güvenli bölge seç")
            .setMessage("Haritayı yakınlaştır ve güvenli bölgenin merkezine dokun.")
            .setView(panel)
            .setNegativeButton("Vazgeç", null)
            .create()
        panel.addView(redButton("İşaretli konumu kullan") {
            map.evaluateJavascript("window.selectedPoint ? window.selectedPoint() : null") { value ->
                if (!dialog.isShowing) return@evaluateJavascript
                val point = runCatching { JSONTokener(value).nextValue() as? JSONArray }.getOrNull()
                val lat = point?.optDouble(0) ?: Double.NaN
                val lon = point?.optDouble(1) ?: Double.NaN
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                    Toast.makeText(this, "Önce haritada bir noktaya dokun.", Toast.LENGTH_SHORT).show()
                } else {
                    dialog.dismiss()
                    askName { name -> saveZone(name, lat, lon) }
                }
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        dialog.setOnDismissListener {
            centerRequest.cancel()
            map.stopLoading()
            (map.parent as? ViewGroup)?.removeView(map)
            map.destroy()
        }
        dialog.show()
        val html = assets.open("safe_zone_map.html").bufferedReader().use { it.readText() }
        map.loadDataWithBaseURL("https://emergency-safety.com/", html, "text/html", "UTF-8", null)
    }

    private fun saveZone(name: String, latitude: Double, longitude: Double) {
        val zones = SafeZone.load(this)
        if (zones.size >= SafeZone.MAX) return
        SafeZone.save(this, zones + SafeZone(name, latitude, longitude))
        render()
    }

    @SuppressLint("MissingPermission")
    private fun saveHere(name: String) {
        val pending = CancellationTokenSource()
        obtainingLocation = pending
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, pending.token)
            .addOnCompleteListener { result ->
                obtainingLocation = null
                if (isDestroyed || isFinishing || pending.token.isCancellationRequested) return@addOnCompleteListener
                val location = if (result.isSuccessful) result.result else null
                if (location == null || !location.hasAccuracy() || location.accuracy > 60f) {
                    Toast.makeText(this, "Kesin konum alınamadı. Konumu açıp tekrar dene.", Toast.LENGTH_LONG).show()
                } else {
                    saveZone(name, location.latitude, location.longitude)
                }
            }
    }

    override fun onDestroy() {
        obtainingLocation?.cancel()
        super.onDestroy()
    }
}
