package es.jolunepa.misaves

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Un sticker sobre la foto. x, y = centro (0..1 de la foto ya recortada); size = ancho relativo a la foto. */
data class Sticker(
    val id: Long,
    val kind: String,
    val x: Float = 0.5f, val y: Float = 0.5f,
    val size: Float = 0.22f,
    val rot: Float = 0f,
    val color: Int = 0xFFFFD166.toInt(),
    val stroke: Float = 1f,
    val alpha: Float = 1f,
    val text: String = "",
)

/** Tipos de letra (en assets/fonts). */
object Fonts {
    data class F(val name: String, val file: String, val weight: Int?)
    val list = listOf(
        F("Moderna", "roboto.ttf", 700), F("Montserrat", "montserrat.ttf", 600), F("Oswald", "oswald.ttf", 500),
        F("Bebas Neue", "bebasneue.ttf", null), F("Anton", "anton.ttf", null), F("Playfair", "playfair.ttf", 600),
        F("Cinzel", "cinzel.ttf", 600), F("Roboto Slab", "robotoslab.ttf", 500), F("Máquina", "specialelite.ttf", null),
        F("Dancing", "dancingscript.ttf", 600), F("Great Vibes", "greatvibes.ttf", null), F("Satisfy", "satisfy.ttf", null),
        F("Pacifico", "pacifico.ttf", null), F("Lobster", "lobster.ttf", null), F("Caveat", "caveat.ttf", 600),
        F("Rotulador", "permanentmarker.ttf", null), F("Amatic", "amaticsc.ttf", null),
    )
    private val cache = HashMap<Int, Typeface>()
    fun get(ctx: Context, i: Int): Typeface = cache.getOrPut(i) {
        val f = list[i.coerceIn(0, list.size - 1)]
        runCatching {
            val b = Typeface.Builder(ctx.assets, "fonts/${f.file}")
            if (f.weight != null) b.setFontVariationSettings("'wght' ${f.weight}")
            b.build()
        }.getOrDefault(Typeface.DEFAULT_BOLD)
    }
}

/** Categorías de stickers (los dibuja la propia app). */
val STICKER_CATS = linkedMapOf(
    "Flechas" to listOf("flecha_diag", "flecha", "flecha_curva", "flecha_gruesa", "flecha_doble"),
    "Formas" to listOf("circulo", "rectangulo", "linea", "estrella", "corazon"),
    "Iconos" to listOf("camara", "ubicacion", "visto", "sol", "nube", "luna", "lupa", "ojo", "prismaticos"),
    "Aves" to listOf("pajaro", "vuelo", "pluma", "huevo", "nido", "huella"),
    "Bocadillos" to listOf("b:¡Mira!", "b:¡Anillada!", "b:¡Nuevo!", "b:1", "b:2", "b:3", "b:"),
)

private fun contrast(c: Int): Int {
    val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
    return if (0.299 * r + 0.587 * g + 0.114 * b > 150) 0xFF1A1A1A.toInt() else 0xFFFFFFFF.toInt()
}

object Overlay {
    /** Dibuja el texto y los stickers sobre un lienzo de w × h (la foto recortada). */
    fun draw(ctx: Context, c: Canvas, e: Edit, w: Float, h: Float) {
        for (s in e.stickers) drawSticker(ctx, c, s, w, h)
        drawText(ctx, c, e, w, h)
    }

