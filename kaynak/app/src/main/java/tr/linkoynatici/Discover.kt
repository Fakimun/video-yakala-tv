@file:OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package tr.linkoynatici

import android.widget.Toast
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ana ekranın üst sekmeleri. */
enum class Tab(val tr: String, val en: String) {
    HOME("Ana sayfa", "Home"), MOVIES("Filmler", "Movies"), SERIES("Diziler", "Series"), MINE("Listem", "My list"), LINKS("Linklerim", "My links")
}

/** Ana ekranın sekmesi, kaydırma ve odak yeri: ayrıntı ekranından dönünce aynı afişe gelinir. */
class HomeState {
    var tab by mutableStateOf(if (Keys.catalog.isNotBlank()) Tab.HOME else Tab.LINKS)
    private val lists = Tab.entries.associateWith { LazyListState() }
    private val focus = HashMap<Tab, String>()
    val list get() = lists.getValue(tab)
    var focusKey: String?
        get() = focus[tab]
        set(v) { if (v == null) focus.remove(tab) else focus[tab] = v }
    var focused by mutableStateOf<Title?>(null)
    /** Satırların yatay konumları (katalog satırları kendi konumunu taşır). */
    private val rows = HashMap<String, LazyListState>()
    fun rowState(id: String) = rows.getOrPut("$tab/$id") { LazyListState() }
}

/** Dizide sıradaki bölüm. */
data class UpNextItem(val title: Title, val season: Int, val episode: Int, val fresh: Boolean)

/** İzlenen ve listedeki dizilerin sıradaki bölümleri; izlendi işareti değiştikçe yeniden hesaplanır. */
object UpNext {
    val items = mutableStateListOf<UpNextItem>()
    /** Son bir haftada yeni bölümü çıkan dizilerin kimlikleri. */
    val fresh = mutableStateListOf<Int>()
    private var doneFor = -1
    private var at = 0L

    suspend fun refresh() {
        val lib = App.instance.library
        if (Keys.catalog.isBlank()) return
        if (lib.rev == doneFor && System.currentTimeMillis() - at < 3 * 3600_000L) return
        val rev = lib.rev
        val shows = (lib.seen.filter { it.isTv } + lib.list.filter { it.isTv }).distinctBy { it.id }.take(30).map { it to lib.watchedEpisodes(it.id).toSet() }
        var failed = false
        val got = withContext(Dispatchers.IO) {
            shows.mapNotNull { (t, w) ->
                val d = runCatching { Catalog.detail("tv", t.id) }.getOrElse { failed = true; return@mapNotNull null }
                val isFresh = d.lastAirDate >= Catalog.day(-7)
                Triple(d.title, if (w.isEmpty()) null else Catalog.nextEpisode(d, w), isFresh && d.last != null && d.last !in w)
            }
        }
        items.clear(); items += got.mapNotNull { (t, n, f) -> n?.let { UpNextItem(t, it.first, it.second, f) } }
        fresh.clear(); fresh += got.filter { it.third }.map { it.first.id }
        if (!failed) { doneFor = rev; at = System.currentTimeMillis() }
    }
}

// ===================================================================== Sekme çubuğu

