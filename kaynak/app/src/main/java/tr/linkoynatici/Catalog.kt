package tr.linkoynatici

import android.content.Context
import android.util.Log
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/*
 * Film ve dizi kataloğu: afişler, kategoriler, ayrıntılar ve Türkçe çeviriler (Trakt) ile IMDb puanları (IMDb'nin herkese açık puan dosyası).
 * Katalog yalnızca bilgi verir, video içermez. Trakt kimliği uygulamaya gömülüdür; kullanıcının bir şey girmesi gerekmez.
 */

/** Katalogdaki bir film ("movie") ya da dizi ("tv"). [id] Trakt numarasıdır. */
data class Title(
    val type: String, val id: Int, val title: String, val year: String, val overview: String,
    val poster: String?, val backdrop: String?, val vote: Float, val genres: List<String> = emptyList(),
    val imdb: Float? = null,
    /** Ücretsiz klasiklerde: filmin Internet Archive sayfası. */
    val page: String? = null,
    val imdbId: String? = null
) {
    val key get() = if (page != null) "free:$page" else "$type:$id"
    val isTv get() = type == "tv"
    fun posterUrl(@Suppress("UNUSED_PARAMETER") size: String = "") = image(poster)
    fun backdropUrl(@Suppress("UNUSED_PARAMETER") size: String = "") = image(backdrop)

    fun toJson(): JSONObject = JSONObject().put("type", type).put("id", id).put("title", title).put("year", year).put("overview", overview)
        .put("poster", poster).put("backdrop", backdrop).put("vote", vote.toDouble()).put("genres", JSONArray(genres)).put("tt", imdbId)
        .also { if (imdb != null) it.put("imdb", imdb.toDouble()) }

    companion object {
        /** Trakt resim adresleri "media.trakt.tv/..." biçiminde gelir. */
        fun image(path: String?, @Suppress("UNUSED_PARAMETER") size: String = "") = path?.let { if (it.startsWith("http")) it else if (it.startsWith("/")) BuildConfig.TEST_BASE + it else "https://$it" }

        fun fromJson(o: JSONObject) = Title(
            o.getString("type"), o.getInt("id"), o.optString("title"), o.optString("year"), o.optString("overview"),
            o.str("poster"), o.str("backdrop"), o.optDouble("vote", 0.0).toFloat(), o.optJSONArray("genres").strings(),
            if (o.has("imdb")) o.optDouble("imdb").toFloat() else null, imdbId = o.str("tt")
        )

        /** Trakt film/dizi kaydı; afişsizler (istenirse) null döner. */
        fun fromTrakt(m: JSONObject, type: String, needPoster: Boolean = true): Title? {
            val ids = m.optJSONObject("ids") ?: return null
            val id = ids.optInt("trakt").takeIf { it > 0 } ?: return null
            val name = m.str("title") ?: return null
            val poster = Catalog.picture(m, "poster")
            if (needPoster && poster == null) return null
            val tt = ids.str("imdb")
            return Title(
                type, id, name, m.optInt("year").takeIf { it > 0 }?.toString().orEmpty(), m.str("overview").orEmpty(),
                poster, Catalog.picture(m, "fanart") ?: Catalog.picture(m, "thumb"), m.optDouble("rating", 0.0).toFloat(),
                m.optJSONArray("genres").strings(), Imdb.rating(tt), imdbId = tt
            )
        }
    }
}

data class SeasonInfo(val number: Int, val name: String, val count: Int)
data class Episode(val season: Int, val number: Int, val name: String, val overview: String, val still: String?, val airDate: String, val runtime: Int) {
    val aired get() = airDate.isNotEmpty() && airDate <= Catalog.day(0)
}
/** Filmin/dizinin ülkede izlenebildiği platform. */
data class Provider(val name: String, val logo: String?, val free: Boolean, val subscription: Boolean)

data class Detail(
    val title: Title, val originalTitle: String, val originalLanguage: String, val runtime: Int, val genreNames: List<String>,
    val cast: List<String>, val director: String?, val trailer: String?, val imdbId: String?, val providers: List<Provider>,
    val similar: List<Title>, val seasons: List<SeasonInfo>,
    /** Yayınlanmış son bölüm (sezon, bölüm). */
    val last: Pair<Int, Int>?, val nextAir: Episode?, val lastAirDate: String = ""
)

internal fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
internal fun JSONArray?.ints(): List<Int> = if (this == null) emptyList() else (0 until length()).map { getInt(it) }
internal fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() && s != "null" } }
internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/**
 * Katalog ve altyazı anahtarları. Katalog (Trakt) kimliği uygulamaya gömülüdür; telefon sayfasından başka bir kimlik girilirse o kullanılır.
 * SubDL anahtarı isteğe bağlıdır (anahtarsız altyazı kaynağına ek olarak). Anahtarlar hiçbir yanıtta geri gösterilmez.
 */
