@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tr.linkoynatici

import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID

/** Telefonda denenecek bir oynatma adayı: çözülen videonun bir kaynağı. */
class Candidate(val media: Media, val option: StreamOption, val label: String) {
    val kind: String get() = when (option.kind) {
        StreamOption.Kind.HLS -> "hls"
        StreamOption.Kind.DASH -> "dash"
        StreamOption.Kind.PROGRESSIVE -> "file"
    }
}

/** Telefondan gönderilen bir linkin TV'de arka planda çözülmesi. */
class PhoneJob(val id: String, val url: String) {
    @Volatile var state = "running"          // running, done
    @Volatile var stage = L("Başlatılıyor…", "Starting…")
    @Volatile var kind = ""                  // video, playlist, failed
    @Volatile var title: String? = null
    @Volatile var thumb: String? = null
    @Volatile var message: String? = null
    @Volatile var pageUrl: String = url
    @Volatile var candidates: List<Candidate> = emptyList()
    @Volatile var entries: List<PlaylistEntry> = emptyList()
    var work: Job? = null

    fun toJson(): JSONObject {
        val o = JSONObject().put("id", id).put("url", url).put("state", state).put("stage", stage).put("kind", kind)
            .put("title", title).put("thumb", thumb).put("message", message).put("pageUrl", pageUrl)
        val c = JSONArray()
        candidates.forEachIndexed { i, cand ->
            c.put(
                JSONObject().put("i", i).put("label", cand.label).put("kind", cand.kind)
                    .put("src", proxyPath(id, i, cand.option.videoUrl))
            )
        }
        o.put("candidates", c)
        o.put("entries", JSONArray().also { a -> entries.forEach { a.put(JSONObject().put("url", it.url).put("title", it.title)) } })
        if (state == "done" && kind == "video") {
            App.instance.onMain { App.instance.store.historyFor(pageUrl) }?.takeIf { it.resumable }?.let {
                o.put("resume", JSONObject().put("pos", it.positionMs).put("dur", it.durationMs))
            }
            o.put("fav", App.instance.onMain { App.instance.store.isFavorite(pageUrl) })
        }
        return o
    }

    companion object {
        fun proxyPath(job: String, cand: Int, url: String) =
            "/p?j=$job&o=$cand&u=" + URLEncoder.encode(url, "UTF-8")
    }
}

object PhoneJobs {
    private val jobs = LinkedHashMap<String, PhoneJob>()

    fun get(id: String?): PhoneJob? = synchronized(jobs) { jobs[id] }

    /** Yeni bir çözme başlatır; önceki bitmemiş işi iptal eder (yt-dlp aynı anda tek iş çalıştırır). */
    fun start(url: String): PhoneJob {
        val job = PhoneJob(UUID.randomUUID().toString().take(8), url)
        synchronized(jobs) {
            jobs.values.filter { it.state == "running" }.forEach { old ->
                old.work?.cancel(); old.state = "done"; old.kind = "failed"; old.message = L("Yeni link geldiği için iptal edildi.", "Canceled because a new link arrived.")
                Resolver.cancel()
            }
            jobs[job.id] = job
            while (jobs.size > 12) jobs.remove(jobs.keys.first())
        }
        job.work = App.instance.appScope.launch(Dispatchers.IO) {
            val r = runCatching { Resolver.resolve(url) { s -> job.stage = s } }
                .getOrElse { ResolveResult.Failed(L("Video açılamadı.", "Could not open the video."), detail = (it.message ?: it.toString()).take(200)) }
            fill(job, r)
            job.state = "done"
        }
        return job
    }

    private fun fill(job: PhoneJob, r: ResolveResult) {
        when (r) {
            is ResolveResult.Video -> {
                val m = r.media
                job.kind = "video"; job.title = m.title; job.thumb = m.thumbnail; job.pageUrl = m.pageUrl
                // Önce TV'nin varsayılan seçeceği kaynak, sonra farklı türdeki birkaç yedek
                val first = defaultOption(m)
                val rest = m.options.filter { it != first }
                val picked = (listOf(first) + rest.filter { it.kind != first.kind }.take(1) + rest.take(3)).distinct().take(5)
                job.candidates = picked.map { Candidate(m, it, it.label) }
            }
            is ResolveResult.Scanned -> {
                val real = r.files.filter { !PageScanner.looksLikeAd(it.url) }.ifEmpty { r.files }
                job.kind = if (real.isEmpty()) "failed" else "video"
                job.title = r.pageTitle; job.pageUrl = r.pageUrl
                job.candidates = real.take(6).mapIndexed { i, f ->
                    val m = scannedMedia(r, f)
                    Candidate(m, defaultOption(m), L("Kaynak", "Source") + " ${i + 1} · ${f.ext.uppercase()} · ${PageScanner.hostOf(f.url)}")
                }
                if (real.isEmpty()) job.message = L("Sayfada video bulunamadı.", "No video found on the page.")
            }
            is ResolveResult.Playlist -> {
                job.kind = "playlist"; job.title = r.title; job.entries = r.entries.take(200)
            }
            is ResolveResult.Failed -> {
                job.kind = "failed"; job.message = r.message
            }
        }
    }
}

/** Oynatıcıda açık olan video: telefondaki kumanda bunu okur ve yönetir. Yalnız ana iş parçacığında kullanılır. */
object NowPlaying {
    var player: ExoPlayer? = null
    var media: Media? = null
    var option: StreamOption? = null
    /** Oynatıcı ekranının komut işleyicisi: (komut, değer) -> başarı */
    var handler: ((String, Double) -> Boolean)? = null
    /** Oynatıcı hata verdiyse mesajı (telefonda gösterilir). */
    var error: String? = null

    fun stateJson(): JSONObject? {
        val p = player ?: return null
        val m = media ?: return null
        return JSONObject()
            .put("title", m.title).put("thumb", m.thumbnail).put("url", m.pageUrl).put("source", m.source)
            .put("live", m.isLive)
            .put("pos", p.currentPosition).put("dur", p.duration.coerceAtLeast(0))
            .put("playing", p.playWhenReady && p.playbackState != androidx.media3.common.Player.STATE_ENDED).put("buffering", p.playbackState == androidx.media3.common.Player.STATE_BUFFERING)
            .put("speed", p.playbackParameters.speed.toDouble())
            .put("quality", option?.label)
            .put("fav", App.instance.store.isFavorite(m.pageUrl))
            .put("error", error)
    }

    fun command(cmd: String, v: Double): Boolean {
        handler?.let { return it(cmd, v) }
        val p = player ?: return false
        when (cmd) {
            "toggle" -> if (p.playWhenReady) p.pause() else p.play()
            "speed" -> p.playbackParameters = PlaybackParameters(v.toFloat())
            else -> return false
        }
        return true
    }
}