@Composable
fun TabBar(state: AppState, tabFocus: FocusRequester = remember { FocusRequester() }) {
    val h = state.home
    // Aşağıdan yukarı çıkınca en yakın düğmeye değil, seçili sekmeye gelinir
    Row(Modifier.focusProperties { enter = { tabFocus } }.focusGroup().fillMaxWidth().padding(start = Edge, end = Edge, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(30.dp)
        Spacer(Modifier.width(16.dp))
        Tab.entries.forEach { t ->
            val on = h.tab == t
            Button(
                onClick = { if (!on) { h.focused = null; h.tab = t } },
                modifier = if (on) Modifier.focusRequester(tabFocus) else Modifier,
                shape = ButtonDefaults.shape(RoundedCornerShape(18.dp)),
                colors = ButtonDefaults.colors(
                    containerColor = if (on) Color(0x26FFFFFF) else Color.Transparent, contentColor = if (on) Color.White else Muted,
                    focusedContainerColor = Color.White, focusedContentColor = Color(0xFF111116)
                ),
                scale = ButtonDefaults.scale(focusedScale = 1.04f),
                contentPadding = PaddingValues(horizontal = 15.dp, vertical = 7.dp)
            ) { Text(L(t.tr, t.en), fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
            Spacer(Modifier.width(4.dp))
        }
        Spacer(Modifier.weight(1f))
        SoftButton(onClick = { state.push(Screen.Search(SearchState())) }) {
            Icon(Icons.Default.Search, L("Ara", "Search"), Modifier.size(18.dp)); Text(L(" Ara", " Search"), fontSize = 14.sp)
        }
        Spacer(Modifier.width(8.dp))
        SoftButton(onClick = { state.push(Screen.Help) }) { Text("?", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(8.dp))
        SoftButton(onClick = { state.push(Screen.Settings) }) { Icon(Icons.Default.Settings, L("Ayarlar", "Settings"), Modifier.size(18.dp)) }
    }
}

// ===================================================================== Afişli ana sayfa

@Composable
fun DiscoverScreen(state: AppState) {
    val h = state.home
    val tab = h.tab
    val lib = App.instance.library
    val store = App.instance.store
    val ctx = LocalContext.current
    val restore = remember { FocusRequester() }
    val tabFocus = remember { FocusRequester() }
    val hasKey = Keys.catalog.isNotBlank()
    fun toast(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_SHORT).show()

    LaunchedEffect(hasKey) { if (hasKey) withContext(Dispatchers.IO) { Imdb.ensure() } }
    LaunchedEffect(lib.rev, hasKey) { runCatching { UpNext.refresh() } }

    val rows = when {
        !hasKey -> listOf(FreeFilms.row)
        tab == Tab.MOVIES -> Catalog.movies
        tab == Tab.SERIES -> Catalog.series
        else -> Catalog.home
    }
    val blocked = if (hasKey) rows.firstOrNull()?.error?.takeIf { rows.first().items.isEmpty() } else null

    // Geri dönünce son bakılan afişe; ilk açılışta ilk afiş gelince ona odaklan
    LaunchedEffect(Unit) {
        if (h.focusKey == null) runCatching { tabFocus.requestFocus() }
        repeat(if (h.focusKey == null) 60 else 12) {
            delay(50)
            if (h.focusKey == null && tab == Tab.HOME && hasKey) store.history.firstOrNull { unfinished(it) }?.let { h.focusKey = "devam/${it.url}" }
            if (h.focusKey == null && rows.firstOrNull()?.items?.isNotEmpty() == true && tab != Tab.MINE) h.focusKey = "${rows[0].id}/${rows[0].items[0].key}"
            if (h.focusKey != null && runCatching { restore.requestFocus() }.isSuccess) return@LaunchedEffect
        }
        runCatching { tabFocus.requestFocus() }
    }

    fun openTitle(t: Title) = state.openTitle(t)
    fun longPress(t: Title) = toast(
        if (lib.toggleList(t)) L("Listenize eklendi", "Added to your list") else L("Listenizden çıkarıldı", "Removed from your list"))

    Box(Modifier.fillMaxSize().background(Bg)) {
        if (tab != Tab.MINE || h.focused != null) BackdropImage(h.focused)
        Column(Modifier.fillMaxSize()) {
            TabBar(state, tabFocus)
            // Anahtar yokken ya da katalog açılamazken tanıtım yerine ne yapılacağı yazar
            if (!hasKey || blocked != null) SetupCard(state, blocked) else InfoPanel(h.focused, hasKey)
            val rowSpec = LocalBringIntoViewSpec.current
            val top = with(LocalDensity.current) { 44.dp.toPx() }
            val pin = remember(top) { object : BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - top } }
            CompositionLocalProvider(LocalBringIntoViewSpec provides pin) {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = h.list, contentPadding = PaddingValues(bottom = 110.dp)) {
                    if (tab == Tab.MINE) { mine(state, rowSpec, restore, ::openTitle, ::longPress); return@LazyColumn }
                    if (tab == Tab.HOME && hasKey) {
                        val cont = store.history.filter { unfinished(it) }.take(20)
                        if (cont.isNotEmpty()) item(key = "devam") {
                            RowFrame(L("İzlemeye devam et", "Continue watching"), rowSpec, h.rowState("devam")) {
                                items(cont, key = { it.url }) { e ->
                                    val k = "devam/${e.url}"
                                    Box(Modifier.restoring(h, k, restore) { h.focused = lib.tagOf(e.url)?.title ?: Title("movie", 0, e.title, "", Store.hostOf(e.url), e.thumb, e.thumb, 0f, page = e.url) }) {
                                        MediaCard(e.title, e.thumb, "${formatTime(e.positionMs)} / ${formatTime(e.durationMs)}", e.progress,
                                            onClick = { state.open(e.url) },
                                            onLongClick = { store.removeHistory(e.url); toast(L("Geçmişten kaldırıldı", "Removed from history")) })
                                    }
                                }
                            }
                        }
                        if (UpNext.items.isNotEmpty()) item(key = "siradaki") { UpNextRow(state, rowSpec, restore) }
                    }
                    itemsIndexed(rows, key = { _, r -> r.id }) { i, r ->
                        LaunchedEffect(r, Catalog.generation) { r.ensure(); rows.getOrNull(i + 1)?.ensure() }
                        CatalogRowView(r, rowSpec, h, restore, onFocusRow = { rows.getOrNull(i + 2)?.ensure() }, onOpen = ::openTitle, onLong = ::longPress)
                    }
                }
            }
        }
    }
}

/** Yarım kalmış kayıt; izlendi sayılıp yalnız jeneriği kalan film/bölüm "devam et"te durmaz. */
private fun unfinished(e: HistoryEntry): Boolean = e.resumable && !(e.progress >= 0.9f && App.instance.library.run { tagOf(e.url)?.let { isWatched(it) } == true })

/** Odak değişimini izler; bu öğe son odaklanan öğeyse geri dönüşte odağı buraya verir. */
private fun Modifier.restoring(h: HomeState, key: String, restore: FocusRequester, onFocus: () -> Unit): Modifier =
    (if (h.focusKey == key) this.focusRequester(restore) else this).onFocusChanged { if (it.hasFocus) { h.focusKey = key; onFocus() } }

private fun LazyListScope.mine(state: AppState, rowSpec: BringIntoViewSpec, restore: FocusRequester, open: (Title) -> Unit, long: (Title) -> Unit) {
    val lib = App.instance.library
    val h = state.home
    if (UpNext.items.isNotEmpty()) item(key = "siradaki") { UpNextRow(state, rowSpec, restore) }
    if (lib.list.isNotEmpty()) item(key = "liste") {
        RowFrame(L("İzleme listem", "My watchlist"), rowSpec, h.rowState("liste"), L("çıkarmak için OK'a uzun basın", "long-press OK to remove")) {
            items(lib.list, key = { it.key }) { t -> PosterCard(t, Modifier.restoring(h, "liste/${t.key}", restore) { h.focused = t }, { open(t) }, { long(t) }) }
        }
    }
    val seen = lib.seen
    if (seen.isNotEmpty()) item(key = "izlenen") {
        RowFrame(L("İzlediklerim", "Watched"), rowSpec, h.rowState("izlenen")) {
            items(seen, key = { it.key }) { t -> PosterCard(t, Modifier.restoring(h, "izlenen/${t.key}", restore) { h.focused = t }, { open(t) }, { long(t) }) }
        }
    }
    if (lib.list.isEmpty() && seen.isEmpty()) item(key = "bos") {
        Column(Modifier.padding(horizontal = Edge, vertical = 30.dp)) {
            Text(L("Listeniz henüz boş", "Your list is empty"), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(6.dp))
            Text(L("Bir afişin üzerindeyken OK'a uzun basın ya da film sayfasında \"Listeme ekle\"yi seçin. İzlediğiniz bölümler de burada görünür.",
                "Long-press OK on a poster, or choose \"Add to my list\" on its page. Episodes you watch show up here too."), fontSize = 15.sp, color = Muted)
        }
    }
}

@Composable
private fun UpNextRow(state: AppState, rowSpec: BringIntoViewSpec, restore: FocusRequester) {
    val h = state.home
    RowFrame(L("Sıradaki bölümler", "Next episodes"), rowSpec, h.rowState("siradaki")) {
        items(UpNext.items, key = { it.title.key }) { u ->
            PosterCard(u.title, Modifier.restoring(h, "siradaki/${u.title.key}", restore) { h.focused = u.title }, { state.openTitle(u.title) }, {},
                label = L("${u.season}. sezon ${u.episode}. bölüm", "S${u.season} E${u.episode}"))
        }
    }
}

/** Başlıklı yatay satır. */
@Composable
internal fun RowFrame(title: String, rowSpec: BringIntoViewSpec, listState: LazyListState, sub: String? = null, content: LazyListScope.() -> Unit) {
    Column {
        Row(Modifier.padding(start = Edge, end = Edge, top = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            if (sub != null) Text("   $sub", fontSize = 12.sp, color = Muted2, modifier = Modifier.padding(bottom = 1.dp))
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
            LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = Edge, vertical = 12.dp), content = content)
        }
    }
}

@Composable
private fun CatalogRowView(r: CatalogRow, rowSpec: BringIntoViewSpec, h: HomeState, restore: FocusRequester, onFocusRow: () -> Unit, onOpen: (Title) -> Unit, onLong: (Title) -> Unit) {
    if (r.items.isEmpty() && !r.loading && !r.untouched) {
        // Boş satır gösterilmez; hata varsa yeniden deneme düğmesi
        if (r.error != null) Column(Modifier.padding(horizontal = Edge, vertical = 8.dp)) {
            Text(r.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(8.dp))
            SoftButton(onClick = { r.ensure() }) { Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Text(L("  Yüklenemedi · yeniden dene", "  Could not load · try again"), fontSize = 14.sp) }
        }
        return
    }
    Box(Modifier.onFocusChanged { if (it.hasFocus) onFocusRow() }) {
        RowFrame(r.title, rowSpec, r.listState) {
            if (r.items.isEmpty()) items(8) { Box(Modifier.width(PosterW).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Panel)) }
            else itemsIndexed(r.items, key = { _, t -> t.key }) { i, t ->
                if (i >= r.items.size - 8) LaunchedEffect(r.items.size) { r.more() }
                val m = Modifier.restoring(h, "${r.id}/${t.key}", restore) { h.focused = t }
                when {
                    t.page != null -> Box(m) { MediaCard(t.title, t.poster, t.year, null, onClick = { onOpen(t) }, onLongClick = { onLong(t) }) }
                    r.ranked -> Box(Modifier.width(PosterW + 52.dp)) {
                        Text("${i + 1}", fontSize = 104.sp, lineHeight = 104.sp, fontWeight = FontWeight.Black, color = Color(0xFF4A4A5C), letterSpacing = (-8).sp,
                            maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.BottomStart).offset(x = if (i == 9) (-14).dp else 0.dp, y = 16.dp))
                        PosterCard(t, m.align(Alignment.TopEnd), { onOpen(t) }, { onLong(t) })
                    }
                    else -> PosterCard(t, m, { onOpen(t) }, { onLong(t) })
                }
            }
        }
    }
}