    fun drawText(ctx: Context, c: Canvas, e: Edit, w: Float, h: Float) {
        if (e.text.isBlank()) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = e.textColor; alpha = (e.textAlpha * 255).toInt().coerceIn(0, 255)
            textSize = w * e.textSize / 100f
            typeface = Fonts.get(ctx, e.textFont)
        }
        val margin = w * 0.03f
        val tw = p.measureText(e.text)
        val x = when (e.textPos % 3) { 0 -> margin; 1 -> (w - tw) / 2; else -> w - tw - margin }
        val y = if (e.textPos < 3) h - margin - p.descent() else margin - p.ascent()
        c.drawText(e.text, x, y, p)
    }

    fun drawSticker(ctx: Context, c: Canvas, s: Sticker, w: Float, h: Float) {
        val S = s.size * w
        c.save()
        c.translate(s.x * w, s.y * h); c.rotate(s.rot)
        val a = (s.alpha * 255).toInt().coerceIn(0, 255)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color; style = Paint.Style.FILL }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = s.color; style = Paint.Style.STROKE; strokeWidth = S * 0.07f * s.stroke
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        // capa propia para la transparencia y para los "huecos" de algunos iconos
        c.saveLayerAlpha(RectF(-S * 2, -S * 2, S * 2, S * 2), a)
        val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR); strokeWidth = line.strokeWidth; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        fun u(v: Float) = v * S
        fun arrow(x0: Float, y0: Float, x1: Float, y1: Float, both: Boolean = false) {
            val ang = atan2(y1 - y0, x1 - x0); val hd = u(0.2f) * max(1f, s.stroke * 0.8f)
            fun head(x: Float, y: Float, an: Float) {
                val pth = Path(); pth.moveTo(x + cos(an) * hd * 0.2f, y + sin(an) * hd * 0.2f)
                pth.lineTo(x - cos(an - 0.5f) * hd, y - sin(an - 0.5f) * hd); pth.lineTo(x - cos(an + 0.5f) * hd, y - sin(an + 0.5f) * hd); pth.close()
                c.drawPath(pth, fill)
            }
            c.drawLine(u(x0) + (if (both) cos(ang) * hd * 0.6f else 0f), u(y0) + (if (both) sin(ang) * hd * 0.6f else 0f),
                u(x1) - cos(ang) * hd * 0.6f, u(y1) - sin(ang) * hd * 0.6f, line)
            head(u(x1), u(y1), ang)
            if (both) head(u(x0), u(y0), ang + Math.PI.toFloat())
        }
        when {
            s.kind == "flecha_diag" -> arrow(-0.42f, 0.32f, 0.42f, -0.32f)
            s.kind == "flecha" -> arrow(-0.46f, 0f, 0.46f, 0f)
            s.kind == "flecha_doble" -> arrow(-0.46f, 0f, 0.46f, 0f, both = true)
            s.kind == "flecha_curva" -> {
                c.drawArc(RectF(u(-0.42f), u(-0.12f), u(0.42f), u(0.72f)), 200f, 120f, false, line)
                val an = Math.toRadians(320.0)
                val ex = (u(0.42f) * cos(an)).toFloat(); val ey = (u(0.3f) + u(0.42f) * sin(an)).toFloat()
                val dir = (an + Math.PI / 2).toFloat(); val hd = u(0.2f)
                val pth = Path(); pth.moveTo(ex + cos(dir) * hd * 0.5f, ey + sin(dir) * hd * 0.5f)
                pth.lineTo(ex - cos(dir - 0.5f) * hd, ey - sin(dir - 0.5f) * hd); pth.lineTo(ex - cos(dir + 0.5f) * hd, ey - sin(dir + 0.5f) * hd); pth.close()
                c.drawPath(pth, fill)
            }
            s.kind == "flecha_gruesa" -> {
                val pth = Path(); pth.moveTo(u(-0.46f), u(-0.12f)); pth.lineTo(u(0.06f), u(-0.12f)); pth.lineTo(u(0.06f), u(-0.3f))
                pth.lineTo(u(0.48f), 0f); pth.lineTo(u(0.06f), u(0.3f)); pth.lineTo(u(0.06f), u(0.12f)); pth.lineTo(u(-0.46f), u(0.12f)); pth.close()
                c.drawPath(pth, fill)
            }
            s.kind == "circulo" -> c.drawOval(RectF(u(-0.45f), u(-0.4f), u(0.45f), u(0.4f)), line)
            s.kind == "rectangulo" -> c.drawRoundRect(RectF(u(-0.46f), u(-0.32f), u(0.46f), u(0.32f)), u(0.04f), u(0.04f), line)
            s.kind == "linea" -> c.drawLine(u(-0.45f), u(0.25f), u(0.45f), u(-0.25f), line)
            s.kind == "estrella" -> {
                val pth = Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) u(0.48f) else u(0.2f); val an = Math.toRadians(-90.0 + i * 36)
                    val px = (r * cos(an)).toFloat(); val py = (r * sin(an)).toFloat() + u(0.03f)
                    if (i == 0) pth.moveTo(px, py) else pth.lineTo(px, py)
                }
                pth.close(); c.drawPath(pth, fill)
            }
            s.kind == "corazon" -> {
                val pth = Path(); pth.moveTo(0f, u(0.42f))
                pth.cubicTo(u(-0.6f), u(0.02f), u(-0.36f), u(-0.5f), 0f, u(-0.2f))
                pth.cubicTo(u(0.36f), u(-0.5f), u(0.6f), u(0.02f), 0f, u(0.42f)); pth.close(); c.drawPath(pth, fill)
            }
            s.kind == "camara" -> {
                c.drawRoundRect(RectF(u(-0.46f), u(-0.24f), u(0.46f), u(0.34f)), u(0.08f), u(0.08f), fill)
                c.drawRect(RectF(u(-0.16f), u(-0.36f), u(0.16f), u(-0.2f)), fill)
                c.drawCircle(0f, u(0.05f), u(0.2f), clear)
                c.drawCircle(0f, u(0.05f), u(0.12f), fill)
            }
            s.kind == "ubicacion" -> {
                val pth = Path(); pth.addCircle(0f, u(-0.14f), u(0.3f), Path.Direction.CW)
                pth.moveTo(u(-0.26f), u(0.0f)); pth.lineTo(0f, u(0.48f)); pth.lineTo(u(0.26f), u(0.0f)); pth.close()
                c.drawPath(pth, fill); c.drawCircle(0f, u(-0.14f), u(0.12f), clear)
            }
            s.kind == "visto" -> {
                c.drawCircle(0f, 0f, u(0.46f), fill)
                val ck = Path(); ck.moveTo(u(-0.22f), u(0.0f)); ck.lineTo(u(-0.05f), u(0.17f)); ck.lineTo(u(0.25f), u(-0.16f))
                c.drawPath(ck, Paint(clear).apply { style = Paint.Style.STROKE; strokeWidth = u(0.1f) })
            }
            s.kind == "sol" -> {
                c.drawCircle(0f, 0f, u(0.2f), fill)
                for (k in 0 until 8) {
                    val an = k * Math.PI / 4
                    c.drawLine((u(0.3f) * cos(an)).toFloat(), (u(0.3f) * sin(an)).toFloat(), (u(0.46f) * cos(an)).toFloat(), (u(0.46f) * sin(an)).toFloat(), line)
                }
            }
            s.kind == "nube" -> {
                c.drawCircle(u(-0.2f), u(0.08f), u(0.2f), fill); c.drawCircle(u(0.04f), u(-0.06f), u(0.26f), fill)
                c.drawCircle(u(0.26f), u(0.1f), u(0.18f), fill); c.drawRoundRect(RectF(u(-0.4f), u(0.08f), u(0.44f), u(0.28f)), u(0.1f), u(0.1f), fill)
            }
            s.kind == "luna" -> { c.drawCircle(0f, 0f, u(0.42f), fill); c.drawCircle(u(0.2f), u(-0.14f), u(0.36f), clear) }
            s.kind == "lupa" -> { c.drawCircle(u(-0.08f), u(-0.08f), u(0.28f), line); c.drawLine(u(0.13f), u(0.13f), u(0.42f), u(0.42f), Paint(line).apply { strokeWidth = line.strokeWidth * 1.5f }) }
            s.kind == "ojo" -> {
                val pth = Path(); pth.moveTo(u(-0.46f), 0f); pth.quadTo(0f, u(-0.5f), u(0.46f), 0f); pth.quadTo(0f, u(0.5f), u(-0.46f), 0f); pth.close()
                c.drawPath(pth, line); c.drawCircle(0f, 0f, u(0.13f), fill)
            }
            s.kind == "prismaticos" -> {
                c.drawCircle(u(-0.24f), u(0.12f), u(0.2f), line); c.drawCircle(u(0.24f), u(0.12f), u(0.2f), line)
                c.drawRoundRect(RectF(u(-0.36f), u(-0.36f), u(-0.12f), u(0.0f)), u(0.05f), u(0.05f), fill)
                c.drawRoundRect(RectF(u(0.12f), u(-0.36f), u(0.36f), u(0.0f)), u(0.05f), u(0.05f), fill)
                c.drawRect(RectF(u(-0.12f), u(-0.2f), u(0.12f), u(-0.06f)), fill)
            }
            s.kind == "pajaro" -> {
                c.drawOval(RectF(u(-0.3f), u(-0.1f), u(0.2f), u(0.24f)), fill)
                c.drawCircle(u(0.2f), u(-0.14f), u(0.13f), fill)
                val bk = Path(); bk.moveTo(u(0.3f), u(-0.2f)); bk.lineTo(u(0.48f), u(-0.13f)); bk.lineTo(u(0.3f), u(-0.08f)); bk.close(); c.drawPath(bk, fill)
                val tl = Path(); tl.moveTo(u(-0.22f), u(0.04f)); tl.lineTo(u(-0.5f), u(0.22f)); tl.lineTo(u(-0.16f), u(0.18f)); tl.close(); c.drawPath(tl, fill)
                val lg = Paint(line).apply { strokeWidth = u(0.04f) }
                c.drawLine(u(-0.04f), u(0.22f), u(-0.08f), u(0.4f), lg); c.drawLine(u(0.08f), u(0.22f), u(0.08f), u(0.4f), lg)
                c.drawCircle(u(0.23f), u(-0.17f), u(0.03f), clear)
            }
            s.kind == "vuelo" -> {
                val pth = Path(); pth.moveTo(u(-0.48f), u(-0.06f)); pth.quadTo(u(-0.24f), u(-0.3f), 0f, u(0.1f))
                pth.quadTo(u(0.24f), u(-0.3f), u(0.48f), u(-0.06f)); c.drawPath(pth, line)
            }
            s.kind == "pluma" -> {
                val pth = Path(); pth.moveTo(u(0.3f), u(-0.46f)); pth.quadTo(u(-0.4f), u(-0.2f), u(-0.3f), u(0.36f)); pth.quadTo(u(0.3f), u(0.1f), u(0.3f), u(-0.46f)); pth.close()
                c.drawPath(pth, fill)
                c.drawLine(u(0.26f), u(-0.4f), u(-0.42f), u(0.48f), Paint(clear).apply { strokeWidth = u(0.035f) })
                c.drawLine(u(-0.3f), u(0.32f), u(-0.42f), u(0.48f), Paint(line).apply { strokeWidth = u(0.035f) })
            }
            s.kind == "huevo" -> c.drawOval(RectF(u(-0.3f), u(-0.42f), u(0.3f), u(0.4f)), fill)
            s.kind == "nido" -> {
                c.drawCircle(u(-0.14f), u(-0.02f), u(0.14f), fill); c.drawCircle(u(0.14f), u(-0.04f), u(0.14f), fill)
                val pth = Path(); pth.moveTo(u(-0.48f), u(0.02f)); pth.quadTo(0f, u(0.6f), u(0.48f), u(0.02f)); pth.close(); c.drawPath(pth, fill)
                val tw = Paint(clear).apply { strokeWidth = u(0.025f) }
                c.drawLine(u(-0.38f), u(0.14f), u(0.3f), u(0.2f), tw); c.drawLine(u(-0.28f), u(0.26f), u(0.36f), u(0.12f), tw)
            }
            s.kind == "huella" -> {
                val lp = Paint(line).apply { strokeWidth = u(0.08f) * s.stroke }
                c.drawLine(0f, u(0.1f), 0f, u(-0.42f), lp); c.drawLine(0f, u(0.1f), u(-0.3f), u(-0.3f), lp)
                c.drawLine(0f, u(0.1f), u(0.3f), u(-0.3f), lp); c.drawLine(0f, u(0.1f), 0f, u(0.44f), lp)
            }
            s.kind.startsWith("b:") -> {
                val t = s.kind.removePrefix("b:").ifEmpty { s.text.ifBlank { "Texto" } }
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = contrast(s.color); textSize = u(0.26f); typeface = Fonts.get(ctx, 0); textAlign = Paint.Align.CENTER }
                val bw = max(u(0.8f), tp.measureText(t) + u(0.3f)); val bh = u(0.46f)
                c.drawRoundRect(RectF(-bw / 2, -bh / 2 - u(0.06f), bw / 2, bh / 2 - u(0.06f)), u(0.14f), u(0.14f), fill)
                val tl = Path(); tl.moveTo(-bw * 0.22f, bh / 2 - u(0.1f)); tl.lineTo(-bw * 0.3f, bh / 2 + u(0.16f)); tl.lineTo(-bw * 0.05f, bh / 2 - u(0.1f)); tl.close(); c.drawPath(tl, fill)
                c.drawText(t, 0f, -u(0.06f) - (tp.ascent() + tp.descent()) / 2, tp)
            }
        }
        c.restore() // capa
        c.restore()
    }
}
