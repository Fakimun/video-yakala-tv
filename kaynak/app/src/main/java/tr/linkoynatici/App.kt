package tr.linkoynatici

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Uygulama başlarken yt-dlp'yi (gömülü Python) arka planda hazırlar ve telefon sunucusunu açar.
 * Sunucu uygulama süreci yaşadıkça çalışır; böylece TV başka ekrandayken de telefondan video gelebilir.
 */
class App : Application(), coil.ImageLoaderFactory {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** yt-dlp hazır olduğunda tamamlanır; hata olursa mesajı taşır. */
    val ytdlpReady = CompletableDeferred<String?>()

    lateinit var store: Store
        private set

    /** İzleme listesi, izlenen bölümler. */
    lateinit var library: Library
        private set

    /** Açık olan ekranın durumu (etkinlik yoksa null). */
    @Volatile var ui: AppState? = null

    /** Etkinlik ön planda mı? */
    @Volatile var foreground = false

    val server = PhoneServer()
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = Store(this)
        library = Library(this)
        server.start()
        appScope.launch(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().init(this@App)
                ytdlpReady.complete(null)
                // Açılış yavaşlamasın diye biraz bekleyip gerekirse haftalık güncelleme
                kotlinx.coroutines.delay(60_000)
                YtdlpUpdate.runIfDue()
                Catalog.trimCache()
            } catch (e: Throwable) {
                ytdlpReady.complete(e.message ?: e.toString())
            }
        }
    }

    /** Kapak resimleri: düşük bellekli kutular için 16 bit renk, geçiş animasyonu yok (kaydırma akıcı kalsın). */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .allowRgb565(true)
        .crossfade(false)
        .respectCacheHeaders(false)
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.15).build() }
        .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("kapak-onbellek")).maxSizeBytes(120L * 1024 * 1024).build() }
        .build()

    /** Bloğu ana iş parçacığında çalıştırıp sonucunu bekler (sunucu iş parçacıklarından çağrılır). */
    fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var result: Result<T>? = null
        val latch = CountDownLatch(1)
        main.post { result = runCatching(block); latch.countDown() }
        if (!latch.await(5, TimeUnit.SECONDS)) error("UI did not respond")
        return result!!.getOrThrow()
    }

    fun post(block: () -> Unit) { main.post(block) }

    companion object {
        lateinit var instance: App
            private set
    }
}