internal val PosterW = 116.dp

@Composable
internal fun PosterCard(t: Title, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit, label: String? = null) {
    val lib = App.instance.library
    Card(
        onClick = onClick, onLongClick = onLongClick, modifier = modifier.width(PosterW),
        shape = CardDefaults.shape(RoundedCornerShape(8.dp)),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = Panel2),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(2.5.dp, Color.White), shape = RoundedCornerShape(8.dp))),
        scale = CardDefaults.scale(focusedScale = 1.08f)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(Panel)) {
            // Afiş gelene kadar (veya yoksa) adı görünür
            Text(t.title, fontSize = 12.sp, color = Muted, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center).padding(8.dp))
            AsyncImage(t.posterUrl(), t.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (t.isTv && t.id in UpNext.fresh) Text(L("YENİ BÖLÜM", "NEW EPISODE"), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(5.dp).clip(RoundedCornerShape(4.dp)).background(A1).padding(horizontal = 5.dp, vertical = 1.dp))
            if (lib.isWatched(t)) Icon(Icons.Default.Check, L("İzlendi", "Watched"), tint = Color(0xFF111116),
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(18.dp).clip(RoundedCornerShape(9.dp)).background(Good).padding(2.dp))
            if (label != null) Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC0E0E13)).padding(horizontal = 6.dp, vertical = 4.dp))
        }
    }
}

