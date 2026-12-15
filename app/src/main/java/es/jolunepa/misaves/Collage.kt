package es.jolunepa.misaves

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Hueco de una plantilla (0..1). */
data class Cell(val l: Float, val t: Float, val r: Float, val b: Float)
/** Encuadre de la foto dentro de su hueco: centro visible (u, v) y zoom. */
data class Frame(val u: Float = 0.5f, val v: Float = 0.5f, val zoom: Float = 1f)

object Layouts {
    /** Filas con k fotos cada una (o columnas si cols = true). */
    private fun rows(counts: List<Int>, cols: Boolean = false): List<Cell> {
        val out = ArrayList<Cell>(); val n = counts.size
        counts.forEachIndexed { ri, k ->
            for (ci in 0 until k) {
                val a = ri.toFloat() / n; val b = (ri + 1f) / n; val c = ci.toFloat() / k; val d = (ci + 1f) / k
                out += if (cols) Cell(a, c, b, d) else Cell(c, a, d, b)
            }
        }
        return out
    }
    /** Una grande a la izquierda (o arriba) y el resto en columna. */
    private fun big(rest: Int, top: Boolean, part: Float = 0.6f): List<Cell> {
        val out = ArrayList<Cell>()
        if (top) { out += Cell(0f, 0f, 1f, part); for (i in 0 until rest) out += Cell(i.toFloat() / rest, part, (i + 1f) / rest, 1f) }
        else { out += Cell(0f, 0f, part, 1f); for (i in 0 until rest) out += Cell(part, i.toFloat() / rest, 1f, (i + 1f) / rest) }
        return out
    }
    fun forCount(n: Int): List<List<Cell>> = when (n) {
        2 -> listOf(rows(listOf(2)), rows(listOf(1, 1)), listOf(Cell(0f, 0f, .62f, 1f), Cell(.62f, 0f, 1f, 1f)))
        3 -> listOf(big(2, false, .5f), big(2, true, .5f), rows(listOf(3)), rows(listOf(1, 1, 1)), big(2, false))
        4 -> listOf(rows(listOf(2, 2)), big(3, true), big(3, false), rows(listOf(4)), rows(listOf(1, 3)), rows(listOf(2, 2), cols = true))
        5 -> listOf(rows(listOf(2, 3)), rows(listOf(3, 2)), big(4, false), big(4, true), rows(listOf(2, 1, 2)))
        6 -> listOf(rows(listOf(3, 3)), rows(listOf(2, 2, 2)), big(5, true, .55f), rows(listOf(1, 2, 3)), rows(listOf(3, 3), cols = true))
        7 -> listOf(rows(listOf(3, 4)), rows(listOf(4, 3)), rows(listOf(2, 3, 2)), rows(listOf(1, 3, 3)))
        8 -> listOf(rows(listOf(4, 4)), rows(listOf(3, 2, 3)), rows(listOf(2, 2, 2, 2)), rows(listOf(4, 4), cols = true))
        else -> listOf(rows(listOf(3, 3, 3)), rows(listOf(2, 3, 4)), rows(listOf(4, 1, 4)), rows(listOf(3, 3, 3), cols = true))
    }
}

val COLLAGE_FORMATS = listOf("1:1" to 1f, "4:5" to 0.8f, "9:16" to 9f / 16f, "16:9" to 16f / 9f, "3:2" to 1.5f, "2:3" to 2f / 3f)

/** Posición de un hueco en un lienzo de W × H con separación y bordes. */
private fun cellRect(c: Cell, W: Float, H: Float, gap: Float): RectF {
    fun edge(v: Float, size: Float, lead: Boolean) = v * size + (if (v <= 0.0001f || v >= 0.9999f) gap else gap / 2) * (if (lead) 1 else -1)
    return RectF(edge(c.l, W, true), edge(c.t, H, true), edge(c.r, W, false), edge(c.b, H, false))
}

/** Dónde se dibuja la foto (bw × bh) dentro del hueco para cubrirlo, con su encuadre. */
private fun placement(bw: Int, bh: Int, cell: RectF, f: Frame): RectF {
    val s = max(cell.width() / bw, cell.height() / bh) * f.zoom
    val iw = bw * s; val ih = bh * s
    var left = cell.centerX() - f.u * iw; var top = cell.centerY() - f.v * ih
    // (sin coerceIn: por redondeos el rango podía quedar al revés y cerraba la app)
    left = max(min(left, cell.left), min(cell.right - iw, cell.left)); top = max(min(top, cell.top), min(cell.bottom - ih, cell.top))
    return RectF(left, top, left + iw, top + ih)
}

