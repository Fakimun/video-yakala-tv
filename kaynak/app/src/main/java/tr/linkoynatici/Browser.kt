@file:OptIn(ExperimentalTvMaterial3Api::class)

package tr.linkoynatici

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text

/**
 * Görünür tarayıcı: sayfada kumandayla bir imleç gezdirilir, oynatıcı elle başlatılır,
 * sayfanın istediği video adresi yakalanıp uygulamanın kendi oynatıcısında açılır.
 * (Web Video Caster'daki mantık: robot doğrulamasını, reklamları ve kaynak seçimini kullanıcı yapar.)
 *
 * WebView, oynatıcıya geçip geri dönüldüğünde sayfa kaybolmasın diye bu oturumda tutulur.
 */
class BrowserSession(val startUrl: String) {

    val found = mutableStateListOf<FoundFile>()
    var url by mutableStateOf(startUrl)
    var title by mutableStateOf("")
    var progress by mutableStateOf(0)
    var cursorX by mutableFloatStateOf(-1f)
    var cursorY by mutableFloatStateOf(-1f)
    /** false iken üst menüdeki düğmeler odakta (normal kumanda gezintisi). */
    var cursorMode by mutableStateOf(true)
    var hint by mutableStateOf<String?>(null)

    var webView: WebView? = null
        private set
    private val handler = Handler(Looper.getMainLooper())
    private var ua = PageScanner.UA
    private var okDownAt = 0L
    private var okLongFired = false

    // Ekran tarafından bağlanan işlemler
    var onToolbar: () -> Unit = {}
    var onOpenVideos: () -> Unit = {}
    var onExit: () -> Unit = {}

    fun obtainWebView(ctx: Context): WebView {
        webView?.let { (it.parent as? ViewGroup)?.removeView(it); return it }
        val wv = WebView(ctx)
        WebSniffer.baseSettings(wv)
        wv.settings.apply {
            mediaPlaybackRequiresUserGesture = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
        }
        ua = wv.settings.userAgentString
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                WebSniffer.mediaFrom(req, url, ua)?.let { f -> handler.post { addFound(f) } }
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url.toString()
                // intent://, market:// vb. başka uygulama açan linkler engellenir
                return !(u.startsWith("http://") || u.startsWith("https://"))
            }