// ===================================================================== Üstteki büyük tanıtım

/** Odaktaki yapımın adı, puanı ve özeti. Yüksekliği sabittir: afişler arasında gezerken satırlar zıplamaz. */
@Composable
private fun InfoPanel(focused: Title?, hasKey: Boolean) {
    // Türkçe ad ve özet arka planda gelir; hazır olana dek İngilizcesi görünür
    var shown by remember(focused?.key) { mutableStateOf(focused?.let(Catalog::cachedLocal)) }
    LaunchedEffect(focused?.key) { if (focused != null) { delay(150); val l = withContext(Dispatchers.IO) { Catalog.localized(focused) }; shown = l.copy(imdb = shown?.imdb ?: l.imdb) } }
    val t = shown
    Column(Modifier.fillMaxWidth().height(178.dp).padding(start = Edge, end = Edge, top = 14.dp)) {
        if (t == null) {
            Text(L("Ne izlemek istersiniz?", "What would you like to watch?"), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Spacer(Modifier.height(8.dp))
            Text(if (hasKey) L("Afişler arasında gezin, ayrıntı için OK'a basın.", "Browse the posters and press OK for details.") else "", fontSize = 15.sp, color = Muted)
            return@Column
        }
        Text(t.title, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(620.dp))
        Spacer(Modifier.height(8.dp))
        // Listede IMDb puanı yoksa üzerinde durulan yapımınki sorulur
        var imdb by remember(t.key) { mutableStateOf(t.imdb) }
        LaunchedEffect(t.key) { if (imdb == null) { delay(500); imdb = withContext(Dispatchers.IO) { Imdb.lookup(t) } } }
        MetaLine(if (imdb != null) t.copy(imdb = imdb) else t)
        Spacer(Modifier.height(8.dp))
        Text(t.overview, fontSize = 14.sp, lineHeight = 19.sp, color = Color(0xFFC9C9D6), maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(520.dp))
    }
}

@Composable
internal fun MetaLine(t: Title, extra: List<String> = emptyList()) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Rating(t)
        val parts = listOfNotNull(t.year.ifEmpty { null }, if (t.id > 0) (if (t.isTv) L("Dizi", "Series") else L("Film", "Movie")) else null) + extra.ifEmpty { Catalog.genreNames(t.genres).take(3) }
        Text(parts.joinToString("  ·  "), fontSize = 13.sp, color = Muted, maxLines = 1)
    }
}

