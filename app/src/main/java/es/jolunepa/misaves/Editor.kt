package es.jolunepa.misaves

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Todo lo que se ha cambiado en la foto. Las coordenadas de recorte van de 0 a 1. */
data class Edit(
    val rot: Int = 0,               // giros de 90° (0..3)
    val flip: Boolean = false,      // espejo horizontal
    val straighten: Float = 0f,     // grados (-15..15)
    val cl: Float = 0f, val ct: Float = 0f, val cr: Float = 1f, val cb: Float = 1f,
    val ratio: Float = 0f,          // 0 = libre, -1 = original
    val brightness: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f,
    val warmth: Float = 0f, val sharp: Float = 0f, val shadows: Float = 0f,
    val filter: String = "Ninguno",
    val text: String = "", val textSize: Float = 5f, val textColor: Int = 0xFFFFFFFF.toInt(), val textPos: Int = 2,
    val textFont: Int = 0, val textAlpha: Float = 1f,
    val stickers: List<Sticker> = emptyList(),
    val erase: List<EStroke> = emptyList(),
    val eyes: List<RedEye> = emptyList(),
)

val FILTERS = listOf("Ninguno", "Vivo", "Cálido", "Frío", "Blanco y negro", "Sepia", "Mate")
val POS_NAMES = listOf("Abajo izq.", "Abajo", "Abajo der.", "Arriba izq.", "Arriba", "Arriba der.")
val TABS = listOf("Recortar", "Ajustes", "Filtros", "Texto", "Stickers", "Retoque")

object EditOps {
    /** Giros, espejo y enderezado (ampliando lo justo para que no queden esquinas vacías). */
    fun geometry(src: Bitmap, e: Edit): Bitmap {
        var b = src
        if (e.rot % 4 != 0 || e.flip) {
            val m = Matrix(); m.postRotate(90f * e.rot); if (e.flip) m.postScale(-1f, 1f)
            b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        }
        if (abs(e.straighten) > 0.01f) {
            val w = b.width.toFloat(); val h = b.height.toFloat()
            val a = Math.toRadians(abs(e.straighten).toDouble())
            val s = max((w * cos(a) + h * sin(a)) / w, (w * sin(a) + h * cos(a)) / h).toFloat()
            val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.translate(w / 2, h / 2); c.rotate(e.straighten); c.scale(s, s); c.translate(-w / 2, -h / 2)
            c.drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            b = out
        }
        return b
    }

    fun crop(b: Bitmap, e: Edit): Bitmap {
        if (e.cl <= 0.001f && e.ct <= 0.001f && e.cr >= 0.999f && e.cb >= 0.999f) return b
        val x = (e.cl * b.width).roundToInt().coerceIn(0, b.width - 1)
        val y = (e.ct * b.height).roundToInt().coerceIn(0, b.height - 1)
        val w = ((e.cr - e.cl) * b.width).roundToInt().coerceIn(1, b.width - x)
        val h = ((e.cb - e.ct) * b.height).roundToInt().coerceIn(1, b.height - y)
        return Bitmap.createBitmap(b, x, y, w, h)
    }

    /** Luz, color, filtro y nitidez, píxel a píxel (en varios hilos). */
    suspend fun color(src: Bitmap, e: Edit): Bitmap {
        val noColor = e.brightness == 0f && e.contrast == 0f && e.saturation == 0f && e.warmth == 0f &&
            e.shadows == 0f && e.sharp == 0f && e.filter == "Ninguno"
        if (noColor) return src
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        var bri = e.brightness * 1.1f; var con = 1f + e.contrast / 100f; var sat = 1f + e.saturation / 100f; var warm = e.warmth * 0.6f
        var mono = false; var sepia = false; var mate = false
        when (e.filter) {
            "Vivo" -> { sat += 0.3f; con += 0.12f }
            "Cálido" -> warm += 18f
            "Frío" -> warm -= 18f
            "Blanco y negro" -> { mono = true; con += 0.1f }
            "Sepia" -> { mono = true; sepia = true }
            "Mate" -> { mate = true; con -= 0.08f; sat -= 0.15f }
        }
        val sh = e.shadows
        val out = IntArray(w * h)
        coroutineScope {
            val parts = 6
            (0 until parts).map { k ->
                async(Dispatchers.Default) {
                    val from = h * k / parts; val to = h * (k + 1) / parts
                    for (i in from * w until to * w) {
                        val c = px[i]
                        var r = ((c shr 16) and 255).toFloat(); var g = ((c shr 8) and 255).toFloat(); var b = (c and 255).toFloat()
                        r += bri; g += bri; b += bri
                        r = (r - 128f) * con + 128f; g = (g - 128f) * con + 128f; b = (b - 128f) * con + 128f
                        if (sh != 0f) {
                            val l = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 255f)
                            if (l < 128f) { val d = sh * (1f - l / 128f) * 0.9f; r += d; g += d; b += d }
                        }
                        r += warm; b -= warm
                        val gray = 0.299f * r + 0.587f * g + 0.114f * b
                        if (mono) { r = gray; g = gray; b = gray } else { r = gray + (r - gray) * sat; g = gray + (g - gray) * sat; b = gray + (b - gray) * sat }
                        if (sepia) { r = gray * 1.07f + 20f; g = gray * 0.95f + 8f; b = gray * 0.78f }
                        if (mate) { r = 18f + r * 0.9f; g = 18f + g * 0.9f; b = 22f + b * 0.9f }
                        out[i] = (c and -0x1000000) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
                    }
                }
            }.awaitAll()
        }
        var res = out
        if (e.sharp > 0f) {
            val k = e.sharp / 100f * 1.4f
            val s2 = IntArray(w * h)
            coroutineScope {
                val parts = 6
                (0 until parts).map { p ->
                    async(Dispatchers.Default) {
                        for (y in h * p / parts until h * (p + 1) / parts) for (x in 0 until w) {
                            val i = y * w + x
                            if (x == 0 || y == 0 || x == w - 1 || y == h - 1) { s2[i] = res[i]; continue }
                            val c = res[i]; val n1 = res[i - 1]; val n2 = res[i + 1]; val n3 = res[i - w]; val n4 = res[i + w]
                            fun ch(v: Int, sft: Int) = (v shr sft) and 255
                            fun one(sft: Int): Int {
                                val cc = ch(c, sft).toFloat(); val avg = (ch(n1, sft) + ch(n2, sft) + ch(n3, sft) + ch(n4, sft)) / 4f
                                return (cc + (cc - avg) * k).toInt().coerceIn(0, 255)
                            }
                            s2[i] = (c and -0x1000000) or (one(16) shl 16) or (one(8) shl 8) or one(0)
                        }
                    }
                }.awaitAll()
            }
            res = s2
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(res, 0, w, 0, 0, w, h)
        return bmp
    }

