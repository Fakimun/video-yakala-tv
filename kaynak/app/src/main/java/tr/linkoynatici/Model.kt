package tr.linkoynatici

/** Oynatılabilir bir akış seçeneği (kalite). */
data class StreamOption(
    val label: String,
    val height: Int,
    val videoUrl: String,
    /** Ayrı ses akışı (YouTube gibi video ve sesin ayrı geldiği siteler). */
    val audioUrl: String? = null,
    /** HLS (.m3u8) veya DASH (.mpd) gibi ana liste mi? Kalite oynatıcı içinden seçilir. */
    val kind: Kind = Kind.PROGRESSIVE,
    val headers: Map<String, String> = emptyMap(),
    val note: String? = null,
    /** Sunucu parça parça istenmesini istiyorsa parça boyu (bayt), değilse 0. */
    val chunkSize: Long = 0,
    val audioChunkSize: Long = 0
) {
    enum class Kind { PROGRESSIVE, HLS, DASH }
}

/** Ayrı gelen ses dili seçeneği (yt-dlp). */
data class AudioOption(val label: String, val language: String?, val url: String, val headers: Map<String, String>, val chunkSize: Long = 0)

/** Dışarıdan eklenen altyazı. */
data class SubtitleTrack(val language: String, val label: String, val url: String, val ext: String, val auto: Boolean)

/** Çözülmüş bir video. */
data class Media(
    val pageUrl: String,
    val title: String,
    val thumbnail: String?,
    val durationSec: Long,
    val uploader: String?,
    val source: String,
    val isLive: Boolean,
    val options: List<StreamOption>,
    val audioOptions: List<AudioOption>,
    val subtitles: List<SubtitleTrack>
)

/** Sayfa taramasında bulunan doğrudan dosya. */
data class FoundFile(
    val url: String,
    val name: String,
    val ext: String,
    val referer: String,
    /** Oynatırken gönderilecek başlıklar (Referer, Origin, User-Agent, Cookie). Gömülü oynatıcılar bunları ister. */
    val headers: Map<String, String> = emptyMap(),
    /** Nerede bulundu: "sayfa", "çerçeve", "tarayıcı" */
    val via: String = "sayfa"
)

/** Oynatma listesi girdisi. */
data class PlaylistEntry(val url: String, val title: String)

sealed class ResolveResult {
    data class Video(val media: Media) : ResolveResult()
    data class Playlist(val title: String, val pageUrl: String, val entries: List<PlaylistEntry>) : ResolveResult()
    data class Scanned(val pageUrl: String, val files: List<FoundFile>, val ytdlpError: String?, val pageTitle: String? = null) : ResolveResult()
    data class Failed(val message: String, val detail: String? = null, val canceled: Boolean = false) : ResolveResult()
}
