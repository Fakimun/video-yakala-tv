package tr.linkoynatici

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/** GitHub proje adresi; depo açılınca buraya yazılır (boşken gösterilmez). */
const val PROJECT_URL = "https://github.com/Fakimun/video-yakala-tv"

// ===================================================================== İlk açılış

/** İlk açılışta bir kez: üç adımda nasıl kullanılır ve kısa uyarı. */
@Composable
fun WelcomeScreen(state: AppState) {
    val btn = remember { FocusRequester() }
    val phoneUrl = remember { PhoneServer.phoneUrl() }
    LaunchedEffect(Unit) { repeat(8) { kotlinx.coroutines.delay(40); if (runCatching { btn.requestFocus() }.isSuccess) return@LaunchedEffect } }
    fun done() { App.instance.store.markSeen("karsilama"); state.pop() }
    androidx.activity.compose.BackHandler { done() }

    Box(Modifier.fillMaxSize().glow(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(900.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(48.dp); Spacer(Modifier.width(14.dp))
                Text(L("Video Yakala'ya hoş geldiniz", "Welcome to Video Yakala"), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = TextMain)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                L("Web sitelerindeki videoları TV'de reklamsız, hafif bir oynatıcıda izleyin.", "Watch videos from websites on your TV in a light, ad-free player."),
                fontSize = 16.sp, color = Muted
            )
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Step(Modifier.weight(1f), "1", L("Telefonu bağlayın", "Connect your phone"),
                    L("Ana ekrandaki kodu telefon kamerasıyla okutun. Telefon ve TV aynı Wi-Fi'de olmalı.",
                        "Scan the code on the home screen with your phone camera. Phone and TV must be on the same Wi-Fi.") +
                        (phoneUrl?.let { "\n" + it.removePrefix("http://") } ?: ""))
                Step(Modifier.weight(1f), "2", L("Linki gönderin", "Send a link"),
                    L("İzlemek istediğiniz videonun sayfasında Paylaş › Kopyala deyin, telefon sayfasına yapıştırıp Gönder'e basın.",
                        "On the video's page tap Share › Copy, paste it into the phone page and press Send."))
                Step(Modifier.weight(1f), "3", L("TV'de izleyin", "Watch on TV"),
                    L("Video TV'de kendiliğinden başlar. Telefon kumanda olur; favoriler ve kaldığınız yer saklanır.",
                        "The video starts on the TV by itself. Your phone becomes the remote; favorites and progress are saved."))
            }
            Spacer(Modifier.height(22.dp))
            Text(
                L("Linkle açılmayan sitelerde: sayfayı TV tarayıcısında açın, videoyu oynatın ve İzle'ye basın.",
                    "For sites that don't open from a link: open the page in the TV browser, start the video and press Watch."),
                fontSize = 14.sp, color = Muted
            )
            Spacer(Modifier.height(8.dp))
            Text(
                L("Uygulama hiçbir video barındırmaz. Yalnızca izleme hakkınız olan içerikleri açın.",
                    "The app hosts no videos. Only open content you have the right to watch."),
                fontSize = 12.sp, color = Muted2
            )
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MainButton(onClick = { done() }, modifier = Modifier.focusRequester(btn)) { Text(L("Başlayalım", "Let's start"), fontSize = 16.sp) }
                SoftButton(onClick = { App.instance.store.markSeen("karsilama"); state.pop(); state.push(Screen.Help) }) { Text(L("Daha fazla yardım", "More help"), fontSize = 15.sp) }
            }
        }
    }
}

@Composable
private fun Step(modifier: Modifier, n: String, title: String, text: String) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(14.dp)).padding(18.dp)
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(Grad), contentAlignment = Alignment.Center) {
            Text(n, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Spacer(Modifier.height(10.dp))
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
        Spacer(Modifier.height(6.dp))
        Text(text, fontSize = 13.sp, color = Muted, lineHeight = 18.sp)
    }
}

// ===================================================================== Yardım

private class HelpItem(val title: String, val lines: List<String>)

