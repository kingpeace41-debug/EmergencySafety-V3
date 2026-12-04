package com.example.emergencysafety

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.oss.licenses.OssLicensesMenuActivity

class BlueInfoActivity : AppCompatActivity() {

    private val pages = listOf(
        "Kullanım Kılavuzu" to emergencySafetyGuide,
        "Acil Durum İletişimi" to emergencyCommunicationInfo,
        "Gizlilik Politikası" to privacyInformation,
        "Hukuki Bilgilendirme" to legalInformation,
        "Hikâyemiz" to projectStory,
        "Açık Kaynak Lisansları" to emptyList(),
        "Uygulama Hakkında" to aboutInformation
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_blue_info)

        findViewById<ImageView>(R.id.blueButton1).setOnClickListener {
            openNearbySearch("hastane acil servis")
        }
        findViewById<ImageView>(R.id.blueButton2).setOnClickListener {
            openNearbySearch("polis merkezi jandarma")
        }
        findViewById<ImageView>(R.id.blueButton3).setOnClickListener {
            openNearbySearch("eczane")
        }
        findViewById<ImageView>(R.id.blueInfoCenterButton).setOnClickListener {
            showInfoCenter()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun panelBackground(): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(24, 39, 61), Color.rgb(8, 19, 35))
        ).apply {
            cornerRadius = dp(15).toFloat()
            setStroke(dp(1), Color.rgb(95, 139, 182))
        }

    private fun text(value: String, size: Float, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = value
            textSize = size
            setTextColor(Color.rgb(224, 235, 249))
            if (bold) setTypeface(null, Typeface.BOLD)
        }

    private fun showInfoCenter() {
        val dialog = Dialog(this)
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(18))
            background = panelBackground()
        }
        val title = text("BİLGİ VE GÜVEN MERKEZİ", 19f, true).apply {
            gravity = Gravity.CENTER
        }
        content.addView(title)
        title.setPadding(0, 0, 0, dp(14))
        pages.forEach { (heading, sections) ->
            val row = MenuButton(this).apply {
                text = heading
                setOnClickListener {
                    if (sections.isEmpty()) showOpenSourceLicenses()
                    else showInfoDetail(heading, sections = sections)
                }
            }
            content.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(9) })
        }
        scroll.addView(content)
        dialog.setContentView(scroll)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.82f).toInt()
        )
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.82f).toInt()
        )
    }

    private fun showOpenSourceLicenses() {
        val dialog = Dialog(this)
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = panelBackground()
        }
        scroll.addView(content)
        content.addView(text("Açık Kaynak Lisansları", 20f, true))
        val summary = assets.open("licenses/attributions.txt").bufferedReader().use { it.readText() }
        content.addView(text(summary.trim(), 15f).apply {
            setPadding(0, dp(14), 0, dp(14))
            setLineSpacing(dp(4).toFloat(), 1f)
        })

        val documents = listOf(
            "Seda model kartı ve kaynak atıfları" to "seda/model-card.md",
            "Apache License 2.0" to "licenses/apache-2.0.txt",
            "Creative Commons BY-SA 4.0" to "licenses/cc-by-sa-4.0.txt",
            "sherpa-onnx lisansı" to "licenses/sherpa-onnx.txt",
            "ONNX Runtime lisansı" to "licenses/onnxruntime.txt",
            "ONNX Runtime üçüncü taraf bildirimleri" to "licenses/onnxruntime-notices.txt",
            "Diğer yerel kütüphanelerin bildirimleri" to "licenses/native-notices.txt",
            "Leaflet 1.9.4 lisansı" to "licenses/leaflet.txt",
            "OpenStreetMap veri lisansı" to "licenses/odbl-1.0.txt"
        )
        for ((label, asset) in documents) {
            content.addView(licenseLink(label) {
                val license = assets.open(asset).bufferedReader().use { it.readText() }
                showInfoDetail(label, license, "‹ Açık Kaynak Lisanslarına dön")
            })
        }
        content.addView(licenseLink("Android kütüphaneleri ve üçüncü taraf lisansları") {
            OssLicensesMenuActivity.setActivityTitle("Android kütüphanelerinin lisansları")
            startActivity(Intent(this, OssLicensesMenuActivity::class.java))
        })
        content.addView(licenseLink("Seda modelinin kaynak sayfası") {
            openAttributionLink(this, Uri.parse("https://huggingface.co/atasoglu/seda-v0.1"))
        })
        content.addView(licenseLink("OpenStreetMap telif ve lisans sayfası") {
            openAttributionLink(this, openStreetMapCopyright)
        })
        content.addView(licenseLink("‹ Bilgi merkezine dön") { dialog.dismiss() })
        dialog.setContentView(scroll)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.82f).toInt()
        )
    }

    private fun licenseLink(label: String, action: () -> Unit): TextView =
        MenuButton(this).apply {
            text = label
            val margin = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            margin.topMargin = dp(7)
            layoutParams = margin
            setOnClickListener { action() }
        }

    private fun showInfoDetail(
        heading: String,
        body: String? = null,
        backLabel: String = "‹ Bilgi merkezine dön",
        sections: List<GuideSection> = emptyList()
    ) {
        val dialog = Dialog(this)
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(22))
            background = panelBackground()
        }
        content.addView(text(heading, 20f, true))
        if (body != null) {
            content.addView(text(body, 15f).apply {
                setPadding(0, dp(16), 0, dp(18))
                setLineSpacing(dp(4).toFloat(), 1f)
            })
        } else {
            sections.forEach { section ->
                val sectionTitle = text(section.title, 17f, true).apply {
                    setPadding(0, dp(20), 0, dp(6))
                    androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
                }
                content.addView(sectionTitle)
                section.image?.let { image ->
                    content.addView(ImageView(this).apply {
                        setImageResource(image)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(
                        dp(if (section.wideImage) 176 else 62),
                        dp(if (section.wideImage) 55 else 62)
                    ).apply { bottomMargin = dp(6) })
                }
                content.addView(text(section.body, 15f).apply {
                    setLineSpacing(dp(4).toFloat(), 1f)
                })
            }
        }
        content.addView(licenseLink(backLabel) { dialog.dismiss() })
        scroll.addView(content)
        dialog.setContentView(scroll)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.82f).toInt()
        )
    }

    private fun openNearbySearch(query: String) {
        val uri = Uri.parse(
            "https://www.google.com/maps/search/?api=1&query=" + Uri.encode(query)
        )
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Harita açılamadı. İnternet bağlantınızı kontrol edin.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
