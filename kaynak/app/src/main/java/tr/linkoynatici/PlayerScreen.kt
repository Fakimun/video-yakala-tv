@file:OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tr.linkoynatici

import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class Menu { NONE, QUALITY, AUDIO, SUBTITLE, SPEED }

/** Menüdeki bir satır. */
private data class MenuRow(val label: String, val selected: Boolean, val header: Boolean = false, val action: () -> Unit = {})

@Composable
fun PlayerScreen(media: Media, startOption: StreamOption, resumeMs: Long, onRefresh: (() -> Unit)? = null, onBrowser: (() -> Unit)? = null, tag: Tag? = null, onNext: ((Tag) -> Unit)? = null, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val store = App.instance.store
    val lib = App.instance.library

    // İnternetten bulunan altyazı: dosyası, zaman kaydırması ve arama sonuçları
    var ext by remember { mutableStateOf(lib.subtitleFor(media.pageUrl)) }
    var shift by remember { mutableLongStateOf(0L) }
    /** Eklenen altyazı, kaynak yeniden yüklenince seçilsin. */
    var selectExt by remember { mutableStateOf(ext != null) }
    var subHits by remember { mutableStateOf<List<SubtitleHit>?>(null) }
    var subBusy by remember { mutableStateOf(false) }
    /** Dizide sıradaki yayınlanmış bölüm. */
    var next by remember { mutableStateOf<Tag?>(null) }
    var ended by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    var option by remember { mutableStateOf(startOption) }
    var audio by remember { mutableStateOf(media.audioOptions.firstOrNull()) }
    var controls by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(Menu.NONE) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorDetail by remember { mutableStateOf<String?>(null) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    // Açılamayan kaynaklar: hiç oynamadan hata verirse sıradaki kaynağa kendiliğinden geçilir
    val tried = remember { mutableSetOf(startOption) }
    var everPlayed by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var speed by remember { mutableStateOf(1f) }
    var hint by remember {
        mutableStateOf(
            when {
                resumeMs > 0 -> L("${formatTime(resumeMs)} noktasından devam ediliyor · baştan için ⟲", "Resuming at ${formatTime(resumeMs)} · ⟲ to start over")
                store.firstTime("oynatici") -> L("Kumanda: ◀ ▶ 10 sn sarar · OK düğmeleri gösterir · Geri kapatır", "Remote: ◀ ▶ skip 10 s · OK shows buttons · Back closes")
                else -> null
            }
        )
    }
    var seekFlash by remember { mutableStateOf<String?>(null) }
    var lastInput by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var firstLoad by remember { mutableStateOf(true) }
    val pendingSeek = remember { mutableLongStateOf(-1L) }
    val reloadKey = remember { mutableIntStateOf(0) }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }

    val player = remember {
        ExoPlayer.Builder(ctx)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build().apply {
                // Altyazılar başta kapalı; ses için Türkçe tercih
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setPreferredAudioLanguage("tr")
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
    }

    fun saveProgress() {
        if (media.isLive) return
        val d = player.duration.takeIf { it > 0 } ?: (media.durationSec * 1000)
        val p = player.currentPosition
        if (p > 3000) store.updateHistory(media.pageUrl, media.title, media.thumbnail, p, d, option.label, Saved.toJson(media, option))
    }

    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; if (isPlaying) everPlayed = true }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                ended = state == Player.STATE_ENDED
                if (ended) { controls = true; saveProgress() }
            }
            override fun onPlayerError(e: PlaybackException) {
                val next = if (everPlayed) null else media.options.firstOrNull { it !in tried }
                if (next != null) {
                    tried += next
                    hint = L("${option.label} açılamadı, ${next.label} deneniyor…", "${option.label} failed, trying ${next.label}…")
                    if (resumeMs > 0) pendingSeek.longValue = resumeMs
                    option = next
                    return
                }
                // Saklanan akışın süresi dolmuş olabilir: sayfayı yeniden çözüp kaldığı yerden aç
                if (!everPlayed && onRefresh != null) { onRefresh(); return }
                error = decoderMessage(e, media.pageUrl.startsWith(PhoneFiles.SCHEME))
                    ?: L("Bu video oynatılamadı. Site videoyu vermiyor ya da bağlantı kesildi.", "This video could not be played. The site refused it or the connection dropped.")
                errorDetail = (e.cause?.message ?: e.errorCodeName).take(160)
                NowPlaying.error = error
                controls = true
            }
            override fun onTracksChanged(t: Tracks) { tracks = t; if (selectExt && pickExternal(t, player)) selectExt = false }
        }
        player.addListener(l)
        onDispose {
            saveProgress()
            player.removeListener(l)
            player.release()
        }
    }

    // Kaynak yükleme (kalite veya ses dili değişince konumu koruyarak yeniden yüklenir)
    LaunchedEffect(option, audio, reloadKey.intValue, ext, shift) {
        val extTrack = ext?.let { f ->
            val lang = f.name.substringBefore('-')
            runCatching { withContext(Dispatchers.IO) { Subtitles.shifted(f, shift) } }.getOrNull()
                ?.let { SubtitleTrack(lang, EXT_LABEL + Resolver.langName(lang), Uri.fromFile(it).toString(), f.extension, false) }
        }
        if (ext != null) selectExt = true
        error = null; errorDetail = null
        NowPlaying.error = null
        val start = when {
            firstLoad -> resumeMs
            pendingSeek.longValue >= 0 -> pendingSeek.longValue
            else -> player.currentPosition
        }
        firstLoad = false
        pendingSeek.longValue = -1
        player.setMediaSource(buildSource(ctx, option, if (option.audioUrl != null) audio else null, media.subtitles + listOfNotNull(extTrack)), start)
        player.prepare()
        player.playWhenReady = true
    }

    // Dizide sıradaki bölüm (yayınlanmışsa)
    LaunchedEffect(Unit) {
        if (tag?.isEpisode == true && onNext != null) next = withContext(Dispatchers.IO) {
            runCatching {
                val d = Catalog.detail("tv", tag.title.id)
                Catalog.nextEpisode(d, listOf(tag.season to tag.episode))?.let { (a, b) -> tag.copy(season = a, episode = b, episodeName = "") }
            }.getOrNull()
        }
    }

    fun useSubtitle(h: SubtitleHit, auto: Boolean) {
        if (subBusy) return
        subBusy = true
        scope.launch {
            try {
                val f = withContext(Dispatchers.IO) { Subtitles.download(h, tag?.episode ?: 0) }
                // Saklı akış geçmişten silinmiş olsa da altyazı bu sayfayla birlikte hatırlanır
                shift = 0; lib.setSubtitle(media.pageUrl, f); ext = f
                hint = L("${Resolver.langName(h.language)} altyazı eklendi · değiştirmek için Altyazı menüsü", "${Resolver.langName(h.language)} subtitles added · change them in the Subtitles menu")
            } catch (e: Subtitles.SubError) { hint = e.message } catch (e: java.io.IOException) { hint = L("Altyazı kaydedilemedi.", "Could not save the subtitles.") }
            subBusy = false
            if (!auto) menu = Menu.NONE
        }
    }

    fun searchSubtitles(auto: Boolean) {
        if (subBusy) return
        if (!Subtitles.canSearch(tag)) { if (!auto) hint = L("Bu video katalogdan açılmadığı için altyazı aranamıyor. Filmi Ana sayfa'dan bulup oradan açın.", "Subtitles can only be searched for videos opened from the catalog. Find the title on Home and open it from there."); return }
        subBusy = true
        scope.launch {
            var hits: List<SubtitleHit> = emptyList()
            try { hits = withContext(Dispatchers.IO) { Subtitles.search(tag, media.title) }; if (hits.isEmpty() && !auto) hint = L("Bu video için altyazı bulunamadı.", "No subtitles found for this video.") }
            catch (e: Subtitles.SubError) { hint = e.message }
            subBusy = false
            if (!auto) subHits = hits
            // Kendiliğinden aramada yalnızca uygulamanın dilindeki altyazı eklenir
            else hits.firstOrNull { it.language == Lang.code }?.let { useSubtitle(it, true) }
        }
    }

    // Altyazısı olmayan yabancı film/dizide altyazı kendiliğinden aranır
    LaunchedEffect(everPlayed) {
        if (!everPlayed || tag == null || ext != null || !Keys.autoSubs || !Subtitles.canSearch(tag) || lib.subtitleOff(media.pageUrl) || tag.language == Lang.code) return@LaunchedEffect
        delay(2500)
        fun mine(l: String?) = l != null && Locale.forLanguageTag(l).language == Lang.code
        val has = tracks.groups.any { g -> (g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { mine(g.getTrackFormat(it).language) }) ||
            (g.type == C.TRACK_TYPE_AUDIO && (0 until g.length).any { g.isTrackSelected(it) && mine(g.getTrackFormat(it).language) }) }
        if (!has && media.subtitles.none { mine(it.language) }) searchSubtitles(true)
    }

    // Konum takibi + düzenli kayıt + otomatik gizleme
    LaunchedEffect(Unit) {
        var tick = 0
        var marked = false
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            buffered = player.bufferedPosition
            if (++tick % 20 == 0) {
                saveProgress()
                // Sonuna gelinen film/bölüm kendiliğinden "izlendi" olur (çok kısa videolar fragman sayılır)
                if (tag != null && !marked && duration > 240_000 && position >= duration * 0.9) { marked = true; if (!lib.isWatched(tag)) lib.setWatched(tag, true) }
            }
            // Küçük resmi olmayan videoya oynarken bir kare kapak olarak alınır
            if (tick == 60 || tick == 240) if (playing && !media.isLive) playerView?.videoSurfaceView?.let { v -> (v as? android.view.SurfaceView)?.let { Thumbs.grab(it, media.pageUrl) } }
            if (controls && menu == Menu.NONE && playing && System.currentTimeMillis() - lastInput > 6000) controls = false
            delay(250)
        }
    }
    LaunchedEffect(hint) { if (hint != null) { delay(6000); hint = null } }
    LaunchedEffect(seekFlash) { if (seekFlash != null) { delay(900); seekFlash = null } }
    LaunchedEffect(controls, menu, subHits) {
        // Kontroller/menü görünür olana kadar birkaç kare bekleyip odağı doğru yere ver
        val target = when {
            menu != Menu.NONE -> menuFocus
            controls -> playFocus
            else -> rootFocus
        }
        repeat(10) {
            delay(40)
            if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }

    fun seekBy(ms: Long) {
        if (media.isLive && duration <= 0) return
        val target = (player.currentPosition + ms).coerceIn(0, if (duration > 0) duration - 1000 else Long.MAX_VALUE)
        player.seekTo(target)
        position = target
        seekFlash = (if (ms > 0) "+" else "−") + "${kotlin.math.abs(ms) / 1000} " + L("sn", "s")
    }

    fun toggleFav() {
        val on = store.toggleFavorite(media.pageUrl, media.title, media.thumbnail)
        seekFlash = if (on) L("♥ Favorilere eklendi", "♥ Added to favorites") else L("Favorilerden çıkarıldı", "Removed from favorites")
    }

    // Telefondaki kumanda bu oynatıcıyı yönetebilsin
    DisposableEffect(Unit) {
        NowPlaying.player = player
        NowPlaying.media = media
        NowPlaying.error = null
        NowPlaying.handler = { cmd, v ->
            lastInput = System.currentTimeMillis()
            when (cmd) {
                "toggle" -> { if (player.playWhenReady) player.pause() else player.play(); controls = true; true }
                "seek" -> { seekBy((v * 1000).toLong()); true }
                "seekTo" -> { player.seekTo((v * 1000).toLong().coerceAtLeast(0)); controls = true; true }
                "skip" -> { seekBy(85_000); true }
                "restart" -> { player.seekTo(0); hint = null; true }
                "speed" -> {
                    speed = v.toFloat().coerceIn(0.25f, 3f); player.playbackParameters = PlaybackParameters(speed)
                    seekFlash = if (speed == 1f) L("Normal hız", "Normal speed") else "${speed}x"; true
                }
                "fav" -> { toggleFav(); true }
                "stop" -> { onExit(); true }
                else -> false
            }
        }
        onDispose {
            if (NowPlaying.player === player) { NowPlaying.player = null; NowPlaying.media = null; NowPlaying.handler = null; NowPlaying.option = null }
        }
    }
    LaunchedEffect(option) { NowPlaying.option = option }

    fun back() {
        when {
            menu != Menu.NONE && subHits != null -> subHits = null
            menu != Menu.NONE -> menu = Menu.NONE
            controls && error == null -> controls = false
            else -> onExit()
        }
    }
    BackHandler { back() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                lastInput = System.currentTimeMillis()
                // Bir düğme odaktayken Geri'yi odak sistemi yutuyor (fazladan basmak gerekiyordu); burada ele alınır
                if (ev.key == Key.Back && (menu != Menu.NONE || controls || error != null)) { back(); return@onPreviewKeyEvent true }
                // Medya tuşları her zaman
                when (ev.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        if (player.playWhenReady) player.pause() else player.play(); controls = true; return@onPreviewKeyEvent true
                    }
                    Key.MediaFastForward -> { seekBy(30_000); return@onPreviewKeyEvent true }
                    Key.MediaRewind -> { seekBy(-30_000); return@onPreviewKeyEvent true }
                    Key.MediaNext -> { seekBy(85_000); return@onPreviewKeyEvent true }
                    else -> {}
                }
                if (!controls && menu == Menu.NONE) {
                    when (ev.key) {
                        Key.DirectionLeft -> { seekBy(-10_000); true }
                        Key.DirectionRight -> { seekBy(10_000); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionUp, Key.DirectionDown -> { controls = true; true }
                        else -> false
                    }
                } else false
            }
    ) {
        AndroidView(
            factory = { c ->
                PlayerView(c).also { playerView = it }.apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    isFocusable = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (buffering && error == null) Box(Modifier.align(Alignment.Center)) { Spinner() }

        seekFlash?.let {
            Text(
                it, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(Color(0x99000000))
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            )
        }

        hint?.let {
            Text(
                it, fontSize = 14.sp, color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0xB3000000)).padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        // ------------------------------------------------------------------ kontroller
        AnimatedVisibility(visible = controls || error != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))))
                Column(Modifier.padding(start = 48.dp, top = 28.dp, end = 48.dp)) {
                    Text(media.title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(media.uploader, media.source.ifEmpty { null }, option.label, if (media.isLive) L("CANLI", "LIVE") else null).joinToString("  ·  "),
                        fontSize = 13.sp, color = Color(0xCCFFFFFF)
                    )
                }

                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(220.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))))

                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 48.dp, vertical = 28.dp)) {
                    error?.let {
                        Text(it, color = Color(0xFFFF9B9B), fontSize = 15.sp, modifier = Modifier.padding(bottom = 4.dp))
                        errorDetail?.let { d -> Text(d, color = Color(0x99FFFFFF), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        Spacer(Modifier.height(10.dp))
                    }
                    // Sarma çubuğu: odaktayken sağ/sol ile 10 sn sarar
                    var barFocused by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(position), color = Color.White, fontSize = 13.sp, modifier = Modifier.width(72.dp))
                        Box(
                            Modifier.weight(1f).height(24.dp)
                                .onFocusChanged { barFocused = it.isFocused }
                                .onKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) { seekBy(-10_000); true }
                                    else if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) { seekBy(10_000); true }
                                    else false
                                }
                                .focusable(),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            val p = if (duration > 0) position.toFloat() / duration else 0f
                            val b = if (duration > 0) buffered.toFloat() / duration else 0f
                            ProgressLine(b, Modifier.fillMaxWidth(), height = if (barFocused) 8.dp else 4.dp, color = Color(0x55FFFFFF))
                            ProgressLine(p, Modifier.fillMaxWidth(), height = if (barFocused) 8.dp else 4.dp,
                                color = if (barFocused) Color.White else null, track = Color.Transparent)
                        }
                        Text(
                            if (media.isLive && duration <= 0) L("CANLI", "LIVE") else formatTime(duration),
                            color = Color.White, fontSize = 13.sp, modifier = Modifier.width(72.dp).padding(start = 12.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CtlButton(onClick = { player.seekTo(0); hint = null }) {
                            Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                        }
                        CtlButton(onClick = { seekBy(-10_000) }) {
                            Icon(Icons.Default.KeyboardArrowLeft, null, Modifier.size(20.dp)); Text("10", fontSize = 14.sp)
                        }
                        CtlButton(modifier = Modifier.focusRequester(playFocus), onClick = {
                            if (error != null) { reloadKey.intValue++; } else if (player.playWhenReady) player.pause() else player.play()
                        }) {
                            if (playing) PauseGlyph(androidx.tv.material3.LocalContentColor.current)
                            else Icon(Icons.Default.PlayArrow, null, Modifier.size(22.dp))
                            Text(if (error != null) L(" Tekrar dene", " Try again") else if (playing) L(" Duraklat", " Pause") else L(" Oynat", " Play"), fontSize = 14.sp)
                        }
                        CtlButton(onClick = { seekBy(10_000) }) {
                            Text("10", fontSize = 14.sp); Icon(Icons.Default.KeyboardArrowRight, null, Modifier.size(20.dp))
                        }
                        if (error != null && onBrowser != null) CtlButton(onClick = onBrowser) { Text(L("Tarayıcıda aç", "Open in browser"), fontSize = 14.sp) }
                        else if (next != null && duration > 0 && (ended || position >= duration * 0.85)) CtlButton(onClick = { lib.setWatched(tag!!, true); onNext?.invoke(next!!) }) {
                            Text(L("Sıradaki bölüm: ", "Next episode: ") + "${next!!.season}×${next!!.episode} ⏭", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        else if (!media.isLive) CtlButton(onClick = { seekBy(85_000) }) { Text(L("Jenerik atla ⏭", "Skip intro ⏭"), fontSize = 14.sp) }
                        Spacer(Modifier.weight(1f))
                        CtlButton(onClick = { menu = Menu.QUALITY }) { Text(L("Kalite", "Quality"), fontSize = 14.sp) }
                        CtlButton(onClick = { menu = Menu.AUDIO }) { Text(L("Ses", "Audio"), fontSize = 14.sp) }
                        CtlButton(onClick = { subHits = null; menu = Menu.SUBTITLE }) { Text(L("Altyazı", "Subtitles"), fontSize = 14.sp) }
                        CtlButton(onClick = { menu = Menu.SPEED }) { Text(if (speed == 1f) L("Hız", "Speed") else "${speed}x", fontSize = 14.sp) }
                        val fav = store.isFavorite(media.pageUrl)
                        CtlButton(onClick = { toggleFav() }) { HeartGlyph(if (fav) A1 else androidx.tv.material3.LocalContentColor.current, fav, 18.dp) }
                    }
                }
            }
        }

        // ------------------------------------------------------------------ yan menü
        if (menu != Menu.NONE) {
            val rows: List<MenuRow> = when (menu) {
                Menu.QUALITY -> qualityRows(media, option, tracks, player) { o -> option = o; menu = Menu.NONE }
                Menu.AUDIO -> audioRows(media, option, audio, tracks, player) { a -> audio = a; menu = Menu.NONE }
                Menu.SUBTITLE -> subHits?.let { hits ->
                    // Arama sonuçları
                    listOf(MenuRow(L("‹ Geri", "‹ Back"), false) { subHits = null }) + hits.take(40).map { h -> MenuRow(h.label, false) { useSubtitle(h, false) } }
                } ?: buildList {
                    addAll(subtitleRows(tracks, player, onOff = { lib.setSubtitle(media.pageUrl, null) }) { menu = Menu.NONE })
                    if (ext != null && Subtitles.canShift(ext!!)) {
                        add(MenuRow(L("Eklenen altyazının zamanı", "Added subtitle timing") + if (shift != 0L) " (${if (shift > 0) "+" else "−"}${kotlin.math.abs(shift) / 1000.0} " + L("sn)", "s)") else "", false, header = true))
                        add(MenuRow(L("Yazı erken çıkıyor: 0,5 sn geciktir", "Text is early: delay 0.5 s"), false) { shift += 500 })
                        add(MenuRow(L("Yazı geç çıkıyor: 0,5 sn öne al", "Text is late: move 0.5 s earlier"), false) { shift -= 500 })
                    }
                    add(MenuRow(L("İnternetten", "From the internet"), false, header = true))
                    add(MenuRow(if (subBusy) L("Aranıyor…", "Searching…") else L("Altyazı ara", "Search subtitles"), false) { searchSubtitles(false) })
                }
                Menu.SPEED -> listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).map { s ->
                    MenuRow(if (s == 1f) L("Normal", "Normal") else "${s}x", speed == s) {
                        speed = s; player.playbackParameters = PlaybackParameters(s); menu = Menu.NONE
                    }
                }
                Menu.NONE -> emptyList()
            }
            val title = when (menu) {
                Menu.QUALITY -> L("Kalite", "Quality"); Menu.AUDIO -> L("Ses / dil", "Audio / language"); Menu.SUBTITLE -> L("Altyazı", "Subtitles"); Menu.SPEED -> L("Oynatma hızı", "Playback speed"); else -> ""
            }
            Box(Modifier.fillMaxSize().background(Color(0x66000000)))
            Column(
                // Menü açıkken odak arkadaki düğmelere kaçmasın
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(380.dp).focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().background(Color(0xF216161E))
                    .padding(vertical = 28.dp, horizontal = 18.dp)
            ) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(start = 12.dp, bottom = 12.dp))
                if (rows.none { !it.header }) {
                    Text(L("Bu video için seçenek yok.", "No options for this video."), color = Muted, modifier = Modifier.padding(12.dp))
                }
                val firstSelectable = rows.indexOfFirst { !it.header && it.selected }.let { if (it < 0) rows.indexOfFirst { r -> !r.header } else it }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(rows.size) { i ->
                        val r = rows[i]
                        if (r.header) {
                            Text(r.label, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp))
                        } else {
                            ListItem(
                                selected = r.selected,
                                onClick = r.action,
                                headlineContent = { Text(r.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingContent = { if (r.selected) Icon(Icons.Default.Check, null, Modifier.size(18.dp)) },
                                modifier = if (i == firstSelectable) Modifier.focusRequester(menuFocus) else Modifier
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CtlButton(modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 9.dp),
        shape = ButtonDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ButtonDefaults.scale(focusedScale = 1.08f),
        colors = ButtonDefaults.colors(
            containerColor = Color(0x26FFFFFF), contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Color(0xFF111111)
        ),
        content = content
    )
}

// ------------------------------------------------------------------ menü içerikleri

private fun qualityRows(media: Media, current: StreamOption, tracks: Tracks, player: ExoPlayer, pick: (StreamOption) -> Unit): List<MenuRow> {
    val rows = mutableListOf<MenuRow>()
    // HLS/DASH içindeki kaliteler (oynatıcı içinden seçilir)
    val videoGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
    val inStream = videoGroups.sumOf { it.length } > 1
    if (inStream) {
        val overridden = player.trackSelectionParameters.overrides.keys.any { k -> videoGroups.any { it.mediaTrackGroup == k } }
        rows += MenuRow(L("Kalite", "Quality"), false, header = true)
        rows += MenuRow(L("Otomatik (önerilen)", "Auto (recommended)"), !overridden) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
        }
        val entries = videoGroups.flatMap { g -> (0 until g.length).map { i -> Triple(g, i, g.getTrackFormat(i)) } }
            .filter { it.first.isTrackSupported(it.second) }
            .sortedByDescending { it.third.height }
        entries.forEach { (g, i, f) ->
            val selected = overridden && g.isTrackSelected(i)
            rows += MenuRow(videoLabel(f), selected) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
            }
        }
    }
    if (media.options.size > 1 || !inStream) {
        if (inStream) rows += MenuRow(L("Kaynak", "Source"), false, header = true)
        media.options.forEach { o -> rows += MenuRow(o.label, o == current) { if (o != current) pick(o) } }
    }
    return rows
}

