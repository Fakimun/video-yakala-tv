package tr.linkoynatici

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Bulunan bir altyazı. */
data class SubtitleHit(val language: String, val name: String, val url: String, val forDeaf: Boolean) {
    val label get() = Resolver.langName(language) + (if (forDeaf) L(" (işitme engelli)", " (SDH)") else "") + " · " + name
}

/**
 * İnternetten altyazı arama. Katalogdan açılan videolarda anahtarsız OpenSubtitles (Stremio eklentisi) kullanılır;
 * isteğe bağlı SubDL anahtarı varsa onun sonuçları da eklenir ve katalog dışı videolarda adla arama yapılır.
 */
object Subtitles {
    private val API = BuildConfig.TEST_BASE.ifEmpty { "https://api.subdl.com" } + "/api/v1/subtitles"
    private val FILES = BuildConfig.TEST_BASE.ifEmpty { "https://dl.subdl.com" }
    private val OPEN = BuildConfig.TEST_BASE.ifEmpty { "https://opensubtitles-v3.strem.io" }
    /** Anahtarsız kaynağın dosyaları yalnız bu adreslerden indirilir. */
    private val openFiles = Regex("""^https://[a-z0-9-]+\.strem\.io/""")
    private val dir: File get() = File(App.instance.filesDir, "altyazi").apply { mkdirs() }
    private val unsafe = Regex("""[<>{}\[\]'"`´’;\\/]""")

    /** Aranan diller, tercih sırasıyla. */
    private val languages get() = if (Lang.isTr) listOf("TR", "EN") else listOf("EN")

    class SubError(message: String) : Exception(message)

    private fun query(p: Map<String, String>): JSONObject {
        val q = (p + mapOf("api_key" to Keys.subs, "languages" to languages.joinToString(","), "subs_per_page" to "30", "releases" to "1", "unpack" to "1"))
            .entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val (code, body) = try { Catalog.http("$API?$q", mapOf("User-Agent" to "VideoYakala/${BuildConfig.VERSION_NAME}")) }
            catch (e: Exception) { throw SubError(L("Altyazı sitesine bağlanılamadı.", "Could not reach the subtitle site.")) }
        val o = runCatching { JSONObject(String(body, Charsets.UTF_8)) }.getOrElse { JSONObject() }
        when (code) {
            200 -> return o
            403, 401 -> throw SubError(L("Altyazı anahtarı geçersiz. Telefon sayfasından yeniden girin.", "The subtitle key is not valid. Enter it again on the phone page."))
            429 -> throw SubError(L("Günlük altyazı sınırına ulaşıldı. Yarın yeniden deneyin.", "Daily subtitle limit reached. Try again tomorrow."))
            404, 400 -> return o
            else -> throw SubError(L("Altyazı sitesi yanıt vermedi", "The subtitle site did not answer") + " ($code)")
        }
    }

    /** Anahtar çalışıyor mu? İnternet yoksa istisna. */
    fun checkKey(key: String): Boolean =
        Catalog.http("$API?api_key=${URLEncoder.encode(key, "UTF-8")}&film_name=Inception&type=movie&languages=EN").first.let { it != 401 && it != 403 }

    /** Arama yapılabilir mi? Katalogdan açılan videoda her zaman; diğerlerinde SubDL anahtarı gerekir. */
    fun canSearch(tag: Tag?) = imdbOf(tag) != null || Keys.subs.isNotBlank()

    private fun imdbOf(tag: Tag?) = (tag?.imdbId ?: tag?.title?.imdbId)?.takeIf { it.startsWith("tt") }

    /** Katalogdan açılan videoda kimlikle, diğerlerinde [name] ile arar. */
    fun search(tag: Tag?, name: String): List<SubtitleHit> {
        val hits = ArrayList<SubtitleHit>()
        var failure: SubError? = null
        imdbOf(tag)?.let { tt -> runCatching { hits += open(tt, tag!!) }.onFailure { failure = it as? SubError ?: SubError(L("Altyazı sitesine bağlanılamadı.", "Could not reach the subtitle site.")) } }
        if (Keys.subs.isNotBlank()) {
            val p = HashMap<String, String>()
            if (tag != null) {
                p["type"] = if (tag.title.isTv) "tv" else "movie"
                p["imdb_id"] = imdbOf(tag) ?: ""
                if (p["imdb_id"].isNullOrEmpty()) p["film_name"] = tag.title.title
                if (tag.isEpisode) { p["season_number"] = "${tag.season}"; p["episode_number"] = "${tag.episode}" }
            } else p["film_name"] = name.replace(unsafe, " ").replace(Regex("\\s+"), " ").trim().take(80)
            p.values.removeAll { it.isEmpty() }
            try { hits += parse(query(p), tag) } catch (e: SubError) { if (hits.isEmpty()) failure = e }
        }
        if (hits.isEmpty()) failure?.let { throw it }
        return hits.distinctBy { it.url }.sortedWith(compareBy({ languages.indexOf(it.language.uppercase()).let { i -> if (i < 0) 9 else i } }, { it.forDeaf }))
    }

