package tr.linkoynatici

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class Screen {
    object Home : Screen()
    data class Loading(val url: String) : Screen()
    /** Film/dizi ayrıntısı, izleme yolu seçimi ve katalog araması. */
    class Detail(val state: DetailState) : Screen()
    data class Watch(val tag: Tag) : Screen()
    class Search(val state: SearchState) : Screen()
    data class Video(val media: Media, val tag: Tag? = null) : Screen()
    data class Scan(val result: ResolveResult.Scanned, val tag: Tag? = null) : Screen()
    data class Playlist(val result: ResolveResult.Playlist) : Screen()
    data class Player(val media: Media, val option: StreamOption, val resumeMs: Long, val fromSaved: Boolean = false, val tag: Tag? = null, val token: Long = System.nanoTime()) : Screen()
    data class Message(val title: String, val text: String, val url: String? = null, val detail: String? = null) : Screen()
    data class Browser(val session: BrowserSession, val tag: Tag? = null) : Screen()
    data class Photo(val path: String, val title: String) : Screen()
    object Settings : Screen()
    object Help : Screen()
    object Guide : Screen()
}

/** Ekran yığını ve link çözme işi. */
class AppState(private val activity: MainActivity) {
    val stack = mutableStateListOf<Screen>(Screen.Home).apply {
        // İlk açılışta (ve bu sürüme güncelleyenlerde bir kez) resimli rehber
        if (!App.instance.store.seen("rehber")) add(Screen.Guide)
    }
    var stage by mutableStateOf("")
    val home = HomeState()
    private val lib get() = App.instance.library
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    val top: Screen get() = stack.last()

    fun push(s: Screen) { stack.add(s) }

    fun pop() {
        if (stack.size > 1) {
            val removed = stack.removeAt(stack.size - 1)
            if (removed is Screen.Browser) removed.session.destroy()
        } else activity.finish()
    }

    /** Oynatıcı kapanınca, video bağlandıysa "Nereden izleyelim?" ekranı atlanıp film/dizi sayfasına dönülür. */
    fun closePlayer() {
        pop()
        (top as? Screen.Watch)?.let { if (lib.pageFor(it.tag) != null) pop() }
    }

    /** Ana sayfaya döner (açık tarayıcılar kapatılır). */
    fun goHome() {
        cancel()
        while (stack.size > 1) {
            val removed = stack.removeAt(stack.size - 1)
            if (removed is Screen.Browser) removed.session.destroy()
        }
    }

    // ------------------------------------------------------------------ film ve diziler

    /** Afişe basılınca: ücretsiz klasik hemen oynar, diğerlerinde ayrıntı ekranı açılır. */
    fun openTitle(t: Title) {
        if (t.page == null) { push(Screen.Detail(DetailState(Catalog.cachedLocal(t)))); return }
        val h = App.instance.store.historyFor(t.page)
        if (h?.stream != null || "archive.org/" !in t.page) { open(t.page); return }
        cancel()
        stage = L("Film hazırlanıyor…", "Preparing the film…")
        push(Screen.Loading(t.page))
        job = scope.launch {
            val m = withContext(Dispatchers.IO) { runCatching { FreeFilms.media(t) }.getOrNull() }
            if (top !is Screen.Loading) return@launch
            stack.removeAt(stack.size - 1)
            if (m != null) play(m, m.options[0], 0) else resolve(t.page, autoPlay = true)
        }
    }

    /** Filmi/bölümü izle: bu bölüm için daha önce açılan sayfa varsa oradan sürer, yoksa nereden izleneceği sorulur. */
    fun watch(tag: Tag) {
        val page = lib.pageFor(tag)
        if (page != null) open(page, tag = tag) else push(Screen.Watch(tag))
    }

    /** Oynatıcıdan sıradaki bölüme geçer. */
    fun watchNext(tag: Tag) {
        while (stack.size > 1 && (top is Screen.Player || top is Screen.Browser || top is Screen.Watch || top is Screen.Video || top is Screen.Scan)) pop()
        watch(tag)
    }