@Composable
fun CollageScreen(act: MainActivity, state: AppState, photos: List<Photo>, destRel: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val n = photos.size.coerceIn(2, 9)
    val layouts = remember(n) { Layouts.forCount(n) }
    var layoutIx by remember { mutableIntStateOf(0) }
    var format by remember { mutableIntStateOf(0) }
    var gap by remember { mutableFloatStateOf(0.015f) }
    var radius by remember { mutableFloatStateOf(0f) }
    var bg by remember { mutableIntStateOf(0xFFFFFFFF.toInt()) }
    var order by remember { mutableStateOf((0 until n).toList()) }       // qué foto va en cada hueco
    var frames by remember { mutableStateOf(List(n) { Frame() }) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var swapFrom by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    val thumbs = remember { mutableStateMapOf<Int, Bitmap>() }
    LaunchedEffect(Unit) {
        photos.take(n).forEachIndexed { i, p ->
            withContext(Dispatchers.IO) { runCatching { EditOps.decode(ctx, p, 1000) }.getOrNull() }?.let { thumbs[i] = it }
        }
    }
    BackHandler { onClose() }
    val ratio = COLLAGE_FORMATS[format].second
    val cells = layouts[layoutIx.coerceIn(0, layouts.size - 1)]

    Column(Modifier.fillMaxSize().background(C.Bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Cerrar", tint = C.Text) }
            Text("Collage", color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(
                Modifier.clip(RoundedCornerShape(99.dp)).background(C.Acc).clickable(enabled = !saving) {
                    saving = true
                    scope.launch {
                        val err = withContext(Dispatchers.Default) {
                            runCatching { saveCollage(act, photos.take(n), destRel, cells, order, frames, ratio, gap, radius, bg) }.getOrElse { "No se ha podido guardar" }
                        }
                        saving = false
                        if (err == null) { toast(ctx, "Collage guardado"); state.reload(); onClose() } else toast(ctx, err)
                    }
                }.padding(horizontal = 18.dp, vertical = 9.dp),
            ) { Text("Guardar", color = C.Bg, fontWeight = FontWeight.Bold) }
        }

        // vista previa
        Box(Modifier.weight(1f).fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
            var area by remember { mutableStateOf(IntSize.Zero) }
            Box(Modifier.fillMaxSize().onSizeChanged { area = it }, contentAlignment = Alignment.Center) {
                if (area.width > 0 && area.height > 0) {
                    val W: Float; val H: Float
                    if (area.width.toFloat() / area.height > ratio) { H = area.height.toFloat(); W = H * ratio } else { W = area.width.toFloat(); H = W / ratio }
                    val dens = LocalDensity.current
                    Box(Modifier.size(with(dens) { max(1f, W).toDp() }, with(dens) { max(1f, H).toDp() }).background(Color(bg))) {
                        cells.forEachIndexed { ci, c ->
                            val rc = cellRect(c, W, H, gap * W)
                            val pi = order.getOrElse(ci) { ci }
                            val bmp = thumbs[pi]
                            Box(
                                Modifier.offset { IntOffset(rc.left.roundToInt(), rc.top.roundToInt()) }
                                    .size(with(dens) { max(1f, rc.width()).toDp() }, with(dens) { max(1f, rc.height()).toDp() })
                                    .pointerInput(ci, swapFrom) {
                                        detectTapGestures(
                                            onTap = {
                                                val sf = swapFrom
                                                if (sf != null) {
                                                    if (sf != ci) {
                                                        val o = order.toMutableList(); val t = o[sf]; o[sf] = o[ci]; o[ci] = t; order = o
                                                        val fr = frames.toMutableList(); val tf = fr[sf]; fr[sf] = fr[ci]; fr[ci] = tf; frames = fr
                                                    }
                                                    swapFrom = null; selected = ci
                                                } else selected = if (selected == ci) null else ci
                                            },
                                            onLongPress = { swapFrom = ci; selected = ci },
                                        )
                                    }
                                    .pointerInput(ci, bmp, rc.width(), rc.height()) {
                                        detectTransformGestures { _, pan, zoom, _ ->
                                            val b = bmp ?: return@detectTransformGestures
                                            selected = ci
                                            val f = frames[ci]
                                            val place = placement(b.width, b.height, RectF(0f, 0f, rc.width(), rc.height()), f)
                                            val nz = (f.zoom * zoom).coerceIn(1f, 5f)
                                            val nu = (f.u - pan.x / place.width()).coerceIn(0f, 1f)
                                            val nv = (f.v - pan.y / place.height()).coerceIn(0f, 1f)
                                            frames = frames.toMutableList().also { it[ci] = Frame(nu, nv, nz) }
                                        }
                                    },
                            ) {
                                ComposeCanvas(Modifier.fillMaxSize()) {
                                    val cr = radius * min(W, H)
                                    val path = androidx.compose.ui.graphics.Path().apply {
                                        addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(cr)))
                                    }
                                    clipPath(path) {
                                        if (bmp != null) {
                                            val pl = placement(bmp.width, bmp.height, RectF(0f, 0f, size.width, size.height), frames.getOrElse(ci) { Frame() })
                                            drawImage(
                                                bmp.asImageBitmap(), dstOffset = IntOffset(pl.left.roundToInt(), pl.top.roundToInt()),
                                                dstSize = androidx.compose.ui.unit.IntSize(max(1, pl.width().roundToInt()), max(1, pl.height().roundToInt())),
                                            )
                                        } else drawRect(C.Card)
                                    }
                                    if (selected == ci) drawRoundRect(if (swapFrom == ci) C.Danger else C.Acc, cornerRadius = CornerRadius(cr), style = Stroke(3.dp.toPx()))
                                }
                            }
                        }
                    }
                }
            }
            if (saving) Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = C.Acc); Spacer(Modifier.height(10.dp)); Text("Guardando collage…", color = C.Text)
                }
            }
        }

        // ajustes
        Column(Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text(
                if (swapFrom != null) "Toca la foto con la que quieres intercambiarla"
                else "Arrastra o pellizca una foto para encuadrarla. Mantén pulsada una y toca otra para intercambiarlas.",
                color = if (swapFrom != null) C.Acc else C.Sub, fontSize = 12.sp,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                COLLAGE_FORMATS.forEachIndexed { i, (l, _) -> CChip(l, format == i) { format = i } }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                layouts.forEachIndexed { i, lay ->
                    val on = i == layoutIx
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(if (on) C.Card2 else C.Card)
                            .border(if (on) 2.dp else 0.dp, if (on) C.Acc else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable { layoutIx = i; frames = List(n) { Frame() } }.padding(7.dp),
                    ) {
                        ComposeCanvas(Modifier.fillMaxSize()) {
                            lay.forEach { c ->
                                drawRect(if (on) C.Acc else C.Sub, Offset(c.l * size.width + 1.5f, c.t * size.height + 1.5f),
                                    Size((c.r - c.l) * size.width - 3f, (c.b - c.t) * size.height - 3f))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            CSlider("Separación", gap, 0f..0.05f) { gap = it }
            CSlider("Esquinas", radius, 0f..0.08f) { radius = it }
            Text("Fondo", color = C.Text, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            ColorPalette(bg) { bg = it }
        }
    }
}

@Composable
private fun CChip(t: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(99.dp)).background(if (on) C.Acc else C.Card).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(t, color = if (on) C.Bg else C.Text, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp) }
}

@Composable
private fun CSlider(name: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = C.Text, fontSize = 14.sp, modifier = Modifier.width(96.dp))
        Slider(v, onChange, valueRange = range, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = C.Text, activeTrackColor = C.Acc, inactiveTrackColor = C.Card2))
    }
}