/** Puanın nereden geldiği hep yazar: IMDb puanı bilinmiyorsa Trakt puanı (10 üzerinden) gösterilir. */
@Composable
internal fun Rating(t: Title) {
    val (name, v) = t.imdb?.let { "IMDb" to it } ?: if (t.vote > 0) "Trakt" to t.vote else return
    Row(Modifier.clip(RoundedCornerShape(5.dp)).background(if (name == "IMDb") Color(0xFFF5C518) else Color(0xFF2C3E50)).padding(horizontal = 7.dp, vertical = 2.dp)) {
        Text("$name ${"%.1f".format(v)}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (name == "IMDb") Color.Black else Color.White)
    }
}

/** Sağ üstte büyük sahne resmi; hızlı gezinirken her afiş için indirilmesin diye kısa bir gecikmeyle değişir. */
@Composable
internal fun BackdropImage(t: Title?, delayMs: Long = 350) {
    var shown by remember { mutableStateOf(if (delayMs == 0L) t else null) }
    LaunchedEffect(t?.key) { if (t?.key != shown?.key) { delay(delayMs); shown = t } }
    val url = shown?.let { it.backdropUrl("w780") ?: it.posterUrl() } ?: return
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            ImageRequest.Builder(LocalContext.current).data(url).crossfade(220).build(), null,
            Modifier.align(Alignment.TopEnd).width(640.dp).aspectRatio(16f / 9f).drawWithContent {
                drawContent()
                drawImage(Scrim, dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1), filterQuality = FilterQuality.Low)
            },
            contentScale = ContentScale.Crop
        )
    }
}

