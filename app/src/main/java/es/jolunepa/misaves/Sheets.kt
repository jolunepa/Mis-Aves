package es.jolunepa.misaves

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.exifinterface.media.ExifInterface
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class DestMode { COPY, MOVE }

/** Datos EXIF legibles de una foto. */
fun readExif(ctx: Context, p: Photo): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>()
    if (p.isVideo) runCatching {
        val r = android.media.MediaMetadataRetriever(); r.setDataSource(ctx, p.uri)
        val d = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: p.duration
        out += "Duración" to durText(d)
        r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()?.let { out += "Fotogramas" to "${it.roundToInt()} fps" }
        r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { out += "Calidad" to "${it / 1_000_000} Mbps" }
        r.release()
    }
    if (!p.isVideo) runCatching {
        ctx.contentResolver.openInputStream(p.uri)?.use { ins ->
            val e = ExifInterface(ins)
            val make = e.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
            var model = e.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
            model = model.replace("_3", " III").replace("_2", " II")
            if (model.startsWith("NIKON ", ignoreCase = true)) model = "Nikon " + model.substring(6)
            val cam = if (model.contains(make.substringBefore(' '), ignoreCase = true) || make.isEmpty()) model
            else "${make.replace(" CORPORATION", "").lowercase().replaceFirstChar { it.uppercase() }} $model"
            if (cam.isNotBlank()) out += "Cámara" to cam
            e.getAttribute(ExifInterface.TAG_LENS_MODEL)?.takeIf { it.isNotBlank() }?.let { out += "Objetivo" to it.trim() }
            val focal = e.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)
            if (focal > 0) out += "Focal" to "${focal.roundToInt()} mm"
            val parts = ArrayList<String>()
            val t = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
            if (t > 0) parts += if (t < 1) "1/${(1 / t).roundToInt()} s" else "${"%.1f".format(t)} s"
            val f = e.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
            if (f > 0) parts += "f/" + (if (f % 1.0 == 0.0) f.toInt().toString() else "%.1f".format(f))
            val iso = e.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0)
            if (iso > 0) parts += "ISO $iso"
            if (parts.isNotEmpty()) out += "Exposición" to parts.joinToString(" · ")
            val bias = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, 0.0)
            if (bias != 0.0) out += "Compensación" to "${if (bias > 0) "+" else ""}${"%.1f".format(bias)} EV"
            e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { d ->
                runCatching {
                    val dt = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).parse(d)!!
                    out += "Fecha" to SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("es")).format(dt)
                }
            }
            e.latLong?.let { ll -> out += "GPS" to "%.5f, %.5f".format(Locale.ROOT, ll[0], ll[1]) }
        }
    }
    if (out.none { it.first == "Fecha" } && p.taken > 0) out += "Fecha" to SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("es")).format(Date(p.taken))
    val mb = "%.1f".format(Locale("es"), p.size / 1e6)
    out += "Tamaño" to (if (p.width > 0) "${p.width} × ${p.height} · " else "") + "$mb MB"
    out += "Carpeta" to p.relPath.substringAfterLast('/')
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoSheet(
    act: MainActivity, state: AppState, p: Photo, onDismiss: () -> Unit,
    onCopy: () -> Unit, onMove: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    var exif by remember(p.id) { mutableStateOf<List<Pair<String, String>>?>(null) }
    LaunchedEffect(p.id) { exif = withContext(Dispatchers.IO) { readExif(ctx, p) } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = C.Card, contentColor = C.Text) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(Thumb(p.uri, 256), null, contentScale = ContentScale.Crop, modifier = Modifier.size(84.dp).clip(RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Datos EXIF", color = C.Light, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(p.name, color = C.Sub, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(12.dp))
            val e = exif
            if (e == null) CircularProgressIndicator(color = C.Acc, modifier = Modifier.size(24.dp))
            else e.forEach { (k, v) ->
                Row(Modifier.padding(vertical = 3.dp)) {
                    Text(k, color = C.Sub, fontSize = 14.sp, modifier = Modifier.width(112.dp))
                    Text(v, color = C.Text, fontSize = 14.sp)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = C.Card2)
            SheetAction(Icons.Outlined.Chat, "Enviar por WhatsApp") { onDismiss(); Actions.share(ctx, listOf(p), "com.whatsapp") }
            SheetAction(Icons.Outlined.Bluetooth, "Enviar por Bluetooth") { onDismiss(); Actions.share(ctx, listOf(p), "com.android.bluetooth") }
            SheetAction(Icons.Outlined.Share, "Compartir con otra app…") { onDismiss(); Actions.share(ctx, listOf(p)) }
            val fav = state.isFav(p)
            SheetAction(if (fav) Icons.Filled.Star else Icons.Outlined.StarBorder, if (fav) "Quitar de favoritas" else "Añadir a favoritas") { state.toggleFav(p) }
            if (state.speciesOf(p) != null) {
                val isCover = state.isCover(p)
                SheetAction(Icons.Outlined.Wallpaper, if (isCover) "Quitar como portada de la especie" else "Usar como portada de la especie") {
                    state.toggleCover(p); onDismiss()
                    toast(ctx, if (isCover) "Portada quitada: se usará la última foto" else "Portada de la especie cambiada")
                }
            }
            SheetAction(Icons.Outlined.ContentCopy, "Copiar a…") { onDismiss(); onCopy() }
            SheetAction(Icons.Outlined.DriveFileMove, "Mover a…") { onDismiss(); onMove() }
            SheetAction(Icons.Outlined.DriveFileRenameOutline, "Cambiar nombre") { onDismiss(); onRename() }
            SheetAction(Icons.Outlined.Delete, "Borrar (a la papelera)", color = C.Danger) { onDismiss(); onDelete() }
        }
    }
}

@Composable
fun SheetAction(icon: ImageVector, text: String, color: Color = C.Text, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 11.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(99.dp)).background(C.Bg), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (color == C.Text) C.Acc else color, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(text, color = color, fontSize = 16.sp)
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card, titleContentColor = C.Light, textContentColor = C.Text,
        title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = onOk) { Text(ok, color = C.Danger, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = C.Acc) } },
    )
}

