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

    private val headings = listOf(
        "Kullanım Kılavuzu",
        "Acil Durum İletişimi",
        "Gizlilik Politikası",
        "Hukuki Bilgilendirme",
        "Hikâyemiz",
        "Açık Kaynak Lisansları",
        "Uygulama Hakkında"
    )

    private val descriptions = listOf(
        "EmergencySafety'nin sarı mesajlaşma bölümü günlük sohbet, sosyal medya veya eğlence amacıyla değil; acil durumlarda ve acil durum hazırlığında güvenilir kişilerle iletişim kurmak için tasarlanmıştır.\n\nLütfen bu alanı yalnızca acil durumlarla ilgili iletişim ve hazırlık amacıyla kullanın. Gereksiz mesajlar, önemli yardım çağrılarının fark edilmesini zorlaştırabilir.\n\nMesaj gönderildi bilgisi, mesajın mutlaka okunduğu veya yardımın ulaştığı anlamına gelmez. Resmi acil yardım hizmetleriyle iletişimin yerini tutmaz.",
        "GİZLİLİK BİLGİLENDİRMESİ — TASLAK\n\nEmergencySafety, işlevleri için gerekli verileri mümkün olduğunca sınırlı tutmayı hedefler. E-posta ile hesap doğrulaması yapılır. Mesajlaşma hizmetinin çalışması için sunucuda hesap, bağlantı, mesaj ve teslim/okunma durumlarına ilişkin kayıtlar bulunabilir. Bildirimler için cihaz bildirim belirteçleri işlenebilir.\n\nKonum, mikrofon ve kamera özellikleri ilgili cihaz izinlerine ve kullanıcının başlattığı güvenlik işlevlerine bağlıdır. Sesle başlatılan acil durumda, önceden açık rıza verdiyseniz ses kaydı ve kamera izni varsa fotoğraflar seçtiğiniz acil durum kişilerine gönderilmeye çalışılır. Rızanızı kırmızı menüden geri alabilirsiniz. Firebase bildirimleri ve e-posta gönderimi gibi üçüncü taraf altyapılar kullanılmaktadır. Bu nedenle hiçbir verinin üçüncü taraf hizmetlerce işlenmediği söylenemez.\n\nMesajların uçtan uca şifrelendiği şu aşamada garanti edilmemektedir. Veri saklama süreleri, silme yöntemleri ve hizmet sağlayıcıların ayrıntıları doğrulanarak yayın öncesinde tamamlanacak resmi gizlilik politikası ayrıca yayımlanacaktır. Bu metin nihai KVKK aydınlatma metni değildir.",
        "EmergencySafety, resmi acil çağrı, ambulans, sağlık veya kolluk hizmeti değildir. Yardım istemeyi kolaylaştıran tamamlayıcı bir güvenlik aracıdır.\n\nİnternet kesintisi, pil durumu, cihaz ve işletim sistemi kısıtlamaları, eksik izinler veya üçüncü taraf hizmet arızaları nedeniyle sesli komutlar algılanamayabilir; mesajlar, bildirimler ve konum bilgileri gecikebilir ya da ulaşmayabilir.\n\nUygulama, her koşulda kesintisiz çalışmayı veya yardımın mutlaka ulaşmasını garanti etmez. Acil tehlikede uygun olduğunda 112'yi arayın.\n\nUygulamayı başkalarının mahremiyetini ihlal etmek veya hukuka aykırı kayıt yapmak için kullanmayın. Bu açıklama kanunen sınırlandırılamayan hakları ortadan kaldırmaz. Yayın öncesi hukuki inceleme yapılacaktır.",
        "Bir fikir, bir cep telefonu ve yapay zekâ…\n\nEmergencySafety, tehlike anında telefonuna ulaşamayan bir insanın nasıl yardım isteyebileceği sorusuyla başlayan bir fikirden doğdu.\n\nGeliştiricisi, 44 yaşında ve yazılım geliştirme bilgisi olmadan, yalnızca bir cep telefonu ve ChatGPT yardımıyla bu fikri gerçek bir Android uygulamasına dönüştürmeye başladı.\n\nDenemeler, hatalar, tekrar yapılan derlemeler ve iki telefonla gerçekleştirilen testler bu yolculuğun parçası oldu. Hedef, günlük bir sohbet uygulaması değil; ihtiyaç anında insanlara yardımcı olabilecek, şeffaf ve güvenlik odaklı bir araç geliştirmek.\n\nNot: Hâlâ kodlama bilmiyorum.",
        "",
        "EmergencySafety\n\nGüvenlik odaklı acil durum hazırlığı, yardım çağrısı ve iletişim uygulaması.\n\nKırmızı: Acil durum protokolleri\nSarı: Acil durum iletişimi\nMavi: Yakındaki hizmetler ve bilgi merkezi\n\nBu bölümdeki politika ve hukuki metinler yayın öncesi taslak niteliğindedir. Uygulamanın gerçek teknik işleyişi ve mevzuat gereklilikleri doğrulanarak güncellenecektir."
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
        content.addView(text("Güvenlik • Şeffaflık • Bilinçli kullanım", 12f).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(18))
        })

        headings.forEachIndexed { index, heading ->
            val row = text(heading + "   ›", 16f, true).apply {
                background = panelBackground()
                setPadding(dp(15), dp(17), dp(12), dp(17))
                isClickable = true
                isFocusable = true
                contentDescription = heading
                setOnClickListener {
                    if (heading == "Açık Kaynak Lisansları") showOpenSourceLicenses()
                    else showInfoDetail(heading, descriptions.getOrNull(index - 1))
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
        text(label, 15f, true).apply {
            setPadding(dp(6), dp(15), dp(6), dp(15))
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun showInfoDetail(heading: String, body: String?, backLabel: String = "‹ Bilgi merkezine dön") {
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
            emergencySafetyGuide.forEach { section ->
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
        content.addView(text(backLabel, 14f, true).apply {
            setPadding(dp(5), dp(12), dp(5), dp(12))
            setOnClickListener { dialog.dismiss() }
        })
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