    /** Todo: geometría, recorte, color y, encima, texto y stickers (siempre sobre una copia nueva). */
    suspend fun all(ctx: Context, src: Bitmap, e: Edit): Bitmap {
        val b = color(crop(Retouch.apply(geometry(src, e), e.erase, e.eyes), e), e)
        if (e.text.isBlank() && e.stickers.isEmpty()) return b
        val out = b.copy(Bitmap.Config.ARGB_8888, true)
        Overlay.draw(ctx, Canvas(out), e, out.width.toFloat(), out.height.toFloat())
        return out
    }

    fun decode(ctx: Context, p: Photo, maxSide: Int?): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, p.uri)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            dec.isMutableRequired = true
            if (maxSide != null) {
                val s = maxSide.toFloat() / max(info.size.width, info.size.height)
                if (s < 1f) dec.setTargetSize((info.size.width * s).roundToInt(), (info.size.height * s).roundToInt())
            }
        }

    private val EXIF_TAGS = listOf(
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_BODY_SERIAL_NUMBER, ExifInterface.TAG_LENS_SPECIFICATION,
    )

    /** Guarda la foto editada como JPEG con los datos EXIF de la original. Devuelve null si va bien o el error. */
    suspend fun save(act: MainActivity, p: Photo, bmp: Bitmap, replace: Boolean): String? = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = java.io.File(act.cacheDir, "editada.jpg")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            // copiar EXIF de la original
            val oldExif = act.contentResolver.openInputStream(p.uri)?.use { ExifInterface(it) }
            val ne = ExifInterface(tmp)
            if (oldExif != null) for (t in EXIF_TAGS) oldExif.getAttribute(t)?.let { ne.setAttribute(t, it) }
            ne.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            ne.setAttribute(ExifInterface.TAG_SOFTWARE, "Mi Galería")
            ne.saveAttributes()

            val base = p.name.substringBeforeLast('.')
            val newName = if (replace) "$base.jpg" else "${base}_editada.jpg"
            if (android.os.Environment.isExternalStorageManager()) {
                val dir = java.io.File(Repo.ext, p.relPath)
                val orig = java.io.File(dir, p.name)
                val dst = if (replace) orig else run {
                    var f = java.io.File(dir, newName); var i = 2
                    while (f.exists()) { f = java.io.File(dir, "${base}_editada ($i).jpg"); i++ }
                    f
                }
                tmp.inputStream().use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
                if (replace && !p.name.endsWith(".jpg", true) && !p.name.endsWith(".jpeg", true)) {
                    // original en otro formato (png, heic…): el resultado es JPEG, se guarda con nombre .jpg
                    val j = java.io.File(dir, newName); dst.renameTo(j)
                }
                val paths = arrayOf(dst.absolutePath, java.io.File(dir, newName).absolutePath).distinct().toTypedArray()
                val done = kotlinx.coroutines.CompletableDeferred<Unit>(); var left = paths.size
                android.media.MediaScannerConnection.scanFile(act, paths, null) { _, _ -> if (--left <= 0) done.complete(Unit) }
                kotlinx.coroutines.withTimeoutOrNull(10000) { done.await() }
            } else if (replace) {
                if (!withContext(Dispatchers.Main) { Actions.askWriteOne(act, p) }) return@withContext "Cancelado"
                act.contentResolver.openOutputStream(p.uri, "wt")!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }
            } else {
                val v = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, p.relPath + "/")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = act.contentResolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v)
                    ?: return@withContext "No se puede guardar en esta carpeta"
                act.contentResolver.openOutputStream(uri)!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }
                act.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
            tmp.delete()
            null
        }.getOrElse { "No se ha podido guardar: ${it.message ?: "error"}" }
    }
}