object Keys {
    private val prefs get() = App.instance.getSharedPreferences("anahtarlar", Context.MODE_PRIVATE)
    var catalog by mutableStateOf(prefs.getString("trakt", null)?.ifBlank { null } ?: BuildConfig.TRAKT_KEY)
        private set
    var subs by mutableStateOf(prefs.getString("altyazi", null) ?: BuildConfig.SUBDL_KEY)
        private set
    private var auto by mutableStateOf(prefs.getBoolean("altyazi_otomatik", true))
    /** Altyazısı olmayan film/dizilerde oynatma başlayınca altyazı kendiliğinden aransın mı? */
    var autoSubs: Boolean
        get() = auto
        set(v) { auto = v; prefs.edit().putBoolean("altyazi_otomatik", v).apply() }

    /** Boş katalog kimliği gömülü olana döner. */
    fun set(newCatalog: String?, newSubs: String?) {
        val e = prefs.edit()
        if (newCatalog != null) { catalog = newCatalog.ifBlank { BuildConfig.TRAKT_KEY }; if (newCatalog.isBlank()) e.remove("trakt") else e.putString("trakt", newCatalog) }
        if (newSubs != null) { subs = newSubs; e.putString("altyazi", newSubs) }
        e.apply()
    }
}

class CatalogError(val kind: Kind, message: String) : Exception(message) { enum class Kind { NO_KEY, BAD_KEY, NETWORK } }

/** Ekrandaki bir afiş satırı: başlığı, yüklenen öğeleri ve kaydırma konumu. Ekran kapanıp açılınca da korunur. */
class CatalogRow(val id: String, title: String, val ranked: Boolean = false, private val load: suspend (Int) -> List<Title>) {
    var title by mutableStateOf(title)
    val items = mutableStateListOf<Title>()
    var loading by mutableStateOf(false)
    var error by mutableStateOf<CatalogError?>(null)
    val listState = LazyListState()
    private var page = 0
    private var end = false
    private var loadedAt = 0L
    /** Henüz hiç yüklenmedi: yeri boş kutularla tutulur, yoksa sonradan gelen satırlar ekranın üstünde kalıyor. */
    val untouched get() = !loading && error == null && loadedAt == 0L

    /** İlk sayfayı (yoksa veya 6 saatten eskiyse) yükler. */
    fun ensure() { if (items.isEmpty() || System.currentTimeMillis() - loadedAt > 6 * 3600_000L) { page = 0; end = false; more() } }

    fun more() {
        if (loading || end) return
        loading = true
        Catalog.scope.launch {
            try {
                val next = page + 1
                val got = withContext(Dispatchers.IO) { load(next) }
                if (next == 1 && got.isNotEmpty()) items.clear()
                val have = items.mapTo(HashSet()) { it.key }
                items.addAll(got.filter { have.add(it.key) })
                page = next; loadedAt = System.currentTimeMillis(); error = null
                end = got.isEmpty() || ranked || next >= 6
            } catch (e: CatalogError) { error = e } catch (e: Exception) { Log.w("Katalog", "$id: $e"); error = CatalogError(CatalogError.Kind.NETWORK, e.toString()) }
            loading = false
        }
    }
}

object Catalog {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val API = BuildConfig.TEST_BASE.ifEmpty { "https://api.trakt.tv" }
    private val dir: File get() = File(App.instance.cacheDir, "katalog").apply { mkdirs() }