/** Monta el collage a buena resolución y lo guarda como foto nueva. Devuelve null si va bien. */
private suspend fun saveCollage(
    act: MainActivity, photos: List<Photo>, destRel: String, cells: List<Cell>, order: List<Int>, frames: List<Frame>,
    ratio: Float, gap: Float, radius: Float, bg: Int,
): String? {
    val long = 3000f
    val W = if (ratio >= 1f) long else long * ratio; val H = if (ratio >= 1f) long / ratio else long
    val out = Bitmap.createBitmap(W.roundToInt(), H.roundToInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(out); c.drawColor(bg)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    cells.forEachIndexed { ci, cell ->
        val rc = cellRect(cell, W, H, gap * W)
        val f = frames.getOrElse(ci) { Frame() }
        val p = photos[order.getOrElse(ci) { ci }]
        val need = (max(rc.width(), rc.height()) * f.zoom * 1.2f).roundToInt().coerceAtMost(4000)
        val b = withContext(Dispatchers.IO) { EditOps.decode(act, p, need) }
        val pl = placement(b.width, b.height, rc, f)
        c.save()
        val cr = radius * min(W, H)
        c.clipPath(Path().apply { addRoundRect(rc, cr, cr, Path.Direction.CW) })
        val m = Matrix(); m.setRectToRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), pl, Matrix.ScaleToFit.FILL)
        c.drawBitmap(b, m, paint)
        c.restore()
        b.recycle()
    }
    val name = "Collage_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".jpg"
    return withContext(Dispatchers.IO) {
        runCatching {
            if (android.os.Environment.isExternalStorageManager()) {
                val dir = java.io.File(Repo.ext, destRel); dir.mkdirs()
                val f = java.io.File(dir, name)
                f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                val done = kotlinx.coroutines.CompletableDeferred<Unit>()
                android.media.MediaScannerConnection.scanFile(act, arrayOf(f.absolutePath), null) { _, _ -> done.complete(Unit) }
                kotlinx.coroutines.withTimeoutOrNull(10000) { done.await() }
            } else {
                fun insert(rel: String) = act.contentResolver.insert(
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "$rel/"); put(MediaStore.MediaColumns.IS_PENDING, 1)
                    },
                )
                val uri = runCatching { insert(destRel) }.getOrNull() ?: insert("Pictures/Collages") ?: error("no")
                act.contentResolver.openOutputStream(uri)!!.use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                act.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
            null
        }.getOrElse { "No se ha podido guardar el collage" }
    }
}