    /** TV'de "Nereden izleyelim?" ekranı açıkken telefondan gönderilen video bu film/bölüme bağlanır. */
    val phoneTag: Tag? get() = (stack.lastOrNull { it !is Screen.Browser && it !is Screen.Loading && it !is Screen.Message } as? Screen.Watch)?.tag

    /** Oynatıcıyı açar; video bir film/bölüme aitse adı, afişi ve bölüm takibi ona göre olur. */
    private fun pushPlayer(media: Media, option: StreamOption, resumeMs: Long, tag: Tag?, fromSaved: Boolean = false) {
        val known = lib.tagOf(media.pageUrl)
        val t = tag ?: known
        // Aynı sayfa adresi başka bir bölüme aitse eski bölümün kaldığı yer kullanılmaz
        val resume = if (tag != null && known != null && known.key != tag.key) 0 else resumeMs
        if (tag != null) lib.link(media.pageUrl, tag)
        val m = if (t == null) media else media.copy(title = t.label, thumbnail = t.title.backdropUrl("w780") ?: media.thumbnail)
        push(Screen.Player(m, option, resume, fromSaved, t))
    }

    fun openBrowser(url: String, tag: Tag? = phoneTag) {
        // Hata ekranından açılıyorsa onu yığından çıkar
        if (top is Screen.Message) stack.removeAt(stack.size - 1)
        if (top is Screen.Player) stack.removeAt(stack.size - 1)
        // Tarayıcı zaten açıksa aynı pencerede git (geçmiş ve çerezler korunur)
        (top as? Screen.Browser)?.let { it.session.load(url); return }
        push(Screen.Browser(BrowserSession(url), tag))
    }

    /** Tarayıcıda yakalanan videoları uygulamanın oynatıcısına aktar. */
    fun openBrowserVideos(s: BrowserSession) {
        if (s.found.isEmpty()) return
        s.pauseMedia()
        val pageUrl = s.url
        val title = s.title.ifEmpty { null }
        val snapshot = s.found.toList()
        scope.launch {
            val files = withContext(Dispatchers.IO) { PageScanner.collapseHls(PageScanner.rank(snapshot)) }
            val r = ResolveResult.Scanned(pageUrl, files, null, title)
            val real = files.filter { !PageScanner.looksLikeAd(it.url) }
            if (real.size == 1) push(Screen.Video(scannedMedia(r, real[0]), tagOf(s))) else push(Screen.Scan(r, tagOf(s)))
        }
    }

    private fun tagOf(s: BrowserSession): Tag? = (stack.firstOrNull { it is Screen.Browser && it.session === s } as? Screen.Browser)?.tag

    fun play(media: Media, option: StreamOption, resumeMs: Long, tag: Tag? = null) = pushPlayer(media, option, resumeMs, tag)

    /** Açık TV tarayıcısı (telefondan yönetilen). */
    val browser: BrowserSession? get() = (stack.lastOrNull { it is Screen.Browser } as? Screen.Browser)?.session

    /**
     * Tarayıcıda yakalanan videoyu seçim ekranı olmadan oynatır. Seçilen ilk sırada,
     * diğer gerçek videolar yedek kaynak olur (açılmazsa oynatıcı sıradakine geçer).
     */
    fun playBrowserFound(s: BrowserSession, index: Int) {
        if (s.found.isEmpty()) return
        s.pauseMedia()
        val pageUrl = s.url
        val title = PageScanner.cleanTitle(s.title, pageUrl).ifBlank { PageScanner.hostOf(pageUrl) }
        val snapshot = s.found.toList()
        val chosenUrl = PageScanner.rank(snapshot).getOrNull(index)?.url
        scope.launch {
            val files = withContext(Dispatchers.IO) { runCatching { PageScanner.collapseHls(PageScanner.rank(snapshot)) }.getOrDefault(PageScanner.rank(snapshot)) }
            val real = files.filter { !PageScanner.looksLikeAd(it.url) }.ifEmpty { files }
            val ordered = (real.filter { it.url == chosenUrl } + real.filter { it.url != chosenUrl }).take(6)
            if (ordered.isEmpty()) return@launch
            val options = ordered.mapIndexed { i, f -> defaultOption(Resolver.directMedia(f)).let { it.copy(label = L("Kaynak", "Source") + " ${i + 1} · ${f.ext.uppercase()} · ${PageScanner.hostOf(f.url)}") } }
            val base = Resolver.directMedia(ordered[0])
            val media = base.copy(pageUrl = pageUrl, title = title, source = PageScanner.hostOf(ordered[0].url), options = options)
            while (top is Screen.Player) stack.removeAt(stack.size - 1)
            val h = App.instance.store.historyFor(pageUrl)
            pushPlayer(media, options[0], if (h != null && h.resumable) h.positionMs else 0, tagOf(s))
        }
    }

