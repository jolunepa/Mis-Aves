package es.jolunepa.misaves

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.TransformOrigin
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Un trazo del borrador: puntos (0..1 de la foto) y radio (relativo al ancho). */
data class EStroke(val pts: List<Offset>, val r: Float)
/** Un ojo a corregir: centro, radio y si es de animal (brillo) o de persona (rojo). */
data class RedEye(val x: Float, val y: Float, val r: Float, val animal: Boolean)

object Retouch {
    fun apply(src: Bitmap, erase: List<EStroke>, eyes: List<RedEye>): Bitmap {
        if (erase.isEmpty() && eyes.isEmpty()) return src
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        if (erase.isNotEmpty()) erase(out, erase)
        for (e in eyes) eye(out, e)
        return out
    }

    // ---------- borrador mágico ----------
    private fun erase(b: Bitmap, strokes: List<EStroke>) {
        val w = b.width; val h = b.height
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val c = Canvas(mask)
        for (s in strokes) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s.r * w * 2; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            if (s.pts.size == 1) { c.drawCircle(s.pts[0].x * w, s.pts[0].y * h, s.r * w, Paint(p).apply { style = Paint.Style.FILL }); continue }
            val path = Path(); s.pts.forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x * w, o.y * h) else path.lineTo(o.x * w, o.y * h) }
            c.drawPath(path, p)
        }
        val buf = java.nio.ByteBuffer.allocate(mask.rowBytes * h); mask.copyPixelsToBuffer(buf)
        val bytes = buf.array(); val rb = mask.rowBytes
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if ((bytes[y * rb + x].toInt() and 255) > 40) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x1 < 0) return
        // zona de trabajo: el hueco con un margen alrededor
        val m = max(16, (max(x1 - x0, y1 - y0) * 0.35f).roundToInt())
        val rx = max(0, x0 - m); val ry = max(0, y0 - m); val rw = min(w, x1 + m + 1) - rx; val rh = min(h, y1 + m + 1) - ry
        val px = IntArray(rw * rh); b.getPixels(px, 0, rw, rx, ry, rw, rh)
        val hole = BooleanArray(rw * rh) { i -> (bytes[(ry + i / rw) * rb + rx + i % rw].toInt() and 255) > 40 }
        val R = FloatArray(rw * rh) { ((px[it] shr 16) and 255).toFloat() }
        val G = FloatArray(rw * rh) { ((px[it] shr 8) and 255).toFloat() }
        val B = FloatArray(rw * rh) { (px[it] and 255).toFloat() }
        fill(R, G, B, hole, rw, rh, 0)
        for (i in px.indices) if (hole[i]) {
            px[i] = (px[i] and -0x1000000) or (R[i].roundToInt().coerceIn(0, 255) shl 16) or (G[i].roundToInt().coerceIn(0, 255) shl 8) or B[i].roundToInt().coerceIn(0, 255)
        }
        b.setPixels(px, 0, rw, rx, ry, rw, rh)
    }

    /** Rellena el hueco con lo de alrededor: por niveles (de pequeño a grande) y suavizado. */
    private fun fill(R: FloatArray, G: FloatArray, B: FloatArray, hole: BooleanArray, w: Int, h: Int, level: Int) {
        if (hole.none { it }) return
        if (min(w, h) <= 48 || level >= 7) {
            onion(R, G, B, hole, w, h)
        } else {
            val w2 = (w + 1) / 2; val h2 = (h + 1) / 2
            val r2 = FloatArray(w2 * h2); val g2 = FloatArray(w2 * h2); val b2 = FloatArray(w2 * h2); val k2 = BooleanArray(w2 * h2)
            for (y in 0 until h2) for (x in 0 until w2) {
                var n = 0; var sr = 0f; var sg = 0f; var sb = 0f
                for (dy in 0..1) for (dx in 0..1) {
                    val xx = x * 2 + dx; val yy = y * 2 + dy
                    if (xx < w && yy < h) { val i = yy * w + xx; if (!hole[i]) { n++; sr += R[i]; sg += G[i]; sb += B[i] } }
                }
                val j = y * w2 + x
                if (n > 0) { r2[j] = sr / n; g2[j] = sg / n; b2[j] = sb / n } else k2[j] = true
            }
            fill(r2, g2, b2, k2, w2, h2, level + 1)
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                if (hole[i]) { val j = (y / 2) * w2 + x / 2; R[i] = r2[j]; G[i] = g2[j]; B[i] = b2[j] }
            }
        }
        smooth(R, G, B, hole, w, h, if (level == 0) 40 else 25)
    }

    private fun onion(R: FloatArray, G: FloatArray, B: FloatArray, hole: BooleanArray, w: Int, h: Int) {
        val known = BooleanArray(w * h) { !hole[it] }
        var left = hole.count { it }
        var guard = 0
        while (left > 0 && guard++ < w + h) {
            val layer = ArrayList<Int>()
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                if (known[i]) continue
                var n = 0; var sr = 0f; var sg = 0f; var sb = 0f
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx in 0 until w && yy in 0 until h) { val j = yy * w + xx; if (known[j]) { n++; sr += R[j]; sg += G[j]; sb += B[j] } }
                }
                if (n > 0) { R[i] = sr / n; G[i] = sg / n; B[i] = sb / n; layer += i }
            }
            if (layer.isEmpty()) break
            layer.forEach { known[it] = true }; left -= layer.size
        }
    }

    private fun smooth(R: FloatArray, G: FloatArray, B: FloatArray, hole: BooleanArray, w: Int, h: Int, iters: Int) {
        val idx = hole.indices.filter { hole[it] }
        repeat(iters) {
            for (i in idx) {
                val x = i % w; val y = i / w
                var n = 0; var sr = 0f; var sg = 0f; var sb = 0f
                if (x > 0) { n++; sr += R[i - 1]; sg += G[i - 1]; sb += B[i - 1] }
                if (x < w - 1) { n++; sr += R[i + 1]; sg += G[i + 1]; sb += B[i + 1] }
                if (y > 0) { n++; sr += R[i - w]; sg += G[i - w]; sb += B[i - w] }
                if (y < h - 1) { n++; sr += R[i + w]; sg += G[i + w]; sb += B[i + w] }
                if (n > 0) { R[i] = sr / n; G[i] = sg / n; B[i] = sb / n }
            }
        }
    }

    // ---------- ojos rojos / brillo de animales ----------
    private fun eye(b: Bitmap, e: RedEye) {
        val w = b.width; val h = b.height
        val cx = e.x * w; val cy = e.y * h; val r = max(2f, e.r * w)
        val x0 = max(0, (cx - r).toInt()); val y0 = max(0, (cy - r).toInt())
        val x1 = min(w - 1, (cx + r).toInt()); val y1 = min(h - 1, (cy + r).toInt())
        if (x1 <= x0 || y1 <= y0) return
        val rw = x1 - x0 + 1; val rh = y1 - y0 + 1
        val px = IntArray(rw * rh); b.getPixels(px, 0, rw, x0, y0, rw, rh)
        for (yy in 0 until rh) for (xx in 0 until rw) {
            val dx = x0 + xx - cx; val dy = y0 + yy - cy
            val d = kotlin.math.sqrt(dx * dx + dy * dy) / r
            if (d > 1f) continue
            val wgt = if (d < 0.7f) 1f else (1f - (d - 0.7f) / 0.3f)
            val i = yy * rw + xx; val c = px[i]
            val R = (c shr 16) and 255; val G = (c shr 8) and 255; val B = c and 255
            var nr = R.toFloat(); var ng = G.toFloat(); var nb = B.toFloat()
            if (!e.animal) {
                val red = R - max(G, B)
                if (red > 30 && R > 70) { val base = (G + B) / 2f; nr = base * 0.8f; ng = G * 0.8f; nb = B * 0.8f }
            } else {
                val lum = 0.299f * R + 0.587f * G + 0.114f * B
                // brillo verde/amarillo/blanco de los ojos de animales; se deja el puntito de luz más pequeño
                if (lum > 90 && d > 0.12f) { val f = 0.22f; nr = R * f; ng = G * f; nb = B * f }
            }
            val fr = R + (nr - R) * wgt; val fg = G + (ng - G) * wgt; val fb = B + (nb - B) * wgt
            px[i] = (c and -0x1000000) or (fr.roundToInt().coerceIn(0, 255) shl 16) or (fg.roundToInt().coerceIn(0, 255) shl 8) or fb.roundToInt().coerceIn(0, 255)
        }
        b.setPixels(px, 0, rw, x0, y0, rw, rh)
    }
}

