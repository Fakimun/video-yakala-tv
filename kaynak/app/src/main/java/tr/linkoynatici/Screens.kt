@file:OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package tr.linkoynatici

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val urlRegex = Regex("""https?://\S+""")

fun extractUrl(text: String?): String? = text?.let { urlRegex.find(it)?.value?.trimEnd('.', ',', ')', ']', '"', '\'') }

// ===================================================================== Ortak düğmeler

private val BtnShape = RoundedCornerShape(10.dp)

/** Ana işlem düğmesi (Windows'taki kırmızı "İzle" düğmesi gibi). */
@Composable
fun MainButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(
        onClick = onClick, modifier = modifier, enabled = enabled,
        shape = ButtonDefaults.shape(BtnShape),
        colors = ButtonDefaults.colors(
            containerColor = A1, contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Color(0xFF111116)
        ),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
        content = content
    )
}

/** İkincil düğme: yarı saydam, odakta beyaz. */
@Composable
fun SoftButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(
        onClick = onClick, modifier = modifier, enabled = enabled,
        shape = ButtonDefaults.shape(BtnShape),
        colors = ButtonDefaults.colors(
            containerColor = Color(0x1FFFFFFF), contentColor = TextMain,
            focusedContainerColor = Color.White, focusedContentColor = Color(0xFF111116)
        ),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
        content = content
    )
}

// ===================================================================== Ana ekran

@Composable
fun HomeScreen(state: AppState) {
    val ctx = LocalContext.current
    val store = App.instance.store
    val phoneUrl = remember { PhoneServer.phoneUrl() }
    val cont = store.history.filter { it.resumable }
    val hero = cont.firstOrNull()
    val heroFocus = remember { FocusRequester() }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Açılışta odak "Devam et"e gelir ama sayfa kaymaz: en üst her zaman görünür kalır
    LaunchedEffect(Unit) {
        repeat(8) {
            kotlinx.coroutines.delay(50)
            if (runCatching { heroFocus.requestFocus() }.isSuccess) { kotlinx.coroutines.delay(30); list.scrollToItem(0); return@LaunchedEffect }
        }
    }
    /** Odak en üstteki bölgeye (arama, büyük kart) dönünce sayfayı başa sar. */
    var topHad by remember { mutableStateOf(false) }
    val toTop = Modifier.onFocusChanged {
        val enter = it.hasFocus && !topHad
        topHad = it.hasFocus
        if (enter && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0)) scope.launch { kotlinx.coroutines.delay(180); list.animateScrollToItem(0) }
    }

    fun toast(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_SHORT).show()

    Backdrop {
    val rowSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides PivotSpec) {
    androidx.compose.runtime.CompositionLocalProvider(LocalRowSpec provides rowSpec) {
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Arama çubuğu ve büyük kart tek odak grubu: aralarında gezerken "dışarıdan giriş" sayılmaz
        item { Column(toTop) { TabBar(state); TopBar(state); Hero(state, hero, phoneUrl, heroFocus) } }
        if (cont.isNotEmpty()) item {
            Section(L("İzlemeye devam et", "Continue watching"), "${cont.size} video") {
                items(cont, key = { "c" + it.url }) { h ->
                    MediaCard(h.title, h.thumb, "${formatTime(h.positionMs)} / ${formatTime(h.durationMs)}", h.progress,
                        onClick = { state.open(h.url) },
                        onLongClick = { store.removeHistory(h.url); toast(L("Geçmişten kaldırıldı", "Removed from history")) })
                }
            }
        }
        if (store.favorites.isNotEmpty()) item {
            Section(L("Favorilerim", "My favorites"), "${store.favorites.size} video · " + L("kaldırmak için OK'a uzun basın", "long-press OK to remove")) {
                items(store.favorites, key = { "f" + it.url }) { f ->
                    val h = store.historyFor(f.url)
                    MediaCard(f.title, f.thumb ?: h?.thumb, Store.hostOf(f.url), h?.progress?.takeIf { it > 0 }, fav = true,
                        onClick = { state.open(f.url) },
                        onLongClick = { store.removeFavorite(f.url); toast(L("Favorilerden çıkarıldı", "Removed from favorites")) })
                }
            }
        }
        val recent = store.history.filter { !it.resumable }.take(30)
        if (recent.isNotEmpty()) item {
            Section(L("Son izlenenler", "Recently watched"), L("kaldırmak için OK'a uzun basın", "long-press OK to remove")) {
                items(recent, key = { "r" + it.url }) { h ->
                    MediaCard(h.title, h.thumb, Store.hostOf(h.url), h.progress.takeIf { it > 0 }, fav = store.isFavorite(h.url),
                        onClick = { state.open(h.url) },
                        onLongClick = { store.removeHistory(h.url); toast(L("Geçmişten kaldırıldı", "Removed from history")) })
                }
            }
        }
        item {
            Section(L("Hızlı erişim", "Quick access"), L("siteyi TV tarayıcısında açar · listeyi telefondan düzenleyin", "opens the site in the TV browser · edit the list from your phone")) {
                items(store.quick, key = { "q" + it.url }) { q -> QuickTile(q) { state.openBrowser(q.url) } }
            }
        }
    }
    }
    }
    }
}

