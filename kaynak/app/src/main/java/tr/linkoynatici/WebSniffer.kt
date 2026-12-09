package tr.linkoynatici

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Sayfayı görünmeyen gerçek bir tarayıcıda (WebView) açar ve oynatıcının yüklediği
 * video dosyasını / yayın listesini ağ isteklerinden yakalar.
 *
 * Siteye özel kod içermez: sayfa bir tarayıcıda nasıl açılıyorsa öyle açılır, oynatıcı
 * başlatılır (oynat düğmesine basılır) ve tarayıcının istediği .m3u8 / .mp4 / .mpd adresleri
 * Referer, Origin, User-Agent ve çerez bilgileriyle birlikte not edilir. Böylece ExoPlayer
 * aynı isteği tarayıcıyla aynı şekilde yapabilir.
 *
 * Açılır pencereler ve başka siteye yönlendiren reklamlar engellenir; ses kapalıdır.
 */
object WebSniffer {

    data class Outcome(val files: List<FoundFile>, val title: String?)

    private var activityRef: WeakReference<Activity>? = null
    fun attach(a: Activity) { activityRef = WeakReference(a) }

    /** Her çerçevede sayfa yüklenmeden önce çalışır: sesi kapatır, oynatıcıyı başlatır, açılır pencereleri engeller. */
    private const val START_JS = """
(function(){try{
  window.open=function(){return null;};
  function mute(){try{document.querySelectorAll('video,audio').forEach(function(v){v.muted=true;v.volume=0;});}catch(e){}}
  function kick(){
    mute();
    var sel=['.jw-icon-display','.jw-display-icon-container','.vjs-big-play-button','.plyr__control--overlaid',
             '.fp-play','.fp-ui','.play-button','.playbutton','.btn-play','.play-btn','#play','#playbutton',
             'button[aria-label="Play"]','[title="Play"]','.mejs__overlay-play','.dplayer-mobile-play','.art-control-play'];
    sel.forEach(function(s){try{var e=document.querySelector(s);if(e)e.click();}catch(x){}});
    try{document.querySelectorAll('video').forEach(function(v){v.muted=true;var p=v.play();if(p&&p.catch)p.catch(function(){});});}catch(e){}
  }
  document.addEventListener('play',mute,true);
  document.addEventListener('DOMContentLoaded',function(){setTimeout(kick,700);});
  setInterval(kick,2500);
}catch(e){}})();
"""

    suspend fun sniff(pageUrl: String, timeoutMs: Long = 35_000, settleMs: Long = 3_000): Outcome = withContext(Dispatchers.Main) {
        val activity = activityRef?.get() ?: return@withContext Outcome(emptyList(), null)
        if (activity.isFinishing) return@withContext Outcome(emptyList(), null)
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val found = LinkedHashMap<String, FoundFile>()
            val pageHost = PageScanner.hostOf(pageUrl)
            var done = false
            var settleScheduled = false
            var firstLoadDone = false
            val wv = createWebView(activity)
            val ua = wv.settings.userAgentString
            val root = activity.findViewById<ViewGroup>(android.R.id.content)

            fun finish() {
                if (done) return
                done = true
                handler.removeCallbacksAndMessages(null)
                val title = wv.title?.takeIf { it.isNotBlank() && !it.startsWith("http") }
                runCatching {
                    wv.stopLoading()
                    root.removeView(wv)
                    wv.loadUrl("about:blank")
                    wv.destroy()
                }
                Log.i("LinkOynatici", "WebSniffer: ${found.size} adres yakalandı")
                if (cont.isActive) cont.resume(Outcome(PageScanner.rank(found.values), title))
            }

            fun onMedia(f: FoundFile) {
                if (done || found.containsKey(f.url)) return
                found[f.url] = f
                Log.i("LinkOynatici", "WebSniffer yakaladı: ${f.ext} ${f.url.take(160)}")
                if (!settleScheduled && !PageScanner.looksLikeAd(f.url)) {
                    // Ana liste geldikten sonra kısa bir süre daha bekle (kalite listeleri, altyazılar)
                    settleScheduled = true
                    handler.postDelayed({ finish() }, settleMs)
                }
            }

            fun tapCenter() {
                if (done) return
                // Gerçek bir dokunma: "kullanıcı hareketi" isteyen oynatıcılar da başlar
                val x = wv.width / 2f; val y = wv.height / 2f
                val t = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
                val up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0)
                runCatching { wv.dispatchTouchEvent(down); wv.dispatchTouchEvent(up) }
                down.recycle(); up.recycle()
            }