    /** Bugünden [offset] gün ötesi, "2026-12-14" biçiminde. */
    fun day(offset: Int): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }.time)

    fun prettyDate(d: String): String = runCatching {
        SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d)!!)
    }.getOrDefault(d)

    // ------------------------------------------------------------------ ağ ve önbellek

    /** Yanıt kodu ve gövde; bağlantı kurulamazsa istisna. */
    fun http(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, ByteArray> {
        val c = Net.open(url)
        try {
            c.connectTimeout = 12_000; c.readTimeout = 20_000
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            return code to ((if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0))
        } finally { c.disconnect() }
    }

    private fun headers(key: String) = mapOf(
        "Content-Type" to "application/json", "trakt-api-version" to "2", "trakt-api-key" to key, "User-Agent" to "VideoYakala/${BuildConfig.VERSION_NAME}"
    )

    /** Kimliğin geçerli olup olmadığı; internet yoksa istisna. */
    fun checkKey(key: String): Boolean = http("$API/genres/movies", headers(key)).first == 200

    /** Aynı anda en fazla 4 istek: zayıf kutu ve Trakt'ın istek sınırı için. */
    private val gate = java.util.concurrent.Semaphore(4)

    /** Trakt isteği. Yanıt [ttlHours] saat saklanır; internet yoksa ya da sınıra takılırsa eski yanıt da kabul edilir. */
    private fun get(path: String, ttlHours: Int = 12): String {
        val f = File(dir, MessageDigest.getInstance("SHA-1").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }.take(24) + ".json")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < ttlHours * 3600_000L) runCatching { return f.readText() }
        val key = Keys.catalog
        if (key.isBlank()) throw CatalogError(CatalogError.Kind.NO_KEY, "no key")
        val stale = { runCatching { if (f.exists()) f.readText() else null }.getOrNull() }
        val (code, body) = try { gate.acquire(); try { http("$API$path", headers(key)) } finally { gate.release() } }
            catch (e: Exception) { return stale() ?: throw CatalogError(CatalogError.Kind.NETWORK, e.toString()) }
        val text = when (code) {
            200 -> String(body, Charsets.UTF_8)
            204, 404 -> "null"
            401, 403 -> return stale() ?: throw CatalogError(CatalogError.Kind.BAD_KEY, "$code")
            else -> return stale() ?: throw CatalogError(CatalogError.Kind.NETWORK, "HTTP $code")
        }
        runCatching { val tmp = File(dir, f.name + "." + System.nanoTime()); tmp.writeText(text); tmp.renameTo(f) }
        return text
    }

    private fun arr(path: String, ttlHours: Int = 12): JSONArray = get(path, ttlHours).let { runCatching { JSONArray(it) }.getOrElse { JSONArray() } }
    private fun obj(path: String, ttlHours: Int = 12): JSONObject? = get(path, ttlHours).let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { it.length() > 0 }

    /** Bir aydır kullanılmayan önbellek dosyalarını siler. */
    fun trimCache() {
        val old = System.currentTimeMillis() - 30L * 24 * 3600_000
        dir.listFiles()?.forEach { if (it.lastModified() < old) it.delete() }
    }

    private fun kind(type: String) = if (type == "tv") "shows" else "movies"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Trakt'ın resim listesindeki ilk resim. */
    fun picture(m: JSONObject, k: String): String? =
        m.optJSONObject("images")?.optJSONArray(k)?.optString(0)?.takeIf { it.isNotBlank() && it != "null" }

    /** Liste kaydı { "movie": {...} } ya da { "show": {...} } veya doğrudan yapımın kendisi olabilir. */
    private fun media(o: JSONObject, type: String?): Pair<JSONObject, String>? = when {
        o.optJSONObject("movie") != null -> o.getJSONObject("movie") to "movie"
        o.optJSONObject("show") != null -> o.getJSONObject("show") to "tv"
        type != null -> o to type
        else -> null
    }

    private fun title(o: JSONObject, type: String?): Title? = media(o, type)?.let { (m, t) -> Title.fromTrakt(m, t) }

    private fun page(path: String, type: String, p: Int, q: String = ""): List<Title> =
        arr("$path?extended=full&page=$p&limit=20$q").objects().mapNotNull { title(it, type) }.also(::prefetch)

    /** Takvimdeki yapımlar, en çok oy alan önde. Takvim en fazla 31 günlük istenebilir. */
    private fun calendar(what: String, type: String, from: Int, windows: Int): List<Title> =
        (0 until windows).flatMap { w -> arr("/calendars/all/$what/${day(from + w * 31)}/31?extended=full").objects() }
            .mapNotNull { media(it, type)?.first }.distinctBy { it.optJSONObject("ids")?.optInt("trakt") }
            .sortedByDescending { it.optInt("votes") }.mapNotNull { Title.fromTrakt(it, type) }.take(40).also(::prefetch)

    // ------------------------------------------------------------------ Türkçe adlar ve özetler

    private val local = android.util.LruCache<String, Pair<String, String>>(800)

    /** Bellekte hazırsa Türkçesi, değilse olduğu gibi (ekran çizilirken beklemeden). */
    fun cachedLocal(t: Title): Title = local.get(t.key)?.let { apply(t, it) } ?: t

    private fun apply(t: Title, tr: Pair<String, String>) = t.copy(title = tr.first.ifEmpty { t.title }, overview = tr.second.ifEmpty { t.overview })

    /** Yapımın Türkçe adı ve özeti (Trakt çevirileri); çeviri yoksa İngilizcesi kalır. Arka planda çağrılır. */
    fun localized(t: Title): Title {
        if (!Lang.isTr || t.page != null || t.id <= 0) return t
        local.get(t.key)?.let { return apply(t, it) }
        val a = runCatching { arr("/${kind(t.type)}/${t.id}/translations/tr", 24 * 30) }.getOrNull() ?: return t
        val o = a.objects().firstOrNull { it.optString("country") == "tr" } ?: a.objects().firstOrNull()
        val tr = (o?.str("title") ?: "") to (o?.str("overview") ?: "")
        local.put(t.key, tr)
        return apply(t, tr)
    }

    /** Satır gelince ilk afişlerin çevirisi önceden alınır: üzerine gelince Türkçesi hemen görünür. */
    fun prefetch(items: List<Title>) {
        if (!Lang.isTr) return
        val todo = items.take(10).filter { it.page == null && local.get(it.key) == null }
        if (todo.isNotEmpty()) scope.launch(Dispatchers.IO) { todo.forEach { runCatching { localized(it) } } }
    }

    // ------------------------------------------------------------------ satırlar

    private fun row(id: String, tr: String, en: String, ranked: Boolean = false, load: suspend (Int) -> List<Title>) = CatalogRow(id, L(tr, en), ranked, load)
    private fun genre(type: String, slug: String, tr: String, en: String) = row("$type-$slug", tr, en) { page("/${kind(type)}/popular", type, it, "&genres=$slug") }
    private fun once(p: Int, load: () -> List<Title>) = if (p > 1) emptyList() else load()

    /** Şu an en çok izlenen film ve diziler (Trakt kullanıcılarının o anki izlemeleri). */
    private fun topNow(): List<Title> = listOf("movie", "tv").flatMap { type ->
        arr("/${kind(type)}/trending?extended=full&limit=12").objects().mapNotNull { o -> title(o, type)?.let { o.optInt("watchers") to it } }
    }.sortedByDescending { it.first }.map { it.second }.take(10).also(::prefetch)

    // Dijitalde/diskte son iki ayda çıkan filmler: evde izlenebilenler
    private fun newMovies() = row("yeni-film", "Yeni çıkan filmler", "New movies") { p -> once(p) { calendar("dvd", "movie", -61, 2) } }
    private fun newSeries() = row("yeni-dizi", "Yeni başlayan diziler", "New series") { p -> once(p) { calendar("shows/new", "tv", -92, 3) } }
    private fun imdbRow(type: String) = CatalogRow("imdb-$type", if (type == "tv") L("IMDb puanı en yüksek diziler", "Highest rated series on IMDb") else L("IMDb puanı en yüksek filmler", "Highest rated movies on IMDb")) { p ->
        if (p > 1) emptyList() else Imdb.top(type)
    }
    /** Trakt kullanıcılarının bu hafta gerçekten izlediği yapımlar. */
    private fun popular(type: String) = if (type == "tv") row("pop-tv", "Bu hafta en çok izlenen diziler", "Most watched series this week") { page("/shows/watched/weekly", "tv", it) }
        else row("pop-film", "Bu hafta en çok izlenen filmler", "Most watched movies this week") { page("/movies/watched/weekly", "movie", it) }
    private fun turkish(type: String) = if (type == "tv") row("turk-dizi", "Türk dizileri", "Turkish series") { page("/shows/watched/yearly", "tv", it, "&countries=tr") }
        else row("turk-film", "Türk filmleri", "Turkish movies") { page("/movies/watched/yearly", "movie", it, "&countries=tr") }

    val home: List<CatalogRow> by lazy {
        listOf(
            row("ilk10", "Şu an en çok izlenen 10", "Top 10 right now", ranked = true) { p -> once(p) { topNow() } },
            newMovies(), newSeries(), imdbRow("movie"), imdbRow("tv"), popular("movie"), popular("tv"),
            row("yeni-bolum", "Bu hafta yeni bölümü gelenler", "New episodes this week") { p -> once(p) { calendar("shows", "tv", -7, 1) } },
            turkish("movie"), turkish("tv"),
            FreeFilms.row
        )
    }
    val movies: List<CatalogRow> by lazy {
        listOf(
            newMovies(), popular("movie"), imdbRow("movie"),
            row("gise", "Bu hafta gişede (ABD)", "Box office this week (US)") { p -> once(p) { arr("/movies/boxoffice?extended=full").objects().mapNotNull { title(it, "movie") }.also(::prefetch) } },
            turkish("movie"),
            genre("movie", "action", "Aksiyon", "Action"), genre("movie", "comedy", "Komedi", "Comedy"), genre("movie", "thriller", "Gerilim", "Thriller"),
            genre("movie", "science-fiction", "Bilim kurgu", "Science fiction"), genre("movie", "horror", "Korku", "Horror"), genre("movie", "drama", "Dram", "Drama"),
            genre("movie", "romance", "Romantik", "Romance"), genre("movie", "animation", "Animasyon", "Animation"), genre("movie", "family", "Aile", "Family"),
            genre("movie", "crime", "Suç", "Crime"), genre("movie", "history", "Tarih", "History"), genre("movie", "documentary", "Belgesel", "Documentary"),
            FreeFilms.row
        )
    }
    val series: List<CatalogRow> by lazy {
        listOf(
            newSeries(), popular("tv"), imdbRow("tv"), turkish("tv"),
            genre("tv", "action", "Aksiyon", "Action"), genre("tv", "crime", "Suç", "Crime"), genre("tv", "comedy", "Komedi", "Comedy"),
            genre("tv", "drama", "Dram", "Drama"), genre("tv", "mystery", "Gizem", "Mystery"), genre("tv", "science-fiction", "Bilim kurgu", "Science fiction"),
            genre("tv", "fantasy", "Fantastik", "Fantasy"), genre("tv", "animation", "Animasyon", "Animation"), genre("tv", "family", "Aile", "Family"),
            genre("tv", "documentary", "Belgesel", "Documentary")
        )
    }

    /** Artınca ekrandaki satırlar kendilerini yeniden ister (anahtar değişti ya da "Yeniden dene" denildi). */
    var generation by mutableIntStateOf(0)
        private set
    fun reloadAll() { (home + movies + series).forEach { it.error = null }; generation++ }

    /** Türkçe adla da bulur (Trakt diğer dillerdeki adları da arar). */
    fun search(q: String): List<Title> =
        arr("/search/movie,show?query=${enc(q)}&extended=full&limit=40", 6).objects().mapNotNull { title(it, null) }.distinctBy { it.key }.also(::prefetch)

    // ------------------------------------------------------------------ ayrıntılar

    fun detail(type: String, id: Int): Detail {
        val k = kind(type)
        val o = obj("/$k/$id?extended=full", 24) ?: throw CatalogError(CatalogError.Kind.NETWORK, "detail")
        val t = localized(Title.fromTrakt(o, type, needPoster = false) ?: throw CatalogError(CatalogError.Kind.NETWORK, "detail"))
        val people = runCatching { obj("/$k/$id/people", 24 * 7) }.getOrNull()
        val crew = people?.optJSONObject("crew")
        val maker = if (type == "tv") crew?.optJSONArray("created by").objects().firstOrNull()
            else crew?.optJSONArray("directing").objects().firstOrNull { it.optString("job") == "Director" || it.optJSONArray("jobs").strings().contains("Director") }
        val trailer = o.str("trailer")?.let { u -> Regex("""(?:v=|youtu\.be/|embed/)([A-Za-z0-9_-]{6,})""").find(u)?.groupValues?.get(1) }
        val similar = runCatching { arr("/$k/$id/related?extended=full&limit=16", 24).objects().mapNotNull { title(it, type) } }.getOrDefault(emptyList()).also(::prefetch)
        var seasons = emptyList<SeasonInfo>(); var last: Pair<Int, Int>? = null; var lastDate = ""; var next: Episode? = null
        if (type == "tv") {
            seasons = arr("/shows/$id/seasons?extended=full", 12).objects().filter { it.optInt("number") > 0 && it.optInt("episode_count") > 0 }
                .map { val n = it.getInt("number"); SeasonInfo(n, L("$n. sezon", "Season $n"), it.optInt("episode_count")) }
            runCatching { obj("/shows/$id/last_episode?extended=full", 6) }.getOrNull()?.let { last = it.optInt("season") to it.optInt("number"); lastDate = it.optString("first_aired").take(10) }
            next = runCatching { obj("/shows/$id/next_episode?extended=full", 6) }.getOrNull()?.let(::episode)
        }
        return Detail(
            t, o.str("original_title") ?: o.optString("title"), o.optString("language"), o.optInt("runtime"), genreNames(t.genres),
            people?.optJSONArray("cast").objects().take(6).mapNotNull { it.optJSONObject("person")?.str("name") },
            maker?.optJSONObject("person")?.str("name"), trailer, t.imdbId,
            // Platform bilgisi Trakt'ta yalnız ücretli geliştiricilere açık
            emptyList(),
            similar, seasons, last, next, lastDate
        )
    }

    private fun episode(e: JSONObject): Episode {
        val tr = if (Lang.isTr) e.optJSONArray("translations").objects().firstOrNull { it.optString("language") == "tr" } else null
        val n = e.optInt("number")
        val name = tr?.str("title") ?: e.str("title")?.takeUnless { it == "Episode $n" } ?: L("$n. bölüm", "Episode $n")
        return Episode(
            e.optInt("season"), n, name, tr?.str("overview") ?: e.str("overview").orEmpty(),
            picture(e, "screenshot"), e.str("first_aired")?.take(10).orEmpty(), e.optInt("runtime")
        )
    }

    fun season(showId: Int, n: Int): List<Episode> =
        arr("/shows/$showId/seasons/$n/episodes?extended=full" + (if (Lang.isTr) "&translations=tr" else ""), 12).objects().map(::episode)

    /** İzlenen son bölümden sonraki yayınlanmış bölüm (sezon, bölüm); kalmadıysa null. */
    fun nextEpisode(d: Detail, watched: Collection<Pair<Int, Int>>): Pair<Int, Int>? {
        val order = compareBy<Pair<Int, Int>>({ it.first }, { it.second })
        val top = watched.filter { it.first > 0 }.maxWithOrNull(order) ?: return d.seasons.firstOrNull()?.let { it.number to 1 }
        val last = d.last ?: return null
        val count = d.seasons.firstOrNull { it.number == top.first }?.count ?: 0
        val next = if (top.second < count) top.first to top.second + 1
            else (d.seasons.map { it.number }.filter { it > top.first }.minOrNull() ?: return null) to 1
        return next.takeIf { order.compare(it, last) <= 0 }
    }

    /** IMDb sıralaması için adaylar: Trakt'ta bugüne dek en çok izlenen 300 yapım. */
    fun candidates(type: String): List<Title> =
        (1..3).flatMap { p -> arr("/${kind(type)}/watched/all?extended=full&page=$p&limit=100", 24 * 6).objects().mapNotNull { title(it, type) } }.distinctBy { it.key }

    private val genreNames = mapOf(
        "action" to ("Aksiyon" to "Action"), "adventure" to ("Macera" to "Adventure"), "animation" to ("Animasyon" to "Animation"), "anime" to ("Anime" to "Anime"),
        "comedy" to ("Komedi" to "Comedy"), "crime" to ("Suç" to "Crime"), "documentary" to ("Belgesel" to "Documentary"), "drama" to ("Dram" to "Drama"),
        "family" to ("Aile" to "Family"), "fantasy" to ("Fantastik" to "Fantasy"), "history" to ("Tarih" to "History"), "holiday" to ("Yılbaşı" to "Holiday"),
        "horror" to ("Korku" to "Horror"), "music" to ("Müzik" to "Music"), "musical" to ("Müzikal" to "Musical"), "mystery" to ("Gizem" to "Mystery"),
        "romance" to ("Romantik" to "Romance"), "science-fiction" to ("Bilim kurgu" to "Sci-fi"), "thriller" to ("Gerilim" to "Thriller"), "war" to ("Savaş" to "War"),
        "western" to ("Kovboy" to "Western"), "superhero" to ("Süper kahraman" to "Superhero"), "suspense" to ("Gerilim" to "Suspense"), "short" to ("Kısa film" to "Short"),
        "children" to ("Çocuk" to "Kids"), "reality" to ("Gerçeklik şovu" to "Reality"), "soap" to ("Pembe dizi" to "Soap"), "mini-series" to ("Mini dizi" to "Mini-series"),
        "sporting-events" to ("Spor" to "Sports"), "sports" to ("Spor" to "Sports"), "game-show" to ("Yarışma" to "Game show"), "talk-show" to ("Sohbet programı" to "Talk show"),
        "news" to ("Haber" to "News"), "biography" to ("Biyografi" to "Biography"), "donghua" to ("Donghua" to "Donghua")
    )
    fun genreNames(slugs: List<String>): List<String> = slugs.map { s -> genreNames[s]?.let { (tr, en) -> L(tr, en) } ?: s.replace('-', ' ').replaceFirstChar { it.uppercase() } }.distinct()
}

