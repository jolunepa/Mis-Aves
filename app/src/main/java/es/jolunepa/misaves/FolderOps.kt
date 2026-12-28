package es.jolunepa.misaves

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** Carpeta de destino al cambiar el nombre: misma carpeta madre, nombre nuevo (se conservan las subcarpetas). */
fun renamedPath(state: AppState, sp: Species, p: Photo, newName: String): String {
    val base = if (sp.phone) sp.folder else "${state.root}/${sp.folder}"
    val parent = base.substringBeforeLast('/', "")
    val newBase = if (parent.isEmpty()) newName else "$parent/$newName"
    return newBase + p.relPath.substring(minOf(base.length, p.relPath.length))
}

fun hscope_rename(act: MainActivity, state: AppState, sp: Species, newNameRaw: String) {
    val newName = newNameRaw.trim().replace("/", "-")
    if (newName.isEmpty() || newName == sp.folder.substringAfterLast('/')) return
    if (!sp.phone && sp.folder.isEmpty()) { toast(act, "Las fotos sueltas no están en una subcarpeta: no se puede cambiar el nombre"); return }
    if (sp.phone && !sp.folder.contains('/')) { toast(act, "Esta carpeta principal del móvil no se puede renombrar"); return }
    MainScope().launch {
        val n = Actions.moveEach(act, sp.photos) { p -> renamedPath(state, sp, p, newName) }
        toast(act, if (n > 0) "Carpeta renombrada a \"$newName\"" else "No se ha cambiado el nombre")
        state.reload()
    }
}

@Composable
fun FolderMenuDialog(sp: Species, onDismiss: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card, titleContentColor = C.Light,
        title = { Text(sp.common, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text("${sp.photos.size} fotos", color = C.Sub, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                SheetAction(Icons.Outlined.DriveFileRenameOutline, "Cambiar nombre", onClick = onRename)
                SheetAction(Icons.Outlined.Delete, "Borrar carpeta", color = C.Danger, onClick = onDelete)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = C.Acc) } },
    )
}

@Composable
fun FolderRenameDialog(sp: Species, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf(sp.folder.substringAfterLast('/')) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card, titleContentColor = C.Light,
        title = { Text("Cambiar nombre de la carpeta") },
        text = {
            Column {
                Text("Nombre actual: ${sp.folder.substringAfterLast('/')}", color = C.Sub, fontSize = 13.sp)
                if (!sp.phone) Text("Formato: Nombre común (Nombre científico)", color = C.Sub, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                FieldBox(name, { name = it }, "Nombre nuevo")
                Spacer(Modifier.height(8.dp))
                Text("Se moverán sus ${sp.photos.size} fotos a la carpeta con el nombre nuevo.", color = C.Sub, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onOk(name) }) { Text("Cambiar", color = C.Acc, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = C.Sub) } },
    )
}

@Composable
fun NewFolderDialog(tlf: Boolean, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card, titleContentColor = C.Light,
        title = { Text(if (tlf) "Nueva carpeta" else "Nueva especie") },
        text = {
            Column {
                FieldBox(name, { name = it }, if (tlf) "Nombre de la carpeta" else "Nombre común (Nombre científico)")
                Spacer(Modifier.height(8.dp))
                Text(
                    (if (tlf) "Se creará en Imágenes (Pictures). " else "") + "Después elige las fotos que irán dentro: una carpeta sin fotos no aparece en la galería.",
                    color = C.Sub, fontSize = 12.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { val n = name.trim().replace("/", "-"); if (n.isNotEmpty()) onOk(n) }) {
                Text("Elegir fotos", color = C.Acc, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = C.Sub) } },
    )
}

@Composable
fun NewFolderCard(label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).border(2.dp, C.Card2, RoundedCornerShape(14.dp)).clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            Box(Modifier.size(54.dp).clip(CircleShape).background(C.Card2), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Add, null, tint = C.Acc, modifier = Modifier.size(36.dp))
            }
        }
        Text(label, color = C.Acc, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp))
    }
}

