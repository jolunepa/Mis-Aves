package es.jolunepa.misaves

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/** Pellizcar con dos dedos para cambiar el número de columnas. */
fun Modifier.pinchColumns(onBigger: () -> Unit, onSmaller: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        var zoom = 1f
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                zoom *= event.calculateZoom()
                if (zoom > 1.30f) { onBigger(); zoom = 1f }
                else if (zoom < 0.77f) { onSmaller(); zoom = 1f }
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderScreen(act: MainActivity, state: AppState, key: String, onBack: () -> Unit, onOpenPhoto: (Int) -> Unit, onCollage: (List<Long>, String) -> Unit = { _, _ -> }) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos = remember(state.species, state.phoneFolders, state.favs, key, state.photoSort) { state.photosFor(key) }
    var selected by remember(key) { mutableStateOf<Set<Long>>(emptySet()) }
    val selecting = selected.isNotEmpty()
    var dest by remember { mutableStateOf<DestMode?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val title = state.titleOf(key)
    val sel = photos.filter { it.id in selected }

    androidx.activity.compose.BackHandler(enabled = selecting) { selected = emptySet() }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().background(C.Bg).padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) {
                IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Filled.Close, "Salir", tint = C.Text) }
                Text("${selected.size}", color = C.Light, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { selected = if (selected.size == photos.size) emptySet() else photos.map { it.id }.toSet() }) {
                    Icon(Icons.Outlined.SelectAll, "Seleccionar todas", tint = C.Text)
                }
                val forCollage = selected.toList().mapNotNull { id -> photos.firstOrNull { it.id == id } }.filter { !it.isVideo && !it.isPdf }
                if (forCollage.size in 2..9) IconButton(onClick = { onCollage(forCollage.map { it.id }, forCollage.first().relPath) }) {
                    Icon(Icons.Outlined.Dashboard, "Collage", tint = C.Acc)
                }
                IconButton(onClick = { Actions.share(ctx, sel) }) { Icon(Icons.Outlined.Share, "Compartir", tint = C.Text) }
                IconButton(onClick = { dest = DestMode.COPY }) { Icon(Icons.Outlined.ContentCopy, "Copiar", tint = C.Text) }
                IconButton(onClick = { dest = DestMode.MOVE }) { Icon(Icons.Outlined.DriveFileMove, "Mover", tint = C.Text) }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Borrar", tint = C.Danger) }
            } else {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = C.Text) }
                Column(Modifier.weight(1f)) {
                    Text(title, color = C.Light, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${photos.size} fotos", color = C.Sub, fontSize = 13.sp)
                }
                SortButton(PhotoSort.entries, state.photoSort, { it.label }, "Ordenar fotos") { state.changePhotoSort(it) }
                Spacer(Modifier.width(8.dp))
            }
        }
        if (photos.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No hay fotos aquí.", color = C.Sub) }
        } else {
            val cols = state.cols
            val px = (androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics.widthPixels / cols).coerceAtLeast(128)
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize().pinchColumns(
                    onBigger = { state.setColumns(state.cols - 1) },
                    onSmaller = { state.setColumns(state.cols + 1) },
                ),
            ) {
                itemsIndexed(photos, key = { _, p -> p.id }) { i, p ->
                    val isSel = p.id in selected
                    Box(
                        Modifier.aspectRatio(1f).combinedClickable(
                            onClick = {
                                if (selecting) selected = if (isSel) selected - p.id else selected + p.id
                                else onOpenPhoto(i)
                            },
                            onLongClick = { selected = if (isSel) selected - p.id else selected + p.id },
                        )
                    ) {
                        AsyncImage(
                            model = Thumb(p.uri, px), contentDescription = p.name, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().background(C.Bar),
                        )
                        VideoBadge(p)
                        if (state.isFav(p) && key != FAV_KEY) Icon(
                            Icons.Filled.Star, null, tint = C.Acc,
                            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(16.dp),
                        )
                        if (selecting) {
                            Box(Modifier.fillMaxSize().background(if (isSel) C.Bg.copy(alpha = 0.45f) else C.Bg.copy(alpha = 0f)))
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
                                    .background(if (isSel) C.Acc else C.Bg.copy(alpha = 0.4f)).border(2.dp, C.Text, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { if (isSel) Icon(Icons.Filled.CheckCircle, null, tint = C.Bg, modifier = Modifier.size(22.dp)) }
                        }
                    }
                }
            }
        }
    }

    dest?.let { mode ->
        DestinationDialog(state, mode, onDismiss = { dest = null }) { rel ->
            dest = null
            val list = sel
            scope.launch {
                val n = if (mode == DestMode.COPY) Actions.copy(ctx, list, rel) else Actions.move(act, list, rel)
                toast(ctx, if (mode == DestMode.COPY) "$n fotos copiadas" else "$n fotos movidas")
                selected = emptySet()
                state.reload()
            }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Borrar ${sel.size} fotos",
            text = "Se borrarán definitivamente del móvil. No se podrán recuperar.",
            ok = "Borrar",
            onDismiss = { confirmDelete = false },
        ) {
            confirmDelete = false
            val list = sel
            scope.launch {
                if (Actions.trash(act, list)) { toast(ctx, "Borradas"); selected = emptySet(); state.reload() }
            }
        }
    }
}
