package tr.linkoynatici

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/**
 * Resimli kullanım rehberi: ilk açılışta bir kez kendiliğinden, sonra Yardım'dan açılır.
 * Resimler uygulamanın kendi ekranlarıdır (res/drawable-nodpi/rehber_*_tr|en.jpg); işaretler resmin üstüne
 * burada çizilir, böylece resim yenilenince yalnız konumlar düzeltilir.
 */
private class GuidePage(
    val title: String,
    val intro: String,
    val steps: List<String> = emptyList(),
    val note: String? = null,
    @DrawableRes val image: Int,
    val phone: Boolean = false,
    val marks: List<Mark> = emptyList(),
    /** Gerçek QR kodu da gösterilir (rehberden çıkmadan telefon bağlanabilir). */
    val qr: Boolean = false
)

/** Resimdeki numaralı çerçeve; değerler resmin genişliğine/yüksekliğine orandır. Numara sol taraftaki adımla aynıdır. */
private class Mark(val n: Int, val x: Float, val y: Float, val w: Float, val h: Float)

private fun img(@DrawableRes tr: Int, @DrawableRes en: Int) = if (Lang.isTr) tr else en

private fun guidePages(): List<GuidePage> = listOf(
    GuidePage(
        L("Video Yakala'ya hoş geldiniz", "Welcome to Video Yakala"),
        L("İnternet sitelerindeki videoları TV'de, büyük ekranda izlemenizi sağlar. Videoyu telefonda bulursunuz, TV'de oynar.",
            "Watch videos from websites on the big screen. You find the video on your phone, and it plays on the TV."),
        note = L("Bu resimli rehber yaklaşık 1 dakika sürer. Kumandada OK'a basarak ilerleyin.",
            "This picture guide takes about a minute. Press OK on the remote to move on."),
        image = img(R.drawable.rehber_ana_tr, R.drawable.rehber_ana_en)
    ),
    GuidePage(
        L("Telefonunuzu bağlayın", "Connect your phone"),
        L("Telefona uygulama kurmanız gerekmez.", "You don't need to install anything on the phone."),
        listOf(
            L("Telefon ve TV aynı Wi-Fi'de olsun.", "Make sure the phone and the TV are on the same Wi-Fi."),
            L("Telefonun kamerasını açıp yandaki koda tutun.", "Open the phone camera and point it at the code."),
            L("Telefonda çıkan bağlantıya dokunun. En sağdaki sayfa açılır.", "Tap the link that appears. The page on the far right opens.")
        ),
        L("Bu kodu sonra da \"Linklerim\" sekmesinde bulursunuz.", "You can find this code later in the \"My links\" tab."),
        img(R.drawable.rehber_gonder_tr, R.drawable.rehber_gonder_en), phone = true, qr = true
    ),
    GuidePage(
        L("Videoyu TV'ye gönderin", "Send the video to the TV"),
        L("İzlemek istediğiniz videoyu telefonda bulun.", "Find the video you want on your phone."),
        listOf(
            L("Videonun sayfasında Paylaş › Kopyala deyin, linki bu kutuya yapıştırın.", "On the video's page tap Share › Copy, then paste the link into this box."),
            L("\"TV'ye gönder\"e dokunun. Video biraz sonra TV'de kendiliğinden başlar.", "Tap \"Send to TV\". The video starts on the TV by itself shortly after.")
        ),
        L("Telefonunuzdaki videoları ve fotoğrafları \"Telefondan\" sekmesinden gönderirsiniz.", "Send videos and photos stored on your phone from the \"From phone\" tab."),
        img(R.drawable.rehber_gonder_tr, R.drawable.rehber_gonder_en), phone = true,
        marks = listOf(Mark(1, .02f, .25f, .96f, .17f), Mark(2, .02f, .428f, .96f, .104f))
    ),
    GuidePage(
        L("Telefonunuz kumanda olur", "Your phone becomes the remote"),
        L("Video başlayınca telefonda \"Kumanda\" açılır.", "When the video starts, \"Remote\" opens on the phone."),
        listOf(
            L("Çubuğu kaydırarak istediğiniz yere gidin.", "Drag the bar to jump to any point."),
            L("Durdurun, devam ettirin ya da 10 saniye sarın.", "Pause, resume or skip 10 seconds."),
            L("Kalbe dokununca video favorilerinize eklenir.", "Tap the heart to add the video to your favorites.")
        ),
        L("Kaldığınız yer saklanır. Yarım kalan video ana sayfada \"İzlemeye devam et\" satırında durur.",
            "Your position is saved. Unfinished videos wait under \"Continue watching\" on the home page."),
        img(R.drawable.rehber_kumanda_tr, R.drawable.rehber_kumanda_en), phone = true,
        marks = listOf(Mark(1, .05f, .33f, .90f, .085f), if (Lang.isTr) Mark(2, .05f, .426f, .90f, .153f) else Mark(2, .05f, .426f, .90f, .13f), Mark(3, .06f, if (Lang.isTr) .710f else .685f, .31f, .075f))
    ),
    GuidePage(
        L("Video bulunamadı derse", "If it says the video was not found"),
        L("Bazı siteler linkle açılmaz. O zaman \"TV tarayıcısında aç\"ı seçin; site TV'de açılır.",
            "Some sites don't open from a link. Choose \"Open in TV browser\" and the site opens on the TV."),
        listOf(
            L("Kumandanın yön tuşlarıyla imleci videonun oynat düğmesine götürüp OK'a basın.", "Use the arrow keys to move the pointer onto the play button and press OK."),
            L("Video başlayınca \"İzle\" yanar. OK'a uzun basın: video reklamsız, tam ekran açılır.", "When the video starts, \"Watch\" lights up. Long-press OK to open it full screen, without ads.")
        ),
        L("İmleci telefondan da yönetebilirsiniz: \"TV tarayıcısını telefondan yönet\".", "You can also move the pointer from your phone: \"Control the TV browser from phone\"."),
        img(R.drawable.rehber_tarayici_tr, R.drawable.rehber_tarayici_en),
        marks = listOf(Mark(1, .46f, .46f, .09f, .16f), Mark(2, .018f, .008f, if (Lang.isTr) .12f else .14f, .09f))
    ),
    GuidePage(
        L("Afişlerden film ve dizi seçmek", "Picking films and series"),
        L("Afişler size bilgi verir; film uygulamanın içinde hazır durmaz. Bir filmde \"İzle\"ye basınca nereden izleyeceğinizi seçersiniz:",
            "The posters are a guide; the films are not stored in the app. When you press \"Watch\" on a film, you choose where to watch it:"),
        listOf(
            L("TV tarayıcısında arayın, videoyu orada başlatın.", "Search in the TV browser and start the video there."),
            L("Ya da bu ekran açıkken telefondan videonun linkini gönderin.", "Or send the video's link from your phone while this screen is open.")
        ),
        L("Ana sayfadaki \"Ücretsiz klasikler\" ise OK'a basınca hemen oynar.", "\"Free classics\" on the home page play right away when you press OK."),
        img(R.drawable.rehber_izle_tr, R.drawable.rehber_izle_en),
        marks = listOf(Mark(1, .035f, .205f, .632f, .125f), Mark(2, .685f, .075f, .27f, .535f))
    ),
    GuidePage(
        L("Video oynarken kumanda", "Remote keys while playing"),
        L("TV kumandanız da yeterlidir.", "Your TV remote is all you need, too."),
        listOf(
            L("◀ ▶  10 saniye geri ya da ileri sarar.", "◀ ▶  Skip 10 seconds back or forward."),
            L("OK  Düğmeleri açar: duraklat, kalite, ses, altyazı.", "OK  Shows the buttons: pause, quality, audio, subtitles."),
            L("Geri  Önce düğmeleri gizler, sonra videoyu kapatır.", "Back  Hides the buttons first, then closes the video.")
        ),
        L("Bu rehbere ana sayfada sağ üstteki \"?\" düğmesinden yeniden ulaşırsınız.\nUygulama video barındırmaz; yalnızca izleme hakkınız olan içerikleri açın.",
            "Open this guide again with the \"?\" button at the top right of the home page.\nThe app hosts no videos; only open content you have the right to watch."),
        img(R.drawable.rehber_oynatici_tr, R.drawable.rehber_oynatici_en)
    )
)