/** Satırlar (yatay) varsayılan kaydırmayı kullanır; dikeyde odaklanan satır ekranın üst üçte birinde tutulur. */
private val LocalRowSpec = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.foundation.gestures.BringIntoViewSpec?> { null }

private val PivotSpec = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (offset >= 0f && offset + size <= containerSize) return 0f
        val target = containerSize * 0.32f - size * 0.3f
        val leading = if (size <= containerSize && containerSize - target < size) containerSize - size else target
        return offset - leading
    }
}

/** Masaüstündeki gibi renkli, hafif ışıklı arka plan (sabit çizilir, kaydırmada yeniden hesaplanmaz). */
@Composable
fun Backdrop(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().glow()) { content() }
}

fun Modifier.glow(): Modifier = this.drawBehind {
    drawImage(GlowImage, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt() + 1, size.height.toInt() + 1), filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
}

/**
 * Arka plan ışıkları bir kez küçük bir resme çizilir, ekrana büyütülerek basılır:
 * zayıf TV işlemcisinde her karede tam ekran renk geçişi hesaplanmaz.
 */
private val GlowImage: androidx.compose.ui.graphics.ImageBitmap by lazy {
    val w = 320; val h = 180
    val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(b)
    c.drawColor(0xFF0E0E13.toInt())
    fun glow(x: Float, y: Float, r: Float, color: Int, alpha: Float) {
        val a = (alpha * 255).toInt() shl 24
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.RadialGradient(x, y, r, intArrayOf(a or (color and 0xFFFFFF), color and 0xFFFFFF), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, p)
    }
    glow(w * 0.12f, h * 0.05f, w * 0.45f, 0xB04CD9, 0.22f)
    glow(w * 0.92f, h * 0.35f, w * 0.40f, 0x5B6CFF, 0.17f)
    glow(w * 0.45f, h * 1.05f, w * 0.45f, 0xFF5C6E, 0.11f)
    b.asImageBitmap()
}
@Composable
private fun TopBar(state: AppState) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    fun go() {
        val t = text.trim()
        if (t.isEmpty()) { Toast.makeText(ctx, L("Önce bir link veya aranacak kelime yazın", "Type a link or something to search first"), Toast.LENGTH_SHORT).show(); return }
        val u = extractUrl(t)
        if (u != null) state.resolve(u) else state.openBrowser(browserUrlFor(t))
    }
    Row(Modifier.fillMaxWidth().padding(start = Edge, end = Edge, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        SearchField(text, { text = it }, L("Link yazın veya arayın  (OK: klavye)", "Type a link or search  (OK: keyboard)"), Modifier.weight(1f)) { go() }
        Spacer(Modifier.width(10.dp))
        SoftButton(onClick = { go() }) { Text(L("Aç", "Go"), fontSize = 14.sp) }
    }
}

