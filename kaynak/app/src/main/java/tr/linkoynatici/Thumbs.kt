package tr.linkoynatici

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Küçük resmi olmayan videolar için kapak: telefonun denemede yakaladığı kare veya
 * TV oynatıcısından alınan bir kare (filesDir içindeki kapaklar klasörü).
 */
object Thumbs {
    private val dir: File get() = File(App.instance.filesDir, "kapaklar").apply { mkdirs() }

    private fun nameFor(url: String): String =
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(20) + ".jpg"

    fun file(name: String): File? = name.takeIf { Regex("[0-9a-f]{20}\\.jpg").matches(it) }?.let { File(dir, it) }?.takeIf { it.exists() }

    /** Bu sayfa için yerel kapak varsa adresi. */
    fun existing(url: String): String? = File(dir, nameFor(url)).takeIf { it.exists() }?.let { "file://" + it.absolutePath }

    /** JPEG baytlarını kaydeder ve kayıtlara işler (ana iş parçacığından çağrılmayabilir). */
    fun save(url: String, jpeg: ByteArray) {
        if (jpeg.size < 1500 || jpeg.size > 600_000) return
        val f = File(dir, nameFor(url))
        f.writeBytes(jpeg)
        App.instance.post { App.instance.store.setLocalThumb(url, "file://" + f.absolutePath) }
    }

    /** TV oynatıcısının yüzeyinden bir kare alır; kare boş/karaysa kaydetmez. */
    fun grab(surface: SurfaceView, url: String) {
        if (existing(url) != null || App.instance.store.hasRemoteThumb(url)) return
        if (surface.width <= 0 || !surface.holder.surface.isValid) return
        val bmp = Bitmap.createBitmap(384, 216, Bitmap.Config.ARGB_8888)
        runCatching {
            PixelCopy.request(surface, bmp, { result ->
                if (result != PixelCopy.SUCCESS) { bmp.recycle(); return@request }
                thread(isDaemon = true) {
                    if (brightness(bmp) > 14) {
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
                        save(url, out.toByteArray())
                    }
                    bmp.recycle()
                }
            }, Handler(Looper.getMainLooper()))
        }
    }

    private fun brightness(b: Bitmap): Int {
        var sum = 0L; var n = 0
        for (y in 8 until b.height step 12) for (x in 8 until b.width step 12) {
            val p = b.getPixel(x, y)
            sum += ((p shr 16 and 255) + (p shr 8 and 255) + (p and 255)) / 3; n++
        }
        return if (n == 0) 0 else (sum / n).toInt()
    }
}