/** Rectángulo de recorte más grande posible con la proporción pedida (en coordenadas 0..1). */
fun fitRatio(e: Edit, imgW: Int, imgH: Int): Edit {
    val r = when {
        e.ratio == 0f -> return e.copy(cl = 0f, ct = 0f, cr = 1f, cb = 1f)
        e.ratio < 0f -> imgW.toFloat() / imgH
        else -> e.ratio
    }
    // ancho relativo / alto relativo que da esa proporción en píxeles
    var w = 1f; var h = (imgW / r) / imgH
    if (h > 1f) { h = 1f; w = (imgH * r) / imgW }
    val l = (1f - w) / 2f; val t = (1f - h) / 2f
    return e.copy(cl = l, ct = t, cr = l + w, cb = t + h)
}

@Composable
fun EditorScreen(act: MainActivity, state: AppState, p: Photo, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember { mutableStateOf<Bitmap?>(null) }
    var e by remember { mutableStateOf(Edit()) }
    val history = remember { mutableStateListOf<Edit>() }
    var tab by remember { mutableIntStateOf(0) }
    var geo by remember { mutableStateOf<Bitmap?>(null) }       // vista con giros/enderezado (sin recorte)
    var ret by remember { mutableStateOf<Bitmap?>(null) }       // geo + borrador mágico y ojos
    var pending by remember { mutableStateOf<List<EStroke>>(emptyList()) }
    var retSub by remember { mutableIntStateOf(0) }
    var animalEyes by remember { mutableStateOf(false) }
    var brush by remember { mutableFloatStateOf(22f) }
    var working by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }   // vista final (recorte + color + texto)
    var showOriginal by remember { mutableStateOf(false) }
    var askSave by remember { mutableStateOf(false) }
    var askDiscard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var vertical by remember { mutableStateOf(false) }
    var ratioLabel by remember { mutableStateOf("Libre") }
    var selSticker by remember { mutableStateOf<Long?>(null) }
    var textSub by remember { mutableIntStateOf(0) }
    var stickerCat by remember { mutableStateOf("Flechas") }
    var newColor by remember { mutableIntStateOf(0xFFFFD166.toInt()) }

    fun push() { history.add(e); if (history.size > 40) history.removeAt(0) }
    fun change(n: Edit) { push(); e = n }

    LaunchedEffect(p.id) { src = withContext(Dispatchers.IO) { runCatching { EditOps.decode(ctx, p, 1600) }.getOrNull() } }
    LaunchedEffect(src, e.rot, e.flip, e.straighten) {
        val s = src ?: return@LaunchedEffect
        geo = withContext(Dispatchers.Default) { EditOps.geometry(s, e) }
    }
    LaunchedEffect(geo, e.erase, e.eyes) {
        val g = geo ?: return@LaunchedEffect
        working = e.erase.isNotEmpty()
        ret = withContext(Dispatchers.Default) { Retouch.apply(g, e.erase, e.eyes) }
        working = false
    }
    LaunchedEffect(ret, e.copy(text = "", stickers = emptyList(), textSize = 0f, textColor = 0, textPos = 0, textFont = 0, textAlpha = 0f, erase = emptyList(), eyes = emptyList())) {
        val g = ret ?: return@LaunchedEffect
        delay(40)
        // la vista previa no lleva texto ni stickers: se dibujan encima en vivo (así nunca se repiten)
        preview = withContext(Dispatchers.Default) { EditOps.color(EditOps.crop(g, e), e) }
    }

    val changed = e != Edit()
    BackHandler { if (changed) askDiscard = true else onClose() }

    Column(Modifier.fillMaxSize().background(C.Bg).systemBarsPadding()) {
        // barra superior
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (changed) askDiscard = true else onClose() }) { Icon(Icons.Filled.Close, "Cerrar", tint = C.Text) }
            Text(TABS[tab], color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { if (history.isNotEmpty()) e = history.removeAt(history.lastIndex) }, enabled = history.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Filled.Undo, "Deshacer", tint = if (history.isNotEmpty()) C.Text else C.Card2)
            }
            Box(
                Modifier.clip(RoundedCornerShape(99.dp)).background(if (changed) C.Acc else C.Card).clickable(enabled = changed && !saving) { askSave = true }
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            ) { Text("Guardar", color = if (changed) C.Bg else C.Sub, fontWeight = FontWeight.Bold) }
        }

        // foto
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            when {
                src == null -> CircularProgressIndicator(color = C.Acc)
                tab == 0 -> (ret ?: geo)?.let { g -> ZoomBox(tab) { CropView(g, e, onDragEnd = { old -> history.add(old) }) { e = it } } }
                tab == 5 -> (if (showOriginal) geo else ret)?.let { g ->
                    RetouchView(g, eyesMode = retSub == 1, animal = animalEyes, brushDp = brush, pending = pending,
                        onStroke = { pending = pending + it }, onEye = { change(e.copy(eyes = e.eyes + it)) })
                }
                else -> (if (showOriginal) src else preview)?.let { b ->
                    ZoomBox(tab) {
                        OverlayView(
                            b, if (showOriginal) Edit() else e, stickerMode = tab == 4, selected = selSticker,
                            onSelect = { selSticker = it },
                            onPress = { if (tab == 1 || tab == 2) showOriginal = it },
                            onStart = { push() },
                        ) { e = it }
                    }
                }
            }
            if (working && tab == 5) CircularProgressIndicator(color = C.Acc, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp))
            if (saving) Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = C.Acc); Spacer(Modifier.height(10.dp)); Text("Guardando…", color = C.Text)
                }
            }
        }

        // herramientas de cada pestaña
        Column(Modifier.fillMaxWidth().heightIn(max = 330.dp).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            when (tab) {
                0 -> {
                    val g = geo
                    val ratios = listOf("Libre" to 0f, "Original" to -1f, "1:1" to 1f, "3:2" to 1.5f, "4:3" to 4f / 3f,
                        "5:4" to 1.25f, "16:9" to 16f / 9f, "1,91:1" to 1.91f, "2:1" to 2f)
                    fun apply(label: String, base: Float, vert: Boolean) {
                        if (g == null) return
                        val r = when { base <= 0f || base == 1f -> base; vert -> 1f / base; else -> base }
                        ratioLabel = label
                        change(fitRatio(e.copy(ratio = r), g.width, g.height))
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ratios.forEach { (l, v) -> Chip(l, ratioLabel == l) { apply(l, v, vertical) } }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip(if (vertical) "▯ Vertical" else "▭ Horizontal", true, outlined = true) {
                            vertical = !vertical
                            ratios.firstOrNull { it.first == ratioLabel }?.let { (l, v) -> apply(l, v, vertical) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Enderezar", color = C.Sub, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text("${"%.1f".format(e.straighten)}°", color = C.Acc, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    var startSt by remember { mutableStateOf<Edit?>(null) }
                    Slider(
                        value = e.straighten, onValueChange = { if (startSt == null) startSt = e; e = e.copy(straighten = it) },
                        onValueChangeFinished = { startSt?.let { history.add(it) }; startSt = null },
                        valueRange = -15f..15f, colors = sliderColors(),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ToolButton(Icons.Filled.RotateRight, "Girar 90°") {
                            val n = e.copy(rot = (e.rot + 1) % 4)
                            // la proporción se gira con la foto (el ancho y el alto se intercambian)
                            val nr = n.copy(ratio = if (n.ratio > 0f) 1f / n.ratio else n.ratio)
                            change(if (g != null) fitRatio(nr, g.height, g.width) else nr.copy(cl = 0f, ct = 0f, cr = 1f, cb = 1f))
                            if (nr.ratio > 0f && nr.ratio != 1f) vertical = !vertical
                        }
                        ToolButton(Icons.Filled.Flip, "Voltear") { change(e.copy(flip = !e.flip)) }
                        ToolButton(Icons.AutoMirrored.Filled.Undo, "Restablecer") { ratioLabel = "Libre"; vertical = false; change(e.copy(rot = 0, flip = false, straighten = 0f, cl = 0f, ct = 0f, cr = 1f, cb = 1f, ratio = 0f)) }
                    }
                }
                1 -> {
                    var startAd by remember { mutableStateOf<Edit?>(null) }
                    @Composable
                    fun adj(name: String, v: Float, set: (Float) -> Edit, range: ClosedFloatingPointRange<Float> = -100f..100f) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = C.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            Text((if (v > 0) "+" else "") + v.roundToInt(), color = C.Acc, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = v, onValueChange = { if (startAd == null) startAd = e; e = set(it) },
                            onValueChangeFinished = { startAd?.let { history.add(it) }; startAd = null },
                            valueRange = range, colors = sliderColors(), modifier = Modifier.height(30.dp),
                        )
                    }
                    adj("Brillo", e.brightness, { e.copy(brightness = it) })
                    adj("Contraste", e.contrast, { e.copy(contrast = it) })
                    adj("Saturación", e.saturation, { e.copy(saturation = it) })
                    adj("Calidez", e.warmth, { e.copy(warmth = it) })
                    adj("Sombras", e.shadows, { e.copy(shadows = it) })
                    adj("Nitidez", e.sharp, { e.copy(sharp = it) }, 0f..100f)
                    Text("Mantén pulsada la foto para ver la original", color = C.Sub, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                2 -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FILTERS.forEach { f -> Chip(f, e.filter == f) { change(e.copy(filter = f)) } }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Mantén pulsada la foto para ver la original", color = C.Sub, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                3 -> {
                    FieldBox(e.text, { e = e.copy(text = it) }, "Escribe un texto o tu firma")
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Mi firma", false) { change(e.copy(text = "Jose A. Gómez Vázquez · www.jolunepa.es")) }
                        Chip("Borrar texto", false) { change(e.copy(text = "")) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Letra", "Color", "Tamaño", "Posición").forEachIndexed { i, t -> Chip(t, textSub == i) { textSub = i } }
                    }
                    Spacer(Modifier.height(8.dp))
                    when (textSub) {
                        0 -> FontGrid(e.textFont) { change(e.copy(textFont = it)) }
                        1 -> {
                            ColorPalette(e.textColor) { change(e.copy(textColor = it)) }
                            LabeledSlider("Transparencia", 1f - e.textAlpha, 0f..0.9f, { e = e.copy(textAlpha = 1f - it) }, { push() })
                        }
                        2 -> LabeledSlider("Tamaño", e.textSize, 2f..14f, { e = e.copy(textSize = it) }, { push() })
                        else -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            POS_NAMES.forEachIndexed { i, n -> Chip(n, e.textPos == i) { change(e.copy(textPos = i)) } }
                        }
                    }
                }
                5 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Borrador mágico", retSub == 0) { retSub = 0 }
                        Chip("Ojos rojos", retSub == 1) { retSub = 1 }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (retSub == 0) {
                        Text("Pinta encima de lo que quieres quitar y pulsa Borrar. Con dos dedos amplías la foto.", color = C.Text, fontSize = 13.sp)
                        LabeledSlider("Pincel", brush, 6f..60f, { brush = it }, {})
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Chip("Deshacer trazo", false) { if (pending.isNotEmpty()) pending = pending.dropLast(1) }
                            Chip(if (pending.isEmpty()) "Borrar" else "Borrar (${pending.size})", pending.isNotEmpty()) {
                                if (pending.isNotEmpty()) { change(e.copy(erase = e.erase + pending)); pending = emptyList() }
                            }
                            CompareChip { showOriginal = it }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Va mejor con cosas pequeñas o medianas: ramitas, cables, manchas, motas de polvo, personas al fondo.", color = C.Sub, fontSize = 12.sp)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("Personas (rojo)", !animalEyes) { animalEyes = false }
                            Chip("Animales (brillo)", animalEyes) { animalEyes = true }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Toca cada ojo y se corrige solo. Con dos dedos amplías la foto.", color = C.Text, fontSize = 13.sp)
                        LabeledSlider("Tamaño del círculo", brush, 6f..60f, { brush = it }, {})
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("Quitar el último", false) { if (e.eyes.isNotEmpty()) change(e.copy(eyes = e.eyes.dropLast(1))) }
                            CompareChip { showOriginal = it }
                        }
                    }
                }
                else -> {
                    val sel = e.stickers.firstOrNull { it.id == selSticker }
                    fun upd(f: (Sticker) -> Sticker) { if (sel != null) e = e.copy(stickers = e.stickers.map { if (it.id == sel.id) f(it) else it }) }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        STICKER_CATS.keys.forEach { k -> Chip(k, stickerCat == k) { stickerCat = k } }
                    }
                    Spacer(Modifier.height(8.dp))
                    StickerGrid(STICKER_CATS[stickerCat] ?: emptyList()) { kind ->
                        val st = Sticker(System.nanoTime(), kind, color = sel?.color ?: newColor, text = if (kind == "b:") "Texto" else "")
                        change(e.copy(stickers = e.stickers + st)); selSticker = st.id
                    }
                    Spacer(Modifier.height(8.dp))
                    if (sel == null) Text("Toca un sticker para ponerlo en la foto. Toca uno de la foto para cambiarlo.", color = C.Sub, fontSize = 12.sp)
                    else {
                        if (sel.kind == "b:") {
                            FieldBox(sel.text, { t -> upd { it.copy(text = t) } }, "Texto del bocadillo")
                            Spacer(Modifier.height(6.dp))
                        }
                        ColorPalette(sel.color) { c -> push(); newColor = c; upd { it.copy(color = c) } }
                        LabeledSlider("Grosor", sel.stroke, 0.4f..3f, { v -> upd { it.copy(stroke = v) } }, { push() })
                        LabeledSlider("Transparencia", 1f - sel.alpha, 0f..0.9f, { v -> upd { it.copy(alpha = 1f - v) } }, { push() })
                        Chip("Quitar este sticker", false) { change(e.copy(stickers = e.stickers.filter { it.id != sel.id })); selSticker = null }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // pestañas
        Row(Modifier.fillMaxWidth().background(C.Bar).padding(vertical = 6.dp)) {
            TABS.forEachIndexed { i, t ->
                Column(Modifier.weight(1f).clickable { tab = i }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(t, color = if (tab == i) C.Acc else C.Sub, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(40.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (tab == i) C.Acc else Color.Transparent))
                }
            }
        }
    }

    if (askDiscard) ConfirmDialog(
        title = "Descartar cambios", text = "Saldrás del editor sin guardar lo que has cambiado.", ok = "Descartar",
        onDismiss = { askDiscard = false },
    ) { askDiscard = false; onClose() }

    if (askSave) AlertDialog(
        onDismissRequest = { askSave = false }, containerColor = C.Card, titleContentColor = C.Light,
        title = { Text("Guardar cambios") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("¿Cómo quieres guardar la foto?", color = C.Text)
                SaveOption("Guardar como copia", "La original no se toca", C.Acc, C.Card2) { askSave = false; doSave(act, state, p, src, e, false, scope, { saving = it }, onClose) }
                SaveOption("Sustituir la original", "No se puede deshacer", C.Danger, C.Card) { askSave = false; doSave(act, state, p, src, e, true, scope, { saving = it }, onClose) }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = { askSave = false }) { Text("Cancelar", color = C.Sub) } },
    )
}