private fun audioRows(media: Media, current: StreamOption, audio: AudioOption?, tracks: Tracks, player: ExoPlayer, pick: (AudioOption) -> Unit): List<MenuRow> {
    val rows = mutableListOf<MenuRow>()
    if (current.audioUrl != null && media.audioOptions.size > 1) {
        rows += MenuRow(L("Dil", "Language"), false, header = true)
        media.audioOptions.forEach { a -> rows += MenuRow(a.label, a == audio) { if (a != audio) pick(a) } }
    }
    val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    val all = groups.flatMap { g -> (0 until g.length).map { i -> Triple(g, i, g.getTrackFormat(i)) } }
    if (all.size > 1) {
        rows += MenuRow(L("Ses parçaları", "Audio tracks"), false, header = true)
        all.forEachIndexed { n, (g, i, f) ->
            rows += MenuRow(audioLabel(f, n), g.isTrackSelected(i)) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
            }
        }
    } else if (rows.isEmpty() && all.size == 1) {
        rows += MenuRow(audioLabel(all[0].third, 0), true)
    }
    return rows
}

private fun subtitleRows(tracks: Tracks, player: ExoPlayer, onOff: () -> Unit, close: () -> Unit): List<MenuRow> {
    val params = player.trackSelectionParameters
    val disabled = params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    val rows = mutableListOf(
        MenuRow(L("Kapalı", "Off"), disabled) {
            player.trackSelectionParameters = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build(); onOff(); close()
        }
    )
    tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { g ->
        for (i in 0 until g.length) {
            val f = g.getTrackFormat(i)
            // "Nederlands Nederlands" gibi tekrar eden etiketleri sadeleştir
            val lbl = f.label?.split(' ')?.let { w -> if (w.size % 2 == 0 && w.take(w.size / 2) == w.drop(w.size / 2)) w.take(w.size / 2).joinToString(" ") else f.label }
            rows += MenuRow(lbl ?: f.language?.let { Resolver.langName(it) } ?: (L("Altyazı", "Subtitle") + " ${rows.size}"), !disabled && g.isTrackSelected(i)) {
                player.trackSelectionParameters = params.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                    .build()
                close()
            }
        }
    }
    return rows
}

