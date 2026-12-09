package tr.linkoynatici

import android.media.MediaCodecList
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * Link çözücü:
 *  1) Doğrudan dosya linki ise (.mp4/.mkv/.m3u8/...) hemen oynatılabilir seçenek döner.
 *  2) yt-dlp ile çözmeyi dener (başlık, küçük resim, kalite, ses dili, altyazı).
 *  3) yt-dlp desteklemezse sayfayı tarayıp içindeki video dosyalarını listeler.
 */
object Resolver {

    @Volatile var currentProcessId: String? = null

    fun cancel() {
        currentProcessId?.let { runCatching { YoutubeDL.getInstance().destroyProcessById(it) } }
    }

    suspend fun resolve(url: String, onStage: (String) -> Unit): ResolveResult = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            return@withContext ResolveResult.Failed(L("Bu bir video linki değil. Link http:// veya https:// ile başlamalı.", "This is not a video link. Links start with http:// or https://."))
        }

        // 1) Doğrudan dosya
        PageScanner.directExt(clean)?.let { ext ->
            return@withContext ResolveResult.Video(directMedia(clean, ext, clean))
        }

        // 2) yt-dlp
        onStage(L("Hazırlanıyor…", "Getting ready…"))
        val initErr = App.instance.ytdlpReady.await()
        var ytdlpError: String? = initErr
        if (initErr == null) {
            onStage(
                if (isYouTube(clean)) L("YouTube videosu açılıyor… (ilk seferde 1 dakika kadar sürebilir)", "Opening YouTube video… (the first time can take about a minute)")
                else L("Site inceleniyor…", "Checking the site…")
            )
            val r = runYtdlp(clean)
            when (r) {
                is YtdlpOutcome.Ok -> {
                    val parsed = parse(clean, r.json)
                    if (parsed != null) return@withContext parsed
                    ytdlpError = "no playable formats"
                }
                is YtdlpOutcome.Error -> ytdlpError = r.message
                YtdlpOutcome.Canceled -> return@withContext ResolveResult.Failed("", canceled = true)
            }
        }

        // 3) Sayfa taraması (HTML, betikler, gömülü çerçeveler)
        onStage(L("Sayfadaki videolar aranıyor…", "Searching the page for videos…"))
        val (scanned, pageTitle) = runCatching { PageScanner.scan(clean) }
            .onFailure { android.util.Log.w("LinkOynatici", "Sayfa taraması: $it") }
            .getOrElse { emptyList<FoundFile>() to null }
        if (scanned.any { !PageScanner.looksLikeAd(it.url) }) {
            return@withContext ResolveResult.Scanned(clean, scanned, ytdlpError, pageTitle)
        }

        // 4) Sayfayı görünmeyen bir tarayıcıda açıp oynatıcının isteğini yakala
        onStage(L("Sayfa açılıp video bekleniyor… (en fazla 35 sn)", "Opening the page and waiting for the video… (up to 35 s)"))
        val sniffed = runCatching { WebSniffer.sniff(clean) }
            .onFailure { android.util.Log.w("LinkOynatici", "WebSniffer: $it") }
            .getOrNull()
        val all = LinkedHashMap<String, FoundFile>()
        sniffed?.files?.forEach { all.putIfAbsent(it.url, it) }
        scanned.forEach { all.putIfAbsent(it.url, it) }
        if (all.isNotEmpty()) {
            val list = PageScanner.collapseHls(PageScanner.rank(all.values))
            return@withContext ResolveResult.Scanned(clean, list, ytdlpError, sniffed?.title ?: pageTitle)
        }

        ResolveResult.Failed(
            L("Bu sayfada video kendiliğinden bulunamadı. Çoğu sitede şu yol işe yarar: sayfayı TV tarayıcısında açın, videoyu oynatın; " +
                "video yakalanınca üstteki \"İzle\" düğmesi yanar.",
                "The video on this page could not be found automatically. On most sites this works: open the page in the TV browser and start the video; " +
                "when it is caught, the \"Watch\" button at the top lights up."),
            detail = ytdlpError
        )
    }

    private sealed class YtdlpOutcome {
        data class Ok(val json: JSONObject) : YtdlpOutcome()
        data class Error(val message: String) : YtdlpOutcome()
        object Canceled : YtdlpOutcome()
    }

    private fun isYouTube(u: String): Boolean {
        val h = runCatching { java.net.URI(u).host.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
        return h == "youtu.be" || h.endsWith("youtube.com") || h.endsWith("youtube-nocookie.com")
    }

    private fun runYtdlp(url: String): YtdlpOutcome {
        val pid = UUID.randomUUID().toString()
        currentProcessId = pid
        return try {
            val req = YoutubeDLRequest(url)
                .addOption("--dump-single-json")
                .addOption("--no-playlist")
                .addOption("--flat-playlist")
                .addOption("--socket-timeout", 20)
                .addOption("--no-update")
                // YouTube oynatıcı betiği ve çözülmüş doğrulamalar önbellekte tutulsun: sonraki çözmeler çok daha hızlı
                .addOption("--cache-dir", java.io.File(App.instance.filesDir, "ytdlp-cache").absolutePath)
            val t0 = System.currentTimeMillis()
            val resp = YoutubeDL.getInstance().execute(req, pid)
            android.util.Log.i("LinkOynatici", "yt-dlp ${System.currentTimeMillis() - t0} ms, exit=${resp.exitCode}")
            val out = resp.out.trim()
            if (out.startsWith("{")) YtdlpOutcome.Ok(JSONObject(out))
            else YtdlpOutcome.Error(shortErr(resp.err))
        } catch (e: YoutubeDL.CanceledException) {
            YtdlpOutcome.Canceled
        } catch (e: Throwable) {
            android.util.Log.w("LinkOynatici", "yt-dlp hata: ${(e.message ?: e.toString()).take(1500)}")
            YtdlpOutcome.Error(shortErr(e.message ?: e.toString()))
        } finally {
            currentProcessId = null
        }
    }

    private fun shortErr(s: String?): String {
        val line = s.orEmpty().lines().lastOrNull { it.contains("ERROR") } ?: s.orEmpty().lines().lastOrNull { it.isNotBlank() }
        return (line ?: "unknown error").removePrefix("ERROR: ").take(300)
    }

    // ------------------------------------------------------------------ yt-dlp JSON → model

    private fun parse(pageUrl: String, j: JSONObject): ResolveResult? {
        if (j.optString("_type") == "playlist") {
            val entries = j.optJSONArray("entries") ?: JSONArray()
            val list = (0 until entries.length()).mapNotNull { i ->
                val e = entries.optJSONObject(i) ?: return@mapNotNull null
                val u = e.optString("url").ifEmpty { e.optString("webpage_url") }
                if (u.isEmpty()) null else PlaylistEntry(fixUrl(u, e), e.optString("title").ifEmpty { "Video ${i + 1}" })
            }
            if (list.isEmpty()) return null
            return ResolveResult.Playlist(j.optString("title").ifEmpty { L("Oynatma listesi", "Playlist") }, pageUrl, list)
        }

        val topHeaders = headers(j.optJSONObject("http_headers"))
        val formats = j.optJSONArray("formats") ?: JSONArray()
        val options = mutableListOf<StreamOption>()
        val audioOnly = mutableListOf<JSONObject>()
        val videoOnly = mutableListOf<JSONObject>()
        var hlsMaster: String? = null
        var dashMaster: String? = null
        var hlsHeaders = topHeaders
        var dashHeaders = topHeaders

        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val proto = f.optString("protocol")
            val url = f.optString("url")
            if (url.isEmpty() || proto.contains("mhtml") || f.optString("format_note") == "storyboard") continue
            val v = f.optString("vcodec", "unknown")
            val a = f.optString("acodec", "unknown")
            val h = f.optInt("height", 0)
            val hdr = headers(f.optJSONObject("http_headers")).ifEmpty { topHeaders }
            when {
                proto.startsWith("m3u8") -> {
                    val m = f.optString("manifest_url")
                    if (m.isNotEmpty()) { if (hlsMaster == null) { hlsMaster = m; hlsHeaders = hdr } }
                    else options += StreamOption(label(h, f, "HLS"), h, url, kind = StreamOption.Kind.HLS, headers = hdr)
                }
                proto.contains("dash") -> {
                    val m = f.optString("manifest_url")
                    if (m.isNotEmpty() && dashMaster == null) { dashMaster = m; dashHeaders = hdr }
                }
                proto.startsWith("http") -> when {
                    v != "none" && a != "none" -> options += StreamOption(label(h, f, null), h, url, headers = hdr, chunkSize = chunk(f))
                    v != "none" && a == "none" -> videoOnly += f
                    v == "none" && a != "none" -> audioOnly += f
                }
            }
        }

        // Ayrı video + ses: her çözünürlük için cihazın çözebildiği en iyi kodek
        val audioOptions = buildAudioOptions(audioOnly, topHeaders)
        val defaultAudio = audioOptions.firstOrNull()
        if (defaultAudio != null && videoOnly.isNotEmpty()) {
            videoOnly.filter { codecSupported(it.optString("vcodec")) }
                .groupBy { it.optInt("height", 0) }
                .forEach { (h, list) ->
                    val best = list.sortedWith(
                        compareBy<JSONObject> { codecRank(it.optString("vcodec")) }
                            .thenByDescending { it.optDouble("fps", 0.0) }
                            .thenByDescending { it.optDouble("tbr", 0.0) }
                    ).first()
                    options += StreamOption(
                        label(h, best, codecName(best.optString("vcodec"))), h, best.optString("url"),
                        audioUrl = defaultAudio.url,
                        headers = headers(best.optJSONObject("http_headers")).ifEmpty { topHeaders },
                        chunkSize = chunk(best),
                        audioChunkSize = defaultAudio.chunkSize
                    )
                }
        }

        hlsMaster?.let { options += StreamOption(L("Otomatik", "Auto") + " (HLS)", 100_000, it, kind = StreamOption.Kind.HLS, headers = hlsHeaders) }
        dashMaster?.let { options += StreamOption(L("Otomatik", "Auto") + " (DASH)", 99_999, it, kind = StreamOption.Kind.DASH, headers = dashHeaders) }

        // Biçim listesi yoksa üst düzey url
        if (options.isEmpty()) {
            val u = j.optString("url")
            if (u.isNotEmpty()) {
                val kind = when {
                    j.optString("protocol").startsWith("m3u8") || u.contains(".m3u8") -> StreamOption.Kind.HLS
                    u.contains(".mpd") -> StreamOption.Kind.DASH
                    else -> StreamOption.Kind.PROGRESSIVE
                }
                options += StreamOption(L("Varsayılan", "Default"), j.optInt("height", 0), u, kind = kind, headers = topHeaders)
            }
        }
        if (options.isEmpty()) return null

        val sorted = options.distinctBy { it.label + it.videoUrl }.sortedByDescending { it.height }

        return ResolveResult.Video(
            Media(
                pageUrl = pageUrl,
                title = j.optString("title").ifEmpty { j.optString("webpage_url_basename", "Video") },
                thumbnail = j.optString("thumbnail").ifEmpty { null },
                durationSec = j.optDouble("duration", 0.0).toLong(),
                uploader = j.optString("uploader").ifEmpty { j.optString("channel") }.ifEmpty { null },
                source = j.optString("extractor_key").ifEmpty { j.optString("extractor") },
                isLive = j.optBoolean("is_live", false),
                options = sorted,
                audioOptions = audioOptions,
                subtitles = parseSubs(j)
            )
        )
    }

    private fun fixUrl(u: String, e: JSONObject): String {
        if (u.startsWith("http")) return u
        // YouTube düz listesi bazen sadece kimlik verir
        return if (e.optString("ie_key") == "Youtube") "https://www.youtube.com/watch?v=$u" else u
    }

    private fun label(h: Int, f: JSONObject, extra: String?): String {
        val fps = f.optDouble("fps", 0.0)
        val base = if (h > 0) "${h}p" else f.optString("format_note").ifEmpty { f.optString("format_id") }
        val fpsTxt = if (fps >= 48) " ${fps.toInt()}fps" else ""
        val ext = f.optString("ext").uppercase(Locale.ROOT)
        return listOfNotNull(base + fpsTxt, extra ?: ext.ifEmpty { null }).joinToString(" · ")
    }

    private fun buildAudioOptions(audio: List<JSONObject>, top: Map<String, String>): List<AudioOption> {
        if (audio.isEmpty()) return emptyList()
        // Her dil için en iyi ses; AAC (mp4a) eski kutularda daha güvenli olduğu için öne alınır
        val byLang = audio.groupBy { it.optString("language").ifEmpty { "und" } }
        val result = byLang.map { (lang, list) ->
            val best = list.sortedWith(
                compareBy<JSONObject> { if (it.optString("acodec").startsWith("mp4a")) 0 else 1 }
                    .thenByDescending { it.optDouble("abr", it.optDouble("tbr", 0.0)) }
            ).first()
            val note = best.optString("format_note")
            val isOriginal = note.contains("original", true) || note.contains("default", true) || best.optInt("language_preference", -1) >= 10
            Triple(
                AudioOption(
                    label = langName(lang) + if (isOriginal) " (orijinal)" else "",
                    language = lang.takeIf { it != "und" },
                    url = best.optString("url"),
                    headers = headers(best.optJSONObject("http_headers")).ifEmpty { top },
                    chunkSize = chunk(best)
                ),
                isOriginal, lang
            )
        }
        // Sıra: Türkçe, orijinal, diğerleri
        return result.sortedWith(compareBy({ if (it.third.startsWith("tr")) 0 else if (it.second) 1 else 2 }, { it.first.label }))
            .map { it.first }
    }

    private fun parseSubs(j: JSONObject): List<SubtitleTrack> {
        val out = mutableListOf<SubtitleTrack>()
        fun take(obj: JSONObject?, auto: Boolean, filter: (String) -> Boolean) {
            obj ?: return
            obj.keys().forEach { lang ->
                if (lang == "live_chat" || !filter(lang)) return@forEach
                val arr = obj.optJSONArray(lang) ?: return@forEach
                val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                val pick = list.firstOrNull { it.optString("ext") == "vtt" }
                    ?: list.firstOrNull { it.optString("ext") == "srt" }
                    ?: list.firstOrNull { it.optString("ext") == "ttml" }
                    ?: return@forEach
                val name = pick.optString("name").ifEmpty { langName(lang) }
                out += SubtitleTrack(lang, if (auto) "$name (otomatik)" else name, pick.optString("url"), pick.optString("ext"), auto)
            }
        }
        take(j.optJSONObject("subtitles"), false) { true }
        // Otomatik altyazılar yüzlerce çeviri içerir: sadece Türkçe, İngilizce ve orijinal dil
        take(j.optJSONObject("automatic_captions"), true) { it == "tr" || it == "en" || it.endsWith("-orig") }
        return out.sortedWith(compareBy({ it.auto }, { if (it.language.startsWith("tr")) 0 else if (it.language.startsWith("en")) 1 else 2 }))
            .take(12)
    }

    /** yt-dlp'nin bildirdiği parça boyu (YouTube için genelde 10 MB). */
    private fun chunk(f: JSONObject): Long =
        f.optJSONObject("downloader_options")?.optLong("http_chunk_size", 0L) ?: 0L

    private fun headers(o: JSONObject?): Map<String, String> {
        o ?: return emptyMap()
        val m = LinkedHashMap<String, String>()
        o.keys().forEach { k -> m[k] = o.optString(k) }
        return m
    }

    fun directMedia(f: FoundFile): Media = directMedia(f.url, f.ext, f.referer, f.headers)

    fun directMedia(url: String, ext: String, referer: String, extra: Map<String, String> = emptyMap()): Media {
        val kind = when (ext) {
            "m3u8" -> StreamOption.Kind.HLS
            "mpd" -> StreamOption.Kind.DASH
            else -> StreamOption.Kind.PROGRESSIVE
        }
        val name = PageScanner.fileName(url)
        val hdr = LinkedHashMap<String, String>()
        if (referer != url) {
            hdr["Referer"] = referer
            PageScanner.origin(referer)?.let { hdr["Origin"] = it }
        }
        hdr.putAll(extra)
        return Media(
            pageUrl = url, title = name, thumbnail = null, durationSec = 0, uploader = null,
            source = L("Doğrudan dosya", "Direct file"), isLive = false,
            options = listOf(StreamOption(if (kind == StreamOption.Kind.PROGRESSIVE) ext.uppercase(Locale.ROOT) else L("Otomatik", "Auto") + " (${ext.uppercase(Locale.ROOT)})", 0, url, kind = kind, headers = hdr)),
            audioOptions = emptyList(), subtitles = emptyList()
        )
    }

    // ------------------------------------------------------------------ kodek desteği

    private val decoders: Set<String> by lazy {
        val s = HashSet<String>()
        runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder }.forEach { ci ->
                ci.supportedTypes.forEach { s += it.lowercase(Locale.ROOT) }
            }
        }
        s
    }

    private fun codecSupported(vcodec: String): Boolean = when {
        vcodec.startsWith("avc") || vcodec.startsWith("h264") -> true
        vcodec.startsWith("vp9") || vcodec.startsWith("vp09") -> "video/x-vnd.on2.vp9" in decoders
        vcodec.startsWith("av01") -> "video/av01" in decoders
        vcodec.startsWith("hev") || vcodec.startsWith("hvc") -> "video/hevc" in decoders
        else -> false
    }

    /** Küçük olan önce: H.264 en uyumlu, ardından VP9, HEVC, AV1. */
    private fun codecRank(vcodec: String): Int = when {
        vcodec.startsWith("avc") -> 0
        vcodec.startsWith("vp9") || vcodec.startsWith("vp09") -> 1
        vcodec.startsWith("hev") || vcodec.startsWith("hvc") -> 2
        vcodec.startsWith("av01") -> 3
        else -> 9
    }

    private fun codecName(vcodec: String): String = when {
        vcodec.startsWith("avc") -> "H.264"
        vcodec.startsWith("vp9") || vcodec.startsWith("vp09") -> "VP9"
        vcodec.startsWith("hev") || vcodec.startsWith("hvc") -> "HEVC"
        vcodec.startsWith("av01") -> "AV1"
        else -> vcodec
    }

    fun langName(code: String): String {
        val c = code.removeSuffix("-orig").substringBefore('-')
        if (c == "und" || c.isEmpty()) return L("Varsayılan", "Default")
        val ui = Locale(Lang.code)
        val n = Locale(c).getDisplayLanguage(ui)
        return if (n.isNotEmpty() && n != c) n.replaceFirstChar { it.uppercase(ui) } else code
    }
}
