@file:OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package tr.linkoynatici

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bir film/dizinin ayrıntı ekranı; üstüne başka ekran açılıp kapanınca kaldığı gibi kalır. */
class DetailState(val title: Title) {
    var detail by mutableStateOf<Detail?>(null)
    var error by mutableStateOf<String?>(null)
    var season by mutableStateOf(0)
    val episodes = mutableStateListOf<Episode>()
    var seasonError by mutableStateOf(false)
    val list = LazyListState()
    val episodeRow = LazyListState()
    val similarRow = LazyListState()
    var focusKey: String? = null
    private var loading = false

    fun load() {
        if (detail != null || loading) return
        loading = true; error = null
        Catalog.scope.launch {
            try {
                val d = withContext(Dispatchers.IO) { Catalog.detail(title.type, title.id) }
                detail = d
                if (title.isTv && d.seasons.isNotEmpty()) pickSeason(next()?.first ?: d.seasons.last().number)
            } catch (e: Exception) { error = L("Bilgiler yüklenemedi. İnternet bağlantısını kontrol edin.", "Could not load the details. Check the internet connection.") }
            loading = false
        }
    }

    fun next(): Pair<Int, Int>? = detail?.let { Catalog.nextEpisode(it, App.instance.library.watchedEpisodes(title.id)) }

    fun pickSeason(n: Int) {
        if (season == n && episodes.isNotEmpty()) return
        season = n; seasonError = false
        Catalog.scope.launch {
            val e = withContext(Dispatchers.IO) { runCatching { Catalog.season(title.id, n) }.getOrNull() }
            if (season != n) return@launch
            episodes.clear()
            if (e == null) seasonError = true else episodes += e
            // Sıradaki bölüm görünür olsun
            val i = next()?.takeIf { it.first == n }?.let { x -> episodes.indexOfFirst { it.number == x.second } } ?: 0
            episodeRow.scrollToItem(i.coerceAtLeast(0))
        }
    }

    fun tag(season: Int = 0, episode: Int = 0): Tag {
        val d = detail
        return Tag(d?.title ?: title, season, episode, episodes.firstOrNull { it.season == season && it.number == episode }?.name.orEmpty(), d?.imdbId, d?.originalLanguage.orEmpty())
    }
}