/** Yazı kutusu: OK'a basılana kadar düğme gibi davranır, klavye odakla kendiliğinden açılmaz. */
@Composable
internal fun SearchField(text: String, onText: (String) -> Unit, hint: String, modifier: Modifier, focus: FocusRequester? = null, uri: Boolean = true, onGo: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldFocus = remember { FocusRequester() }
    val boxFocus = remember { FocusRequester() }
    var fieldFocused by remember { mutableStateOf(false) }
    var okDownOnField by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var boxFocused by remember { mutableStateOf(false) }
    var okDownOnBox by remember { mutableStateOf(false) }
    LaunchedEffect(editing) { if (editing) { runCatching { fieldFocus.requestFocus() }; keyboard?.show() } }
    val focusManager = LocalFocusManager.current

    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(Bg2)
            .border(2.dp, if (fieldFocused || boxFocused) Color.White else Line, RoundedCornerShape(22.dp))
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .focusRequester(boxFocus)
            .onFocusChanged { boxFocused = it.isFocused }
            .focusProperties { canFocus = !editing }
            .onPreviewKeyEvent { ev ->
                val ok = ev.key == Key.DirectionCenter || ev.key == Key.Enter
                when {
                    editing || !ok -> false
                    ev.type == KeyEventType.KeyDown -> { okDownOnBox = ev.nativeKeyEvent.repeatCount == 0; true }
                    ev.type == KeyEventType.KeyUp && okDownOnBox -> { okDownOnBox = false; editing = true; true }
                    else -> true
                }
            }
            .focusable()
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = Muted)
            Spacer(Modifier.width(10.dp))
            Box(contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text(hint, color = Muted2, fontSize = 15.sp)
                BasicTextField(
                    value = text,
                    onValueChange = onText,
                    singleLine = true,
                    textStyle = TextStyle(color = TextMain, fontSize = 15.sp),
                    cursorBrush = SolidColor(A1),
                    keyboardOptions = KeyboardOptions(keyboardType = if (uri) KeyboardType.Uri else KeyboardType.Text, imeAction = if (uri) ImeAction.Go else ImeAction.Search, showKeyboardOnFocus = false),
                    keyboardActions = KeyboardActions(onGo = { keyboard?.hide(); onGo() }, onSearch = { keyboard?.hide(); onGo() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus)
                        .focusProperties { canFocus = editing }
                        .onFocusChanged { fieldFocused = it.isFocused; if (!it.isFocused && editing) editing = false }
                        .onPreviewKeyEvent { ev ->
                            val ok = ev.key == Key.DirectionCenter || ev.key == Key.Enter
                            when {
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight -> { focusManager.moveFocus(FocusDirection.Right); true }
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown -> { focusManager.moveFocus(FocusDirection.Down); true }
                                // Yukarı (ve kutu boşken sol) yazı kutusunda takılı kalıyordu: sekmelere ve üstteki düğmelere çıkar
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp -> { focusManager.moveFocus(FocusDirection.Up); true }
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && text.isEmpty() -> { focusManager.moveFocus(FocusDirection.Left); true }
                                // Klavye kapandıktan sonra Geri: yazmayı bitirir, kutu seçili kalır
                                ev.type == KeyEventType.KeyDown && ev.key == Key.Back -> { editing = false; runCatching { boxFocus.requestFocus() }; true }
                                ok && ev.type == KeyEventType.KeyDown -> { okDownOnField = ev.nativeKeyEvent.repeatCount == 0; true }
                                ok && ev.type == KeyEventType.KeyUp && okDownOnField -> { okDownOnField = false; keyboard?.show(); true }
                                ok && ev.type == KeyEventType.KeyUp -> true
                                else -> false
                            }
                        }
                )
            }
        }
    }
}

@Composable
private fun Hero(state: AppState, h: HistoryEntry?, phoneUrl: String?, focus: FocusRequester) {
    val store = App.instance.store
    Box(Modifier.fillMaxWidth().heightIn(min = 250.dp)) {
        if (h?.thumb != null) {
            // Resim kenarlarda yumuşakça kaybolur (arka plan ışıklarıyla sert çizgi oluşmaz); katman bir kez çizilip saklanır
            AsyncImage(
                h.thumb, null,
                Modifier.matchParentSize()
                    .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.22f to Color.Black, 0.45f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                        drawRect(Brush.horizontalGradient(0f to Color(0x26000000), 0.6f to Color(0xB3000000), 1f to Color.Black), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    },
                contentScale = ContentScale.Crop, alpha = 0.55f
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 28.dp)) {
                if (h != null) {
                    GradText(L("KALDIĞIN YERDEN DEVAM ET", "PICK UP WHERE YOU LEFT OFF"))
                    Spacer(Modifier.height(8.dp))
                    Text(h.title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = TextMain, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProgressLine(h.progress, Modifier.width(220.dp), 4.dp)
                        Text(
                            "   ${formatTime(h.positionMs)} / ${formatTime(h.durationMs)}  ·  ${Store.hostOf(h.url)}",
                            fontSize = 13.sp, color = Muted
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MainButton(onClick = { state.open(h.url) }, modifier = Modifier.focusRequester(focus)) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp)); Text(L(" Devam et", " Resume"), fontSize = 15.sp)
                        }
                        SoftButton(onClick = { state.open(h.url, fromStart = true) }) {
                            Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Text(L(" Baştan", " Start over"), fontSize = 14.sp)
                        }
                        val fav = store.isFavorite(h.url)
                        SoftButton(onClick = { store.toggleFavorite(h.url, h.title, h.thumb) }) {
                            HeartGlyph(if (fav) A1 else LocalContentColor.current, fav)
                            Text(if (fav) L(" Favoride", " In favorites") else L(" Favorilere ekle", " Add to favorites"), fontSize = 14.sp)
                        }
                    }
                } else {
                    GradText(L("TELEFONDAN GÖNDER, TV'DE İZLE", "SEND FROM PHONE, WATCH ON TV"))
                    Spacer(Modifier.height(8.dp))
                    Text(L("Videoyu telefonda bulun,\nTV'de tek tuşla izleyin", "Find a video on your phone,\nwatch it on the TV"), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = TextMain, lineHeight = 34.sp)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        L("Sağdaki kodu telefonun kamerasıyla okutun, açılan sayfaya video linkini yapıştırın. " +
                            "Video TV'de kendiliğinden başlar. Telefondaki video ve fotoğrafları da gönderebilirsiniz.",
                            "Scan the code on the right with your phone camera and paste a video link into the page that opens. " +
                            "The video starts on the TV by itself. You can also send videos and photos from your phone."),
                        fontSize = 14.sp, color = Muted, modifier = Modifier.width(520.dp)
                    )
                    Spacer(Modifier.height(16.dp))
                    MainButton(onClick = { state.openBrowser("https://duckduckgo.com/") }, modifier = Modifier.focusRequester(focus)) {
                        Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Text(L(" TV tarayıcısını aç", " Open TV browser"), fontSize = 14.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    SoftButton(onClick = { state.push(Screen.Help) }) { Text(L("Nasıl kullanılır?", "How does it work?"), fontSize = 14.sp) }
                }
            }
            if (phoneUrl != null) PhonePanel(phoneUrl)
        }
    }
}