@Composable
fun GuideScreen(state: AppState) {
    val pages = remember { guidePages() }
    var i by remember { mutableIntStateOf(0) }
    val next = remember { FocusRequester() }
    val phoneUrl = remember { PhoneServer.phoneUrl() }
    fun close() { App.instance.store.markSeen("rehber"); state.pop() }
    fun forward() { if (i < pages.size - 1) i++ else close() }
    androidx.activity.compose.BackHandler { if (i > 0) i-- else close() }
    // Sayfa değişince de odak "İleri"de kalır: yalnız OK'a basarak baştan sona gidilir
    LaunchedEffect(i) { repeat(10) { if (runCatching { next.requestFocus() }.isSuccess) return@LaunchedEffect; kotlinx.coroutines.delay(40) } }

    val p = pages[i]
    Column(Modifier.fillMaxSize().glow().padding(horizontal = 44.dp, vertical = 28.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 30.dp)) {
                if (i == 0) { Logo(46.dp); Spacer(Modifier.height(14.dp)) }
                else { Text(L("$i. ADIM", "STEP $i"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = A1); Spacer(Modifier.height(4.dp)) }
                Text(p.title, fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Spacer(Modifier.height(8.dp))
                Text(p.intro, fontSize = 16.sp, lineHeight = 22.sp, color = Muted)
                Spacer(Modifier.height(14.dp))
                p.steps.forEachIndexed { n, t ->
                    Row(Modifier.padding(bottom = 11.dp)) {
                        // "TUŞ  açıklama" biçimindeki adımlarda numara yerine tuşun adı yazar
                        val keyName = t.substringBefore("  ", "")
                        if (keyName.isEmpty()) Number(n + 1)
                        else Text(keyName, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center,
                            modifier = Modifier.width(58.dp).clip(RoundedCornerShape(8.dp)).background(A1).padding(vertical = 4.dp))
                        Text(t.substringAfter("  "), fontSize = 17.sp, lineHeight = 23.sp, color = TextMain, modifier = Modifier.padding(start = 12.dp, top = 1.dp))
                    }
                }
                if (p.note != null) Text(p.note, fontSize = 13.sp, lineHeight = 18.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
            }
            if (p.qr) {
                Column(Modifier.padding(end = 24.dp).width(184.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (phoneUrl != null) {
                        QrCode(phoneUrl, 184.dp)
                        Text(phoneUrl.removePrefix("http://"), fontSize = 14.sp, color = TextMain, modifier = Modifier.padding(top = 8.dp))
                    } else Text(L("TV internete bağlı değil. Önce TV'nin Wi-Fi ayarını açın.", "The TV is not connected. Set up Wi-Fi on the TV first."), fontSize = 15.sp, color = Bad)
                }
            }
            Shot(p)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                pages.indices.forEach { n -> Box(Modifier.size(width = if (n == i) 24.dp else 8.dp, height = 8.dp).clip(CircleShape).background(if (n == i) A1 else Color(0x40FFFFFF))) }
            }
            if (i < pages.size - 1) { SoftButton(onClick = { close() }) { Text(L("Rehberi atla", "Skip guide"), fontSize = 15.sp) }; Spacer(Modifier.width(12.dp)) }
            if (i > 0) { SoftButton(onClick = { i-- }) { Text(L("Önceki", "Previous"), fontSize = 15.sp) }; Spacer(Modifier.width(12.dp)) }
            MainButton(
                onClick = { forward() },
                modifier = Modifier.focusRequester(next).onKeyEvent {
                    if (it.key == Key.DirectionRight && i < pages.size - 1) { if (it.type == KeyEventType.KeyDown) forward(); true } else false
                }
            ) { Text(if (i < pages.size - 1) L("İleri  ▶", "Next  ▶") else L("Başlayalım", "Let's start"), fontSize = 16.sp) }
        }
    }
}

@Composable
private fun Number(n: Int) {
    Box(Modifier.size(25.dp).clip(CircleShape).background(A1), contentAlignment = Alignment.Center) {
        Text("$n", fontSize = 14.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

/** Ekran görüntüsü ve üstündeki numaralı çerçeveler. */
@Composable
private fun Shot(p: GuidePage) {
    val shape = RoundedCornerShape(if (p.phone) 22.dp else 12.dp)
    val m = if (p.phone) Modifier.fillMaxHeight().aspectRatio(PHONE_RATIO) else Modifier.width(520.dp).aspectRatio(16f / 9f)
    BoxWithConstraints(m) {
        Image(painterResource(p.image), null, Modifier.fillMaxSize().clip(shape).border(2.dp, Color(0xFF4A4A5C), shape), contentScale = ContentScale.Crop)
        p.marks.forEach { k ->
            Box(Modifier.offset(maxWidth * k.x, maxHeight * k.y).size(maxWidth * k.w, maxHeight * k.h).border(3.dp, A1, RoundedCornerShape(10.dp)))
            Box(Modifier.offset(maxWidth * k.x - 11.dp, maxHeight * k.y - 11.dp)) { Number(k.n) }
        }
    }
}

private const val PHONE_RATIO = 390f / 640f
