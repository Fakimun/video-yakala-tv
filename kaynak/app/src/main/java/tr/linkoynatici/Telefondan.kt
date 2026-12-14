package tr.linkoynatici

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Telefondan gönderilen video ve fotoğraflar. Dosyalar TV'de geçici olarak saklanır
 * (filesDir/telefondan); en fazla [KEEP] dosya ve [MAX_BYTES] tutulur, eskiler silinir.
 * Geçmişe ve favorilere yazılmazlar (adresleri "telefon:" ile başlar).
 */
object PhoneFiles {
    const val SCHEME = "telefon:"
    private const val KEEP = 5
    private const val MAX_BYTES = 8L * 1024 * 1024 * 1024
    /** Dosyadan sonra TV'de boş kalması gereken yer. */
    private const val RESERVE = 500L * 1024 * 1024

    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp")

    val dir: File get() = File(App.instance.filesDir, "telefondan").apply { mkdirs() }

    fun isImage(name: String, type: String) =
        type.startsWith("image/") || name.substringAfterLast('.', "").lowercase() in IMAGE_EXT

    /** Gelen dosya için yer açar: yarım kalanları ve eski dosyaları siler. Yer yetmiyorsa hata mesajı döner. */
    fun makeRoom(incoming: Long): String? {
        dir.listFiles { f -> f.name.endsWith(".yarim") }?.forEach { it.delete() }
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty().toMutableList()
        while (files.isNotEmpty() && (files.size >= KEEP || files.sumOf { it.length() } + incoming > MAX_BYTES)) {
            files.removeAt(files.size - 1).delete()
        }
        if (incoming > MAX_BYTES) return L("Dosya çok büyük (en fazla 8 GB).", "File is too large (8 GB max).")
        if (dir.usableSpace < incoming + RESERVE) {
            files.forEach { it.delete() }
            if (dir.usableSpace < incoming + RESERVE) return L("TV'de yeterli boş yer yok.", "Not enough free space on the TV.")
        }
        return null
    }

    /** Akıştan tam [length] bayt okuyup dosyaya yazar. Bağlantı yarıda koparsa null döner. */
    fun receive(input: InputStream, length: Long, name: String, onProgress: (Long) -> Unit): File? {
        val safe = name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(80).ifBlank { "dosya" }
        val target = File(dir, "${System.currentTimeMillis()}-$safe")
        val tmp = File(target.path + ".yarim")
        var done = 0L
        tmp.outputStream().buffered(256 * 1024).use { out ->
            val buf = ByteArray(256 * 1024)
            while (done < length) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), length - done).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                done += n
                onProgress(done)
            }
        }
        if (done < length) { tmp.delete(); return null }
        return if (tmp.renameTo(target)) target else null
    }

    /**
     * Tarayıcının kaydettiği (küçültülmüş) MP4'lerde toplam süre ve sarma bilgisi eksiktir. Görüntüyü yeniden
     * kodlamadan düzgün bir MP4'e kopyalar. Olmazsa gelen dosya olduğu gibi kullanılır.
     */
    fun tidy(f: File): File {
        val tmp = File(f.path + ".yarim")
        val ok = runCatching {
            val ex = MediaExtractor()
            val mux = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var last = 0L
            try {
                ex.setDataSource(f.path)
                val map = HashMap<Int, Int>()
                var size = 2 * 1024 * 1024
                for (i in 0 until ex.trackCount) {
                    val fm = ex.getTrackFormat(i)
                    val mime = fm.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                    if (fm.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) size = maxOf(size, fm.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    map[i] = mux.addTrack(fm)
                    ex.selectTrack(i)
                }
                mux.start()
                val buf = ByteBuffer.allocateDirect(size)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) break
                    val key = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    info.set(0, n, ex.sampleTime, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    mux.writeSampleData(map.getValue(ex.sampleTrackIndex), buf, info)
                    last = maxOf(last, ex.sampleTime)
                    ex.advance()
                }
                mux.stop()
            } finally {
                runCatching { mux.release() }
                ex.release()
            }
            // Eksik kopyalandıysa (boyut belirgin küçükse) kullanma
            last > 0 && tmp.length() > f.length() * 8 / 10
        }.getOrDefault(false)
        if (ok && tmp.renameTo(f)) return f
        tmp.delete()
        return f
    }

    /** Oynatıcıya verilecek video. */
    fun media(f: File, title: String): Pair<Media, StreamOption> {
        val opt = StreamOption(L("Telefondan", "From phone"), 0, Uri.fromFile(f).toString())
        return Media(SCHEME + f.name, title, null, 0, null, L("Telefon", "Phone"), false, listOf(opt), emptyList(), emptyList()) to opt
    }
}

/** Telefondan gelen fotoğraf: tam ekran, Geri ile kapanır. */
@Composable
fun PhotoScreen(path: String, title: String) {
    var showTitle by remember(path) { mutableStateOf(true) }
    LaunchedEffect(path) { delay(4000); showTitle = false }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(
            model = File(path),
            contentDescription = title,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
        if (showTitle) {
            Text(
                "📱 $title   ·   " + L("Kapatmak için Geri", "Press Back to close"),
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp)
                    .background(Color(0x99000000), androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}