@Composable
fun FieldBox(value: String, onChange: (String) -> Unit, hint: String) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.Bg).padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) Text(hint, color = C.Sub, fontSize = 16.sp)
        BasicTextField(
            value, onChange, singleLine = true, textStyle = TextStyle(color = C.Text, fontSize = 16.sp),
            cursorBrush = SolidColor(C.Acc), modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun RenameDialog(p: Photo, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf(p.name.substringBeforeLast('.')) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card, titleContentColor = C.Light,
        title = { Text("Cambiar nombre") },
        text = {
            Column {
                Text("Nombre actual: ${p.name}", color = C.Sub, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                FieldBox(name, { name = it }, "Nombre nuevo")
            }
        },
        confirmButton = { TextButton(onClick = { onOk(name) }) { Text("Cambiar", color = C.Acc, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = C.Sub) } },
    )
}

/** Elegir a qué carpeta copiar o mover: otra especie, otra carpeta del móvil o una nueva. */
@Composable
fun DestinationDialog(state: AppState, mode: DestMode, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val root = state.root
    var others by remember { mutableStateOf<List<String>>(emptyList()) }
    var tab by remember { mutableIntStateOf(if (root == null) 1 else 0) }
    var newName by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        others = withContext(Dispatchers.IO) { Repo.folders(ctx) }.filter { root == null || !it.startsWith("$root/", true) && !it.equals(root, true) }
    }
    val verb = if (mode == DestMode.COPY) "Copiar" else "Mover"
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card, titleContentColor = C.Light,
        title = { Text("$verb a…") },
        text = {
            Column(Modifier.heightIn(max = 460.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Especies", "Otras carpetas", "Nueva").forEachIndexed { i, t ->
                        if (i == 0 && root == null) return@forEachIndexed
                        Box(
                            Modifier.clip(RoundedCornerShape(99.dp)).background(if (tab == i) C.Acc else C.Bg).clickable { tab = i }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) { Text(t, color = if (tab == i) C.Bg else C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                when (tab) {
                    0 -> {
                        FieldBox(q, { q = it }, "Buscar especie…")
                        Spacer(Modifier.height(6.dp))
                        val nq = normal(q)
                        LazyColumn {
                            items(state.species.filter { nq.isEmpty() || normal(it.folder).contains(nq) }, key = { it.folder }) { sp ->
                                DestRow(sp.common, "${sp.photos.size} fotos") { onPick("$root/${sp.folder}") }
                            }
                        }
                    }
                    1 -> LazyColumn {
                        if (others.isEmpty()) item { Text("No hay otras carpetas con fotos.", color = C.Sub) }
                        items(others) { f -> DestRow(friendlyFolder(f), f) { onPick(f) } }
                    }
                    else -> Column {
                        if (root != null) {
                            Text("Nueva carpeta dentro de Mi Galería:", color = C.Sub, fontSize = 13.sp)
                            Spacer(Modifier.height(6.dp))
                        }
                        FieldBox(newName, { newName = it }, if (root != null) "Nombre común (Nombre científico)" else "Nombre de la carpeta")
                        Spacer(Modifier.height(10.dp))
                        if (root != null) BigButton("$verb aquí", { if (newName.isNotBlank()) onPick("$root/${newName.trim()}") })
                        Spacer(Modifier.height(14.dp))
                        Text("O una carpeta nueva en Pictures:", color = C.Sub, fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        BigButton("$verb a Pictures/${newName.ifBlank { "…" }}", {
                            if (newName.isNotBlank()) onPick("Pictures/${newName.trim()}")
                        }, bg = C.Card2, fg = C.Acc)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = C.Acc) } },
    )
}

@Composable
fun DestRow(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Folder, null, tint = C.Acc, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = C.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = C.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