private fun helpItems(): List<HelpItem> = listOf(
    HelpItem(
        L("Film ve dizi kataloğu", "Movie and series catalog"),
        listOf(
            L("Ana sayfadaki afişlerde ok tuşlarıyla gezin, ayrıntı için OK'a basın. OK'a uzun basınca listenize eklenir.",
                "Browse the posters with the arrow keys and press OK for details. Long-press OK to add one to your list."),
            L("Katalog bilgi verir, film barındırmaz. \"Ücretsiz klasikler\" hemen oynar; diğerlerinde kurulu platformunuz, TV tarayıcısı ya da telefondan göndereceğiniz link kullanılır.",
                "The catalog shows information; it hosts no films. \"Free classics\" play right away; for others use an installed streaming app, the TV browser or a link from your phone."),
            L("Bir bölümün sonuna gelince izlendi sayılır ve sıradaki bölüm önerilir. Elle işaretlemek için bölümün üzerinde OK'a uzun basın.",
                "An episode is marked as watched near its end and the next one is suggested. Long-press OK on an episode to mark it yourself."),
            L("Katalogdan açtığınız yabancı film ve dizilerde Türkçe altyazı kendiliğinden aranır. Altyazı menüsünden başkasını seçebilir, zamanlamasını kaydırabilirsiniz.",
                "For foreign titles opened from the catalog, subtitles in your language are found automatically. Pick another or shift its timing in the Subtitles menu.")
        )
    ),
    HelpItem(
        L("Video nasıl izlenir?", "How do I watch a video?"),
        listOf(
            L("1. Ana ekrandaki kodu telefon kamerasıyla okutun (telefon ve TV aynı Wi-Fi'de).", "1. Scan the code on the home screen with your phone camera (same Wi-Fi as the TV)."),
            L("2. Videonun sayfasında Paylaş › Kopyala deyin ve linki telefon sayfasına yapıştırın.", "2. On the video's page tap Share › Copy and paste the link into the phone page."),
            L("3. Gönder'e basın. Video TV'de başlar, telefon kumanda olur.", "3. Press Send. The video starts on the TV and the phone becomes the remote."),
            L("Telefon yoksa: ana ekrandaki arama kutusuna OK ile linki yazın veya site adını arayın.", "No phone? Type the link into the search box on the home screen with OK, or search for the site.")
        )
    ),
    HelpItem(
        L("Video bulunamadı diyorsa", "If it says the video was not found"),
        listOf(
            L("• \"TV tarayıcısında aç\" düğmesine basın. Site TV'de açılır.", "• Press \"Open in TV browser\". The site opens on the TV."),
            L("• İmleci kumandanın ok tuşlarıyla videonun oynat düğmesine götürüp OK'a basın.", "• Move the pointer onto the video's play button with the arrow keys and press OK."),
            L("• Video yakalanınca üstte \"İzle\" yanar; OK'a uzun basmak da aynı işi yapar.", "• When the video is caught, \"Watch\" lights up at the top; a long press on OK does the same."),
            L("• Telefonda \"TV tarayıcısını telefondan yönet\" ile telefon ekranı fare gibi kullanılır.", "• On the phone, \"Control the TV browser\" turns the phone screen into a touchpad."),
            L("• Hâlâ olmuyorsa Ayarlar › Video çözücü › Şimdi güncelle.", "• Still nothing? Settings › Video finder › Update now.")
        )
    ),
    HelpItem(
        L("Oynatıcıda kumanda tuşları", "Remote keys in the player"),
        listOf(
            L("◀ ▶ : 10 saniye geri / ileri sarar", "◀ ▶ : skip back / forward 10 seconds"),
            L("OK veya ▲ ▼ : düğmeleri gösterir (Kalite, Ses, Altyazı, Hız, Favori)", "OK or ▲ ▼ : show buttons (Quality, Audio, Subtitles, Speed, Favorite)"),
            L("Jenerik atla : 85 saniye ileri gider", "Skip intro : jumps 85 seconds ahead"),
            L("Geri : önce düğmeleri gizler, ikinci basışta oynatıcıyı kapatır", "Back : first hides the buttons, second press closes the player"),
            L("Kaldığınız yer kendiliğinden saklanır; ana ekrandan \"Devam et\" ile sürdürürsünüz.", "Your position is saved; continue from the home screen with \"Resume\".")
        )
    ),
    HelpItem(
        L("Telefondaki video ve fotoğraflar", "Videos and photos from your phone"),
        listOf(
            L("Telefon sayfasında \"Telefondan\" sekmesinde dosyayı seçip \"TV'de aç\"a basın.", "On the phone page open the \"From phone\" tab, pick a file and press \"Open on TV\"."),
            L("Fotoğraf tam ekran açılır, Geri ile kapanır. Video oynatıcıda başlar.", "Photos open full screen and close with Back. Videos start in the player."),
            L("TV'de en son 5 dosya saklanır, eskileri kendiliğinden silinir.", "The TV keeps the last 5 files; older ones are deleted automatically.")
        )
    ),
    HelpItem(
        L("Telefon TV'ye bağlanamıyorsa", "If the phone can't reach the TV"),
        listOf(
            L("• Telefon ve TV aynı Wi-Fi ağında olmalı (misafir ağı veya mobil veri olmaz).", "• Phone and TV must be on the same Wi-Fi (not a guest network or mobile data)."),
            L("• TV'nin adresi modem yeniden başlayınca değişebilir; ana ekrandaki kodu yeniden okutun.", "• The TV's address can change when the router restarts; scan the code on the home screen again."),
            L("• Video Yakala TV'de açık olmalı (arka planda da çalışır, kapatılmışsa yeniden açın).", "• Video Yakala must be running on the TV (it also works in the background; reopen it if it was closed).")
        )
    ),
    HelpItem(
        L("Video takılıyor veya donuyorsa", "If the video stutters or freezes"),
        listOf(
            L("• Oynatıcıda Kalite'den daha düşük bir kalite seçin.", "• Choose a lower quality from Quality in the player."),
            L("• \"Otomatik\" seçenek internet hızına göre kendini ayarlar.", "• The \"Auto\" option adjusts itself to your connection."),
            L("• Bir kaynak açılmazsa oynatıcı sıradaki kaynağı kendiliğinden dener.", "• If a source fails, the player automatically tries the next one.")
        )
    ),
    HelpItem(
        L("Önemli", "Important"),
        listOf(
            L("Video Yakala hiçbir video barındırmaz ve hiçbir siteyle bağlantılı değildir. Yalnızca izleme hakkınız olan içerikleri açın.",
                "Video Yakala hosts no videos and is not affiliated with any website. Only open content you have the right to watch."),
            L("Verileriniz (favoriler, geçmiş) yalnızca bu TV'de saklanır, hiçbir yere gönderilmez.", "Your data (favorites, history) stays on this TV and is never sent anywhere.")
        )
    )
)

