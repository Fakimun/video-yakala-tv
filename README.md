# Video Yakala TV

**[Türkçe](#türkçe) · [English](#english)**

---

## Türkçe

Web sitelerindeki videoları Android TV kutunuzda reklamsız, hafif bir oynatıcıda izleyin.
Videoyu telefonda bulun, linki gönderin; video TV'de başlar ve telefonunuz kumanda olur.

### Neler yapar?

- **Telefondan gönder:** TV ekranındaki kodu telefon kamerasıyla okutun. Açılan sayfaya video linkini yapıştırın. Telefona uygulama kurmanız gerekmez.
- **Birçok siteyi açar:** YouTube, Vimeo, Dailymotion, Internet Archive ve [yt-dlp'nin desteklediği](https://github.com/yt-dlp/yt-dlp/blob/master/supportedsites.md) yüzlerce site. Kalite, ses dili ve altyazı seçilebilir.
- **TV tarayıcısı:** Linkle açılmayan sitelerde sayfa TV'de açılır. Telefonunuz fare gibi çalışır. Siz videoyu başlatınca uygulama yakalar ve kendi oynatıcısında açar. Açılır reklam pencereleri engellenir.
- **Telefondaki video ve fotoğraflar:** Telefonunuzdaki dosyaları TV'de açar.
- **Kaldığın yerden devam:** Favoriler, izleme geçmişi ve hızlı erişim listesi. Tüm veriler yalnızca TV'de saklanır.
- **Zayıf kutularda akıcı:** Eski ve ucuz TV kutularında da rahat çalışacak şekilde hazırlandı.
- Türkçe ve İngilizce.

### Kurulum

1. [Sürümler (Releases)](../../releases) sayfasından `VideoYakala-TV.apk` dosyasını indirin.
2. Dosyayı TV kutusuna kurun. Bunun için **Downloader** veya **Send Files to TV** gibi bir uygulama, USB bellek ya da bilgisayardan `adb install VideoYakala-TV.apk` kullanabilirsiniz.
3. Uygulamayı açın ve ekrandaki üç adımı izleyin.

Gereken: Android 7 veya üstü, ARM işlemcili bir Android TV veya TV kutusu. Telefon ile TV aynı Wi-Fi ağında olmalı.

### Sık sorulanlar

- **"Video bulunamadı" diyor.** "TV tarayıcısında aç" düğmesine basın ve sayfadaki videoyu başlatın. Video yakalanınca üstteki **İzle** düğmesi yanar. Hâlâ olmuyorsa *Ayarlar › Video çözücü › Şimdi güncelle*.
- **Telefon TV'ye bağlanamıyor.** İki cihaz da aynı Wi-Fi'de olmalı; misafir ağı ya da mobil veri olmaz. Modem yeniden başladıysa TV'nin adresi değişmiş olabilir, ana ekrandaki kodu yeniden okutun.
- **Video takılıyor.** Oynatıcıda *Kalite* menüsünden daha düşük bir kalite seçin.

### Önemli

Video Yakala hiçbir video barındırmaz, dağıtmaz ve hiçbir siteyle bağlantılı değildir.
Bir web tarayıcısı gibi yalnızca sizin açtığınız sayfadaki videoyu oynatır. **Yalnızca izleme hakkınız olan içerikleri açın.**
Sitelerin kullanım koşullarına uymak kullanıcının sorumluluğundadır.

### Sorun bildirme

Bir hata bulursanız veya öneriniz varsa [Issues](../../issues) sayfasından yazın. Çalışmayan sitenin adını ve ne olduğunu (ekrandaki mesajı) eklerseniz çok yardımcı olur.

---

## English

Watch videos from websites on your Android TV box in a light, ad-free player.
Find a video on your phone and send the link; it starts on the TV and your phone becomes the remote.

### Features

- **Send from your phone:** scan the code on the TV with your phone camera and paste a video link into the page that opens. Nothing to install on the phone.
- **Works with many sites:** YouTube, Vimeo, Dailymotion, Internet Archive and hundreds of [sites supported by yt-dlp](https://github.com/yt-dlp/yt-dlp/blob/master/supportedsites.md). You can pick the quality, audio language and subtitles.
- **TV browser:** for sites that don't open from a link, the page opens on the TV. Your phone works as a touchpad. When you start the video, the app catches it and plays it in its own player. Pop-up ads are blocked.
- **Your own videos and photos:** opens files from your phone on the TV.
- **Resume where you left off:** favorites, watch history and a quick access list. All data stays on the TV.
- **Smooth on low-end boxes:** built to run well on old and cheap TV boxes.
- Turkish and English.

### Install

1. Download `VideoYakala-TV.apk` from [Releases](../../releases).
2. Install it on your TV box. You can use an app such as **Downloader** or **Send Files to TV**, a USB stick, or `adb install VideoYakala-TV.apk` from a computer.
3. Open the app and follow the three steps on screen.

Requires Android 7 or newer on an ARM-based Android TV or TV box. The phone and the TV must be on the same Wi-Fi network.

### FAQ

- **It says "Video not found".** Press "Open in TV browser" and start the video on the page. When it is caught, the **Watch** button at the top lights up. Still nothing? *Settings › Video finder › Update now*.
- **The phone can't reach the TV.** Both must be on the same Wi-Fi; a guest network or mobile data won't work. If the router restarted, the TV's address may have changed, so scan the code on the home screen again.
- **The video stutters.** Choose a lower quality from the *Quality* menu in the player.

### Disclaimer

Video Yakala does not host or distribute any videos and is not affiliated with any website.
Like a web browser, it only plays the video on the page you open. **Only watch content you have the right to watch.**
Users are responsible for following the terms of the sites they use.

### Reporting problems

Found a bug or have an idea? Open an [issue](../../issues). Please include the site name and the message shown on screen.

---

## Geliştiriciler için / For developers

- Kotlin, Jetpack Compose for TV, Media3 ExoPlayer, [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (yt-dlp), Cronet, Coil, jsoup, ZXing.
- Source: `kaynak/`. The phone page is `kaynak/app/src/main/assets/telefon.html`, served by the app on port 8765.
- Build: JDK 17 and the Android SDK (platform 35), then `cd kaynak && ./gradlew assembleRelease`.
  Without a `kaynak/keystore.properties` file the release is signed with the debug key.
  To sign with your own key, create that file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Never commit it.
- Texts are bilingual. In Kotlin use `L("Türkçe", "English")`; in the phone page use `T('Türkçe', 'English')`.

## Lisans / License

GPL-3.0. Uses yt-dlp through youtubedl-android, which is licensed under GPL-3.0.
