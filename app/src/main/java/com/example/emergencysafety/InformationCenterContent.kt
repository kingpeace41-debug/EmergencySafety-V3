package com.example.emergencysafety

internal val emergencyCommunicationInfo = listOf(
    GuideSection("İlk kurulum", """
        Hesabına giriş yap. Sarı menüden güvendiğin kişilere bağlantı isteği gönder. İstekler kabul edilince kırmızı menüden en fazla üç acil durum kişisi seç ve yardım mesajını kaydet. Kişilerinden bildirimlerini kontrol etmelerini iste. Birlikte yapacağınız denemeyi önceden haber ver.
        """.trimIndent()),
    GuideSection("Yardım iste ve konumunu paylaş", """
        Kırmızı menüdeki manuel protokolle veya ana ekranda güç düğmesiyle dinlemeyi açıp acil başlatma komutunu iki kez söyleyerek yardım isteyebilirsin. Uygulama kayıtlı mesajı göndermeyi ve izinler uygunsa canlı konum paylaşımını başlatmayı dener. Sesli tetiklemeyle kayıt göndermek ayrıca onay gerektirir.
        """.trimIndent()),
    GuideSection("Yardım mesajı aldığında", """
        Bildirimi aç ve gönderenin mesajını oku. Haritada konumun son güncelleme zamanına ve doğruluk bilgisine bak. Güvenliyse gönderenle iletişim kur. Durum acilse 112’ye kişi, olay ve bilinen konum bilgilerini aktar. Canlı bağlantı paylaşırsan alıcı bağlantıyı başkasına iletebilir. İhtiyaç sona erdiğinde bağlantıyı oluşturan kişi iptal edebilir.
        """.trimIndent()),
    GuideSection("Teslim işaretleri", """
        Tek tik mesajın gönderildiğini, iki tik karşı cihaza ulaştığını ve göz işareti mesajın okunduğunu gösterir. Telefon çevrimdışıysa veya bildirimler kapalıysa alıcının mesajı fark etmesi gecikebilir. Bir işaret, birinin yardım için harekete geçtiğini tek başına göstermez.
        """.trimIndent())
)

internal val privacyInformation = listOf(
    GuideSection("Hesap ve bağlantılar", """
        E-posta adresin hesap açma ve giriş için kullanılır. E-posta koduyla girişte doğrulama iletisi Brevo üzerinden gönderilir. Google ile giriş seçeneğinde hesap doğrulaması Google ile yapılır. Hesap ve oturum bilgileri, kişi bağlantıları ve iletim bildirimleri hizmetin çalışması için işlenir. Oturum bilgileri cihazda Android Keystore ile korunan depoda tutulur.
        """.trimIndent()),
    GuideSection("Mesajlar, aramalar ve bildirimler", """
        Kişilerle özel sohbetler Matrix üzerinden uçtan uca şifrelenir. Bu koruma şifreli sohbet içeriğini kapsar. Bağlantı, bildirim, teslim ve oturum bilgileri hizmetin çalışması için ayrıca işlenir. Bildirimler Firebase Cloud Messaging üzerinden cihaza ulaştırılır. WebRTC, sesli ve görüntülü görüşme için bağlantı kurar. Doğrudan bağlantının mümkün olmadığı durumlarda görüşme trafiği TURN sunucusundan aktarılabilir.
        """.trimIndent()),
    GuideSection("Mikrofon, kamera ve konum", """
        Dinleme açıkken sesli komutlar Seda ile telefonda tanınır. Acil durum ses kaydı ve fotoğrafı ayrı bir seçenektir. Sesli Komut Ayarları’nda onay verdiğinde ve ilgili izinler uygunsa kayıtlar seçtiğin kişilerin şifreli sohbetlerine gönderilmeye çalışılır. Alıcılar kendilerine ulaşan içerikleri kaydedebilir. Canlı konum paylaşımı açıkken koordinatlar sunucuya aktarılır. Harita gösteriminde OpenStreetMap, Google Haritalar’da açmayı seçtiğinde Google Haritalar kullanılır. Paylaşılabilir canlı konum bağlantısını elinde bulunduran kişiler, bağlantı açıkken konumu görüntüleyebilir.
        """.trimIndent()),
    GuideSection("İzinlerini ve paylaşımını yönet", """
        Mikrofon dinlemesini ana ekrandaki güç düğmesiyle kapatabilirsin. Acil durum kaydı onayını Sesli Komut Ayarları’ndan geri alabilirsin. Telefon ayarlarından uygulama izinlerini değiştirebilirsin. Canlı konum oturumunu durdurabilir, oluşturduğun canlı bağlantıları harita ekranından iptal edebilirsin. Alıcıların daha önce kaydettiği kopyalar kendi cihazlarında kalır.
        """.trimIndent()),
    GuideSection("Oturumu kapatma", """
        Ana ekrandaki hesap düğmesinden çıkış yapabilirsin. Çıkış yapmak, sunucudaki hesabı ve karşı tarafta bulunan sohbet kopyalarını silmez. Bu ekrandaki açıklamalar, uygulamanın veri kullanımını ve telefondan yönetebildiğin seçenekleri anlatır.
        """.trimIndent())
)