@Composable
fun HelpScreen(state: AppState) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { repeat(8) { kotlinx.coroutines.delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
    val items = remember { helpItems() }
    LazyColumn(
        Modifier.fillMaxSize().glow(),
        contentPadding = PaddingValues(horizontal = 56.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(36.dp); Spacer(Modifier.width(12.dp))
                Text(L("Yardım", "Help"), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Text(L("   ▲ ▼ ile gezin · Geri ile kapatın", "   ▲ ▼ to scroll · Back to close"), fontSize = 13.sp, color = Muted2)
            }
        }
        items.forEachIndexed { i, h ->
            item { HelpCard(h, if (i == 0) Modifier.focusRequester(first) else Modifier) }
        }
        if (PROJECT_URL.isNotEmpty()) item {
            Text(L("Sorun bildirmek için: ", "To report a problem: ") + PROJECT_URL.removePrefix("https://") + "/issues", fontSize = 13.sp, color = A1)
        }
        item {
            Spacer(Modifier.height(6.dp))
            SoftButton(onClick = { state.pop() }) { Text(L("Kapat", "Close")) }
        }
    }
}

/** Kumandayla gezilebilsin diye her kart odaklanabilir; odaktayken çerçevesi beyaz olur. */
@Composable
private fun HelpCard(h: HelpItem, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (focused) Panel2 else Panel)
            .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Line, RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .padding(18.dp)
    ) {
        Text(h.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TextMain, modifier = Modifier.padding(bottom = 6.dp))
        h.lines.forEach { Text(it, fontSize = 14.sp, color = Muted, lineHeight = 20.sp, modifier = Modifier.padding(top = 2.dp)) }
    }
}