    /**
     * Geçmişteki/favorideki videoyu aç: daha önce oynatılan akış saklıysa sayfayı çözmeden hemen başlar
     * (link süresi dolmuşsa oynatıcı sayfayı kendisi yeniden çözer); saklı değilse çözüp doğrudan oynatır.
     */
    fun open(url: String, fromStart: Boolean = false, tag: Tag? = null) {
        val h = App.instance.store.historyFor(url)
        val saved = Saved.fromJson(h?.stream)
        if (saved != null) {
            cancel()
            while (stack.size > 1 && (top is Screen.Player || top is Screen.Loading)) stack.removeAt(stack.size - 1)
            pushPlayer(saved.first, saved.second, if (!fromStart && h!!.resumable) h.positionMs else 0, tag, fromSaved = true)
        } else resolve(url, autoPlay = true, fromStart = fromStart, tag = tag)
    }

    /** Telefonda denenip onaylanan video: TV'de ne açıksa kapatıp doğrudan tam ekran oynat. */
    fun playFromPhone(media: Media, option: StreamOption, resumeMs: Long, link: Boolean = true) {
        val tag = if (link) phoneTag else null
        if (tag == null) goHome()
        else { cancel(); while (top !is Screen.Watch) pop() }
        pushPlayer(media, option, resumeMs, tag)
    }

    /** Telefondan aktarılan dosya: video oynatıcıda, fotoğraf tam ekran açılır. */
    fun showPhoneFile(f: java.io.File, title: String, image: Boolean) {
        goHome()
        if (image) push(Screen.Photo(f.path, title))
        else { val (m, o) = PhoneFiles.media(f, title); push(Screen.Player(m, o, 0)) }
    }

    /**
     * Linki çözer. autoPlay: ana sayfadaki kartlardan açılınca video sayfasını atlayıp
     * doğrudan (kaldığı yerden) oynatır.
     */
    fun resolve(url: String, autoPlay: Boolean = false, fromStart: Boolean = false, tag: Tag? = null) {
        cancel()
        // Oynatıcıdayken gelen yeni link: oynatıcıyı kapat
        while (stack.size > 1 && (top is Screen.Player || top is Screen.Loading)) stack.removeAt(stack.size - 1)
        stage = L("Başlatılıyor…", "Starting…")
        push(Screen.Loading(url))
        fun show(m: Media) {
            if (autoPlay) {
                val h = App.instance.store.historyFor(m.pageUrl)
                play(m, defaultOption(m), if (!fromStart && h != null && h.resumable) h.positionMs else 0, tag)
            } else push(Screen.Video(m, tag))
        }
        job = scope.launch {
            val r = withContext(Dispatchers.IO) {
                Resolver.resolve(url) { s -> scope.launch { stage = s } }
            }
            if (top !is Screen.Loading) return@launch
            stack.removeAt(stack.size - 1)
            when (r) {
                is ResolveResult.Video -> show(r.media)
                is ResolveResult.Scanned -> {
                    // Tek bir video bulunduysa listeyi atla
                    val real = r.files.filter { !PageScanner.looksLikeAd(it.url) }
                    if (real.size == 1 || (autoPlay && real.isNotEmpty())) show(scannedMedia(r, real[0])) else push(Screen.Scan(r, tag))
                }
                is ResolveResult.Playlist -> push(Screen.Playlist(r))
                is ResolveResult.Failed -> if (!r.canceled) push(Screen.Message(L("Video bulunamadı", "Video not found"), r.message, url, r.detail))
            }
        }
    }

