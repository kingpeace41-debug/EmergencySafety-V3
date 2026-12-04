package com.example.emergencysafety

internal data class GuideSection(
    val title: String,
    val body: String,
    val image: Int? = null,
    val wideImage: Boolean = false
)

internal val emergencySafetyGuide = listOf(
    GuideSection(
        "Başlamadan önce",
        """
        EmergencySafety, acil durumda önceden seçtiğin kişilere haber vermeni ve konumunu paylaşmanı kolaylaştırır. Türkiye’de acil tehlikede güvenle arama yapabiliyorsan 112’yi ara.

        1. Mesajlaşmayı kullanmak için hesabına giriş yap.
        2. Sarı bölümde güvendiğin kişileri ekle ve bağlantı isteklerinin kabul edilmesini bekle.
        3. Kırmızı bölümde acil durum kişilerini seç, mesajını kaydet ve sesli komutlarını ayarla.
        4. Mikrofon, kamera, konum ve bildirim izinlerini kontrol et. Acil durumda kullanacağın kişilerle önceden haberleşip güvenli bir ortamda sistemi dene.
        """.trimIndent()
    ),
    GuideSection(
        "Hesap düğmesi",
        """
        Ana sayfadaki yuvarlak hesap düğmesine dokun. Bir hesabın varsa oturum bilgilerini burada görebilirsin. Oturum açık değilse giriş ekranına geçebilirsin.
        """.trimIndent(),
        R.drawable.log_button
    ),
    GuideSection(
        "Ana sayfadaki güç tuşu",
        """
        Kurdun altındaki yuvarlak güç tuşuna basınca sesli dinleme açılır. Mikrofon izni gerekiyorsa ekrandaki yönlendirmeyi izle. Kamera izni, sesle başlayan acil durumlarda fotoğraf çekilmesi için kullanılır.

        Kurt yavaşça aktif görünüme geçer. Sesli dinlemenin açık olduğunu kalıcı bildirimden kontrol edebilirsin. Güç tuşuna yeniden basınca dinleme kapanır ve kurt pasif görünüme döner.

        Bir güvenli alanın içindeysen dinleme duraklayabilir. Bu sırada kurt pasif görünür. Alanın dışına çıktığında dinleme otomatik devam eder. Dinlemeyi tamamen kapatmak için güç tuşunu kullan.
        """.trimIndent(),
        R.drawable.power_button
    ),
    GuideSection(
        "Kırmızı menü · Acil durum ayarları",
        """
        Ana sayfadaki kırmızı kalkana dokun. Menüde üstten alta sırasıyla rehber ve mesaj ayarları, sesli komut ayarları, güvenli alan belirleme ve manuel acil durum protokolü bulunur.
        """.trimIndent(),
        R.drawable.kirmizi_1
    ),
    GuideSection(
        "Rehber ve mesaj ayarları",
        """
        En fazla üç acil durum kişisi seçebilirsin. Listede sarı bölümde bağlantı isteğini kabul etmiş kişiler görünür. Alıcıları önceden bilgilendir ve eski bir kişi seçili kalmışsa güncelle.

        Gönderilecek mesajı aç, ihtiyacına göre düzenle ve kaydet. Kısa ve net bir mesaj yaz. Örneğin “Yardıma ihtiyacım olabilir. Lütfen konumumu kontrol edip bana ulaş.” Acil durum başlatıldığında uygulama bu kayıtlı mesajı kullanır.
        """.trimIndent(),
        R.drawable.red_button_1, wideImage = true
    ),
    GuideSection(
        "Sesli komutlar ve kendi şifreni belirleme",
        """
        Dört ayrı komut vardır: acil durumu başlat, acil durumu iptal et, siren ve flaşı başlat, siren ve flaşı durdur. Her birine farklı bir şifre ver.

        Hazır düzende renk listesinden bir renk, sayı listesinden 11–99 arasında bir sayı seç. Kendi kelimeni kullanmak için “Şifremi kendim belirleyeceğim” tuşuna dokun. Tablodaki Renk sütunu Kelime olur. Her satıra yalnızca harflerden oluşan bir kelime yaz ve sayı listesinden 10–99 arasında bir sayı seç. “Renk ve sayıya dön” ile hazır tabloyu açabilirsin. Son olarak “Komutları kaydet” tuşuna bas.

        Günlük konuşmada az geçen, kolay söyleyebildiğin bir kelime seç. Örneğin Leylek 41 komutunu “leylek kırk bir” diye söyle. Dinleme açıkken aynı komutu kısa arayla iki kez tamamla. Telefon farklı mesafelerde ve ortam sesleri varken sözcükleri farklı algılayabilir. Önceden alıcılara haber vererek, ekran açıkken ve kilitliyken dene.
        """.trimIndent(),
        R.drawable.red_button_2, wideImage = true
    ),
    GuideSection(
        "Güvenli alan belirleme",
        """
        1. Kırmızı menüde “Güvenli Alan Belirleme” görseline dokun.
        2. “Bulunduğum konum” ile telefonunun o anki konumunu al. Kesin konum izni ve yeterli GPS doğruluğu gerekir.
        3. Başka bir yer için “Haritadan seç”e dokun. Haritayı yakınlaştır, alanın merkezine dokun, kırmızı işareti kontrol et ve “İşaretli konumu kullan”ı seç. Haritanın yüklenmesi için internet gerekir.
        4. “Ev” gibi bir ad yaz ve “Kaydet”e dokun. Bir alanı silmek için listedeki adının yanındaki “Kaldır” işlemini onayla.

        İlk alanı eklediğinde dinleme açıksa ana sayfadaki güç tuşuyla kapatıp tekrar aç. Dinleme açıkken telefon kayıtlı bir alanın 75 metre yarıçaplı alanına (150 metre çap) girdiğinde dinleme duraklar. Alanların dışına çıkınca kendiliğinden sürer. Geçişin algılanması konum doğruluğuna ve telefonun güncelleme sıklığına bağlıdır. Güvenli alan içinde sesli komut bekliyorsan önce dinleme bildirimini kontrol et. Gerektiğinde manuel protokolü kullanabilirsin.

        En fazla dört güvenli alan kaydedebilirsin.
        """.trimIndent(),
        R.drawable.red_safe_zone_button, wideImage = true
    ),
    GuideSection(
        "Sesle başlatılan acil durum",
        """
        Güç tuşuyla dinlemeyi aç ve acil durum başlatma komutunu kısa arayla iki kez söyle. Bu akışta gönderme düğmesine dokunman gerekmez. Uygulama kayıtlı mesajı seçili kişilere göndermeyi ve canlı konumu başlatmayı dener. Telefonun izin verdiği durumda siyah ekran açılabilir.

        Kırmızı menüden açılan Sesli Komut Ayarları’ndaki “Acil durumda ses ve fotoğraf” seçeneği başlangıçta kapalıdır. Açık rıza metnini okuyup etkinleştirirsen ve dinleme bildirimi açıksa, mesajdan yaklaşık bir dakika sonra 30 saniyelik ses kaydı başlar. Kamera izni ve cihaz desteği varsa ön ve arka kameradan birer fotoğraf çekilir. Ses ve fotoğraflar, ilk acil durum mesajı sunucu tarafından kabul edilen kişilerle uygun şifreli sohbet üzerinden gönderilmeye çalışılır. İşlem yaklaşık beş dakikada bir tekrarlanır. O acil durumdaki kayıtları dinleme bildiriminden durdurabilir veya Sesli Komut Ayarları’ndan rızanı geri alabilirsin. Bağlantıyı, izinleri ve alıcılarla şifreli sohbeti önceden kontrol et.

        Bitirmek için kaydettiğin acil durum iptal komutunu kısa arayla iki kez söyle. Bu işlem sesli acil durum akışını ve konum takibini durdurur. Sonraki kullanım için dinlemeyi ana sayfadaki güç tuşuyla yeniden aç.

        Siren ve flaş için ayarladığın ayrı başlatma ve durdurma komutlarını kullan. Ana sayfada ses kısma tuşunu yaklaşık iki saniye basılı tutmak da sireni durdurur.
        """.trimIndent(),
        R.drawable.power_button
    ),
    GuideSection(
        "Manuel acil durum protokolü",
        """
        Kırmızı menünün en altındaki “Manuel Acil Durum Protokolünü Başlat” görseline dokun. Birinci pencerede “Devam et”, ikinci pencerede “Acil durumu başlat” seçeneğine bas. İkinci onay gerçek gönderimi başlatır.

        Uygulama kayıtlı mesajı gönderir ve izinler uygunsa canlı konumu başlatmayı dener. Bu akış yalnızca mesaj ve konum içindir. Canlı konumu SOS bildirimindeki “Konumu durdur” seçeneğiyle kapatabilirsin.

        Sonuç penceresinde sunucunun kaç mesajı kabul ettiğini görürsün. Alıcının mesajı gördüğünü öğrenmek için kendisinden yanıt bekle.
        """.trimIndent(),
        R.drawable.red_button_3, wideImage = true
    ),
    GuideSection(
        "Sarı menü · Bağlantılar, mesajlar ve aramalar",
        """
        Sarı kalkana dokun. Bağlantı isteğini gönder ve karşı taraf kabul ettiğinde sohbeti aç. “Bu sohbet iki uçtan şifrelidir” ifadesi özel sohbeti gösterir. Cihaz doğrulaması istenirse sohbetin sunduğu bağlantıyı izle.

        Gelen bir mesajı sağa kaydırınca yanıtın üzerinde o mesajdan alıntı görünür. Arama simgeleriyle sesli veya görüntülü arama yapabilirsin. Arama geldiğinde “Yanıtla” ya da “Reddet”i seç. Arama bittikten sonra süre veya cevapsız arama bilgisi sohbette görünür.

        Mikrofonu görüşme içinden kapatıp açabilirsin. Görüntülü aramada kendi kamera önizlemeni ekranda sürükleyebilir ve ses çıkışını Bluetooth’a alabilirsin. Dosya veya fotoğrafı başka bir uygulamadan göndermek için Android’in paylaşım menüsünde “ES ile paylaş”ı seç ve alıcıyı belirle.
        """.trimIndent(),
        R.drawable.sari_1
    ),
    GuideSection(
        "Acil durum mesajı ve canlı konum geldiğinde",
        """
        Gelen acil durum bildirimini veya ana sayfada görünen kırmızı uyarıyı aç. Mesajı oku ve gerekiyorsa kişiyi ara. Sohbetteki canlı konum bağlantısına dokunarak haritayı açabilirsin. Gönderenin telefonu henüz ilk konumu iletmediyse konumun gelmesini beklediğini belirten bir yazı görürsün.

        Haritada son güncelleme zamanına ve doğruluk bilgisindeki metre değerine bak. Harita ekranındaki “Google Haritalar’da aç” veya “Son noktayı paylaş” seçenekleri o anda alınan noktayı kullanır. Canlı bağlantı oluşturma yetkin varsa “Canlı bağlantıyı paylaş” seçeneğini kullan. Konum bağlantısını yalnızca güvendiğin kişilerle paylaş.
        """.trimIndent()
    ),
    GuideSection(
        "Mavi menü · Yakındaki hizmetler",
        """
        Ana sayfadaki mavi kalkana dokun. Aradığın hizmetin tuşunu seçince yakındaki yerleri bulmak için harita araması açılır.
        """.trimIndent(),
        R.drawable.mavi_1
    ),
    GuideSection(
        "En yakın sağlık kuruluşu",
        "Hastane veya acil servis aramak için bu tuşa dokun.",
        R.drawable.blue_button_1, wideImage = true
    ),
    GuideSection(
        "En yakın kolluk kuvveti",
        "Polis merkezi veya jandarma noktası aramak için bu tuşa dokun.",
        R.drawable.blue_button_2, wideImage = true
    ),
    GuideSection(
        "En yakın eczane",
        "Yakınındaki eczaneleri haritada aramak için bu tuşa dokun.",
        R.drawable.blue_button_3, wideImage = true
    ),
    GuideSection(
        "Bilgi Merkezi",
        """
        Mavi menünün en altındaki “Bilgi Merkezi” görseli bu kılavuzu, gizlilik açıklamalarını ve uygulama hakkındaki bilgileri açar.
        """.trimIndent(),
        R.drawable.blue_info_center_button, wideImage = true
    ),
    GuideSection(
        "Dinleme, mesaj veya konum çalışmadığında",
        """
        • Sesli komut algılanmıyorsa ana sayfadaki güç tuşunu, kalıcı dinleme bildirimini, mikrofon iznini ve güvenli alan durumunu kontrol et. Komutu iki kez, kısa bir arayla söyle.
        • Son uygulamalar ekranındaki “Tümünü kapat” veya Android’deki “Zorla durdur” işlemi dinlemeyi sona erdirebilir. Uygulamayı yeniden açıp dinlemeyi kontrol et.
        • Mesaj ulaşmıyorsa telefonların internet bağlantısını, kayıtlı acil durum kişilerini, bildirim izinlerini ve şifreli sohbeti kontrol et.
        • Konum görünmüyorsa gönderen telefonda konumun ve gerekli izinlerin açık olduğunu doğrula. Telefonda pil tasarrufu veya zayıf sinyal güncellemeleri geciktirebilir.
        • Fotoğraf gelmiyorsa gönderen telefonun kamera iznini ve şifreli sohbeti kontrol et. İzin değişikliğinden sonra güç tuşuyla dinlemeyi yeniden başlat.
        """.trimIndent()
    )
)
