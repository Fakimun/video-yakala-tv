package tr.linkoynatici

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL

/** Video çözücünün (yt-dlp) güncellenmesi: haftada bir kendiliğinden, istenirse elle. */
object YtdlpUpdate {
    private const val WEEK = 7L * 24 * 60 * 60 * 1000
    private val prefs get() = App.instance.getSharedPreferences("veri", Context.MODE_PRIVATE)

    /** true: güncellendi, false: zaten güncel, null: başarısız. */
    @Synchronized
    fun run(): Boolean? = runCatching {
        kotlinx.coroutines.runBlocking { App.instance.ytdlpReady.await() }?.let { error(it) }
        val st = YoutubeDL.getInstance().updateYoutubeDL(App.instance, YoutubeDL.UpdateChannel._STABLE)
        prefs.edit().putLong("ytdlp_guncelleme", System.currentTimeMillis()).apply()
        st == YoutubeDL.UpdateStatus.DONE
    }.onFailure { Log.w("LinkOynatici", "yt-dlp güncellenemedi: $it") }.getOrNull()

    /** Son güncellemeden bu yana bir hafta geçtiyse arka planda günceller. */
    fun runIfDue() {
        val last = prefs.getLong("ytdlp_guncelleme", 0)
        if (System.currentTimeMillis() - last < WEEK) return
        Log.i("LinkOynatici", "yt-dlp haftalık güncelleme: ${run()}")
    }
}
