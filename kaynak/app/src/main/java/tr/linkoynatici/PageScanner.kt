package tr.linkoynatici

import android.util.Base64
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jsoup.Jsoup
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * yt-dlp'nin desteklemediği sayfalarda HTML'i ve içindeki betikleri tarayıp
 * doğrudan video dosyalarını (.mp4, .mkv, .webm, .m3u8, .mpd) bulur.
 *
 * Genel (siteye özel olmayan) teknikler:
 *  - <video>/<source>, og:video, data-* öznitelikleri, betiklerdeki adresler
 *  - Gömülü çerçeveler (iframe) iki seviye derinliğe kadar; her çerçeve, kendisini gömen sayfayı Referer olarak alır
 *  - Betik içinde yazılan çerçeveler ("<iframe src=..." metinleri, embed_url alanları)
 *  - Sıkıştırılmış "eval(function(p,a,c,k,e,d)" betiklerini açar
 *  - atob("...") ile base64 yazılmış adresleri çözer
 * Bunlar yetmezse [WebSniffer] sayfayı gerçek bir tarayıcıda açıp oynatıcının isteğini yakalar.
 */
object PageScanner {

    const val UA = "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    private val EXTS = listOf("mp4", "mkv", "webm", "m3u8", "mpd", "mov", "m4v", "ts")
    private val URL_RE = Regex("""https?:(?://|\\/\\/)[^\s"'<>()\\]+?\.(?:mp4|mkv|webm|m3u8|mpd|mov|m4v)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
    private val REL_RE = Regex("""["'](/[^"'\s<>]+?\.(?:mp4|mkv|webm|m3u8|mpd|m4v))(?:\?[^"'\s<>]*)?["']""", RegexOption.IGNORE_CASE)
    private val IFRAME_TXT_RE = Regex("""<iframe[^>]+?(?:data-)?src\s*=\s*\\?["']([^"'\\]+)\\?["']""", RegexOption.IGNORE_CASE)
    private val EMBED_KEY_RE = Regex("""["'](?:embed_url|embedUrl|iframe|iframe_url|player_url|embed)["']\s*:\s*["'](https?:[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATOB_RE = Regex("""atob\(\s*["']([A-Za-z0-9+/=]{16,})["']\s*\)""")
    private val PACKED_RE = Regex("""eval\(function\(p,a,c,k,e,[rd]\).*?\}\(\s*'(.*?)'\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*'(.*?)'\.split\('\|'\)""", RegexOption.DOT_MATCHES_ALL)

    private const val MAX_FETCHES = 14

    /** Link doğrudan bir video dosyası mı? */
    fun directExt(url: String): String? {
        val path = runCatching { URI(url).path.orEmpty() }.getOrDefault(url).lowercase(Locale.ROOT)
        return EXTS.firstOrNull { path.endsWith(".$it") }
    }

    fun guessExt(u: String): String? {
        val l = u.lowercase(Locale.ROOT)
        return EXTS.firstOrNull { l.contains(".$it?") || l.contains(".$it&") || l.contains(".$it/") && it == "m3u8" }
    }

    fun fileName(url: String): String {
        val p = runCatching { URI(url).path.orEmpty() }.getOrDefault(url)
        val n = p.substringAfterLast('/').ifEmpty { url }
        return runCatching { URLDecoder.decode(n, "UTF-8") }.getOrDefault(n)
    }

    fun origin(url: String): String? = runCatching {
        val u = URI(url); if (u.scheme == null || u.host == null) null
        else u.scheme + "://" + u.host + (if (u.port > 0) ":${u.port}" else "")
    }.getOrNull()

    fun hostOf(url: String): String = runCatching { URI(url).host.orEmpty().lowercase(Locale.ROOT).removePrefix("www.") }.getOrDefault("")

    suspend fun scan(pageUrl: String): Pair<List<FoundFile>, String?> = coroutineScope {
        val budget = AtomicInteger(MAX_FETCHES)
        val (html, finalUrl, contentType) = fetch(pageUrl)
        budget.decrementAndGet()
        // Link aslında bir video dosyası olabilir (uzantısız sunucu linkleri)
        if (contentType.startsWith("video/") || contentType.contains("mpegurl")) {
            val ext = if (contentType.contains("mpegurl")) "m3u8" else contentType.substringAfter('/').substringBefore(';')
            return@coroutineScope listOf(FoundFile(finalUrl, fileName(finalUrl), ext, pageUrl)) to null
        }
        val found = LinkedHashMap<String, FoundFile>()
        val seen = HashSet<String>().apply { add(finalUrl) }
        // (çerçeve adresi, onu gömen sayfa)
        var frames = collect(html, finalUrl, found, "sayfa").filter { seen.add(it) }.map { it to finalUrl }

        // Gömülü çerçeveler: iki seviye derinlik, toplam istek sınırlı
        for (level in 1..2) {
            if (frames.isEmpty() || budget.get() <= 0) break
            val batch = frames.take(budget.get().coerceAtMost(6))
            val results = batch.map { (src, parent) ->
                async {
                    budget.decrementAndGet()
                    runCatching {
                        val (h2, u2, ct2) = fetch(src, referer = parent)
                        val m = LinkedHashMap<String, FoundFile>()
                        val next = if (ct2.startsWith("video/") || ct2.contains("mpegurl")) {
                            val hdr = mapOf("Referer" to parent) + (origin(parent)?.let { mapOf("Origin" to it) } ?: emptyMap())
                            m[u2] = FoundFile(u2, fileName(u2), if (ct2.contains("mpegurl")) "m3u8" else ct2.substringAfter('/'), parent, hdr, "çerçeve")
                            emptyList()
                        } else collect(h2, u2, m, "çerçeve").map { it to u2 }
                        m.values.toList() to next
                    }.getOrElse { emptyList<FoundFile>() to emptyList() }
                }
            }.awaitAll()
            results.forEach { (files, _) -> files.forEach { found.putIfAbsent(it.url, it) } }
            frames = results.flatMap { it.second }.filter { seen.add(it.first) }
        }

        val title = Regex("""<title[^>]*>([^<]{1,200})</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?.let { org.jsoup.parser.Parser.unescapeEntities(it, false).trim() }?.takeIf { it.isNotEmpty() }
        collapseHls(rank(found.values)) to title
    }

    /** Önce yayın listeleri ve büyük biçimler; reklam gibi görünenler sona. */
    fun rank(files: Collection<FoundFile>): List<FoundFile> =
        files.sortedWith(compareBy<FoundFile>(
            { if (looksLikeAd(it.url)) 1 else 0 },
            { listOf("m3u8", "mpd", "mp4", "mkv", "webm").indexOf(it.ext).let { i -> if (i < 0) 9 else i } }
        ))

    /**
     * HLS ana listesi bulunduysa, onun içindeki kalite listelerini ayrıca gösterme
     * (kalite zaten oynatıcının içinden seçilir).
     */
    fun collapseHls(files: List<FoundFile>): List<FoundFile> {
        val variants = HashSet<String>()
        files.filter { it.ext == "m3u8" && it.url !in variants }.take(6).forEach { f ->
            runCatching {
                val c = Net.open(f.url).apply {
                    connectTimeout = 8000; readTimeout = 8000
                    setRequestProperty("User-Agent", f.headers["User-Agent"] ?: UA)
                    f.headers.forEach { (k, v) -> if (!k.equals("User-Agent", true)) setRequestProperty(k, v) }
                }
                val body = c.inputStream.use { String(it.readNBytesCompat(512 * 1024), Charsets.UTF_8) }
                c.disconnect()
                if (body.contains("#EXT-X-STREAM-INF")) {
                    body.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                        .forEach { line -> absolute(f.url, line)?.let(variants::add) }
                    Regex("""URI="([^"]+)"""").findAll(body).forEach { m -> absolute(f.url, m.groupValues[1])?.let(variants::add) }
                }
            }
        }
        return if (variants.isEmpty()) files else files.filter { it.url !in variants }
    }

    /** Sayfa başlığından site adı ve "izle", "full hd" gibi ekleri ayıklar. */
    fun cleanTitle(title: String, pageUrl: String): String {
        val label = PageScanner.hostOf(pageUrl).substringBeforeLast('.').substringAfterLast('.').lowercase(Locale.ROOT)
        val parts = title.split(" | ", " - ", " – ", " — ", " : ", " :: ").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val noise = listOf("download", "streaming", "watch", "online", "free", "full hd izle", "film izle", "izle", "türkçe dublaj")
        while (parts.size > 1) {
            val last = parts.last().lowercase(Locale.ROOT)
            if ((label.length >= 3 && last.contains(label)) || noise.any { last.contains(it) } || last.contains('.')) parts.removeAt(parts.size - 1) else break
        }
        return parts.joinToString(" - ").ifEmpty { title }
    }

    fun looksLikeAd(u: String): Boolean {
        val l = u.lowercase(Locale.ROOT)
        return listOf("/ads/", "/ad/", "vast", "preroll", "pre-roll", "doubleclick", "adserver", "/banner", "popunder", "imasdk", "googlevideo.com", "youtube.com/", "youtu.be/", "ytimg.com", "fragman", "trailer").any { l.contains(it) }
    }

    /** Sayfadaki video adreslerini [out]'a ekler, taranacak çerçeve adreslerini döner. */
    private fun collect(html: String, base: String, out: MutableMap<String, FoundFile>, via: String): List<String> {
        val doc = Jsoup.parse(html, base)
        val hdr = mapOf("Referer" to base) + (origin(base)?.let { mapOf("Origin" to it) } ?: emptyMap())
        fun add(raw: String?) {
            if (raw.isNullOrBlank()) return
            val abs = absolute(base, raw.trim().replace("\\/", "/").replace("&amp;", "&")) ?: return
            if (!abs.startsWith("http")) return
            val ext = directExt(abs) ?: guessExt(abs) ?: return
            if (ext == "ts") return // tek bir HLS parçası, oynatılacak bir şey değil
            out.putIfAbsent(abs, FoundFile(abs, fileName(abs), ext, base, hdr, via))
        }
        doc.select("video[src], audio[src], source[src], video source[src]").forEach { add(it.attr("src")) }
        doc.select("a[href]").forEach { a -> val h = a.attr("href"); if (directExt(absolute(base, h) ?: h) != null) add(h) }
        doc.select("meta[property=og:video], meta[property=og:video:url], meta[property=og:video:secure_url], meta[name=twitter:player:stream]")
            .forEach { add(it.attr("content")) }
        doc.select("[data-src], [data-video], [data-file], [data-url], [data-hls], [data-stream]").forEach { el ->
            listOf("data-src", "data-video", "data-file", "data-url", "data-hls", "data-stream").forEach { k -> el.attr(k).takeIf { it.isNotBlank() }?.let(::add) }
        }

        // Betik metni: düz, sıkıştırılmış (packer) ve base64 içerikler
        val texts = mutableListOf(html)
        PACKED_RE.findAll(html).take(8).forEach { m -> unpack(m)?.let { texts += it } }
        ATOB_RE.findAll(html).take(40).forEach { m ->
            runCatching { String(Base64.decode(m.groupValues[1], Base64.DEFAULT), Charsets.UTF_8) }.getOrNull()
                ?.takeIf { it.contains("http") || it.contains("<iframe") }?.let { texts += it }
        }
        val frames = LinkedHashSet<String>()
        for (raw in texts) {
            val t = raw.replace("\\/", "/").replace("\\u002F", "/", ignoreCase = true).replace("\\u0026", "&", ignoreCase = true)
            URL_RE.findAll(t).forEach { add(it.value) }
            REL_RE.findAll(t).forEach { add(it.groupValues[1]) }
            IFRAME_TXT_RE.findAll(t).forEach { m -> absolute(base, m.groupValues[1])?.let(frames::add) }
            EMBED_KEY_RE.findAll(t).forEach { m -> frames += m.groupValues[1] }
        }
        doc.select("iframe[src], iframe[data-src], iframe[data-lazy-src]").forEach {
            val s = it.attr("src").takeIf { v -> v.isNotBlank() && v != "about:blank" } ?: it.attr("data-src").ifEmpty { it.attr("data-lazy-src") }
            absolute(base, s)?.let(frames::add)
        }
        return frames.filter { it.startsWith("http") && !looksLikeAd(it) && directExt(it) == null }
    }

    /** Dean Edwards "packer" ile sıkıştırılmış betiği açar (yaygın, genel bir sıkıştırma biçimi). */
    private fun unpack(m: MatchResult): String? = runCatching {
        val payload = m.groupValues[1].replace("\\'", "'").replace("\\\\", "\\")
        val radix = m.groupValues[2].toInt()
        val count = m.groupValues[3].toInt()
        val words = m.groupValues[4].split('|')
        fun enc(n: Int): String {
            val digits = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
            if (n == 0) return "0"
            var x = n; val sb = StringBuilder()
            while (x > 0) { sb.append(digits[x % radix]); x /= radix }
            return sb.reverse().toString()
        }
        val dict = HashMap<String, String>()
        for (i in 0 until count) {
            val k = if (radix <= 62) enc(i) else i.toString()
            dict[k] = words.getOrNull(i)?.ifEmpty { k } ?: k
        }
        Regex("""\b\w+\b""").replace(payload) { w -> dict[w.value] ?: w.value }
    }.getOrNull()

    private fun absolute(base: String, raw: String): String? = runCatching {
        if (raw.isBlank()) null
        else if (raw.startsWith("//")) "https:$raw" else URL(URL(base), raw).toString()
    }.getOrNull()

    private fun fetch(url: String, referer: String? = null): Triple<String, String, String> {
        var current = url
        repeat(6) {
            val c = Net.open(current).apply {
                instanceFollowRedirects = false
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
                setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                referer?.let { setRequestProperty("Referer", it) }
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: return Triple("", current, "")
                current = URL(URL(current), loc).toString()
                c.disconnect()
                return@repeat
            }
            val ct = c.contentType.orEmpty().lowercase(Locale.ROOT)
            if (ct.startsWith("video/") || ct.contains("mpegurl")) {
                c.disconnect(); return Triple("", current, ct)
            }
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { s ->
                // Çok büyük sayfaları kes (en fazla 3 MB)
                val buf = s.readNBytesCompat(3 * 1024 * 1024)
                String(buf, Charsets.UTF_8)
            }.orEmpty()
            c.disconnect()
            return Triple(body, current, ct)
        }
        return Triple("", current, "")
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val b = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = read(b); if (n < 0) break
            out.write(b, 0, n)
        }
        return out.toByteArray()
    }
}
