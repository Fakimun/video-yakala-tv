package tr.linkoynatici

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/** Favorilere eklenen bir video (sayfa linkiyle tutulur). */
data class Favorite(val url: String, val title: String, val thumb: String?, val addedAt: Long)

/** Hızlı erişimdeki bir site. */
data class QuickLink(val name: String, val url: String)

/** İzleme geçmişi kaydı: kaldığı yerden devam için konum saklanır. */
data class HistoryEntry(
    val url: String,
    val title: String,
    val thumb: String?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val optionLabel: String?,
    /** Oynatılan akış (Saved.toJson); "Devam et" sayfayı yeniden çözmeden bununla başlar. */
    val stream: String? = null
) {
    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    /** Devam etmeye değer mi (başta veya sonda değilse)? */
    val resumable: Boolean get() = positionMs > 10_000 && (durationMs <= 0 || positionMs < durationMs - 20_000)
}

/**
 * Kalıcı depo (SharedPreferences + JSON). Compose ekranları doğrudan gözlemleyebilsin diye
 * bellekte state listesi olarak tutulur. Değiştiren tüm çağrılar ana iş parçacığından yapılmalı
 * (telefon sunucusu App.onMain ile geçer).
 */
class Store(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("veri", Context.MODE_PRIVATE)

    val favorites = mutableStateListOf<Favorite>()
    val history = mutableStateListOf<HistoryEntry>()
    val quick = mutableStateListOf<QuickLink>()

    init {
        load()
    }

    /** Bir kez gösterilecek ipuçları ve karşılama ekranı: ilk çağrıda true döner, sonra hep false. */
    fun firstTime(key: String): Boolean {
        val k = "gosterildi_$key"
        if (prefs.getBoolean(k, false)) return false
        prefs.edit().putBoolean(k, true).apply()
        return true
    }

    fun seen(key: String): Boolean = prefs.getBoolean("gosterildi_$key", false)
    fun markSeen(key: String) { prefs.edit().putBoolean("gosterildi_$key", true).apply() }

    private fun load() {
        favorites.clear(); history.clear(); quick.clear()
        // Eski sürümdeki "Kayıtlı linkler" favorilere taşınır
        val favJson = prefs.getString("favorites", null) ?: prefs.getString("saved", "[]")
        runCatching {
            val a = JSONArray(favJson)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                favorites += Favorite(o.getString("url"), o.optString("title"), o.optNullString("thumb"), o.optLong("at"))
            }
        }
        runCatching {
            val a = JSONArray(prefs.getString("history", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                history += HistoryEntry(
                    o.getString("url"), o.optString("title"), o.optNullString("thumb"),
                    o.optLong("pos"), o.optLong("dur"), o.optLong("at"), o.optNullString("opt"), o.optNullString("stream")
                )
            }
        }
        val q = prefs.getString("quick", null)
        if (q == null) quick += defaultQuick()
        else runCatching {
            val a = JSONArray(q)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                quick += QuickLink(o.optString("name"), o.getString("url"))
            }
        }
    }

    private fun persist() {
        prefs.edit()
            .putString("favorites", favoritesJson(false).toString())
            .putString("history", historyJson(false).toString())
            .putString("quick", quickJson().toString())
            .remove("saved")
            .apply()
    }

    /** phone = true: telefona gönderilecek hali (yerel kapak dosyaları /kapak/ adresiyle). */
    fun favoritesJson(phone: Boolean = true) = JSONArray().also { a ->
        favorites.forEach {
            val th = it.thumb ?: historyFor(it.url)?.thumb
            a.put(JSONObject().put("url", it.url).put("title", it.title).put("thumb", if (phone) phoneThumb(th) else it.thumb).put("at", it.addedAt)
                .put("saved", phone && historyFor(it.url)?.stream != null))
        }
    }

    fun historyJson(phone: Boolean = true) = JSONArray().also { a ->
        history.forEach {
            val o = JSONObject().put("url", it.url).put("title", it.title).put("thumb", if (phone) phoneThumb(it.thumb) else it.thumb)
                .put("pos", it.positionMs).put("dur", it.durationMs).put("at", it.updatedAt).put("opt", it.optionLabel)
            if (phone) o.put("resumable", it.resumable).put("saved", it.stream != null) else o.put("stream", it.stream)
            a.put(o)
        }
    }

    private fun phoneThumb(t: String?) = if (t != null && t.startsWith("file://")) "/kapak/" + t.substringAfterLast('/') else t

    fun quickJson() = JSONArray().also { a -> quick.forEach { a.put(JSONObject().put("name", it.name).put("url", it.url)) } }

    // ------------------------------------------------------------------ favoriler

    fun isFavorite(url: String) = favorites.any { it.url == url }

    /** Favoriye ekler veya çıkarır; yeni durumu döner. */
    fun toggleFavorite(url: String, title: String, thumb: String?): Boolean {
        if (url.startsWith(PhoneFiles.SCHEME)) return false // telefondan gelen geçici dosya
        val i = favorites.indexOfFirst { it.url == url }
        val added = i < 0
        if (added) favorites.add(0, Favorite(url, title.ifBlank { hostOf(url) }, thumb ?: historyFor(url)?.thumb ?: Thumbs.existing(url), System.currentTimeMillis()))
        else favorites.removeAt(i)
        persist()
        return added
    }

    fun removeFavorite(url: String) {
        favorites.removeAll { it.url == url }; persist()
    }

    fun clearFavorites() {
        favorites.clear(); persist()
    }

    // ------------------------------------------------------------------ geçmiş

    fun historyFor(url: String): HistoryEntry? = history.firstOrNull { it.url == url }

    fun updateHistory(url: String, title: String, thumb: String?, pos: Long, dur: Long, option: String?, stream: String? = null) {
        if (url.startsWith(PhoneFiles.SCHEME)) return // telefondan gelen geçici dosya geçmişe yazılmaz
        val old = history.firstOrNull { it.url == url }
        history.removeAll { it.url == url }
        history.add(0, HistoryEntry(url, title, thumb ?: old?.thumb ?: Thumbs.existing(url), pos, dur, System.currentTimeMillis(), option, stream ?: old?.stream))
        while (history.size > 100) history.removeAt(history.size - 1)
        // Favorideki başlık/kapak boşsa izlenen videodan tamamla
        val fi = favorites.indexOfFirst { it.url == url }
        if (fi >= 0 && (favorites[fi].thumb == null && thumb != null)) favorites[fi] = favorites[fi].copy(thumb = thumb)
        persist()
    }

    /** Kapağı olmayan (veya yerel kapaklı) kayıtlara yerel kapak dosyası atar. */
    fun setLocalThumb(url: String, fileUri: String) {
        val hi = history.indexOfFirst { it.url == url }
        if (hi >= 0 && (history[hi].thumb == null || history[hi].thumb!!.startsWith("file://"))) history[hi] = history[hi].copy(thumb = fileUri)
        val fi = favorites.indexOfFirst { it.url == url }
        if (fi >= 0 && (favorites[fi].thumb == null || favorites[fi].thumb!!.startsWith("file://"))) favorites[fi] = favorites[fi].copy(thumb = fileUri)
        persist()
    }

    fun hasRemoteThumb(url: String) = historyFor(url)?.thumb?.startsWith("http") == true

    fun removeHistory(url: String) {
        history.removeAll { it.url == url }; persist()
    }

    fun clearHistory() {
        history.clear(); persist()
    }

    // ------------------------------------------------------------------ hızlı erişim

    /** Listeyi denetleyip kaydeder: yalnızca http/https, en fazla 40 site. */
    fun setQuick(list: List<QuickLink>) {
        val clean = list.mapNotNull { q ->
            var u = q.url.trim()
            if (u.isEmpty()) return@mapNotNull null
            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
            val host = runCatching { java.net.URI(u).host }.getOrNull() ?: return@mapNotNull null
            QuickLink(q.name.trim().ifEmpty { host.removePrefix("www.") }.take(40), u)
        }.distinctBy { it.url }.take(40)
        quick.clear(); quick.addAll(clean); persist()
    }

    fun resetQuick() = setQuick(defaultQuick())

    private fun JSONObject.optNullString(k: String): String? =
        if (isNull(k) || !has(k)) null else optString(k).takeIf { it.isNotEmpty() }

    companion object {
        fun defaultQuick() = listOf(
            QuickLink("YouTube", "https://www.youtube.com/"),
            QuickLink("Internet Archive", "https://archive.org/details/feature_films"),
            QuickLink("Vimeo", "https://vimeo.com/watch"),
            QuickLink("Dailymotion", "https://www.dailymotion.com/")
        )

        fun hostOf(u: String) = runCatching { java.net.URI(u).host?.removePrefix("www.") }.getOrNull() ?: u
    }
}