            wv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                    mediaFrom(req, pageUrl, ua)?.let { f -> handler.post { onMedia(f) } }
                    return null
                }

                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                    val u = req.url.toString()
                    if (!u.startsWith("http")) return true // uygulama açma / intent linkleri
                    if (!req.isForMainFrame) return false
                    // İlk yüklemeden sonra ana sayfayı başka siteye götüren tıklamalar (reklam) engellenir
                    return firstLoadDone && PageScanner.hostOf(u) != pageHost
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    PageScanner.directExt(url.orEmpty())?.let { ext ->
                        onMedia(FoundFile(url!!, PageScanner.fileName(url), ext, pageUrl, mapOf("User-Agent" to ua), "tarayıcı"))
                    }
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (firstLoadDone) return
                    firstLoadDone = true
                    if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        view.evaluateJavascript(START_JS, null)
                    }
                    listOf(2_500L, 6_000L, 11_000L, 17_000L).forEach { d -> handler.postDelayed({ tapCenter() }, d) }
                }
            }
            wv.webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?) = false
            }

            // Kullanıcı arayüzünün arkasına, görünmeyecek şekilde eklenir (tarayıcının sayfayı gerçekten çizmesi için)
            root.addView(wv, 0, FrameLayout.LayoutParams(1280, 720))
            handler.postDelayed({ finish() }, timeoutMs)
            cont.invokeOnCancellation { handler.post { finish() } }
            Log.i("LinkOynatici", "WebSniffer açılıyor: $pageUrl")
            wv.loadUrl(pageUrl, mapOf("Accept-Language" to "tr-TR,tr;q=0.9,en;q=0.8"))
        }
    }

    /**
     * Ağ isteği bir video dosyası / yayın listesi mi? Öyleyse oynatırken gereken başlıklarla birlikte döner.
     * Hem gizli tarayıcı hem de görünür "Tarayıcıda aç" modu kullanır.
     */
    fun mediaFrom(req: WebResourceRequest, fallbackRef: String, ua: String): FoundFile? {
        val u = req.url.toString()
        if (!u.startsWith("http")) return null
        val ext = PageScanner.directExt(u) ?: PageScanner.guessExt(u)
            ?: (if (u.contains(".m3u8", true)) "m3u8" else null) ?: return null
        if (ext == "ts") return null // tek HLS parçası
        val h = LinkedHashMap<String, String>()
        val ref = req.requestHeaders.entries.firstOrNull { it.key.equals("Referer", true) }?.value ?: fallbackRef
        h["Referer"] = ref
        PageScanner.origin(ref)?.let { h["Origin"] = it }
        h["User-Agent"] = ua
        runCatching { CookieManager.getInstance().getCookie(u) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { h["Cookie"] = it }
        return FoundFile(u, PageScanner.fileName(u), ext, ref, h, "tarayıcı")
    }

    /** İki tarayıcının ortak ayarları (aynı kimlik ve çerezler: birinde geçilen doğrulama diğerinde de geçerli). */
    @SuppressLint("SetJavaScriptEnabled")
    fun baseSettings(wv: WebView) {
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportMultipleWindows(true) // açılır pencereler onCreateWindow'dan geçer
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = userAgentString.replace("; wv)", ")") // bazı oynatıcılar WebView'i reddediyor
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
    }

    private fun createWebView(a: Activity): WebView = WebView(a).apply {
        isFocusable = false
        isFocusableInTouchMode = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        baseSettings(this)
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadsImagesAutomatically = false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching { WebViewCompat.addDocumentStartJavaScript(this, START_JS, setOf("*")) }
        }
    }
}
