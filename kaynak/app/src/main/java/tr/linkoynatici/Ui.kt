@file:OptIn(ExperimentalTvMaterial3Api::class)

package tr.linkoynatici

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

// Windows'taki Video Yakala ile aynı renkler
val Bg = Color(0xFF0E0E13)
val Bg2 = Color(0xFF16161E)
val Panel = Color(0xFF1D1D27)
val Panel2 = Color(0xFF262632)
val Line = Color(0xFF2C2C3A)
val TextMain = Color(0xFFF1F1F5)
val Muted = Color(0xFF9D9DB0)
val Muted2 = Color(0xFF6D6D80)
val A1 = Color(0xFFFF5C6E)
val A2 = Color(0xFFB04CD9)
val A3 = Color(0xFF5B6CFF)
val Accent = A1
val Good = Color(0xFF6EE7A8)
val Bad = Color(0xFFFF9B9B)
val Grad = Brush.horizontalGradient(listOf(A1, A2, A3))

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color.White,
            onPrimary = Color(0xFF111116),
            secondary = A2,
            surface = Panel,
            onSurface = TextMain,
            background = Bg,
            onBackground = TextMain,
            surfaceVariant = Panel2,
            onSurfaceVariant = Muted,
            border = Line,
            inverseSurface = Color.White,
            inverseOnSurface = Color(0xFF111116)
        ),
        content = content
    )
}

/** Uygulama logosu: renk geçişli kare içinde oynat üçgeni ve yakalama köşeleri. */
@Composable
fun Logo(size: Dp = 40.dp) {
    Canvas(Modifier.size(size)) {
        val k = this.size.width / 128f
        drawRoundRect(
            Brush.linearGradient(listOf(Color(0xFFFF6A55), Color(0xFFAA46D2), Color(0xFF466EFF)), Offset.Zero, Offset(this.size.width, this.size.height)),
            cornerRadius = CornerRadius(28 * k)
        )
        val tri = Path().apply { moveTo(48 * k, 36 * k); lineTo(48 * k, 92 * k); lineTo(95 * k, 64 * k); close() }
        drawPath(tri, Color.White)
        val w = 7 * k
        val a = 22 * k; val b = 106 * k; val l = 20 * k
        val c = Color(0xEBFFFFFF)
        fun corner(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(c, Offset(x, y + dy), Offset(x, y), w, StrokeCap.Round)
            drawLine(c, Offset(x, y), Offset(x + dx, y), w, StrokeCap.Round)
        }
        corner(a, a, l, l); corner(b, a, -l, l); corner(a, b, l, -l); corner(b, b, -l, -l)
    }
}

/** QR kodu (telefonla okutup arayüzü açmak için). */
@Composable
fun QrCode(text: String, size: Dp = 150.dp) {
    val bmp = remember(text) {
        runCatching {
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1))
            val b = android.graphics.Bitmap.createBitmap(m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888)
            for (y in 0 until m.height) for (x in 0 until m.width) b.setPixel(x, y, if (m[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            b.asImageBitmap()
        }.getOrNull()
    }
    if (bmp != null) {
        Box(Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(6.dp)) {
            Image(bmp, null, Modifier.fillMaxWidth().fillMaxHeight(), filterQuality = FilterQuality.None)
        }
    }
}

/** Dönen yükleme halkası. */
@Composable
fun Spinner(size: Dp = 56.dp, color: Color = A1) {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "a")
    Canvas(Modifier.size(size)) {
        val w = this.size.width * 0.1f
        drawArc(
            brush = Brush.sweepGradient(listOf(A3, A2, A1, A3)), startAngle = angle, sweepAngle = 270f, useCenter = false,
            topLeft = Offset(w / 2, w / 2), size = Size(this.size.width - w, this.size.height - w),
            style = Stroke(width = w, cap = StrokeCap.Round)
        )
    }
}

/** İnce ilerleme çubuğu (varsayılan: renk geçişli). */
@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, height: Dp = 4.dp, color: Color? = null, track: Color = Color(0x33FFFFFF)) {
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(height))
            .background(track)
    ) {
        val m = Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f))
        Box(if (color != null) m.background(color) else m.background(Grad))
    }
}

/** Duraklat simgesi (çekirdek ikon setinde yok). */
@Composable
fun PauseGlyph(color: Color, size: Dp = 20.dp) {
    Row(Modifier.size(size).padding(horizontal = size * 0.18f)) {
        Box(Modifier.width(size * 0.22f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.weight(1f))
        Box(Modifier.width(size * 0.22f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(color))
    }
}

/** Kalp simgesi (favori). */
@Composable
fun HeartGlyph(color: Color, filled: Boolean, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        val p = Path().apply {
            moveTo(w / 2, h * 0.88f)
            cubicTo(w * 0.1f, h * 0.6f, -w * 0.05f, h * 0.28f, w * 0.25f, h * 0.14f)
            cubicTo(w * 0.38f, h * 0.08f, w * 0.48f, h * 0.18f, w / 2, h * 0.28f)
            cubicTo(w * 0.52f, h * 0.18f, w * 0.62f, h * 0.08f, w * 0.75f, h * 0.14f)
            cubicTo(w * 1.05f, h * 0.28f, w * 0.9f, h * 0.6f, w / 2, h * 0.88f)
            close()
        }
        if (filled) drawPath(p, color) else drawPath(p, color, style = Stroke(width = w * 0.1f))
    }
}

@Composable
fun Badge(text: String, color: Color = Color(0x33FFFFFF), textColor: Color = Color.White) {
    Text(
        text, fontSize = 11.sp, color = textColor,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color).padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