/** Resmin sola ve aşağıya doğru zemin rengine karışması; bir kez küçük çizilir (zayıf kutu için). */
private val Scrim: ImageBitmap by lazy {
    val w = 160; val h = 90
    val px = IntArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
        val left = 1f - (x / (w * 0.62f)).coerceIn(0f, 1f)
        val bottom = ((y - h * 0.42f) / (h * 0.5f)).coerceIn(0f, 1f)
        val top = (1f - y / (h * 0.16f)).coerceIn(0f, 1f) * 0.5f
        val a = 1f - (1f - left * left * (3 - 2 * left)) * (1f - bottom * bottom * (3 - 2 * bottom)) * (1f - top) * 0.88f
        px[y * w + x] = ((a * 255).toInt().coerceIn(0, 255) shl 24) or 0x0E0E13
    }
    android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Katalog anahtarı yokken (ya da geçersizken) ne yapılacağını anlatan kart. */
@Composable
private fun SetupCard(state: AppState, e: CatalogError?) {
    val phone = remember { PhoneServer.phoneUrl() }
    val offline = e?.kind == CatalogError.Kind.NETWORK
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 8.dp).clip(RoundedCornerShape(16.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!offline && phone != null) { QrCode(phone, 118.dp); Spacer(Modifier.width(20.dp)) }
        Column {
            Text(
                when (e?.kind) {
                    CatalogError.Kind.NETWORK -> L("Kataloğa bağlanılamadı", "Could not reach the catalog")
                    CatalogError.Kind.BAD_KEY -> L("Katalog şu an açılamıyor", "The catalog cannot be opened right now")
                    else -> L("Film ve dizi afişlerini açın", "Turn on movie and series posters")
                }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = TextMain
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (offline) L("TV'nin internet bağlantısını kontrol edip yeniden deneyin.", "Check the TV's internet connection and try again.")
                else if (e?.kind == CatalogError.Kind.BAD_KEY) L("Katalog hizmeti bu sürümü kabul etmedi. Biraz sonra yeniden deneyin ya da uygulamayı güncelleyin.", "The catalog service refused this version. Try again later or update the app.")
                else L("Bir kez yapılır, ücretsizdir: kodu telefonunuzla okutun, \"Hızlı erişim\" sekmesindeki \"Film ve dizi kataloğu\" bölümünden anahtarınızı ekleyin. Adımlar orada yazar.",
                    "One-time and free: scan the code with your phone, open \"Quick access\" and add your key under \"Movie and series catalog\". The steps are shown there."),
                fontSize = 14.sp, color = Muted
            )
            if (phone != null && !offline) Text(phone.removePrefix("http://"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = A1)
            if (e != null) { Spacer(Modifier.height(10.dp)); SoftButton(onClick = { Catalog.reloadAll() }) { Text(L("Yeniden dene", "Try again"), fontSize = 14.sp) } }
        }
    }
}

