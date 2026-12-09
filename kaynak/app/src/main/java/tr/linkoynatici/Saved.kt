package tr.linkoynatici

import org.json.JSONArray
import org.json.JSONObject

/**
 * Oynatılan videonun akış bilgisinin saklanması: "Devam et" denince sayfa yeniden çözülmeden
 * doğrudan bu akış açılır. Akış linkinin süresi dolmuşsa oynatıcı sayfayı yeniden çözer.
 */
object Saved {

    fun toJson(m: Media, o: StreamOption): String = JSONObject()
        .put("page", m.pageUrl).put("title", m.title).put("thumb", m.thumbnail).put("dur", m.durationSec)
        .put("uploader", m.uploader).put("source", m.source).put("live", m.isLive)
        .put("opt", opt(o))
        .put("audio", JSONArray().also { a -> m.audioOptions.forEach { x -> a.put(JSONObject().put("label", x.label).put("lang", x.language).put("url", x.url).put("h", map(x.headers)).put("chunk", x.chunkSize)) } })
        .put("subs", JSONArray().also { a -> m.subtitles.forEach { s -> a.put(JSONObject().put("lang", s.language).put("label", s.label).put("url", s.url).put("ext", s.ext).put("auto", s.auto)) } })
        .toString()

    /** Saklanan akıştan oynatılabilir video ve seçili kaynak. */
    fun fromJson(s: String?): Pair<Media, StreamOption>? = runCatching {
        val j = JSONObject(s ?: return null)
        val o = j.getJSONObject("opt")
        val opt = StreamOption(
            o.getString("label"), o.optInt("height"), o.getString("video"), o.optString("audio").ifEmpty { null },
            StreamOption.Kind.valueOf(o.optString("kind", "PROGRESSIVE")), unmap(o.optJSONObject("h")),
            o.optString("note").ifEmpty { null }, o.optLong("chunk"), o.optLong("achunk")
        )
        val audio = j.optJSONArray("audio")?.let { a ->
            (0 until a.length()).map { i -> a.getJSONObject(i).let { x -> AudioOption(x.getString("label"), x.optString("lang").ifEmpty { null }, x.getString("url"), unmap(x.optJSONObject("h")), x.optLong("chunk")) } }
        } ?: emptyList()
        val subs = j.optJSONArray("subs")?.let { a ->
            (0 until a.length()).map { i -> a.getJSONObject(i).let { x -> SubtitleTrack(x.getString("lang"), x.getString("label"), x.getString("url"), x.getString("ext"), x.optBoolean("auto")) } }
        } ?: emptyList()
        val m = Media(
            j.getString("page"), j.optString("title"), j.optString("thumb").ifEmpty { null }, j.optLong("dur"),
            j.optString("uploader").ifEmpty { null }, j.optString("source"), j.optBoolean("live"), listOf(opt), audio, subs
        )
        m to opt
    }.getOrNull()

    private fun opt(o: StreamOption) = JSONObject().put("label", o.label).put("height", o.height).put("video", o.videoUrl)
        .put("audio", o.audioUrl).put("kind", o.kind.name).put("h", map(o.headers)).put("note", o.note)
        .put("chunk", o.chunkSize).put("achunk", o.audioChunkSize)

    private fun map(h: Map<String, String>) = JSONObject().also { j -> h.forEach { (k, v) -> j.put(k, v) } }
    private fun unmap(j: JSONObject?): Map<String, String> = j?.keys()?.asSequence()?.associateWith { j.getString(it) } ?: emptyMap()
}