/** İnternetten eklenen altyazının menüdeki adı bununla başlar; parça listesinde de buradan tanınır. */
private val EXT_LABEL get() = L("Eklenen: ", "Added: ")

/** Eklenen altyazıyı parça listesinde bulup açar. */
private fun pickExternal(t: Tracks, player: ExoPlayer): Boolean {
    t.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { g ->
        for (i in 0 until g.length) if (g.getTrackFormat(i).label?.startsWith(EXT_LABEL) == true) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
            return true
        }
    }
    return false
}

private fun videoLabel(f: Format): String {
    val h = if (f.height > 0) "${f.height}p" else "?"
    val fps = if (f.frameRate >= 48) " ${f.frameRate.toInt()}fps" else ""
    val kbps = if (f.bitrate > 0) "  ·  ${f.bitrate / 1000} kbps" else ""
    return h + fps + kbps
}

private fun audioLabel(f: Format, n: Int): String {
    val generic = f.label.isNullOrBlank() || f.label.equals("default", true)
    val name = if (!generic) f.label!! else f.language?.takeIf { it != "und" }?.let { Resolver.langName(it) } ?: (L("Ses", "Audio") + " ${n + 1}")
    val ch = when (f.channelCount) { 1 -> " · Mono"; 2 -> " · Stereo"; 6 -> " · 5.1"; 8 -> " · 7.1"; else -> "" }
    val kbps = if (f.bitrate > 0) " · ${f.bitrate / 1000} kbps" else ""
    return name + ch + kbps
}