@Composable
fun DetailScreen(state: AppState, s: DetailState) {
    val ctx = LocalContext.current
    val lib = App.instance.library
    val store = App.instance.store
    val main = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val d = s.detail
    val t = d?.title ?: s.title
    fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show()
    LaunchedEffect(s) { s.load() }
    LaunchedEffect(s, d != null) {
        repeat(12) { delay(40); if (runCatching { (if (s.focusKey != null) restore else main).requestFocus() }.isSuccess) { if (s.focusKey == null) { delay(30); s.list.scrollToItem(0) }; return@LaunchedEffect } }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        BackdropImage(t, 0)
        val rowSpec = LocalBringIntoViewSpec.current
        val spec = remember {
            object : BringIntoViewSpec {
                // Görünen öğe için kaydırma yapma; görünmüyorsa üst üçte bire getir
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                    if (offset >= 0f && offset + size <= containerSize) 0f else offset - (containerSize * 0.3f).coerceAtMost(containerSize - size)
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
            LazyColumn(Modifier.fillMaxSize(), state = s.list, contentPadding = PaddingValues(bottom = 40.dp)) {
                item(key = "ust") {
                    var had by remember { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().padding(start = Edge, end = Edge, top = 48.dp).onFocusChanged {
                        if (it.hasFocus && !had) { s.focusKey = null; scope.launch { delay(150); s.list.animateScrollToItem(0) } }
                        had = it.hasFocus
                    }) {
                        Text(t.title, fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, color = TextMain, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(560.dp))
                        if (d != null && d.originalTitle != t.title && d.originalTitle.isNotBlank()) Text(d.originalTitle, fontSize = 14.sp, color = Muted, maxLines = 1)
                        Spacer(Modifier.height(10.dp))
                        MetaLine(t, if (d == null) emptyList() else listOfNotNull(
                            if (t.isTv) L("${d.seasons.size} sezon", if (d.seasons.size == 1) "1 season" else "${d.seasons.size} seasons") else duration(d.runtime)
                        ) + d.genreNames.take(3))
                        Spacer(Modifier.height(12.dp))
                        Text(t.overview.ifBlank { if (d != null) L("Özet bulunamadı.", "No summary available.") else "" }, fontSize = 15.sp, lineHeight = 21.sp, color = Color(0xFFD6D6E0), maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(560.dp))
                        if (d != null && d.cast.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(listOfNotNull(d.director?.let { (if (t.isTv) L("Yaratıcı: ", "Creator: ") else L("Yönetmen: ", "Director: ")) + it }, L("Oyuncular: ", "Cast: ") + d.cast.take(4).joinToString(", ")).joinToString("   "),
                                fontSize = 13.sp, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(560.dp))
                        }
                        Spacer(Modifier.height(18.dp))
                        if (s.error != null) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.error!!, color = Bad, fontSize = 14.sp); Spacer(Modifier.width(14.dp))
                            SoftButton(onClick = { s.load() }, modifier = Modifier.focusRequester(main)) { Text(L("Yeniden dene", "Try again")) }
                        } else if (d == null) Spinner(32.dp)
                        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val next = if (t.isTv) { lib.rev; s.next() } else null
                            val tag = if (next != null) s.tag(next.first, next.second) else s.tag()
                            if (!t.isTv || next != null) {
                                val h = lib.pageFor(tag)?.let { store.historyFor(it) }?.takeIf { it.resumable }
                                MainButton(onClick = { state.watch(tag) }, modifier = Modifier.focusRequester(main)) {
                                    Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp))
                                    Text(" " + when {
                                        h != null -> L("Devam et · ", "Resume · ") + (if (next != null) L("${next.first}. sezon ${next.second}. bölüm · ", "S${next.first} E${next.second} · ") else "") + formatTime(h.positionMs)
                                        next != null -> L("${next.first}. sezon ${next.second}. bölümü izle", "Watch S${next.first} E${next.second}")
                                        else -> L("İzle", "Watch")
                                    }, fontSize = 15.sp)
                                }
                            }
                            d.trailer?.let { y ->
                                SoftButton(onClick = { state.resolve("https://www.youtube.com/watch?v=$y", autoPlay = true, fromStart = true) }, modifier = if (t.isTv && next == null) Modifier.focusRequester(main) else Modifier) { Text(L("Fragman", "Trailer"), fontSize = 14.sp) }
                            }
                            val inList = lib.inList(t)
                            SoftButton(onClick = { lib.toggleList(t) }, modifier = if (t.isTv && next == null && d.trailer == null) Modifier.focusRequester(main) else Modifier) {
                                HeartGlyph(if (inList) A1 else LocalContentColor.current, inList)
                                Text(if (inList) L(" Listemde", " In my list") else L(" Listeme ekle", " Add to my list"), fontSize = 14.sp)
                            }
                            if (!t.isTv) {
                                val w = lib.isWatched(t)
                                SoftButton(onClick = { lib.setWatched(t, emptyList(), !w) }) {
                                    Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = if (w) Good else LocalContentColor.current)
                                    Text(if (w) L(" İzlendi", " Watched") else L(" İzledim", " Mark watched"), fontSize = 14.sp)
                                }
                            }
                        }
                        if (d != null && t.isTv && s.next() == null && lib.watchedEpisodes(t.id).isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text(L("Yayınlanan bütün bölümleri izlediniz. ", "You've watched every released episode. ") +
                                (d.nextAir?.takeIf { it.airDate.isNotEmpty() }?.let { L("Yeni bölüm: ", "Next episode: ") + Catalog.prettyDate(it.airDate) } ?: ""), fontSize = 14.sp, color = Good)
                        }
                        if (d != null && d.providers.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text(L("İzlenebildiği yerler: ", "Available on: ") + d.providers.take(6).joinToString(", ") { it.name }, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(620.dp))
                        }
                        Spacer(Modifier.height(18.dp))
                    }
                }
                if (d != null && t.isTv && d.seasons.isNotEmpty()) {
                    item(key = "sezonlar") {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                            LazyRow(contentPadding = PaddingValues(horizontal = Edge, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(d.seasons, key = { it.number }) { x ->
                                    val on = x.number == s.season
                                    val click = { s.pickSeason(x.number) }
                                    if (on) MainButton(onClick = click) { Text(L("${x.number}. sezon", "Season ${x.number}"), fontSize = 14.sp) }
                                    else SoftButton(onClick = click) { Text(L("${x.number}. sezon", "Season ${x.number}"), fontSize = 14.sp) }
                                }
                                item(key = "hepsi") {
                                    val eps = s.episodes.filter { it.aired }.map { it.season to it.number }
                                    if (eps.isNotEmpty()) {
                                        val all = lib.watchedEpisodes(t.id).containsAll(eps)
                                        SoftButton(onClick = { lib.setWatched(t, eps, !all) }) {
                                            Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = if (all) Good else LocalContentColor.current)
                                            Text(if (all) L(" Sezon izlendi", " Season watched") else L(" Bu sezonu izledim", " Mark season watched"), fontSize = 14.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "bolumler") {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                            if (s.seasonError) Text(L("Bölümler yüklenemedi.", "Could not load the episodes."), color = Bad, fontSize = 14.sp, modifier = Modifier.padding(horizontal = Edge, vertical = 12.dp))
                            LazyRow(state = s.episodeRow, contentPadding = PaddingValues(horizontal = Edge, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                items(s.episodes, key = { "${it.season}:${it.number}" }) { e ->
                                    val k = "b/${e.season}:${e.number}"
                                    EpisodeCard(
                                        e, t, lib.isWatched(t.id, e.season, e.number), lib.pageFor(s.tag(e.season, e.number))?.let { store.historyFor(it) }?.takeIf { it.resumable }?.progress,
                                        (if (s.focusKey == k) Modifier.focusRequester(restore) else Modifier).onFocusChanged { if (it.isFocused) s.focusKey = k },
                                        onClick = { if (e.aired) state.watch(s.tag(e.season, e.number)) else toast(L("Bu bölüm henüz yayınlanmadı", "This episode hasn't aired yet")) },
                                        onLong = {
                                            if (!e.aired) return@EpisodeCard
                                            val on = !lib.isWatched(t.id, e.season, e.number)
                                            lib.setWatched(t, listOf(e.season to e.number), on)
                                            toast(if (on) L("İzlendi olarak işaretlendi", "Marked as watched") else L("İzlendi işareti kaldırıldı", "Watched mark removed"))
                                        }
                                    )
                                }
                            }
                            Text(L("OK: bölümü izle  ·  OK'a uzun basın: izledim olarak işaretle", "OK: watch  ·  long-press OK: mark as watched"), fontSize = 12.sp, color = Muted2, modifier = Modifier.padding(horizontal = Edge))
                        }
                    }
                }
                if (d != null && d.similar.isNotEmpty()) item(key = "benzer") {
                    Spacer(Modifier.height(14.dp))
                    RowFrame(L("Bunlar da ilginizi çekebilir", "You may also like"), rowSpec, s.similarRow) {
                        items(d.similar, key = { it.key }) { x ->
                            val k = "o/${x.key}"
                            PosterCard(x, (if (s.focusKey == k) Modifier.focusRequester(restore) else Modifier).onFocusChanged { if (it.isFocused) s.focusKey = k }, { state.openTitle(x) }, {
                                toast(if (lib.toggleList(x)) L("Listenize eklendi", "Added to your list") else L("Listenizden çıkarıldı", "Removed from your list"))
                            })
                        }
                    }
                }
            }
        }
    }
}

private fun duration(min: Int): String? = if (min <= 0) null else if (min >= 60) L("${min / 60} sa ${min % 60} dk", "${min / 60}h ${min % 60}m") else L("$min dk", "$min min")

@Composable
private fun EpisodeCard(e: Episode, show: Title, watched: Boolean, progress: Float?, modifier: Modifier, onClick: () -> Unit, onLong: () -> Unit) {
    Card(
        onClick = onClick, onLongClick = onLong, modifier = modifier.width(230.dp),
        shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = Panel2),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(10.dp))),
        scale = CardDefaults.scale(focusedScale = 1.06f)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Panel2)) {
            (Title.image(e.still, "w300") ?: show.backdropUrl("w300"))?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = if (watched || !e.aired) 0.45f else 1f) }
            if (watched) Icon(Icons.Default.Check, L("İzlendi", "Watched"), tint = Color(0xFF111116),
                modifier = Modifier.align(Alignment.TopEnd).padding(7.dp).size(22.dp).clip(RoundedCornerShape(11.dp)).background(Good).padding(3.dp))
            if (!e.aired) Text(if (e.airDate.isEmpty()) L("Yakında", "Soon") else Catalog.prettyDate(e.airDate), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(6.dp)).background(Color(0xCC0E0E13)).padding(horizontal = 10.dp, vertical = 4.dp))
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomStart).fillMaxWidth(), height = 4.dp, track = Color(0x66000000))
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text("${e.number}. ${e.name}", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(e.overview.ifBlank { if (e.airDate.isEmpty()) " " else Catalog.prettyDate(e.airDate) }, fontSize = 11.sp, lineHeight = 14.sp, color = Muted, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ===================================================================== Nereden izleyelim?

/** Kutuda kurulu, kumandayla açılabilen uygulamalar. */
private object InstalledApps {
    private fun norm(s: String) = s.lowercase(java.util.Locale.ROOT).replace("+", "plus").filter { it.isLetterOrDigit() }

    /** Platform adına uyan kurulu uygulamayı açacak komut. Eşleşme uygulamanın görünen adına göredir. */
    fun launcher(provider: String): Intent? {
        val pm = App.instance.packageManager
        val want = norm(provider)
        val pkg = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).firstNotNullOfOrNull { c ->
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(c), 0).firstOrNull {
                val n = norm(it.loadLabel(pm).toString())
                it.activityInfo.packageName != App.instance.packageName && n.length >= 3 && (n == want || want.startsWith(n) || want.endsWith(n) || n.startsWith(want))
            }
        }?.activityInfo?.packageName ?: return null
        return pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
    }
}

