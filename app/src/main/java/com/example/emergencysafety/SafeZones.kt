package com.example.emergencysafety

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.os.Bundle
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

internal data class SafeZone(val name: String, val latitude: Double, val longitude: Double) {
    fun distance(location: Location): Float = FloatArray(1).also {
        Location.distanceBetween(latitude, longitude, location.latitude, location.longitude, it)
    }[0]

    companion object {
        const val RADIUS = 150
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
            text = "En fazla dört konum kaydet. Power açıkken dinleme, kayıtlı yerlerin yaklaşık 150 metre yakınında duraklar ve bölgeden çıkınca sürer. İlk bölgeyi ekledikten sonra Power ile dinlemeyi yeniden başlat."
            setTextColor(Color.WHITE)
            textSize = 15f
        })
        zones.forEachIndexed { index, zone ->
            rows.addView(Button(this).apply {
                text = zone.name + " · Kaldır"
                setOnClickListener {
                    AlertDialog.Builder(this@SafeZonesActivity, R.style.RedSafetyDialog)
                        .setTitle(zone.name + " kaldırılsın mı?")
                        .setNegativeButton("Vazgeç", null)
                        .setPositiveButton("Kaldır") { _, _ ->
                            SafeZone.save(this@SafeZonesActivity, zones.filterIndexed { i, _ -> i != index })
                            render()
                        }.show()
                }
            })
        }
        if (zones.size < SafeZone.MAX) rows.addView(Button(this).apply {
            text = "Bulunduğum konumu ekle"
            setOnClickListener { add() }
        })
    }

    @SuppressLint("MissingPermission")
    private fun add() {
        if (obtainingLocation != null || SafeZone.load(this).size >= SafeZone.MAX) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        val input = EditText(this).apply {
            hint = "Örneğin Ev"
            setSingleLine()
            filters = arrayOf(android.text.InputFilter.LengthFilter(40))
        }
        AlertDialog.Builder(this, R.style.RedSafetyDialog).setTitle("Güvenli bölge adı")
            .setView(input).setNegativeButton("Vazgeç", null).setPositiveButton("Konumu kaydet") { _, _ ->
                val label = input.text.toString().trim()
                if (label.isNotEmpty()) saveHere(label)
            }.show()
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
                val zones = SafeZone.load(this)
                if (location == null || !location.hasAccuracy() || location.accuracy > 60f) {
                    Toast.makeText(this, "Kesin konum alınamadı. Konumu açıp tekrar dene.", Toast.LENGTH_LONG).show()
                } else if (zones.size < SafeZone.MAX) {
                    SafeZone.save(this, zones + SafeZone(name, location.latitude, location.longitude))
                    render()
                }
            }
    }

    override fun onDestroy() {
        obtainingLocation?.cancel()
        super.onDestroy()
    }
}