// ------------------------------------------------------------------ kaynak oluşturma

private fun sourceFactory(ctx: Context, url: String, hdr: Map<String, String>, chunk: Long): DefaultMediaSourceFactory {
    val headers = Net.withBrowserCookies(url, hdr.filterKeys { !it.equals("User-Agent", true) })
    val ua = hdr.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: PageScanner.UA
    // Chrome ağ motoru (Cronet): video sunucusu isteği TV tarayıcısınınki gibi görür
    val http = Net.dataSourceFactory(ua, headers)
    // Parça parça istenmesi gereken sunucular için (YouTube) Range isteklerini böl
    val upstream: androidx.media3.datasource.DataSource.Factory =
        if (chunk > 0) ChunkedDataSource.Factory(http, chunk) else http
    return DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, upstream))
}

fun buildSource(ctx: Context, opt: StreamOption, audio: AudioOption?, subs: List<SubtitleTrack>): MediaSource {
    val factory = sourceFactory(ctx, opt.videoUrl, opt.headers, if (opt.kind == StreamOption.Kind.PROGRESSIVE) opt.chunkSize else 0)

    val subConfigs = subs.map { s ->
        MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.url))
            .setMimeType(
                when (s.ext.lowercase(Locale.ROOT)) {
                    "srt" -> MimeTypes.APPLICATION_SUBRIP
                    "ttml" -> MimeTypes.APPLICATION_TTML
                    "ass", "ssa" -> MimeTypes.TEXT_SSA
                    else -> MimeTypes.TEXT_VTT
                }
            )
            .setLanguage(s.language)
            .setLabel(s.label)
            .build()
    }
    val mime = when (opt.kind) {
        StreamOption.Kind.HLS -> MimeTypes.APPLICATION_M3U8
        StreamOption.Kind.DASH -> MimeTypes.APPLICATION_MPD
        StreamOption.Kind.PROGRESSIVE -> null
    }
    val item = MediaItem.Builder().setUri(opt.videoUrl).apply { mime?.let { setMimeType(it) } }
        .setSubtitleConfigurations(subConfigs).build()
    val video = factory.createMediaSource(item)
    val audioUrl = audio?.url ?: opt.audioUrl ?: return video
    val audioFactory = sourceFactory(ctx, audioUrl, audio?.headers ?: opt.headers, audio?.chunkSize ?: opt.audioChunkSize)
    val audioSrc = audioFactory.createMediaSource(MediaItem.fromUri(audioUrl))
    return MergingMediaSource(true, video, audioSrc)
}

/** Hata, cihazın videoyu çözememesinden kaynaklanıyorsa sade açıklaması; değilse null. */
private fun decoderMessage(e: PlaybackException, fromPhone: Boolean): String? {
    if (e.errorCode !in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED) return null
    val f = (e as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat
    val m = VideoLimit.max
    if (f != null && m != null && f.width > 0 && VideoLimit.exceeds(f.width, f.height)) {
        val tip = if (fromPhone) L(" Telefon sayfasını yenileyip videoyu tekrar gönderin; göndermeden önce küçültülür.", " Reload the phone page and send it again; it will be made smaller first.")
            else L(" Kalite menüsünden daha düşük bir kalite seçin.", " Pick a lower quality from the Quality menu.")
        return L("Bu video bu cihaz için çok büyük (${f.width}×${f.height}; en fazla ${m.first}×${m.second}).", "This video is too large for this device (${f.width}×${f.height}; max ${m.first}×${m.second}).") + tip
    }
    return L("Bu cihaz bu videonun biçimini oynatamıyor.", "This device can't play this video's format.")
}