    fun cancel() {
        if (job?.isActive == true) Resolver.cancel()
        job?.cancel()
        job = null
    }

    fun cancelLoading() {
        cancel()
        if (top is Screen.Loading) stack.removeAt(stack.size - 1)
    }
}

class MainActivity : ComponentActivity() {

    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = AppState(this)
        App.instance.ui = state
        WebSniffer.attach(this)
        setContent { AppTheme { Root(state) } }
        handleIntent(intent)
        runPending()
    }

    override fun onDestroy() {
        if (App.instance.ui === state) App.instance.ui = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        runPending()
    }

    /** Tarayıcı ekranındayken kumanda tuşları önce imlece gider. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val b = state.top as? Screen.Browser
        if (b != null && b.session.onKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        App.instance.foreground = true
    }

    override fun onStop() {
        App.instance.foreground = false
        super.onStop()
    }

    private fun runPending() {
        pending?.let { pending = null; it(state) }
    }

    private fun handleIntent(i: Intent?) {
        val url = when (i?.action) {
            Intent.ACTION_SEND -> extractUrl(i.getStringExtra(Intent.EXTRA_TEXT))
            Intent.ACTION_VIEW -> i.dataString
            else -> null
        } ?: return
        state.resolve(url)
    }

    companion object {
        /** Uygulama kapalıyken telefondan gelen iş: etkinlik açılınca çalıştırılır. */
        @Volatile var pending: ((AppState) -> Unit)? = null
    }
}

/** Sayfa taramasında bulunan dosyadan oynatılabilir video; geçmişte sayfa linkiyle tutulur (dosya linkleri süreli olabilir). */
fun scannedMedia(r: ResolveResult.Scanned, f: FoundFile): Media {
    val m = Resolver.directMedia(f)
    val title = r.pageTitle?.takeIf { it.isNotBlank() } ?: m.title
    return m.copy(pageUrl = r.pageUrl, title = title, source = PageScanner.hostOf(f.url).ifEmpty { m.source })
}

@Composable
private fun Root(state: AppState) {
    BackHandler(enabled = state.top !is Screen.Player) {
        if (state.top is Screen.Loading) state.cancelLoading() else state.pop()
    }
    when (val s = state.top) {
        Screen.Home -> if (state.home.tab == Tab.LINKS) HomeScreen(state) else androidx.compose.runtime.key(state.home.tab) { DiscoverScreen(state) }
        is Screen.Detail -> androidx.compose.runtime.key(s.state) { DetailScreen(state, s.state) }
        is Screen.Watch -> androidx.compose.runtime.key(s.tag.key) { WatchScreen(state, s.tag) }
        is Screen.Search -> SearchScreen(state, s.state)
        is Screen.Loading -> LoadingScreen(s.url, state.stage) { state.cancelLoading() }
        is Screen.Video -> VideoScreen(state, s.media, s.tag)
        is Screen.Scan -> ScanScreen(state, s.result, s.tag)
        is Screen.Playlist -> PlaylistScreen(state, s.result)
        is Screen.Player -> androidx.compose.runtime.key(s.token) { PlayerScreen(
            s.media, s.option, s.resumeMs,
            onRefresh = if (s.fromSaved) ({ state.resolve(s.media.pageUrl, autoPlay = true, tag = s.tag) }) else null,
            onBrowser = if (s.media.pageUrl.startsWith("http")) ({ state.openBrowser(s.media.pageUrl, s.tag) }) else null,
            tag = s.tag, onNext = { state.watchNext(it) }
        ) { state.closePlayer() } }
        is Screen.Message -> MessageScreen(state, s.title, s.text, s.url, s.detail)
        is Screen.Browser -> BrowserScreen(state, s.session)
        is Screen.Photo -> PhotoScreen(s.path, s.title)
        Screen.Settings -> SettingsScreen(state)
        Screen.Help -> HelpScreen(state)
        Screen.Guide -> GuideScreen(state)
    }
}