/**
 * IMDb puanları: IMDb'nin kişisel kullanım için yayımladığı puan dosyası haftada bir indirilir (~9 MB),
 * en az 1000 oy almış yapımların puanları küçük bir dosyada saklanır.
 */
object Imdb {
    private const val SOURCE = "https://datasets.imdbws.com/title.ratings.tsv.gz"
    private const val WEEK = 7L * 24 * 3600_000
    private val file get() = File(App.instance.filesDir, "imdb-puan.bin")
    /** Sıralı: (imdb numarası shl 8) or puan*10. */
    @Volatile private var table: LongArray? = null

    /** Dosya yoksa/eskiyse indirir. Puanlar kullanılabilir durumdaysa true. */
    @Synchronized
    fun ensure(): Boolean {
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < WEEK) { load(); return table != null }
        runCatching {
            val c = Net.open(SOURCE)
            c.connectTimeout = 15_000; c.readTimeout = 60_000
            val rows = try { if (c.responseCode != 200) error("HTTP ${c.responseCode}"); c.inputStream.use { parse(java.util.zip.GZIPInputStream(it, 1 shl 16)) } } finally { c.disconnect() }
            if (rows.size < 10_000) error("eksik dosya: ${rows.size}")
            val buf = java.nio.ByteBuffer.allocate(rows.size * 8)
            rows.forEach { buf.putLong(it) }
            val tmp = File(file.path + ".yeni"); tmp.writeBytes(buf.array()); tmp.renameTo(file)
            table = rows
        }.onFailure { Log.w("Katalog", "IMDb puanları alınamadı: $it"); load() }
        return table != null
    }

    private fun load() {
        if (table != null) return
        runCatching { val b = java.nio.ByteBuffer.wrap(file.readBytes()); table = LongArray(b.remaining() / 8) { b.getLong() } }
    }

    /** "tt0111161 <sekme> 9.3 <sekme> 2900000" satırları; metin nesnesi oluşturmadan okunur (zayıf kutu). */
    fun parse(input: java.io.InputStream, minVotes: Int = 1000): LongArray {
        var out = LongArray(1 shl 17); var n = 0
        val buf = ByteArray(1 shl 16)
        var col = 0; var id = 0L; var rating = 0; var votes = 0; var header = true
        while (true) {
            val r = input.read(buf); if (r < 0) break
            for (i in 0 until r) {
                val ch = buf[i].toInt()
                when {
                    ch == '\n'.code -> {
                        if (!header && votes >= minVotes) { if (n == out.size) out = out.copyOf(n * 2); out[n++] = (id shl 8) or rating.toLong() }
                        header = false; col = 0; id = 0; rating = 0; votes = 0
                    }
                    ch == '\t'.code -> col++
                    ch in 48..57 -> when (col) { 0 -> id = id * 10 + (ch - 48); 1 -> rating = rating * 10 + (ch - 48); 2 -> votes = votes * 10 + (ch - 48) }
                }
            }
        }
        return out.copyOf(n).also { it.sort() }
    }

    fun rating(tt: String?): Float? {
        val t = table ?: return null
        val id = tt?.removePrefix("tt")?.toLongOrNull() ?: return null
        var lo = 0; var hi = t.size - 1
        while (lo <= hi) { val m = (lo + hi) ushr 1; val v = t[m] shr 8; if (v == id) return (t[m] and 0xFF) / 10f; if (v < id) lo = m + 1 else hi = m - 1 }
        return null
    }

    /** Tek bir yapımın IMDb puanı (puan dosyası henüz yüklenmediyse yükler). Arka planda çağrılır. */
    fun lookup(t: Title): Float? = if (t.imdbId == null || !ensure()) null else rating(t.imdbId)

    /** Trakt'ta en çok izlenenler IMDb puanına göre dizilir. */
    suspend fun top(type: String): List<Title> = withContext(Dispatchers.IO) {
        if (!ensure()) throw CatalogError(CatalogError.Kind.NETWORK, "IMDb")
        Catalog.candidates(type).mapNotNull { t -> rating(t.imdbId)?.let { t.copy(imdb = it) } }.sortedByDescending { it.imdb }.take(50).also(Catalog::prefetch)
    }
}