    /** OpenSubtitles (Stremio eklentisi): anahtar istemez, IMDb kimliğiyle arar; dosyaları UTF-8'e çevrilmiş verir. */
    private fun open(tt: String, tag: Tag): List<SubtitleHit> {
        val path = if (tag.isEpisode) "series/$tt:${tag.season}:${tag.episode}" else "movie/$tt"
        val (code, body) = try { Catalog.http("$OPEN/subtitles/$path.json", mapOf("User-Agent" to "VideoYakala/${BuildConfig.VERSION_NAME}")) }
            catch (e: Exception) { throw SubError(L("Altyazı sitesine bağlanılamadı.", "Could not reach the subtitle site.")) }
        if (code != 200) throw SubError(L("Altyazı sitesi yanıt vermedi", "The subtitle site did not answer") + " ($code)")
        val want = languages.map { it.lowercase() }
        return runCatching { JSONObject(String(body, Charsets.UTF_8)) }.getOrElse { JSONObject() }.optJSONArray("subtitles").objects().mapNotNull { s ->
            val lang = when (s.optString("lang")) { "tur" -> "tr"; "eng" -> "en"; else -> return@mapNotNull null }
            if (lang !in want) return@mapNotNull null
            val url = s.str("url")?.takeIf { openFiles.containsMatchIn(it) } ?: return@mapNotNull null
            SubtitleHit(lang, (s.str("movieReleaseName") ?: s.str("subtitleFileName") ?: "OpenSubtitles").removeSuffix(".srt"), url, false)
        }.take(20)
    }

    fun parse(o: JSONObject, tag: Tag?): List<SubtitleHit> {
        val hits = o.optJSONArray("subtitles").objects().mapNotNull { s ->
            val code = s.optString("language").ifEmpty { s.optString("lang") }.uppercase().take(2)
            val lang = if (code == "TU") "tr" else code.lowercase()
            var url = s.str("url") ?: return@mapNotNull null
            var name = s.str("release_name") ?: s.optString("name")
            if (tag?.isEpisode == true) {
                val e = s.optInt("episode")
                val whole = s.optBoolean("full_season") || s.optInt("episode_end") > s.optInt("episode_from", 0)
                if (whole) {
                    // Sezon paketi: sunucu bölümü ayrı dosya olarak veriyorsa onu kullan, yoksa paketin içinden seçilir
                    s.optJSONArray("unpack_files").objects().firstOrNull { f -> episodeOf(f.optString("name"))?.let { it == tag.episode } ?: (f.optInt("episode") == tag.episode) }
                        ?.let { f -> f.str("url")?.let { url = it }; f.str("name")?.let { name = it } }
                } else if (e > 0 && e != tag.episode) return@mapNotNull null
            }
            SubtitleHit(lang, name, url, s.optBoolean("hi"))
        }
        return hits.distinctBy { it.url }.sortedWith(compareBy({ languages.indexOf(it.language.uppercase()).let { i -> if (i < 0) 9 else i } }, { it.forDeaf }))
    }

    private val episodePattern = Regex("""(?i)(?:s\d{1,2}[ ._-]*e|\d{1,2}x|\bep?\.?[ ._-]*|\bbölüm[ ._-]*)(\d{1,3})""")
    fun episodeOf(name: String): Int? = episodePattern.find(name)?.groupValues?.get(1)?.toIntOrNull()