@Composable
private fun PhonePanel(url: String) {
    Row(
        Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xD91D1D27)).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QrCode(url, 128.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.width(170.dp)) {
            Text(L("📱 Telefonla kullanın", "📱 Use your phone"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(4.dp))
            Text(L("Kamerayla kodu okutun veya aynı Wi-Fi'de şu adresi açın:", "Scan the code with your camera or open this address on the same Wi-Fi:"), fontSize = 12.sp, color = Muted)
            Spacer(Modifier.height(6.dp))
            Text(url.removePrefix("http://"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = A1)
        }
    }
}

@Composable
private fun GradText(t: String) {
    Text(
        t, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = 1.5.sp,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Grad).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun Section(title: String, sub: String?, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column {
        Row(Modifier.padding(horizontal = Edge), verticalAlignment = Alignment.Bottom) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            if (sub != null) Text("   $sub", fontSize = 12.sp, color = Muted2, modifier = Modifier.padding(bottom = 2.dp))
        }
        val spec = LocalRowSpec.current
        if (spec != null) androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = CardRowPadding, content = content)
        } else LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = CardRowPadding, content = content)
    }
}

@Composable
internal fun MediaCard(title: String, thumb: String?, sub: String, progress: Float?, fav: Boolean = false, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        onClick = onClick, onLongClick = onLongClick, modifier = Modifier.width(220.dp),
        shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = Panel2),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(10.dp))),
        scale = CardDefaults.scale(focusedScale = 1.07f)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Panel2)) {
            if (thumb != null) AsyncImage(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(Modifier.align(Alignment.Center)) { Logo(40.dp) }
            if (fav) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(CircleShape).background(Color(0x99000000)).padding(5.dp)) {
                HeartGlyph(A1, true, 14.dp)
            }
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomStart).fillMaxWidth(), height = 4.dp, track = Color(0x66000000))
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, color = TextMain)
            Text(sub, fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun QuickTile(q: QuickLink, onClick: () -> Unit) {
    Card(
        onClick = onClick, modifier = Modifier.width(170.dp).height(92.dp),
        shape = CardDefaults.shape(RoundedCornerShape(12.dp)),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = Panel2),
        border = CardDefaults.border(
            border = Border(BorderStroke(1.dp, Line), shape = RoundedCornerShape(12.dp)),
            focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(12.dp))
        ),
        scale = CardDefaults.scale(focusedScale = 1.07f)
    ) {
        Row(Modifier.fillMaxSize().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Grad), contentAlignment = Alignment.Center) {
                Text(q.name.take(1).uppercase(), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(q.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Store.hostOf(q.url), fontSize = 11.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Odaklanan kart büyür; satır kenarlarında kesilmesin diye her yönde boşluk bırakılır. */
internal val Edge = 48.dp
private val CardRowPadding = PaddingValues(horizontal = Edge, vertical = 16.dp)

// ===================================================================== Yükleniyor

@Composable
fun LoadingScreen(url: String, stage: String, onCancel: () -> Unit) {
    val btn = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { btn.requestFocus() } }
    Box(Modifier.fillMaxSize().glow(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spinner(64.dp)
            Spacer(Modifier.height(28.dp))
            Text(L("Video aranıyor…", "Looking for the video…"), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(8.dp))
            Text(stage, fontSize = 16.sp, color = A1)
            Spacer(Modifier.height(6.dp))
            Text(PageScanner.hostOf(url), fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(28.dp))
            SoftButton(onClick = onCancel, modifier = Modifier.focusRequester(btn)) { Text(L("İptal", "Cancel")) }
        }
    }
}

// ===================================================================== Video sonucu

fun defaultOption(m: Media): StreamOption =
    m.options.firstOrNull { it.kind != StreamOption.Kind.PROGRESSIVE && it.height >= 99_999 }
        ?: m.options.firstOrNull { it.height in 1..1080 }
        ?: m.options.first()

@Composable
fun VideoScreen(state: AppState, media: Media, tag: Tag? = null) {
    val store = App.instance.store
    val hist = store.historyFor(media.pageUrl)
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    val fav = store.isFavorite(media.pageUrl)

    Box(Modifier.fillMaxSize().glow()) {
        if (media.thumbnail != null) {
            AsyncImage(media.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.22f)
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Bg, Color(0xCC0E0E13), Color(0x660E0E13)))))
        Row(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            Column(Modifier.weight(1.1f)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Panel)) {
                    if (media.thumbnail != null) AsyncImage(media.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Box(Modifier.align(Alignment.Center)) { Logo(64.dp) }
                    if (hist != null && hist.progress > 0) ProgressLine(hist.progress, Modifier.align(Alignment.BottomStart).fillMaxWidth(), 5.dp, track = Color(0x66000000))
                }
                Spacer(Modifier.height(16.dp))
                Text(media.title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(
                    listOfNotNull(
                        media.uploader, media.source.ifEmpty { null },
                        if (media.isLive) L("CANLI", "LIVE") else if (media.durationSec > 0) formatTime(media.durationSec * 1000) else null
                    ).joinToString("  ·  "),
                    fontSize = 14.sp, color = Muted
                )
                Spacer(Modifier.height(4.dp))
                if (media.subtitles.isNotEmpty() || media.audioOptions.size > 1) Text(
                    listOfNotNull(
                        if (media.subtitles.isNotEmpty()) L("Altyazı var", "Subtitles available") else null,
                        if (media.audioOptions.size > 1) L("${media.audioOptions.size} ses dili", "${media.audioOptions.size} audio languages") else null
                    ).joinToString("  ·  "),
                    fontSize = 13.sp, color = Muted2
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (hist != null && hist.resumable) {
                        MainButton(onClick = { state.play(media, defaultOption(media), hist.positionMs, tag) }, modifier = Modifier.focusRequester(playFocus)) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp)); Text(L(" Devam et", " Resume") + " (${formatTime(hist.positionMs)})")
                        }
                        SoftButton(onClick = { state.play(media, defaultOption(media), 0, tag) }) {
                            Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Text(L(" Baştan", " Start over"))
                        }
                    } else {
                        MainButton(onClick = { state.play(media, defaultOption(media), 0, tag) }, modifier = Modifier.focusRequester(playFocus)) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp)); Text(L(" İzle", " Watch"))
                        }
                    }
                    SoftButton(onClick = { store.toggleFavorite(media.pageUrl, media.title, media.thumbnail) }) {
                        HeartGlyph(if (fav) A1 else LocalContentColor.current, fav)
                        Text(if (fav) L(" Favoride", " In favorites") else L(" Favorilere ekle", " Add to favorites"))
                    }
                }
            }
            Column(Modifier.weight(0.9f)) {
                Text(L("Başka kalite seçin", "Choose another quality"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TextMain, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(media.options) { o ->
                        ListItem(
                            selected = false,
                            onClick = { state.play(media, o, if (hist?.resumable == true) hist.positionMs else 0, tag) },
                            headlineContent = { Text(o.label) },
                            supportingContent = {
                                Text(
                                    when {
                                        o.kind != StreamOption.Kind.PROGRESSIVE -> L("İnternet hızına göre ayarlanır (önerilen)", "Adjusts to your connection (recommended)")
                                        o.height >= 1080 -> L("Yüksek kalite · hızlı internet ister", "High quality · needs fast internet")
                                        else -> L("Sabit kalite", "Fixed quality")
                                    }, fontSize = 12.sp
                                )
                            },
                            leadingContent = { Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)) }
                        )
                    }
                }
            }
        }
    }
}