private fun doSave(
    act: MainActivity, state: AppState, p: Photo, preview: Bitmap?, e: Edit, replace: Boolean,
    scope: kotlinx.coroutines.CoroutineScope, setSaving: (Boolean) -> Unit, onClose: () -> Unit,
) {
    if (preview == null) return
    setSaving(true)
    scope.launch {
        val err = withContext(Dispatchers.Default) {
            runCatching {
                // se edita la foto a tamaño completo
                val full = withContext(Dispatchers.IO) { EditOps.decode(act, p, null) }
                val res = EditOps.all(act, full, e)
                EditOps.save(act, p, res, replace)
            }.getOrElse { "No se ha podido guardar (¿foto demasiado grande?)" }
        }
        setSaving(false)
        if (err == null) {
            if (replace) coil.Coil.imageLoader(act).memoryCache?.clear()   // que no se vea la miniatura antigua
            toast(act, if (replace) "Foto sustituida" else "Copia guardada"); state.reload(); onClose()
        } else toast(act, err)
    }
}

@Composable
private fun SaveOption(title: String, sub: String, col: Color, bg: Color, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(bg).border(2.dp, col, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(title, color = col, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(sub, color = C.Sub, fontSize = 12.sp)
    }
}

@Composable
private fun Chip(t: String, on: Boolean, outlined: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(99.dp))
            .background(if (on && !outlined) C.Acc else if (outlined) C.Card2 else C.Card)
            .then(if (outlined) Modifier.border(1.5.dp, C.Acc, RoundedCornerShape(99.dp)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(t, color = if (on && !outlined) C.Bg else C.Text, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp) }
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(6.dp)) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(C.Card), contentAlignment = Alignment.Center) { Icon(icon, label, tint = C.Text) }
        Text(label, color = C.Sub, fontSize = 11.sp)
    }
}