/** Pantalla para elegir las fotos que van a la carpeta nueva. */
@Composable
fun PickScreen(act: MainActivity, state: AppState, destRel: String, name: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val folders = remember(state.species, state.phoneFolders) {
        (state.species + state.phoneFolders).filter { it.photos.isNotEmpty() }.sortedBy { normal(it.common) }
    }
    var from by remember { mutableStateOf<Species?>(null) }
    var menu by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val photos = remember(folders, from) {
        (from?.photos ?: folders.flatMap { it.photos }.distinctBy { it.id }.sortedByDescending { it.taken })
    }
    val byId = remember(folders) { folders.flatMap { it.photos }.associateBy { it.id } }
    val px = (ctx.resources.displayMetrics.widthPixels / 4).coerceAtLeast(128)

    fun run(copy: Boolean) {
        val list = selected.mapNotNull { byId[it] }
        scope.launch {
            val n = if (copy) Actions.copy(ctx, list, destRel) else Actions.move(act, list, destRel)
            if (n > 0) {
                toast(ctx, "\"$name\" creada con $n fotos")
                state.reload(); onBack()
            } else toast(ctx, "No se ha creado la carpeta")
        }
    }

    Column(Modifier.fillMaxSize().background(C.Bg).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = C.Text) }
            Column(Modifier.weight(1f)) {
                Text("Fotos para \"$name\"", color = C.Light, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (selected.isEmpty()) "Toca las fotos que quieras" else "${selected.size} elegidas", color = C.Sub, fontSize = 13.sp)
            }
        }
        Box(Modifier.padding(horizontal = 14.dp)) {
            Row(
                Modifier.clip(RoundedCornerShape(99.dp)).background(C.Card).clickable { menu = true }.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Desde: ${from?.common ?: "Todas las fotos"}", color = C.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Filled.ArrowDropDown, null, tint = C.Acc)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.heightIn(max = 420.dp).background(C.Card)) {
                DropdownMenuItem(text = { Text("Todas las fotos", color = C.Text) }, onClick = { from = null; menu = false })
                folders.forEach { f ->
                    DropdownMenuItem(text = { Text("${f.common} (${f.photos.size})", color = C.Text) }, onClick = { from = f; menu = false })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(photos, key = { it.id }) { p ->
                val isSel = p.id in selected
                Box(Modifier.aspectRatio(1f).clickable { selected = if (isSel) selected - p.id else selected + p.id }) {
                    AsyncImage(model = Thumb(p.uri, px), contentDescription = p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(C.Bar))
                    VideoBadge(p)
                    if (isSel) {
                        Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.45f)))
                        Icon(Icons.Filled.CheckCircle, null, tint = C.Acc, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp))
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().background(C.Bar).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val ok = selected.isNotEmpty()
            BigButton("Copiar aquí", { if (ok) run(true) }, Modifier.weight(1f), bg = if (ok) C.Card2 else C.Card, fg = if (ok) C.Acc else C.Sub)
            BigButton("Mover aquí", { if (ok) run(false) }, Modifier.weight(1f), bg = if (ok) C.Acc else C.Card, fg = if (ok) C.Bg else C.Sub)
        }
    }
}


/** Triángulo de "play" y duración sobre la miniatura de un vídeo */
@Composable
fun BoxScope.VideoBadge(p: Photo) {
    if (p.isPdf) {
        Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(C.Danger).padding(horizontal = 6.dp, vertical = 1.dp)) {
            Text("PDF", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        return
    }
    if (!p.isVideo) return
    Row(
        Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(C.Bg.copy(alpha = 0.7f)).padding(horizontal = 5.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.PlayArrow, null, tint = C.Text, modifier = Modifier.size(16.dp))
        if (p.duration > 0) Text(durText(p.duration), color = C.Text, fontSize = 11.sp)
    }
}