// ===================================================================== Sayfa taraması

@Composable
fun ScanScreen(state: AppState, r: ResolveResult.Scanned, tag: Tag? = null) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize().glow().padding(horizontal = 56.dp, vertical = 32.dp)) {
        val fromBrowser = r.ytdlpError == null && r.files.all { it.via == "tarayıcı" }
        Text(if (fromBrowser) L("Yakalanan videolar", "Caught videos") else L("Sayfada bulunan videolar", "Videos found on the page"), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text(
            (r.pageTitle?.let { "$it  ·  " } ?: "") +
                L("İzlemek istediğinizi seçin. Emin değilseniz en üsttekini deneyin; reklam olabilecekler sonda.", "Pick the one to watch. If unsure, try the first one; possible ads are at the end."),
            fontSize = 13.sp, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp)
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(r.files.size) { i ->
                val f = r.files[i]
                ListItem(
                    selected = false,
                    onClick = { state.push(Screen.Video(scannedMedia(r, f), tag)) },
                    headlineContent = { Text(L("Video", "Video") + " ${i + 1}" + (if (f.name.isNotBlank() && f.name.length < 60) "  ·  ${f.name}" else ""), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            (if (PageScanner.looksLikeAd(f.url)) L("⚠ Reklam olabilir · ", "⚠ Might be an ad · ") else "") + PageScanner.hostOf(f.url),
                            fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingContent = { Badge(f.ext.uppercase(), A1, Color.White) },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
    }
}

// ===================================================================== Oynatma listesi

@Composable
fun PlaylistScreen(state: AppState, r: ResolveResult.Playlist) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize().glow().padding(horizontal = 56.dp, vertical = 32.dp)) {
        Text(r.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(L("${r.entries.size} video · birini seçin", "${r.entries.size} videos · pick one"), fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(r.entries.size) { i ->
                val e = r.entries[i]
                ListItem(
                    selected = false,
                    onClick = { state.resolve(e.url) },
                    headlineContent = { Text("${i + 1}.  ${e.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
    }
}

// ===================================================================== Mesaj

@Composable
fun MessageScreen(state: AppState, title: String, text: String, url: String? = null, detail: String? = null) {
    val btn = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { btn.requestFocus() } }
    Box(Modifier.fillMaxSize().glow(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(720.dp)) {
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Spacer(Modifier.height(12.dp))
            Text(text, fontSize = 15.sp, color = Muted)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (url != null) {
                    MainButton(onClick = { state.openBrowser(url) }, modifier = Modifier.focusRequester(btn)) {
                        Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Text(L("  TV tarayıcısında aç", "  Open in TV browser"))
                    }
                    SoftButton(onClick = { state.pop() }) { Text(L("Geri", "Back")) }
                    SoftButton(onClick = { state.push(Screen.Help) }) { Text(L("Yardım", "Help")) }
                } else {
                    MainButton(onClick = { state.pop() }, modifier = Modifier.focusRequester(btn)) { Text(L("Geri", "Back")) }
                }
            }
            if (url != null) {
                Spacer(Modifier.height(16.dp))
                Text(
                    L("İpucu: telefondan da yönetebilirsiniz. Telefon sayfasında \"TV tarayıcısını telefondan yönet\" seçilince telefon ekranı fare gibi çalışır.",
                        "Tip: you can also control it from your phone. On the phone page, \"Control the TV browser\" turns the phone screen into a touchpad."),
                    fontSize = 13.sp, color = Muted
                )
            }
            if (!detail.isNullOrBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(L("Teknik ayrıntı: ", "Technical detail: ") + detail, fontSize = 11.sp, color = Muted2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ===================================================================== Ayarlar

@Composable
fun SettingsScreen(state: AppState) {
    val ctx = LocalContext.current
    val store = App.instance.store
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf("…") }
    var updating by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var resultOk by remember { mutableStateOf(true) }
    /** Silme onayı bekleyen düğme ("gecmis", "favori"); ikinci basışta silinir. */
    var confirm by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val phoneUrl = remember { PhoneServer.phoneUrl() }
    fun toast(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_SHORT).show()
    LaunchedEffect(confirm) { if (confirm != null) { kotlinx.coroutines.delay(5000); confirm = null } }

    val setList = rememberLazyListState()
    LaunchedEffect(Unit) {
        // İlk düğmeye odaklanınca liste kaymasın: başlık görünür kalsın
        var focused = false
        repeat(8) { if (!focused) { kotlinx.coroutines.delay(40); if (runCatching { first.requestFocus() }.isSuccess) { focused = true; kotlinx.coroutines.delay(30); setList.scrollToItem(0) } } }
        version = withContext(Dispatchers.IO) {
            App.instance.ytdlpReady.await()?.let { L("hazır değil", "not ready") }
                ?: (YoutubeDL.getInstance().version(ctx) ?: "?")
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().glow(),
        state = setList,
        contentPadding = PaddingValues(horizontal = 56.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(36.dp); Spacer(Modifier.width(12.dp))
                Text(L("Ayarlar", "Settings"), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Text("   Video Yakala ${BuildConfig.VERSION_NAME}", fontSize = 13.sp, color = Muted2)
            }
        }
        item {
            SettingsCard(L("Yardım", "Help")) {
                Text(L("Uygulamayı nasıl kullanacağınızı, kumanda tuşlarını ve sorun olursa ne yapacağınızı anlatır.",
                    "Explains how to use the app, the remote keys and what to do if something goes wrong."), fontSize = 14.sp, color = Muted)
                Spacer(Modifier.height(12.dp))
                MainButton(
                    onClick = { state.push(Screen.Help) },
                    modifier = Modifier.focusRequester(first).onFocusChanged { if (it.hasFocus) scope.launch { kotlinx.coroutines.delay(180); setList.animateScrollToItem(0) } }
                ) { Text(L("Yardımı aç", "Open help")) }
            }
        }
        item {
            SettingsCard(L("Telefonla kullanma", "Using your phone")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (phoneUrl != null) { QrCode(phoneUrl, 120.dp); Spacer(Modifier.width(18.dp)) }
                    Column {
                        Text(
                            if (phoneUrl != null) L("Telefon kamerasıyla kodu okutun veya aynı Wi-Fi'deki telefonda $phoneUrl adresini açın.",
                                "Scan the code with your phone camera, or open $phoneUrl on a phone on the same Wi-Fi.")
                            else L("TV internete bağlı değil. Wi-Fi bağlantısını kontrol edin.", "The TV is not connected. Check the Wi-Fi connection."),
                            fontSize = 14.sp, color = TextMain
                        )
                        Text(L("Telefondan: link gönderme, telefondaki video ve fotoğraflar, kumanda, favoriler ve geçmiş.",
                            "From your phone: send links, your own videos and photos, remote control, favorites and history."), fontSize = 13.sp, color = Muted)
                        Text(L("İpucu: sayfayı Safari'de \"Ana Ekrana Ekle\" ile uygulama gibi kullanabilirsiniz.",
                            "Tip: use \"Add to Home Screen\" in your phone browser to use the page like an app."), fontSize = 13.sp, color = Muted)
                    }
                }
            }
        }
        item {
            SettingsCard(L("Film ve dizi kataloğu", "Movie and series catalog")) {
                Text((if (Keys.catalog.isNotBlank()) L("✓ Film ve dizi kataloğu açık", "✓ Movie and series catalog is on") else L("Katalog bu sürümde kapalı", "The catalog is off in this build")) + "   ·   " +
                    (if (Keys.subs.isNotBlank()) L("✓ Ek altyazı kaynağı (SubDL) ekli", "✓ Extra subtitle source (SubDL) added") else L("Altyazı: OpenSubtitles", "Subtitles: OpenSubtitles")), fontSize = 14.sp, color = TextMain)
                Text(L("Anahtarlar ücretsizdir ve telefon sayfasındaki \"Hızlı erişim\" sekmesinden eklenir.", "Keys are free and are added in the \"Quick access\" tab of the phone page."), fontSize = 13.sp, color = Muted)
                Spacer(Modifier.height(12.dp))
                SoftButton(onClick = { Keys.autoSubs = !Keys.autoSubs }) {
                    Text(L("Altyazıyı kendiliğinden ara: ", "Find subtitles automatically: ") + if (Keys.autoSubs) L("Açık", "On") else L("Kapalı", "Off"), fontSize = 14.sp)
                }
            }
        }
        item {
            SettingsCard(L("Video çözücü", "Video finder")) {
                Text(L("Sitelerdeki videoları bulan bileşen (yt-dlp, sürüm $version). Siteler sık değiştiği için haftada bir kendiliğinden güncellenir.",
                    "The component that finds videos on websites (yt-dlp, version $version). Sites change often, so it updates itself once a week."), fontSize = 14.sp, color = Muted)
                Text(L("Bir video açılmıyorsa önce burayı güncelleyin.", "If a video won't open, update this first."), fontSize = 13.sp, color = Muted2)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    SoftButton(
                        enabled = !updating,
                        onClick = {
                            updating = true; result = null
                            scope.launch {
                                val r = withContext(Dispatchers.IO) { YtdlpUpdate.run() }
                                resultOk = r != null
                                result = when (r) {
                                    true -> L("Güncellendi.", "Updated.")
                                    false -> L("Zaten en güncel.", "Already up to date.")
                                    null -> L("Güncellenemedi. İnternet bağlantısını kontrol edin.", "Update failed. Check the internet connection.")
                                }
                                version = withContext(Dispatchers.IO) { runCatching { YoutubeDL.getInstance().version(ctx) }.getOrNull() ?: version }
                                updating = false
                            }
                        }
                    ) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Text(L("  Şimdi güncelle", "  Update now"))
                    }
                    if (updating) { Spinner(28.dp); Text(L("Güncelleniyor…", "Updating…"), color = A1) }
                    result?.let { Text(it, color = if (resultOk) Good else Bad) }
                }
            }
        }
        item {
            SettingsCard(L("Kayıtlarım", "My data")) {
                Text(L("${store.favorites.size} favori · ${store.history.size} izlenen video · ${store.quick.size} hızlı erişim sitesi",
                    "${store.favorites.size} favorites · ${store.history.size} watched videos · ${store.quick.size} quick access sites"), fontSize = 14.sp, color = Muted)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    SoftButton(onClick = {
                        if (confirm == "gecmis") { store.clearHistory(); confirm = null; toast(L("İzleme geçmişi silindi", "Watch history cleared")) } else confirm = "gecmis"
                    }) { Text(if (confirm == "gecmis") L("Emin misiniz? Tekrar basın", "Sure? Press again") else L("Geçmişi sil", "Clear history")) }
                    SoftButton(onClick = {
                        if (confirm == "favori") { store.clearFavorites(); confirm = null; toast(L("Favoriler silindi", "Favorites cleared")) } else confirm = "favori"
                    }) { Text(if (confirm == "favori") L("Emin misiniz? Tekrar basın", "Sure? Press again") else L("Favorileri sil", "Clear favorites")) }
                    SoftButton(onClick = { store.resetQuick(); toast(L("Hızlı erişim ilk haline döndü", "Quick access reset")) }) { Text(L("Hızlı erişimi sıfırla", "Reset quick access")) }
                }
            }
        }
        item {
            SettingsCard(L("Hakkında", "About")) {
                Text(L("Video Yakala — web sitelerindeki videoları ağır ve reklamlı oynatıcılar yerine TV'de hafif bir oynatıcıda açar.",
                    "Video Yakala opens videos from websites in a light TV player instead of heavy, ad-filled site players."), fontSize = 14.sp, color = TextMain)
                Text(L("Açık kaynaklı ve ücretsizdir (GPL-3.0). Uygulama hiçbir video barındırmaz; yalnızca izleme hakkınız olan içerikleri açın.",
                    "Free and open source (GPL-3.0). The app hosts no videos; only open content you have the right to watch."), fontSize = 13.sp, color = Muted)
                if (PROJECT_URL.isNotEmpty()) Text(L("Kaynak kod ve sorun bildirme: ", "Source code and bug reports: ") + PROJECT_URL.removePrefix("https://"), fontSize = 13.sp, color = A1)
                Text(L("Film ve dizi bilgileri, afişler ve Türkçe çeviriler Trakt'tan (trakt.tv), altyazılar OpenSubtitles'tan (isteğe bağlı SubDL), ücretsiz klasikler Internet Archive'dan gelir. Bu uygulama Trakt'ı kullanır ancak Trakt tarafından onaylanmamış veya sertifikalanmamıştır. IMDb puanları: Information courtesy of IMDb (imdb.com). Used with permission.",
                    "Movie and series data, posters and translations: Trakt (trakt.tv). Subtitles: OpenSubtitles (optionally SubDL). Free classics: Internet Archive. This app uses Trakt but is not endorsed or certified by Trakt. Ratings: Information courtesy of IMDb (imdb.com). Used with permission."), fontSize = 12.sp, color = Muted2)
                Text(L("Rehberdeki film görselleri: Big Buck Bunny, Sintel, Tears of Steel, Cosmos Laundromat, Spring © Blender Foundation (CC BY); The Kid, Sherlock Jr. (kamu malı). Wikimedia Commons.",
                    "Film pictures in the guide: Big Buck Bunny, Sintel, Tears of Steel, Cosmos Laundromat, Spring © Blender Foundation (CC BY); The Kid, Sherlock Jr. (public domain). Wikimedia Commons."), fontSize = 12.sp, color = Muted2)
                Text(L("Kullanılan açık kaynak bileşenler: yt-dlp, youtubedl-android, Media3 ExoPlayer, Cronet, Coil, jsoup, ZXing.",
                    "Open source components: yt-dlp, youtubedl-android, Media3 ExoPlayer, Cronet, Coil, jsoup, ZXing."), fontSize = 12.sp, color = Muted2)
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(14.dp)).padding(20.dp)) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextMain, modifier = Modifier.padding(bottom = 6.dp))
        content()
    }
}