@Composable
private fun sliderColors() = SliderDefaults.colors(thumbColor = C.Text, activeTrackColor = C.Acc, inactiveTrackColor = C.Card2)

/** La foto con el marco de recorte: esquinas para ajustar y arrastrar dentro para mover. */
@Composable
private fun CropView(g: Bitmap, e: Edit, onDragEnd: (Edit) -> Unit, onChange: (Edit) -> Unit) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    val img = remember(g) { g.asImageBitmap() }
    val cur by rememberUpdatedState(e)
    val dens = LocalDensity.current
    val grab = with(dens) { 34.dp.toPx() }
    Box(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        if (box.width == 0) return@Box
        val s = min(box.width.toFloat() / g.width, box.height.toFloat() / g.height)
        val dw = g.width * s; val dh = g.height * s
        val ox = (box.width - dw) / 2; val oy = (box.height - dh) / 2
        Image(img, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        ComposeCanvas(
            Modifier.fillMaxSize().pointerInput(g) {
                var mode = 0 // 1..4 esquinas (tl,tr,bl,br), 5 mover
                var start = cur
                detectDragGestures(
                    onDragStart = { pos ->
                        start = cur
                        val c = cur
                        val pts = listOf(
                            Offset(ox + c.cl * dw, oy + c.ct * dh), Offset(ox + c.cr * dw, oy + c.ct * dh),
                            Offset(ox + c.cl * dw, oy + c.cb * dh), Offset(ox + c.cr * dw, oy + c.cb * dh),
                        )
                        val near = pts.indexOfFirst { (it - pos).getDistance() < grab * 1.6f }
                        mode = if (near >= 0) near + 1
                        else if (pos.x in ox + c.cl * dw..ox + c.cr * dw && pos.y in oy + c.ct * dh..oy + c.cb * dh) 5 else 0
                    },
                    onDragEnd = { if (mode != 0) onDragEnd(start) },
                    onDrag = { ch, d ->
                        ch.consume()
                        val c = cur; val dx = d.x / dw; val dy = d.y / dh
                        val minS = 0.06f
                        var n = c
                        when (mode) {
                            5 -> {
                                val w = c.cr - c.cl; val h = c.cb - c.ct
                                val l = (c.cl + dx).coerceIn(0f, 1f - w); val t = (c.ct + dy).coerceIn(0f, 1f - h)
                                n = c.copy(cl = l, ct = t, cr = l + w, cb = t + h)
                            }
                            in 1..4 -> {
                                var l = c.cl; var t = c.ct; var r = c.cr; var b = c.cb
                                if (mode == 1 || mode == 3) l = (l + dx).coerceIn(0f, r - minS) else r = (r + dx).coerceIn(l + minS, 1f)
                                if (mode == 1 || mode == 2) t = (t + dy).coerceIn(0f, b - minS) else b = (b + dy).coerceIn(t + minS, 1f)
                                val ratio = if (c.ratio < 0f) g.width.toFloat() / g.height else c.ratio
                                if (ratio > 0f) {
                                    // mantener proporción: el alto sale del ancho
                                    var hh = (r - l) * g.width / ratio / g.height
                                    if (mode == 1 || mode == 2) { t = b - hh; if (t < 0f) { t = 0f; hh = b; val ww = hh * g.height * ratio / g.width; if (mode == 1) l = r - ww else r = l + ww } }
                                    else { b = t + hh; if (b > 1f) { b = 1f; hh = 1f - t; val ww = hh * g.height * ratio / g.width; if (mode == 3) l = r - ww else r = l + ww } }
                                }
                                if (l >= 0f && r <= 1f && t >= 0f && b <= 1f && r - l >= minS && b - t >= minS) n = c.copy(cl = l, ct = t, cr = r, cb = b)
                            }
                        }
                        if (n != c) onChange(n)
                    },
                )
            },
        ) {
            val l = ox + e.cl * dw; val t = oy + e.ct * dh; val r = ox + e.cr * dw; val b = oy + e.cb * dh
            val shade = Color.Black.copy(alpha = 0.55f)
            drawRect(shade, Offset(ox, oy), Size(dw, t - oy))
            drawRect(shade, Offset(ox, b), Size(dw, oy + dh - b))
            drawRect(shade, Offset(ox, t), Size(l - ox, b - t))
            drawRect(shade, Offset(r, t), Size(ox + dw - r, b - t))
            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2f))
            for (k in 1..2) {
                drawLine(Color.White.copy(alpha = 0.6f), Offset(l + (r - l) * k / 3, t), Offset(l + (r - l) * k / 3, b), 1f)
                drawLine(Color.White.copy(alpha = 0.6f), Offset(l, t + (b - t) * k / 3), Offset(r, t + (b - t) * k / 3), 1f)
            }
            val L = 26.dp.toPx(); val sw = 5.dp.toPx()
            for ((x, y) in listOf(l to t, r to t, l to b, r to b)) {
                val sx = if (x == l) 1 else -1; val sy = if (y == t) 1 else -1
                drawLine(C.Acc, Offset(x, y), Offset(x + L * sx, y), sw)
                drawLine(C.Acc, Offset(x, y), Offset(x, y + L * sy), sw)
            }
        }
    }
}