    /** Altyazıyı indirip UTF-8 dosya olarak saklar. */
    fun download(h: SubtitleHit, episode: Int): File {
        var u = if (h.url.startsWith("http")) h.url else FILES + (if (h.url.startsWith("/")) "" else "/") + h.url
        val keyless = openFiles.containsMatchIn(u) || (BuildConfig.TEST_BASE.isNotEmpty() && "/download/" in u)
        if (!keyless && !u.startsWith("$FILES/")) throw SubError(L("Altyazı indirilemedi.", "Could not download the subtitles."))
        if (!keyless && "api_key=" !in u) u += (if ('?' in u) "&" else "?") + "api_key=" + URLEncoder.encode(Keys.subs, "UTF-8")
        val (code, body) = try { Catalog.http(u, mapOf("User-Agent" to "VideoYakala/${BuildConfig.VERSION_NAME}")) } catch (e: Exception) { 0 to ByteArray(0) }
        if (code == 429) throw SubError(L("Günlük altyazı sınırına ulaşıldı. Yarın yeniden deneyin.", "Daily subtitle limit reached. Try again tomorrow."))
        val (name, raw) = (if (code == 200) extract(body, h.name, episode) else null) ?: throw SubError(L("Altyazı indirilemedi.", "Could not download the subtitles."))
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(60)?.forEach { it.delete() }
        val ext = name.substringAfterLast('.', "srt").lowercase().takeIf { it in EXT } ?: "srt"
        val id = MessageDigest.getInstance("SHA-1").digest((h.url.substringBefore('?') + episode).toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        return File(dir, "${h.language}-$id.$ext").apply { writeText(decode(raw)) }
    }

    private val EXT = setOf("srt", "vtt", "ass", "ssa")
    private const val MAX = 4 * 1024 * 1024

    /** Sıkıştırılmış paketten doğru altyazıyı (dizide bölüm numarasına göre) çıkarır; düz dosyaysa olduğu gibi verir. */
    fun extract(body: ByteArray, name: String, episode: Int): Pair<String, ByteArray>? {
        if (body.size < 4) return null
        if (body[0] != 'P'.code.toByte() || body[1] != 'K'.code.toByte()) {
            // Sıkıştırılmamış altyazı; RAR ya da hata sayfası gelirse kabul etme
            val head = String(body, 0, minOf(body.size, 3000), Charsets.ISO_8859_1)
            return if ("-->" in head || "[Script Info]" in head) name to body else null
        }
        val files = ArrayList<Pair<String, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(body)).use { z ->
            while (files.size < 200) {
                val e = z.nextEntry ?: break
                if (e.isDirectory || e.name.substringAfterLast('.').lowercase() !in EXT) continue
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384)
                while (out.size() <= MAX) { val n = z.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                if (out.size() <= MAX) files += e.name.substringAfterLast('/') to out.toByteArray()
            }
        }
        if (episode > 0 && files.size > 1) return files.firstOrNull { episodeOf(it.first) == episode }
        return files.firstOrNull()
    }

    /** Türkçe altyazılar sıkça eski Windows kodlamasıyla gelir; harfler bozulmasın. */
    fun decode(b: ByteArray): String {
        if (b.size > 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size > 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        return runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
        }.getOrElse { String(b, Charset.forName("windows-1254")) }.removePrefix("﻿")
    }

    private val stamp = Regex("""(\d{1,2}):(\d{2}):(\d{2})([,.])(\d{3})""")

    /** Altyazının tüm zamanlarını kaydırır (srt ve saatli vtt). */
    fun shiftText(text: String, ms: Long): String = text.lineSequence().joinToString("\n") { line ->
        if ("-->" !in line) line else stamp.replace(line) { m ->
            val (h, mi, s, sep, f) = m.destructured
            val t = (((h.toLong() * 60 + mi.toLong()) * 60 + s.toLong()) * 1000 + f.toLong() + ms).coerceAtLeast(0)
            "%02d:%02d:%02d%s%03d".format(java.util.Locale.US, t / 3600000, t / 60000 % 60, t / 1000 % 60, sep, t % 1000)
        }
    }

    fun canShift(f: File) = f.extension == "srt" || f.extension == "vtt"

    /** Kaydırılmış kopya; oynatıcı bunu açar, asıl dosya değişmez. */
    fun shifted(f: File, ms: Long): File =
        if (ms == 0L) f else File(App.instance.cacheDir, "kaydirilmis-${f.nameWithoutExtension}.${f.extension}").apply { writeText(shiftText(f.readText(), ms)) }
}