            override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) {
                if (u == null) return
                val ext = PageScanner.directExt(u)
                if (ext != null && ext != "ts") {
                    addFound(FoundFile(u, PageScanner.fileName(u), ext, url, mapOf("User-Agent" to ua), "tarayıcı"))
                    return
                }
                if (u != url) found.clear() // yeni sayfa
                url = u
            }

            override fun onPageFinished(view: WebView, u: String?) {
                title = view.title?.takeIf { it.isNotBlank() && !it.startsWith("http") }.orEmpty()
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, p: Int) { progress = p }
            override fun onReceivedTitle(view: WebView?, t: String?) {
                title = t?.takeIf { it.isNotBlank() && !it.startsWith("http") }.orEmpty()
            }

            /** Yeni pencere: aynı sitedeyse aynı sekmede aç, başka siteyse (genelde reklam) engelle. */
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val temp = WebView(view.context)
                temp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                        handlePopup(r.url.toString()); handler.post { temp.destroy() }; return true
                    }
                    override fun onPageStarted(v: WebView, u: String?, favicon: Bitmap?) {
                        if (u != null && u != "about:blank") { handlePopup(u); v.stopLoading(); handler.post { temp.destroy() } }
                    }
                }
                (resultMsg.obj as WebView.WebViewTransport).webView = temp
                resultMsg.sendToTarget()
                return true
            }
        }
        wv.setDownloadListener { u, _, _, mime, _ ->
            // İndirme olarak sunulan video dosyaları da yakalanır
            if (mime?.startsWith("video/") == true || PageScanner.directExt(u) != null) {
                val ext = PageScanner.directExt(u) ?: mime!!.substringAfter('/')
                addFound(FoundFile(u, PageScanner.fileName(u), ext, url, mapOf("User-Agent" to ua, "Referer" to url), "tarayıcı"))
            }
        }
        webView = wv
        wv.loadUrl(startUrl)
        return wv
    }

    private fun handlePopup(u: String) {
        if (!u.startsWith("http")) return
        if (PageScanner.hostOf(u) == PageScanner.hostOf(url)) webView?.loadUrl(u)
        else flash(L("Açılır pencere (reklam) engellendi", "Pop-up (ad) blocked"))
    }

    private fun addFound(f: FoundFile) {
        if (found.any { it.url == f.url }) return
        // HLS ana listesinden sonra gelen kalite listelerini kalabalık etmesin diye sınır
        if (found.size >= 12) return
        found += f
        Log.i("LinkOynatici", "Tarayıcı yakaladı: ${f.ext} ${f.url.take(160)}")
        if (found.count { !PageScanner.looksLikeAd(it.url) } == 1 && !PageScanner.looksLikeAd(f.url)) {
            flash(L("Video bulundu! İzlemek için OK'a uzun basın veya üstteki İzle düğmesine gidin", "Video found! Long-press OK or use the Watch button at the top"), 6000)
        }
    }

    fun flash(text: String, ms: Long = 2500) {
        hint = text
        handler.removeCallbacksAndMessages(HINT)
        handler.postAtTime({ hint = null }, HINT, SystemClock.uptimeMillis() + ms)
    }

    fun pauseMedia() {
        webView?.evaluateJavascript("document.querySelectorAll('video,audio').forEach(function(v){try{v.pause()}catch(e){}})", null)
        webView?.onPause()
    }

    fun resume() { webView?.onResume() }

    fun destroy() {
        handler.removeCallbacksAndMessages(null)
        webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading(); wv.loadUrl("about:blank"); wv.destroy()
        }
        webView = null
    }

    // ------------------------------------------------------------------ kumanda

    /** Etkinlik düzeyinde her tuş buraya önce gelir. true: tüketildi. */
    fun onKey(e: KeyEvent): Boolean {
        val wv = webView ?: return false
        val down = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_BACK -> {
                if (!down) {
                    if (!cursorMode) cursorMode = true
                    else if (wv.canGoBack()) wv.goBack() else onExit()
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (!down) openVideosOrHint()
                return true
            }
        }
        if (!cursorMode) {
            // Üst menü: aşağı tuşu sayfaya döner, diğerleri normal odak gezintisi
            if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { if (down) cursorMode = true; return true }
            return false
        }
        if (wv.width == 0) return false
        if (cursorX < 0) { cursorX = wv.width / 2f; cursorY = wv.height / 2f }
        val step = (12f + e.repeatCount * 6f).coerceAtMost(70f) * wv.resources.displayMetrics.density / 2f
        val edge = 8f
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) { cursorX = (cursorX - step).coerceAtLeast(0f); hover(wv) }; return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) { cursorX = (cursorX + step).coerceAtMost(wv.width - 24f); hover(wv) }; return true }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (down) {
                    if (cursorY <= edge) {
                        // Sayfanın en üstündeysek üst menüye çık, değilse sayfayı kaydır
                        wv.evaluateJavascript("(function(){var s=document.scrollingElement||document.documentElement;return s?s.scrollTop:0;})()") { y ->
                            if ((y?.toFloatOrNull() ?: 0f) <= 0f && e.repeatCount == 0) { cursorMode = false; onToolbar() }
                            else wheel(wv, 2f)
                        }
                    } else { cursorY = (cursorY - step).coerceAtLeast(0f); hover(wv) }
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down) {
                    // İmlecin oku ekranda kalsın diye alt sınır biraz yukarıda
                    val maxY = wv.height - 48f
                    if (cursorY >= maxY - edge) wheel(wv, -2f)
                    else { cursorY = (cursorY + step).coerceAtMost(maxY); hover(wv) }
                }
                return true
            }
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { if (down) wheel(wv, 6f); return true }
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (down) wheel(wv, -6f); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (down) {
                    if (e.repeatCount == 0) { okDownAt = e.eventTime; okLongFired = false }
                    else if (!okLongFired && (e.isLongPress || e.eventTime - okDownAt >= 450)) { okLongFired = true; openVideosOrHint() }
                } else {
                    if (!okLongFired) tap(wv)
                    okLongFired = false
                }
                return true
            }
        }
        return false
    }

    private fun openVideosOrHint() {
        if (found.isEmpty()) flash(L("Henüz video yakalanmadı. Önce sayfadaki videoyu oynatın (oynat düğmesine tıklayın)", "No video caught yet. Start the video on the page first (click its play button)"))
        else onOpenVideos()
    }

    private fun tap(wv: WebView) {
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cursorX, cursorY, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        val up = MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, cursorX, cursorY, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        wv.dispatchTouchEvent(down); wv.dispatchTouchEvent(up)
        down.recycle(); up.recycle()
    }

    private fun mouseEvent(action: Int, vscroll: Float = 0f): MotionEvent {
        val t = SystemClock.uptimeMillis()
        val props = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val c = MotionEvent.PointerCoords().apply { x = cursorX; y = cursorY; if (vscroll != 0f) setAxisValue(MotionEvent.AXIS_VSCROLL, vscroll) }
        return MotionEvent.obtain(t, t, action, 1, arrayOf(props), arrayOf(c), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
    }

    /** Fare tekerleği: imlecin altındaki kaydırılabilir alan kayar (iç kutular dahil). */
    private fun wheel(wv: WebView, amount: Float) {
        val ev = mouseEvent(MotionEvent.ACTION_SCROLL, amount)
        wv.dispatchGenericMotionEvent(ev); ev.recycle()
    }

    /** Üzerine gelince açılan menüler için fare hareketi. */
    private fun hover(wv: WebView) {
        val ev = mouseEvent(MotionEvent.ACTION_HOVER_MOVE)
        wv.dispatchGenericMotionEvent(ev); ev.recycle()
    }

    // ------------------------------------------------------------------ telefondan yönetim (dokunmatik yüzey)

    private fun ensureCursor(wv: WebView): Boolean {
        if (wv.width == 0) return false
        if (cursorX < 0) { cursorX = wv.width / 2f; cursorY = wv.height / 2f }
        cursorMode = true
        return true
    }

    /** İmleci telefondaki parmak hareketi kadar kaydırır (ekran pikseli). */
    fun moveBy(dx: Float, dy: Float) {
        val wv = webView ?: return
        if (!ensureCursor(wv)) return
        cursorX = (cursorX + dx).coerceIn(0f, wv.width - 24f)
        cursorY = (cursorY + dy).coerceIn(0f, wv.height - 40f)
        hover(wv)
    }

    fun tapAtCursor() { val wv = webView ?: return; if (ensureCursor(wv)) tap(wv) }

    /** Pozitif: yukarı, negatif: aşağı (fare tekerleği adımı). */
    fun scroll(amount: Float) { val wv = webView ?: return; if (ensureCursor(wv)) wheel(wv, amount) }

    fun goBack() { webView?.let { if (it.canGoBack()) it.goBack() } }
    fun reload() { webView?.reload() }
    fun load(u: String) { webView?.loadUrl(u) }

    fun pressEnter() {
        val wv = webView ?: return
        wv.requestFocus()
        wv.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        wv.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    /** Odaktaki yazı kutusuna metin yazar; sonuç: "ok" veya "yok" (önce kutuya dokunulmalı). */
    fun typeText(text: String, done: (String) -> Unit) {
        val wv = webView ?: return done("yok")
        val q = org.json.JSONObject.quote(text)
        val js = "(function(t){var e=document.activeElement;while(e&&e.shadowRoot&&e.shadowRoot.activeElement)e=e.shadowRoot.activeElement;if(!e||e===document.body)return 'yok';if(e.tagName==='IFRAME')return 'iframe';" +
            "if(e.isContentEditable){document.execCommand('insertText',false,t);return 'ok'}" +
            "if('value' in e){try{e.setRangeText(t,e.selectionStart,e.selectionEnd,'end')}catch(x){e.value=(e.value||'')+t}" +
            "e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));return 'ok'}return 'yok'})($q)"
        wv.evaluateJavascript(js) { r ->
            val res = r?.trim('"') ?: "yok"
            if (res == "ok") return@evaluateJavascript done("ok")
            // Çerçeve içi veya özel kutular: metni klavyeden yazılmış gibi tuş olarak gönder
            wv.requestFocus()
            val map = android.view.KeyCharacterMap.load(android.view.KeyCharacterMap.VIRTUAL_KEYBOARD)
            val all = map.getEvents(text.toCharArray())
            if (all != null) all.forEach { wv.dispatchKeyEvent(it) }
            else {
                // Türkçe harfler gibi tuş karşılığı olmayan karakterler tek parça metin olayıyla gider
                wv.dispatchKeyEvent(KeyEvent(SystemClock.uptimeMillis(), text, android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0))
            }
            done(if (res == "yok" || res == "iframe") "tus" else res)
        }
    }

    private companion object { val HINT = Any() }
}

@Composable
fun BrowserScreen(state: AppState, s: BrowserSession) {
    val focus = LocalFocusManager.current
    val first = remember { FocusRequester() }
    var webSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }

    LaunchedEffect(s) {
        s.onToolbar = { runCatching { first.requestFocus() } }
        s.onOpenVideos = { state.openBrowserVideos(s) }
        s.onExit = { state.pop() }
    }
    LaunchedEffect(s.cursorMode) { if (s.cursorMode) focus.clearFocus(true) }
    DisposableEffect(s) {
        s.resume()
        onDispose { }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        // Üst menü
        Row(
            Modifier.fillMaxWidth().background(Bg2).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val n = s.found.count { !PageScanner.looksLikeAd(it.url) }.takeIf { it > 0 } ?: s.found.size
            MainButton(onClick = { state.openBrowserVideos(s) }, enabled = s.found.isNotEmpty()) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Text(if (n > 0) "  " + L("İzle", "Watch") + " ($n)" else "  " + L("İzle", "Watch"))
            }
            SoftButton(onClick = { s.webView?.let { if (it.canGoBack()) it.goBack() } }, modifier = Modifier.focusRequester(first)) { Icon(Icons.Default.ArrowBack, null, Modifier.size(18.dp)) }
            SoftButton(onClick = { s.webView?.reload() }) { Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)) }
            SoftButton(onClick = { state.pop() }) { Icon(Icons.Default.Close, null, Modifier.size(18.dp)) }
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(s.title.ifEmpty { PageScanner.hostOf(s.url) }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.url, fontSize = 11.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                if (s.cursorMode) L("OK: tıkla · uzun OK: izle · en üstte ▲: menü", "OK: click · long OK: watch · ▲ at top: menu") else L("▼: sayfaya dön", "▼: back to page"),
                fontSize = 12.sp, color = Muted
            )
        }
        if (s.progress in 1..99) Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x22FFFFFF))) {
            Box(Modifier.fillMaxWidth(s.progress / 100f).height(3.dp).background(Grad))
        }

        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { webSize = it }) {
            AndroidView(factory = { ctx -> s.obtainWebView(ctx) }, modifier = Modifier.fillMaxSize())
            // İmleç
            if (s.cursorMode && webSize.width > 0) {
                val x = if (s.cursorX < 0) webSize.width / 2f else s.cursorX
                val y = if (s.cursorY < 0) webSize.height / 2f else s.cursorY
                Canvas(Modifier.fillMaxSize()) {
                    val k = 1.6f * density / 2f
                    val p = Path().apply {
                        moveTo(x, y)
                        lineTo(x, y + 26 * k)
                        lineTo(x + 7 * k, y + 20 * k)
                        lineTo(x + 12 * k, y + 31 * k)
                        lineTo(x + 17 * k, y + 29 * k)
                        lineTo(x + 12 * k, y + 18 * k)
                        lineTo(x + 20 * k, y + 18 * k)
                        close()
                    }
                    drawPath(p, Color.White)
                    drawPath(p, Color(0xFF111111), style = Stroke(width = 2.2f * k))
                    drawCircle(Accent.copy(alpha = 0.35f), radius = 14 * k, center = Offset(x, y))
                }
            }
            s.hint?.let { h ->
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp).clip(RoundedCornerShape(14.dp))
                        .background(Color(0xE6151A24)).padding(horizontal = 22.dp, vertical = 12.dp)
                ) { Text(h, color = Color.White, fontSize = 16.sp) }
            }
        }
    }
}

/** Ana ekrandaki metinden tarayıcı adresi: link ise kendisi, değilse arama. */
fun browserUrlFor(text: String): String {
    val t = text.trim()
    extractUrl(t)?.let { return it }
    if (t.isEmpty()) return "https://duckduckgo.com/"
    if (!t.contains(' ') && t.contains('.')) return "https://$t"
    return "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode(t, "UTF-8")
}