@Composable
private fun LabeledSlider(name: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, onStart: () -> Unit) {
    var started by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = C.Text, fontSize = 14.sp, modifier = Modifier.width(110.dp))
        Slider(
            value = v, onValueChange = { if (!started) { started = true; onStart() }; onChange(it) },
            onValueChangeFinished = { started = false }, valueRange = range, colors = sliderColors(), modifier = Modifier.weight(1f),
        )
    }
}

/** Rejilla de tipos de letra con "Aa" escrito en cada una. */
@Composable
private fun FontGrid(selected: Int, onPick: (Int) -> Unit) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Fonts.list.indices.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { i ->
                    val on = i == selected
                    val fam = remember(i) { androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Typeface(Fonts.get(ctx, i))) }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) C.Card2 else C.Card)
                            .border(if (on) 2.dp else 0.dp, if (on) C.Acc else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable { onPick(i) }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Aa", fontFamily = fam, fontSize = 24.sp, color = if (on) C.Acc else C.Text, maxLines = 1)
                        Text(Fonts.list[i].name, fontSize = 11.sp, color = if (on) C.Light else C.Sub, maxLines = 1)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Rejilla de stickers de una categoría. */
@Composable
private fun StickerGrid(kinds: List<String>, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        kinds.chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k ->
                    Box(
                        Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(12.dp)).background(C.Card).clickable { onPick(k) },
                        contentAlignment = Alignment.Center,
                    ) {
                        ComposeCanvas(Modifier.size(48.dp)) {
                            drawIntoCanvas { cv ->
                                val st = Sticker(0, k, x = 0.5f, y = 0.5f, size = if (k.startsWith("b:")) 0.62f else 0.78f, color = 0xFFE6F1FB.toInt(), text = "Aa")
                                Overlay.drawSticker(ctx, cv.nativeCanvas, st, size.width, size.height)
                            }
                        }
                    }
                }
                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Foto con el texto y los stickers dibujados encima; en modo stickers se pueden tocar, mover, girar y cambiar de tamaño. */