// ===================================================================== Arama

class SearchState(initial: String = "") {
    var text by mutableStateOf(initial)
    val results = mutableStateListOf<Title>()
    var status by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    var searched = ""
    var focusKey: String? = null
    val grid = LazyGridState()

    fun go() {
        val q = text.trim()
        if (q.isEmpty() || loading) return
        loading = true; status = null; searched = q; focusKey = null
        Catalog.scope.launch {
            try {
                val r = withContext(Dispatchers.IO) {
                    // İlk sonuçların Türkçe adları birlikte istenir (en çok 4 istek aynı anda)
                    val found = Catalog.search(q)
                    coroutineScope { found.mapIndexed { i, t -> async { if (i < 24) runCatching { Catalog.localized(t) }.getOrDefault(t) else t } }.awaitAll() }
                }
                results.clear(); results += r
                if (r.isEmpty()) status = L("\"$q\" için bir şey bulunamadı.", "Nothing found for \"$q\".")
            } catch (e: CatalogError) {
                status = when (e.kind) {
                    CatalogError.Kind.NO_KEY -> L("Bu sürümde katalog kapalı.", "The catalog is off in this build.")
                    CatalogError.Kind.BAD_KEY -> L("Katalog şu an açılamıyor. Biraz sonra yeniden deneyin.", "The catalog cannot be opened right now. Try again later.")
                    CatalogError.Kind.NETWORK -> L("Bağlanılamadı. İnternet bağlantısını kontrol edin.", "Could not connect. Check the internet connection.")
                }
            } catch (e: Exception) { status = L("Bağlanılamadı.", "Could not connect.") }
            loading = false
        }
    }
}

@Composable
fun SearchScreen(state: AppState, s: SearchState) {
    val field = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    LaunchedEffect(s) {
        if (s.text.isNotBlank() && s.searched.isEmpty()) s.go()
        repeat(10) { delay(40); if (runCatching { (if (s.focusKey != null) restore else field).requestFocus() }.isSuccess) return@LaunchedEffect }
    }
    Column(Modifier.fillMaxSize().background(Bg).padding(top = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Edge), verticalAlignment = Alignment.CenterVertically) {
            SearchField(s.text, { s.text = it }, L("Film veya dizi adı yazın  (OK: klavye)", "Type a movie or series name  (OK: keyboard)"), Modifier.weight(1f), field, uri = false) { s.go() }
            Spacer(Modifier.width(10.dp))
            MainButton(onClick = { s.go() }) { Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Text(L(" Ara", " Search"), fontSize = 14.sp) }
        }
        Box(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = Edge), contentAlignment = Alignment.CenterStart) {
            if (s.loading) Spinner(22.dp) else Text(s.status ?: L("İpucu: adı telefonunuzdan yazmak daha kolaydır (telefon sayfası → Hızlı erişim).", "Tip: typing is easier on your phone (phone page → Quick access)."), fontSize = 13.sp, color = Muted)
        }
        LazyVerticalGrid(GridCells.Adaptive(PosterW), state = s.grid, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = Edge, end = Edge, top = 10.dp, bottom = 40.dp)) {
            items(s.results.size, key = { s.results[it].key }) { i ->
                val t = s.results[i]
                Column(Modifier.width(PosterW)) {
                    PosterCard(t, (if (s.focusKey == t.key) Modifier.focusRequester(restore) else Modifier).onFocusChanged { if (it.isFocused) s.focusKey = t.key }, { state.openTitle(t) }, {})
                    Spacer(Modifier.height(7.dp))
                    Text(t.title, fontSize = 12.sp, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(t.year, if (t.isTv) L("Dizi", "Series") else L("Film", "Movie")).filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 11.sp, color = Muted)
                }
            }
        }
    }
}
