package tr.linkoynatici

import android.media.MediaCodecList

/**
 * Cihazın donanım video çözücüsünün en büyük görüntü boyutu. Mi TV Stick gibi 1080p cihazlar
 * telefonların 4K videolarını açamaz; telefon sayfası bu sınıra göre videoyu göndermeden önce küçültür.
 */
object VideoLimit {
    /** (genişlik, yükseklik); öğrenilemezse null */
    val max: Pair<Int, Int>? by lazy {
        runCatching { limit("video/hevc") ?: limit("video/avc") }.getOrNull()
    }

    private fun limit(mime: String): Pair<Int, Int>? =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { c ->
                !c.isEncoder && c.supportedTypes.any { it.equals(mime, true) } &&
                    !c.name.startsWith("OMX.google.", true) && !c.name.startsWith("c2.android.", true) // yazılımla çözenler yavaş
            }
            .mapNotNull { it.getCapabilitiesForType(mime).videoCapabilities }
            .map { it.supportedWidths.upper to it.supportedHeights.upper }
            .maxByOrNull { it.first.toLong() * it.second }

    fun exceeds(w: Int, h: Int): Boolean {
        val m = max ?: return false
        return maxOf(w, h) > maxOf(m.first, m.second) || minOf(w, h) > minOf(m.first, m.second)
    }
}