@Composable
private fun OverlayView(
    b: Bitmap, e: Edit, stickerMode: Boolean, selected: Long?,
    onSelect: (Long?) -> Unit, onPress: (Boolean) -> Unit, onStart: () -> Unit, onChange: (Edit) -> Unit,
) {
    val ctx = LocalContext.current
    var box by remember { mutableStateOf(IntSize.Zero) }
    val img = remember(b) { b.asImageBitmap() }
    val cur by rememberUpdatedState(e)
    val sel by rememberUpdatedState(selected)
    val dens = LocalDensity.current
    val hr = with(dens) { 16.dp.toPx() }
    Box(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        if (box.width == 0) return@Box
        val sc = min(box.width.toFloat() / b.width, box.height.toFloat() / b.height)
        val dw = b.width * sc; val dh = b.height * sc
        val ox = (box.width - dw) / 2; val oy = (box.height - dh) / 2
        fun center(s: Sticker) = Offset(ox + s.x * dw, oy + s.y * dh)
        fun half(s: Sticker) = s.size * dw / 2
        Image(img, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        ComposeCanvas(
            Modifier.fillMaxSize()
                .pointerInput(stickerMode) {
                    detectTapGestures(
                        onPress = { if (!stickerMode) { onPress(true); tryAwaitRelease(); onPress(false) } },
                        onTap = { pos ->
                            if (!stickerMode) return@detectTapGestures
                            val s = cur.stickers.firstOrNull { it.id == sel }
                            if (s != null) {
                                val c = center(s); val h = half(s)
                                if ((pos - Offset(c.x - h, c.y - h)).getDistance() < hr * 1.6f) {
                                    onStart(); onChange(cur.copy(stickers = cur.stickers.filter { it.id != s.id })); onSelect(null); return@detectTapGestures
                                }
                            }
                            val hit = cur.stickers.lastOrNull { (pos - center(it)).getDistance() < half(it) * 1.1f + hr }
                            onSelect(hit?.id)
                        },
                    )
                }
                .pointerInput(stickerMode) {
                    if (!stickerMode) return@pointerInput
                    var mode = 0; var id = 0L
                    var startDist = 1f; var startSize = 0f; var startAng = 0f; var startRot = 0f
                    detectDragGestures(
                        onDragStart = { pos ->
                            mode = 0
                            val s = cur.stickers.firstOrNull { it.id == sel }
                            if (s != null) {
                                val c = center(s); val h = half(s)
                                when {
                                    (pos - Offset(c.x + h, c.y + h)).getDistance() < hr * 1.8f -> mode = 2
                                    (pos - Offset(c.x + h, c.y - h)).getDistance() < hr * 1.8f -> mode = 3
                                }
                                if (mode != 0) {
                                    id = s.id; startDist = max(1f, (pos - c).getDistance()); startSize = s.size
                                    startAng = atan2(pos.y - c.y, pos.x - c.x); startRot = s.rot
                                }
                            }
                            if (mode == 0) {
                                val hit = cur.stickers.lastOrNull { (pos - center(it)).getDistance() < half(it) * 1.1f + hr }
                                if (hit != null) { mode = 1; id = hit.id; onSelect(hit.id) }
                            }
                            if (mode != 0) onStart()
                        },
                        onDrag = { ch, d ->
                            if (mode == 0) return@detectDragGestures
                            ch.consume()
                            val s = cur.stickers.firstOrNull { it.id == id } ?: return@detectDragGestures
                            val c = center(s)
                            val n = when (mode) {
                                1 -> s.copy(x = (s.x + d.x / dw).coerceIn(0f, 1f), y = (s.y + d.y / dh).coerceIn(0f, 1f))
                                2 -> s.copy(size = (startSize * (ch.position - c).getDistance() / startDist).coerceIn(0.04f, 1.5f))
                                else -> s.copy(rot = startRot + Math.toDegrees((atan2(ch.position.y - c.y, ch.position.x - c.x) - startAng).toDouble()).toFloat())
                            }
                            onChange(cur.copy(stickers = cur.stickers.map { if (it.id == id) n else it }))
                        },
                    )
                },
        ) {
            drawIntoCanvas { cv ->
                val nc = cv.nativeCanvas
                nc.save(); nc.translate(ox, oy); nc.clipRect(0f, 0f, dw, dh)
                Overlay.draw(ctx, nc, e, dw, dh)
                nc.restore()
            }
            if (stickerMode) e.stickers.firstOrNull { it.id == selected }?.let { s ->
                val c = center(s); val h = half(s)
                drawRect(Color.White, Offset(c.x - h, c.y - h), Size(2 * h, 2 * h),
                    style = Stroke(2.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
                // quitar
                drawCircle(C.Danger, hr, Offset(c.x - h, c.y - h))
                val k = hr * 0.45f
                drawLine(Color.White, Offset(c.x - h - k, c.y - h - k), Offset(c.x - h + k, c.y - h + k), 3.dp.toPx())
                drawLine(Color.White, Offset(c.x - h - k, c.y - h + k), Offset(c.x - h + k, c.y - h - k), 3.dp.toPx())
                // girar
                drawCircle(C.Acc, hr, Offset(c.x + h, c.y - h))
                drawArc(C.Bg, 30f, 270f, false, Offset(c.x + h - k, c.y - h - k), Size(2 * k, 2 * k), style = Stroke(2.5f.dp.toPx()))
                // tamaño
                drawCircle(C.Acc, hr, Offset(c.x + h, c.y + h))
                drawLine(C.Bg, Offset(c.x + h - k, c.y + h - k), Offset(c.x + h + k, c.y + h + k), 3.dp.toPx())
            }
        }
    }
}


/** Botón que, mientras se mantiene pulsado, enseña la foto sin retocar. */
@Composable
private fun CompareChip(onPress: (Boolean) -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(99.dp)).background(C.Card2)
            .pointerInput(Unit) { detectTapGestures(onPress = { onPress(true); tryAwaitRelease(); onPress(false) }) }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text("Comparar", color = C.Text, fontSize = 14.sp) }
}


/**
 * Pellizcar con dos dedos para ampliar/reducir y desplazar la foto en el editor.
 * Con un dedo se siguen usando las herramientas (recorte, stickers, comparar…).
 */
@Composable
private fun ZoomBox(resetKey: Any, content: @Composable () -> Unit) {
    var scale by remember(resetKey) { mutableFloatStateOf(1f) }
    var off by remember(resetKey) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = ev.changes.count { it.pressed }
                        if (pressed == 0) break
                        if (pressed >= 2) {
                            val z = ev.calculateZoom(); val pan = ev.calculatePan(); val cen = ev.calculateCentroid(useCurrent = true)
                            val ns = (scale * z).coerceIn(1f, 8f)
                            var o = (off - cen) * (ns / scale) + cen + pan
                            // que la foto no se escape de la pantalla
                            o = Offset(o.x.coerceIn(size.width * (1 - ns), 0f), o.y.coerceIn(size.height * (1 - ns), 0f))
                            scale = ns; off = if (ns <= 1.001f) Offset.Zero else o
                            ev.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = off.x, translationY = off.y, transformOrigin = TransformOrigin(0f, 0f))) {
            content()
        }
    }
}