/** Seçilen film/bölüm için izleme yolları: kurulu platform, daha önce açılan sayfa, TV tarayıcısı, telefondan link. */
@Composable
fun WatchScreen(state: AppState, tag: Tag) {
    val ctx = LocalContext.current
    val lib = App.instance.library
    val first = remember { FocusRequester() }
    val phone = remember { PhoneServer.phoneUrl() }
    var apps by remember { mutableStateOf<List<Pair<Provider, Intent?>>?>(null) }
    LaunchedEffect(tag.key) {
        val p = withContext(Dispatchers.IO) { emptyList<Provider>().map { it to InstalledApps.launcher(it.name) } }
        apps = p
        repeat(10) { delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
    val page = lib.pageFor(tag)
    val showPage = if (page == null && tag.isEpisode) lib.lastPageOfShow(tag.title) else null
    val installed = apps.orEmpty().filter { it.second != null }
    val others = apps.orEmpty().filter { it.second == null && (it.first.subscription || it.first.free) }.map { it.first.name }

    Box(Modifier.fillMaxSize().background(Bg)) {
        BackdropImage(tag.title, 0)
        Row(Modifier.fillMaxSize().padding(horizontal = Edge, vertical = 44.dp)) {
            Column(Modifier.weight(1f).padding(end = 36.dp)) {
                Text(tag.title.title, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (tag.isEpisode) Text(L("${tag.season}. sezon ${tag.episode}. bölüm", "Season ${tag.season}, episode ${tag.episode}") + (if (tag.episodeName.isNotBlank()) " · ${tag.episodeName}" else ""), fontSize = 16.sp, color = A1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(L("Nereden izlemek istersiniz?", "Where would you like to watch?"), fontSize = 15.sp, color = Muted)
                Spacer(Modifier.height(16.dp))
                if (apps == null) { Spinner(30.dp); return@Column }
                val list = ArrayList<Pair<Pair<String, String>, () -> Unit>>()
                if (page != null) list += (L("Daha önce açtığınız sayfa", "The page you used before") to Store.hostOf(page)) to { state.open(page, tag = tag) }
                installed.take(3).forEach { (p, i) ->
                    list += (L("${p.name} uygulamasında aç", "Open in ${p.name}") to L("Uygulama açılınca adını arayın", "Search for the title once the app opens")) to {
                        if (runCatching { ctx.startActivity(i!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) Toast.makeText(ctx, L("Uygulama açılamadı", "Could not open the app"), Toast.LENGTH_SHORT).show()
                    }
                }
                if (showPage != null) list += (L("Dizinin son açtığınız sayfası", "The last page you used for this series") to L("${Store.hostOf(showPage)} · bu bölümü oradan seçin", "${Store.hostOf(showPage)} · pick this episode there")) to { state.openBrowser(showPage, tag) }
                list += (L("TV tarayıcısında ara", "Search in the TV browser") to L("Videoyu başlattığınızda bu ${if (tag.isEpisode) "bölüme" else "filme"} bağlanır", "The video you start is linked to this ${if (tag.isEpisode) "episode" else "movie"}")) to { state.openBrowser(browserUrlFor(searchText(tag)), tag) }
                list.forEachIndexed { i, (text, go) -> OptionCard(text.first, text.second, if (i == 0) Modifier.focusRequester(first) else Modifier, go); Spacer(Modifier.height(10.dp)) }
                if (others.isNotEmpty()) Text(L("Bu kutuda kurulu olmayan platformlar: ", "Platforms not installed on this box: ") + others.take(5).joinToString(", "), fontSize = 12.sp, color = Muted2, maxLines = 2)
            }
            if (phone != null) Column(Modifier.width(250.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xE61D1D27)).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(L("Telefondan link gönderin", "Send a link from your phone"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                Spacer(Modifier.height(12.dp))
                QrCode(phone, 140.dp)
                Spacer(Modifier.height(12.dp))
                Text(L("Bu ekran açıkken gönderdiğiniz video buna bağlanır; kaldığınız yer ve izlediğiniz bölüm kendiliğinden tutulur.",
                    "A video you send while this screen is open is linked to this title; your position and watched episodes are tracked for you."), fontSize = 12.sp, lineHeight = 16.sp, color = Muted)
            }
        }
    }
}

private fun searchText(tag: Tag) = tag.title.title + (if (tag.isEpisode) L(" ${tag.season}. sezon ${tag.episode}. bölüm", " season ${tag.season} episode ${tag.episode}") else " ${tag.title.year}")

@Composable
private fun OptionCard(title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick, modifier = modifier.fillMaxWidth(),
        shape = CardDefaults.shape(RoundedCornerShape(12.dp)),
        colors = CardDefaults.colors(containerColor = Color(0xE61D1D27), focusedContainerColor = Color.White, contentColor = TextMain, focusedContentColor = Color(0xFF111116)),
        scale = CardDefaults.scale(focusedScale = 1.03f)
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 12.sp, color = LocalContentColor.current.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