/**
 * Telif süresi dolmuş (ABD'de kamu malı) ya da serbest lisanslı filmler. Internet Archive'daki etiketler her zaman doğru
 * olmadığı için liste elle seçildi; her biri tek tek denetlendi. Anahtar gerektirmez, doğrudan oynar.
 */
object FreeFilms {
    private fun f(id: String, title: String, year: Int, tr: String, en: String) = Title(
        "movie", 0, title, "$year", L(tr, en), "https://archive.org/services/img/$id", "https://archive.org/services/img/$id", 0f, page = "https://archive.org/details/$id"
    )
    val all: List<Title> by lazy { listOf(
        f("Sintel", "Sintel", 2010, "Küçük ejderhasını arayan bir kızın yolculuğu. Blender'ın açık animasyon filmi.", "A girl searches for her baby dragon. An open movie by Blender."),
        f("BigBuckBunny_124", "Big Buck Bunny", 2008, "İri ve iyi kalpli tavşan, kendisine sataşan üç kemirgene ders veriyor.", "A giant, gentle rabbit gets even with three bullying rodents."),
        f("Tears-of-Steel", "Tears of Steel", 2012, "Bir grup savaşçı ve bilim insanı Amsterdam'da dünyayı robotlardan kurtarmaya çalışıyor.", "Warriors and scientists try to save the world from robots in Amsterdam."),
        f("ElephantsDream", "Elephants Dream", 2006, "İki kişi dev ve tuhaf bir makinenin içinde dolaşıyor. İlk açık animasyon filmi.", "Two people explore a strange, giant machine. The first open movie."),
        f("Sita_Sings_the_Blues", "Sita Sings the Blues", 2008, "Ramayana destanı, caz şarkıları ve bir ayrılık hikâyesi iç içe.", "The Ramayana, jazz songs and a break-up story woven together."),
        f("Night.Of.The.Living.Dead_1080p", "Night of the Living Dead", 1968, "Bir çiftlik evine sığınan yedi kişi yaşayan ölülere karşı. Zombi filmlerinin atası.", "Seven people in a farmhouse face the living dead. The film that started it all."),
        f("his_girl_friday", "His Girl Friday", 1940, "Gazete müdürü, eski eşi ve en iyi muhabiri olan kadının evlenip gitmesini önlemeye çalışıyor.", "An editor tries to keep his star reporter and ex-wife from remarrying."),
        f("TheGeneral", "The General", 1927, "Buster Keaton, çalınan lokomotifinin peşinde. Sessiz sinemanın en iyilerinden.", "Buster Keaton chases his stolen locomotive. A silent classic."),
        f("charlie_chaplin_film_fest", "Charlie Chaplin Festival", 1938, "Şarlo'nun en sevilen dört kısa filmi bir arada.", "Four of Chaplin's best-loved short films."),
        f("CarnivalofSouls", "Carnival of Souls", 1962, "Kazadan sağ kurtulan bir kadın terk edilmiş bir lunaparka çekiliyor.", "After surviving a crash, a woman is drawn to an abandoned carnival."),
        f("house_on_haunted_hill_ipod", "House on Haunted Hill", 1959, "Vincent Price, perili evde bir gece kalana para ödülü veriyor.", "Vincent Price offers a reward to anyone who survives a night in a haunted house."),
        f("TheStranger_0", "The Stranger", 1946, "Orson Welles'ten: küçük bir kasabada saklanan bir savaş suçlusunun izinde.", "Orson Welles: a war criminal hides in a small town."),
        f("Detour", "Detour", 1945, "Otostopla yola çıkan bir müzisyenin başı kötü tesadüflerle derde giriyor.", "A hitchhiking musician is trapped by a string of bad luck."),
        f("ScarletStreet", "Scarlet Street", 1945, "Fritz Lang'dan karanlık bir aldatma hikâyesi.", "Fritz Lang's dark tale of deception."),
        f("suddenly", "Suddenly", 1954, "Frank Sinatra, başkana suikast planlayan bir kiralık katil rolünde.", "Frank Sinatra plays a hit man plotting to kill the president."),
        f("meet_john_doe", "Meet John Doe", 1941, "Gazetenin uydurduğu bir adam bütün ülkenin umudu oluyor.", "A man invented by a newspaper becomes the hope of a nation."),
        f("penny_serenade", "Penny Serenade", 1941, "Cary Grant ve Irene Dunne'lı duygusal bir evlilik hikâyesi.", "A moving story of a marriage, with Cary Grant and Irene Dunne."),
        f("royal_wedding", "Royal Wedding", 1951, "Fred Astaire'in tavanda dans ettiği ünlü müzikal.", "The musical where Fred Astaire dances on the ceiling."),
        f("my_favorite_brunette", "My Favorite Brunette", 1947, "Bob Hope yanlışlıkla dedektif sanılan bir fotoğrafçı.", "Bob Hope is a photographer mistaken for a detective."),
        f("TheFlyingDeuces", "The Flying Deuces", 1939, "Laurel ile Hardy yabancılar lejyonunda.", "Laurel and Hardy join the Foreign Legion."),
        f("AfricaScreams", "Africa Screams", 1949, "Abbott ile Costello Afrika'da hazine peşinde.", "Abbott and Costello go treasure hunting in Africa."),
        f("secret_weapon", "Sherlock Holmes and the Secret Weapon", 1943, "Basil Rathbone'lu Holmes, gizli bir silahın peşinde.", "Basil Rathbone's Holmes hunts for a secret weapon."),
        f("dressed_to_kill", "Sherlock Holmes: Dressed to Kill", 1946, "Üç müzik kutusunda saklı bir sır ve Sherlock Holmes.", "A secret hidden in three music boxes, and Sherlock Holmes."),
        f("JungleBook", "Jungle Book", 1942, "Ormanda büyüyen Mowgli'nin hikâyesi, renkli klasik uyarlama.", "The colorful classic adaptation of Mowgli's story."),
        f("gullivers_travels1939", "Gulliver's Travels", 1939, "Güliver'in cüceler ülkesindeki macerası, uzun metraj çizgi film.", "Gulliver among the Lilliputians, a feature-length cartoon."),
        f("little_princess", "The Little Princess", 1939, "Shirley Temple, babasını savaşta kaybettiği söylenen küçük kız.", "Shirley Temple as a girl told her father was lost in the war."),
        f("mclintok_widescreen", "McLintock!", 1963, "John Wayne ve Maureen O'Hara'lı neşeli bir kovboy komedisi.", "A rowdy western comedy with John Wayne and Maureen O'Hara."),
        f("ThePhantomoftheOpera", "The Phantom of the Opera", 1925, "Lon Chaney'in unutulmaz Operadaki Hayalet'i.", "Lon Chaney's unforgettable Phantom."),
        f("DasKabinettdesDoktorCaligariTheCabinetofDrCaligari", "The Cabinet of Dr. Caligari", 1920, "Dışavurumcu sinemanın başyapıtı, sessiz korku.", "The masterpiece of expressionist silent horror."),
        f("BattleshipPotemkin", "Battleship Potemkin", 1925, "Eisenstein'ın sinema tarihini değiştiren filmi.", "Eisenstein's film that changed cinema."),
        f("lost_world", "The Lost World", 1925, "Dinozorların yaşadığı gizli bir yayla. İlk büyük dinozor filmi.", "A hidden plateau of dinosaurs. The first great dinosaur film.")
    ) }
    /** Filmin oynatılabilir dosyaları; ilk sıradaki en iyi kalite, diğerleri yedek. */
    fun media(t: Title): Media? {
        val id = t.page!!.substringAfterLast('/')
        val (code, body) = Catalog.http("https://archive.org/metadata/$id")
        if (code != 200) return null
        val opts = files(JSONObject(String(body, Charsets.UTF_8)), id)
        return if (opts.isEmpty()) null else Media(t.page, t.title, t.poster, 0, "Internet Archive", "archive.org", false, opts, emptyList(), emptyList())
    }

    fun files(o: JSONObject, id: String): List<StreamOption> = o.optJSONArray("files").objects()
        .filter { it.optString("name").endsWith(".mp4", true) && it.optString("private") != "true" }
        .map { f -> Triple(f.optString("name"), f.optString("height").toIntOrNull() ?: 0, f.optString("size").toLongOrNull() ?: 0L) }
        .filter { it.second in 0..1080 }
        .sortedWith(compareByDescending<Triple<String, Int, Long>> { it.second }.thenByDescending { it.third })
        .take(5).map { (n, h, size) ->
            StreamOption((if (h > 0) "${h}p" else "MP4") + " · ${size / 1048576} MB", h, "https://archive.org/download/$id/" + n.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") })
        }

    val row by lazy { CatalogRow("ucretsiz", L("Ücretsiz klasikler · hemen oynar", "Free classics · play right away")) { if (it > 1) emptyList() else all } }
}
