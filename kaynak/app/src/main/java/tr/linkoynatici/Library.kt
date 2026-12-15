package tr.linkoynatici

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Oynatılan videonun katalogdaki karşılığı: bir film ya da bir dizinin bölümü. */
data class Tag(
    val title: Title, val season: Int = 0, val episode: Int = 0, val episodeName: String = "", val imdbId: String? = null,
    /** Yapımın özgün dili ("en", "tr"); altyazı gerekip gerekmediğine bakılır. */
    val language: String = ""
) {
    val isEpisode get() = title.isTv && episode > 0
    val key get() = if (isEpisode) "${title.key}:$season:$episode" else title.key
    val label get() = if (isEpisode) "${title.title} · " + L("${season}. sezon ${episode}. bölüm", "S$season E$episode") else title.title

    fun toJson(): JSONObject = JSONObject().put("t", title.toJson()).put("s", season).put("e", episode).put("en", episodeName).put("imdb", imdbId).put("l", language)

    companion object {
        fun fromJson(o: JSONObject) = Tag(Title.fromJson(o.getJSONObject("t")), o.optInt("s"), o.optInt("e"), o.optString("en"), o.str("imdb"), o.optString("l"))
    }
}

/**
 * İzleme listesi, izlenen film/bölümler ve hangi sayfanın hangi film/bölüme ait olduğu.
 * Geçmiş ve favorilerden ayrı bir dosyada durur; değiştiren çağrılar ana iş parçacığından yapılır.
 */
class Library(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("kitaplik", Context.MODE_PRIVATE)

    /** Değişince ekranlar yenilensin diye okunur. */
    var rev by mutableIntStateOf(0)
        private set

    val list = mutableStateListOf<Title>()
    /** İzlenen film/dizi bilgisi, en son izlenen başta. */
    val seen = mutableStateListOf<Title>()
    private val movies = HashSet<Int>()
    private val episodes = HashMap<Int, HashSet<Pair<Int, Int>>>()
    private val links = LinkedHashMap<String, Tag>()
    private val subs = LinkedHashMap<String, String>()

    init {
        runCatching { JSONArray(prefs.getString("liste", "[]")).objects().forEach { list += Title.fromJson(it) } }
        runCatching { JSONArray(prefs.getString("izlenen", "[]")).objects().forEach { seen += Title.fromJson(it) } }
        runCatching { movies += JSONArray(prefs.getString("filmler", "[]")).ints() }
        runCatching {
            val o = JSONObject(prefs.getString("bolumler", "{}")!!)
            o.keys().forEach { k ->
                val a = o.getJSONArray(k)
                episodes[k.toInt()] = (0 until a.length()).mapTo(HashSet()) { i -> a.getString(i).split(':').let { it[0].toInt() to it[1].toInt() } }
            }
        }
        runCatching { JSONArray(prefs.getString("sayfalar", "[]")).objects().forEach { links[it.getString("u")] = Tag.fromJson(it.getJSONObject("tag")) } }
        runCatching { val o = JSONObject(prefs.getString("altyazilar", "{}")!!); o.keys().forEach { subs[it] = o.getString(it) } }
    }

    private fun save() {
        rev++
        prefs.edit()
            .putString("liste", JSONArray(list.map { it.toJson() }).toString())
            .putString("izlenen", JSONArray(seen.take(200).map { it.toJson() }).toString())
            .putString("filmler", JSONArray(movies.toList()).toString())
            .putString("bolumler", JSONObject().also { o -> episodes.forEach { (id, s) -> o.put("$id", JSONArray(s.map { "${it.first}:${it.second}" })) } }.toString())
            .putString("sayfalar", JSONArray(links.entries.toList().takeLast(400).map { JSONObject().put("u", it.key).put("tag", it.value.toJson()) }).toString())
            .putString("altyazilar", JSONObject().also { o -> subs.entries.toList().takeLast(40).forEach { o.put(it.key, it.value) } }.toString())
            .apply()
    }

    // ------------------------------------------------------------------ izleme listesi

    fun inList(t: Title): Boolean { rev; return list.any { it.key == t.key } }

    /** Listeye ekler/çıkarır; yeni durumu döner. Ücretsiz klasikler sayfa adresiyle favorilere gider. */
    fun toggleList(t: Title): Boolean {
        if (t.page != null) return App.instance.store.toggleFavorite(t.page, t.title, t.poster)
        val on = !list.removeAll { it.key == t.key }
        if (on) list.add(0, t)
        save()
        return on
    }

    // ------------------------------------------------------------------ izlendi işareti

    fun isWatched(t: Title): Boolean { rev; return !t.isTv && t.id in movies }
    fun isWatched(showId: Int, s: Int, e: Int): Boolean { rev; return episodes[showId]?.contains(s to e) == true }
    fun watchedEpisodes(showId: Int): Set<Pair<Int, Int>> { rev; return episodes[showId] ?: emptySet() }

    fun setWatched(t: Title, eps: List<Pair<Int, Int>>, on: Boolean) {
        if (t.isTv) {
            val s = episodes.getOrPut(t.id) { HashSet() }
            if (on) s += eps else s -= eps.toSet()
            if (s.isEmpty()) episodes.remove(t.id)
        } else if (on) movies += t.id else movies -= t.id
        seen.removeAll { it.key == t.key }
        if (if (t.isTv) episodes.containsKey(t.id) else t.id in movies) seen.add(0, t)
        save()
    }

    fun setWatched(tag: Tag, on: Boolean) = setWatched(tag.title, if (tag.isEpisode) listOf(tag.season to tag.episode) else emptyList(), on)
    fun isWatched(tag: Tag) = if (tag.isEpisode) isWatched(tag.title.id, tag.season, tag.episode) else isWatched(tag.title)

    // ------------------------------------------------------------------ sayfa ↔ film/bölüm

    fun tagOf(url: String): Tag? = links[url]

    fun link(url: String, tag: Tag) {
        if (url.startsWith(PhoneFiles.SCHEME)) return
        if (links[url] == tag) return
        links.remove(url); links[url] = tag
        save()
    }

    /** Bu film/bölüm için en son kullanılan sayfa. */
    fun pageFor(tag: Tag): String? { rev; return links.entries.lastOrNull { it.value.key == tag.key }?.key }
    /** Dizinin başka bir bölümü için en son kullanılan sayfa (sıradaki bölüme oradan geçilir). */
    fun lastPageOfShow(t: Title): String? { rev; return links.entries.lastOrNull { it.value.title.key == t.key }?.key }

    // ------------------------------------------------------------------ altyazı

    /** Bu video için seçilmiş altyazı dosyası. */
    fun subtitleFor(url: String): java.io.File? = subs[url]?.ifEmpty { null }?.let { java.io.File(it) }?.takeIf { it.exists() }
    /** Kullanıcı bu videoda altyazıyı kapattı: kendiliğinden yeniden açılmasın. */
    fun subtitleOff(url: String) = subs[url] == ""
    /** null: kapatıldı. */
    fun setSubtitle(url: String, f: java.io.File?) {
        if (url.startsWith(PhoneFiles.SCHEME)) return
        subs.remove(url); subs[url] = f?.path ?: ""
        save()
    }
}
