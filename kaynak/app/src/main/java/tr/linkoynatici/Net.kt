package tr.linkoynatici

import android.util.Log
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cronet.CronetDataSource
import org.chromium.net.CronetEngine
import org.chromium.net.CronetProvider
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Ağ bağlantıları Chrome'un ağ motoru (Cronet) ile yapılır. Böylece video sunucusuna giden istekler,
 * siteyi açan TV tarayıcısının istekleriyle aynı görünür; Android'in sade bağlantısını "tarayıcı değil"
 * diye reddeden (403) sunucular videoyu verir. Cronet yüklenemezse eski bağlantıya dönülür.
 */
object Net {
    private const val TAG = "Net"

    /** Uygulamanın içine gömülü Cronet; olmazsa cihazdaki (Google Play hizmetleri) sürüm. */
    val engine: CronetEngine? by lazy {
        // Karşılaştırma/arıza için kapatılabilir:  adb shell setprop debug.videoyakala.cronet 0  (sonra uygulamayı yeniden başlat)
        if (sysProp("debug.videoyakala.cronet") == "0") { Log.i(TAG, "Cronet kapalı (debug.videoyakala.cronet=0)"); return@lazy null }
        runCatching {
            val ctx = App.instance
            val providers = CronetProvider.getAllProviders(ctx).filter { it.isEnabled }
            val provider = providers.firstOrNull { it.name == CronetProvider.PROVIDER_NAME_APP_PACKAGED }
                ?: providers.firstOrNull { it.name != CronetProvider.PROVIDER_NAME_FALLBACK }
                ?: error("Cronet bulunamadı")
            provider.createBuilder()
                .enableHttp2(true)
                .enableQuic(true)
                .enableBrotli(true)
                .build()
                .also { Log.i(TAG, "Cronet hazır: ${provider.name} ${it.versionString}") }
        }.onFailure { Log.w(TAG, "Cronet açılamadı, eski bağlantı kullanılacak", it) }.getOrNull()
    }

    @Suppress("PrivateApi")
    internal fun sysProp(key: String): String = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as String
    }.getOrDefault("")

    /** Ayarlar ekranında gösterilir. */
    val description: String get() = engine?.let { L("Chrome ağ motoru", "Chrome network engine") + " (Cronet ${it.versionString})" } ?: L("Android bağlantısı", "Android connection")

    private val executor by lazy { Executors.newFixedThreadPool(4) }

    /** HttpURLConnection ile aynı biçimde kullanılır; arkada Cronet çalışır. */
    fun open(url: String): HttpURLConnection =
        (engine?.openConnection(URL(url)) ?: URL(url).openConnection()) as HttpURLConnection

    /**
     * Başlıklarda çerez yoksa TV tarayıcısının bu adres için sakladığı çerezleri ekler
     * (sitede geçilen doğrulama videoyu isterken de geçerli olsun).
     */
    fun withBrowserCookies(url: String, headers: Map<String, String>): Map<String, String> {
        if (headers.keys.any { it.equals("Cookie", true) }) return headers
        val ck = runCatching { android.webkit.CookieManager.getInstance().getCookie(url) }.getOrNull()
        return if (ck.isNullOrBlank()) headers else headers + ("Cookie" to ck)
    }

    /** Oynatıcının (ExoPlayer) video ve ses parçalarını indirdiği bağlantı. */
    fun dataSourceFactory(ua: String, headers: Map<String, String>): HttpDataSource.Factory {
        val e = engine
        return if (e != null) {
            CronetDataSource.Factory(e, executor)
                .setUserAgent(ua)
                .setDefaultRequestProperties(headers)
                .setConnectionTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)
                .setHandleSetCookieRequests(true)
        } else {
            DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)
        }
    }
}
