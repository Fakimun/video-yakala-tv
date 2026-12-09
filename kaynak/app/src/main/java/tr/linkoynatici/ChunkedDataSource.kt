@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tr.linkoynatici

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener

/**
 * Bazı sunucular (ör. YouTube) tek istekte büyük aralık verilince 403 döndürür ve dosyanın
 * en fazla belli büyüklükte parçalar halinde istenmesini ister. yt-dlp bunu
 * `downloader_options.http_chunk_size` ile bildirir. Bu kaynak, ExoPlayer'ın açık uçlu
 * isteğini bu büyüklükte ardışık Range isteklerine böler; oynatıcı tek bir akış görür.
 */
class ChunkedDataSource(private val upstream: HttpDataSource, private val chunkSize: Long) : DataSource {

    private var spec: DataSpec? = null
    private var pos = 0L                 // okunacak bir sonraki baytın mutlak konumu
    private var end = -1L                // istenen bitiş (hariç), bilinmiyorsa -1
    private var total = -1L              // dosyanın toplam boyu (Content-Range'den)
    private var opened = false
    private var chunkRequested = 0L
    private var chunkRead = 0L

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        pos = dataSpec.position
        end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) pos + dataSpec.length else -1
        total = -1
        if (!openChunk()) return 0
        return when {
            end >= 0 -> end - dataSpec.position
            total > 0 -> total - dataSpec.position
            else -> C.LENGTH_UNSET.toLong()
        }
    }

    private fun openChunk(): Boolean {
        val s = spec ?: return false
        val limit = when { end >= 0 -> end; total > 0 -> total; else -> Long.MAX_VALUE }
        if (pos >= limit) return false
        val len = minOf(chunkSize, limit - pos)
        upstream.open(s.subrange(pos - s.position, len))
        opened = true
        chunkRequested = len
        chunkRead = 0
        if (total < 0) {
            // "bytes 0-10485759/123456789"
            upstream.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }
                ?.value?.firstOrNull()?.substringAfterLast('/')?.toLongOrNull()?.let { total = it }
        }
        return true
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            if (!opened && !openChunk()) return C.RESULT_END_OF_INPUT
            val n = upstream.read(buffer, offset, length)
            if (n == C.RESULT_END_OF_INPUT) {
                upstream.close()
                opened = false
                val short = chunkRead < chunkRequested
                if (short || (total > 0 && pos >= total) || (end >= 0 && pos >= end)) return C.RESULT_END_OF_INPUT
                continue
            }
            pos += n
            chunkRead += n
            return n
        }
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        if (opened) upstream.close()
        opened = false
        spec = null
    }

    class Factory(private val upstream: HttpDataSource.Factory, private val chunkSize: Long) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(upstream.createDataSource(), chunkSize)
    }
}