/**
 * Vista para retocar: un dedo pinta (borrador) o toca (ojos); dos dedos amplían y mueven la foto.
 * brushDp = tamaño del pincel/círculo en pantalla.
 */
@Composable
fun RetouchView(
    b: Bitmap, eyesMode: Boolean, animal: Boolean, brushDp: Float, pending: List<EStroke>,
    onStroke: (EStroke) -> Unit, onEye: (RedEye) -> Unit,
) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    var live by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val img = remember(b) { b.asImageBitmap() }
    val dens = LocalDensity.current
    val brushPx = with(dens) { brushDp.dp.toPx() }
    val cfg by rememberUpdatedState(Triple(eyesMode, animal, brushPx))
    Box(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        if (box.width == 0) return@Box
        val sc = min(box.width.toFloat() / b.width, box.height.toFloat() / b.height)
        val dw = b.width * sc; val dh = b.height * sc
        val ox = (box.width - dw) / 2; val oy = (box.height - dh) / 2
        fun norm(p: Offset): Offset { val q = (p - off) / scale; return Offset((q.x - ox) / dw, (q.y - oy) / dh) }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(b) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var painting = true
                        val pts = arrayListOf(norm(down.position))
                        live = pts.toList()
                        var moved = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                painting = false; live = emptyList()
                                val z = ev.calculateZoom(); val pan = ev.calculatePan(); val cen = ev.calculateCentroid()
                                val ns = (scale * z).coerceIn(1f, 8f)
                                off = (off - cen) * (ns / scale) + cen + pan
                                scale = ns
                                if (scale <= 1.001f) off = Offset.Zero
                                ev.changes.forEach { it.consume() }
                            } else if (painting) {
                                val ch = pressed[0]
                                if (ch.positionChanged()) { moved = true; pts += norm(ch.position); live = pts.toList(); ch.consume() }
                            }
                        }
                        if (painting) {
                            val (eyes, an, bp) = cfg
                            val r = bp / (dw * scale)
                            if (eyes) { if (!moved) { val p = pts[0]; onEye(RedEye(p.x, p.y, r, an)) } }
                            else onStroke(EStroke(pts.toList(), r))
                        }
                        live = emptyList()
                    }
                }
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = off.x, translationY = off.y, transformOrigin = TransformOrigin(0f, 0f)),
        ) {
            Image(img, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            ComposeCanvas(Modifier.fillMaxSize()) {
                val red = Color(0x88F05050)
                fun draw(s: List<Offset>, r: Float) {
                    val wpx = r * dw * 2
                    if (s.size == 1) drawCircle(red, wpx / 2, Offset(ox + s[0].x * dw, oy + s[0].y * dh))
                    else for (k in 1 until s.size) drawLine(red, Offset(ox + s[k - 1].x * dw, oy + s[k - 1].y * dh), Offset(ox + s[k].x * dw, oy + s[k].y * dh), wpx, StrokeCap.Round)
                }
                pending.forEach { draw(it.pts, it.r) }
                if (!eyesMode && live.isNotEmpty()) draw(live, brushPx / (dw * scale))
                if (eyesMode && live.isNotEmpty()) {
                    val p = live[0]; drawCircle(C.Acc, brushPx / scale, Offset(ox + p.x * dw, oy + p.y * dh), style = Stroke(3f / scale))
                }
            }
        }
    }
}