internal val legalInformation = listOf(
    GuideSection("Acil yardım", """
        EmergencySafety, yardım isteğini önceden seçtiğin kişilere iletmek için tasarlandı. 112’ye ulaşmak için telefonun arama ekranını kullan. Türkiye’de güvenli bir şekilde arama yapabiliyorsan acil durumda 112’yi ara.
        """.trimIndent()),
    GuideSection("Çalışma koşulları", """
        Mesaj ve canlı konum iletimi telefonun bağlantısına, izinlere ve alıcının cihazına bağlıdır. Pil tasarrufu, kapatılan dinleme veya düşük konum doğruluğu bazı işlevleri etkileyebilir. Sesli komutun tanınması ve iletinin teslim edilmesi her koşulda garanti edilemez. Yardım hazırlığını ve kişilerini önceden kontrol et.
        """.trimIndent()),
    GuideSection("Kayıt ve paylaşım", """
        Ses ve fotoğraf kaydı ayrı olarak etkinleştirilir. Kayıtlar çevredeki kişilerin sesini veya görüntüsünü içerebilir. Bu özelliği ve konum bağlantılarını kullanırken ilgili kişilerin mahremiyetine ve yürürlükteki kurallara dikkat et. Kayıt seçeneğini Sesli Komut Ayarları’ndan kapatabilirsin.
        """.trimIndent()),
    GuideSection("Üçüncü taraf bileşenleri", """
        Kullanılan açık kaynak modellerin, harita bileşenlerinin ve kütüphanelerin bildirimlerine Bilgi ve Güven Merkezi’ndeki Açık Kaynak Lisansları bölümünden ulaşabilirsin.
        """.trimIndent())
)

internal val projectStory = listOf(
    GuideSection("Bir fikir, bir cep telefonu ve yapay zekâ…", """
        EmergencySafety, tehlike anında telefonuna ulaşamayan bir insanın nasıl yardım isteyebileceği sorusuyla başladı.

        Geliştiricisi, 44 yaşında ve yazılım geliştirme bilgisi olmadan, bir cep telefonu ve ChatGPT yardımıyla bu fikri bir Android uygulamasına dönüştürmeye başladı. İlk sürümler, iki telefonla yapılan denemeler ve acil durumda işe yarayacak özelliklere odaklanmak bu çalışmayı şekillendirdi.

        Not: Hâlâ kodlama bilmiyorum.
        """.trimIndent())
)

internal val aboutInformation = listOf(
    GuideSection("EmergencySafety", "Acil durum hazırlığı, seçtiğin kişilere yardım mesajı gönderme ve canlı konum paylaşımı için geliştirilmiş bir Android uygulaması."),
    GuideSection("Kırmızı menü", "Acil durum kişilerini ve mesajını ayarla, sesli komut oluştur, güvenli alan seç veya manuel protokolü başlat."),
    GuideSection("Sarı menü", "Güvendiğin kişilerle bağlantı kur, şifreli sohbetten mesaj ve dosya gönder, sesli veya görüntülü arama yap."),
    GuideSection("Mavi menü", "Yakındaki hastane acillerini, polis veya jandarma birimlerini ve eczaneleri haritada ara. Kullanım kılavuzunu, gizlilik açıklamalarını ve açık kaynak lisanslarını Bilgi ve Güven Merkezi’nde bulabilirsin.")
)

internal val redMenuIntroduction = """
    1. KİŞİLERİNİ VE MESAJINI HAZIRLA
    Önce sarı menüde güvendiğin kişilerle bağlantı kur. Kırmızı menüde Rehber ve Mesaj Ayarları’ndan en fazla üç kişi seç ve göndermek istediğin mesajı kaydet.

    2. SESLİ KOMUTLARINI AYARLA
    Acil durumu başlatma ve iptal etme ile siren ve flaşı açma ve kapatma için dört farklı komut belirle. Renk veya kendi kelimenle birlikte 10–99 arasında bir sayı kullan. Ana ekranda güç düğmesiyle dinlemeyi aç ve seçtiğin komutu kısa arayla iki kez söyle. Dinlemenin açık olduğunu bildirimden kontrol et.

    3. GÜVENLİ ALANI VE İZİNLERİ KONTROL ET
    En fazla dört güvenli alan kaydedebilirsin. Güç düğmesiyle dinleme açıkken kayıtlı bir alanın 75 metre yarıçapına girince dinleme duraklar. Dışarı çıkınca tekrar çalışır. Mikrofon, konum ve bildirim izinlerini kullanmadan önce kontrol et.

    4. YARDIM İSTE VE GEREKİNCE DURDUR
    Manuel protokol veya sesli başlatma, mesajı ve canlı konumu seçtiğin kişilere ulaştırmayı dener. Siren ve flaş ayrı komutlarla yönetilir. Ses ve fotoğraf seçeneği kapalı başlar. Onay verirsen sesli protokol sırasında ve izinler uygunsa kayıt alınarak seçtiğin kişilere gönderilmeye çalışılır. Canlı konumu ilgili bildirimden de durdurabilirsin.

    Bu uygulama doğrudan 112’yi aramaz. Türkiye’de acil tehlikede arayabiliyorsan 112’yi ara. Bu bilgileri Mavi Menü → Bilgi ve Güven Merkezi → Kullanım Kılavuzu’nda yeniden bulabilirsin.
""".trimIndent()
