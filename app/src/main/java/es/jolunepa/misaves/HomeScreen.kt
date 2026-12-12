package es.jolunepa.misaves

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FlutterDash
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

@Composable
fun HomeScreen(act: MainActivity, state: AppState, onOpen: (String) -> Unit, onNewFolder: (String, String) -> Unit, onCheckUpdates: () -> Unit, onChangeFolder: () -> Unit) {
    var toDelete by remember { mutableStateOf<Species?>(null) }
    var menuFor by remember { mutableStateOf<Species?>(null) }
    var toRename by remember { mutableStateOf<Species?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var askNoMedia by remember { mutableStateOf(false) }
    menuFor?.let { sp -> FolderMenuDialog(sp, onDismiss = { menuFor = null }, onRename = { menuFor = null; toRename = sp }, onDelete = { menuFor = null; toDelete = sp }) }
    toRename?.let { sp ->
        FolderRenameDialog(sp, onDismiss = { toRename = null }) { newName ->
            toRename = null
            hscope_rename(act, state, sp, newName)
        }
    }
    if (newFolder) NewFolderDialog(state.mode == "tlf", onDismiss = { newFolder = false }) { name ->
        newFolder = false
        val rel = if (state.mode == "tlf") "Pictures/$name" else "${state.root}/$name"
        onNewFolder(rel, name)
    }
    val hctx = androidx.compose.ui.platform.LocalContext.current
    val hscope = rememberCoroutineScope()
    if (askNoMedia) ConfirmDialog(
        title = "Quitar .nomedia",
        text = "Se borrará el archivo oculto .nomedia que esconde las fotos de ${state.root}. Las fotos no se tocan. Después Android las registrará (puede tardar un poco).",
        ok = "Quitar", onDismiss = { askNoMedia = false },
    ) { askNoMedia = false; hscope.launch { toast(hctx, "Registrando fotos…"); state.removeNoMedia() } }
    toDelete?.let { sp ->
        val n = sp.photos.size
        ConfirmDialog(
            title = "Borrar carpeta",
            text = "Se enviarán a la papelera las $n fotos de \"${sp.common}\" y la carpeta desaparecerá de la galería.\n\nPodrás recuperarlas desde la papelera del móvil durante 30 días.",
            ok = "Borrar", onDismiss = { toDelete = null },
        ) {
            toDelete = null
            hscope.launch {
                if (Actions.trashAll(act, sp.photos)) { toast(hctx, "Carpeta \"${sp.common}\" enviada a la papelera"); state.reload() }
            }
        }
    }
    var q by rememberSaveable { mutableStateOf("") }
    val nq = normal(q.trim())
    val tlf = state.mode == "tlf"
    val shown = state.shown
    val list = remember(shown, nq, state.speciesSort) {
        sortSpecies(if (nq.isEmpty()) shown else shown.filter { normal(it.folder).contains(nq) || normal(it.common).contains(nq) }, state.speciesSort)
    }
    val favPhotos = remember(state.species, state.phoneFolders, state.favs, state.photoSort) { state.photosFor(FAV_KEY) }
    val total = remember(shown) { shown.sumOf { it.photos.size } }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(38)
            Spacer(Modifier.width(10.dp))
            Text("Mi Galería", color = C.Light, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(if (tlf) "${shown.size} carpetas" else "${shown.size} especies", color = C.Sub, fontSize = 13.sp)
                Text("$total fotos", color = C.Sub, fontSize = 12.sp)
            }
        }
        ModeToggle(tlf) { state.changeMode(if (it) "tlf" else "aves") }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Card)
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = C.Sub)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) Text(if (tlf) "Buscar carpeta…" else "Buscar especie…", color = C.Sub, fontSize = 16.sp)
                BasicTextField(
                    q, { q = it }, singleLine = true,
                    textStyle = TextStyle(color = C.Text, fontSize = 16.sp),
                    cursorBrush = SolidColor(C.Acc), modifier = Modifier.fillMaxWidth(),
                )
            }
            if (q.isNotEmpty()) Icon(Icons.Filled.Close, "Borrar", tint = C.Sub, modifier = Modifier.clickable { q = "" })
            Spacer(Modifier.width(6.dp))
            if (tlf || state.root != null) {
                // Crear carpeta nueva (junto al botón de ordenar)
                Icon(
                    Icons.Outlined.CreateNewFolder, if (tlf) "Nueva carpeta" else "Nueva especie", tint = C.Acc,
                    modifier = Modifier.clip(RoundedCornerShape(99.dp)).clickable { newFolder = true }.padding(4.dp).size(26.dp),
                )
                Spacer(Modifier.width(6.dp))
                Box(Modifier.width(1.5.dp).height(24.dp).background(C.Card2))
                Spacer(Modifier.width(6.dp))
            }
            SortButton(SpeciesSort.entries, state.speciesSort, { it.label }, if (tlf) "Ordenar carpetas" else "Ordenar especies") { state.changeSpeciesSort(it) }
        }
        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (nq.isEmpty() && favPhotos.isNotEmpty()) {
                item(key = FAV_KEY) { SpeciesCard("Favoritas", "", favPhotos.size, favPhotos.first(), fav = true) { onOpen(FAV_KEY) } }
            }
            items(list, key = { it.folder }) { sp ->
                SpeciesCard(sp.common, sp.scientific, sp.photos.size, state.coverOf(sp), onLongClick = { menuFor = sp }) { onOpen(sp.folder) }
            }
            if (list.isEmpty() && !tlf && q.isEmpty() && (state.needAllFiles || (state.diskCount > 0 && state.noMedia))) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(14.dp)).background(C.Card).padding(16.dp)) {
                        if (state.needAllFiles) {
                            Text("Android no deja que la app vea las fotos de ${state.root}", color = C.Light, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Spacer(Modifier.height(8.dp))
                            Text("Esa carpeta está fuera de Imágenes y sus fotos no están registradas. Para poder mostrarlas, la app necesita el permiso \"Acceso a todos los archivos\". Actívalo en la pantalla que se abre y vuelve aquí.", color = C.Text, fontSize = 14.sp)
                            Spacer(Modifier.height(12.dp))
                            BigButton("Dar acceso a las carpetas", {
                                val i = android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, android.net.Uri.parse("package:${hctx.packageName}"))
                                runCatching { hctx.startActivity(i) }.onFailure { hctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                            })
                        } else {
                            Text("Hay ${state.diskCount} fotos ocultas", color = C.Light, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Spacer(Modifier.height(8.dp))
                            Text("En ${state.root} (o en una carpeta de fuera) hay un archivo .nomedia que oculta las fotos a todas las galerías. Si lo quitas, Mi Galería y la galería del móvil podrán mostrarlas. Tus fotos no se tocan.", color = C.Text, fontSize = 14.sp)
                            Spacer(Modifier.height(12.dp))
                            BigButton("Quitar .nomedia y mostrar las fotos", { askNoMedia = true })
                        }
                    }
                }
            } else if (list.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        when {
                            q.isNotEmpty() -> if (tlf) "No hay ninguna carpeta con \"$q\"." else "No hay ninguna especie con \"$q\"."
                            tlf -> "No hay otras carpetas con fotos en el teléfono."
                            state.diskCount > 0 && state.noMedia -> "En ${state.root} hay ${state.diskCount} fotos, pero esa carpeta (o una de las de fuera) tiene un archivo .nomedia que las oculta a todas las galerías. Borra ese archivo .nomedia o mueve Mi Galería a Imágenes (Pictures)."
                            state.diskCount > 0 -> "En ${state.root} hay ${state.diskCount} fotos, pero Android todavía no las tiene registradas. Cierra y vuelve a abrir la app en unos segundos."
                            else -> "La carpeta ${state.root ?: ""} no tiene fotos. Pulsa el botón de carpeta nueva (junto a ordenar) para crear una y meter fotos."
                        }, color = C.Sub, modifier = Modifier.padding(20.dp),
                    )
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!state.allFilesOk()) {
                        // Sin este permiso no se puede copiar/mover fuera de Imágenes, DCIM o Películas
                        Row(
                            Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(14.dp)).background(C.Card2)
                                .clickable {
                                    val i = android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, android.net.Uri.parse("package:${hctx.packageName}"))
                                    runCatching { hctx.startActivity(i) }.onFailure { hctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                                }.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.FolderOpen, null, tint = C.Acc, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Dar \"Acceso a todos los archivos\" para copiar y mover en cualquier carpeta", color = C.Text, fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(
                        Modifier.clip(RoundedCornerShape(99.dp)).background(C.Card).clickable(onClick = onCheckUpdates)
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.SystemUpdate, null, tint = C.Acc, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("Buscar actualización", color = C.Text, fontSize = 14.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(99.dp)).clickable(onClick = onChangeFolder).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.FolderOpen, null, tint = C.Sub, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp)); Text("Cambiar carpeta (${state.root?.substringAfterLast('/') ?: ""})", color = C.Sub, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Mi Galería v${BuildConfig.VERSION_NAME} · creada por ", color = C.Sub, fontSize = 12.sp)
                        // Al pulsar el nombre se abre su Instagram (en la app de Instagram si está instalada)
                        Text(
                            "jolunepa", color = C.Acc, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { openInstagram(ctx) }.padding(horizontal = 2.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SpeciesCard(name: String, sci: String, count: Int, cover: Photo, fav: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).background(if (fav) C.Card2 else C.Card).combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box {
            AsyncImage(
                model = Thumb(cover.uri, (androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics.widthPixels / 3).coerceAtLeast(256)), contentDescription = name, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(C.Bar),
            )
            if (fav) Icon(
                Icons.Filled.Star, null, tint = C.Acc,
                modifier = Modifier.padding(6.dp).size(26.dp).clip(RoundedCornerShape(99.dp)).background(C.Bg).padding(3.dp),
            )
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            // Nombre en una sola línea con letra estrecha; si aun así no cabe, se encoge lo justo
            FitText(name, Narrow, FontWeight.Bold, FontStyle.Normal, C.Text, maxSp = 12f)
            if (sci.isNotEmpty()) FitText(sci, NarrowItalic, FontWeight.Normal, FontStyle.Italic, C.Sub, maxSp = 9.5f, modifier = Modifier.padding(top = 1.dp))
            Text("$count fotos", color = C.Acc, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
        }
    }
}


@OptIn(ExperimentalTextApi::class)
val Narrow = FontFamily(
    Font(R.font.roboto_var, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700), FontVariation.width(75f))),
    Font(R.font.roboto_var, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400), FontVariation.width(75f))),
)

@OptIn(ExperimentalTextApi::class)
val NarrowItalic = FontFamily(
    Font(R.font.roboto_italic_var, FontWeight.Normal, FontStyle.Italic, variationSettings = FontVariation.Settings(FontVariation.weight(400), FontVariation.width(75f))),
)

/** Texto de una línea que reduce su tamaño hasta caber entero (sin puntos suspensivos). */
@Composable
fun FitText(text: String, family: FontFamily, weight: FontWeight, style: FontStyle, color: androidx.compose.ui.graphics.Color, maxSp: Float, minSp: Float = 6f, modifier: Modifier = Modifier) {
    var size by remember(text) { mutableFloatStateOf(maxSp) }
    var ready by remember(text) { mutableStateOf(false) }
    val boxH = with(LocalDensity.current) { (maxSp * 1.45f).sp.toDp() }
    Box(modifier.fillMaxWidth().heightIn(min = boxH), contentAlignment = Alignment.CenterStart) {
        Text(
            text, color = color, fontSize = size.sp, fontFamily = family, fontWeight = weight, fontStyle = style,
            maxLines = 1, softWrap = false,
            // Altura de línea propia del tamaño (la de por defecto es de 24 sp y cortaba la letra)
            lineHeight = (size * 1.3f).sp, letterSpacing = 0.sp,
            modifier = Modifier.drawWithContent { if (ready) drawContent() },
            onTextLayout = { r -> if (r.didOverflowWidth && size > minSp) size -= 0.5f else ready = true },
        )
    }
}


/** Botón de ordenar con su menú; el orden elegido se marca con una señal. */
@Composable
fun <T> SortButton(options: List<T>, current: T, label: (T) -> String, title: String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Icon(
            Icons.AutoMirrored.Filled.Sort, title, tint = C.Acc,
            modifier = Modifier.clip(RoundedCornerShape(99.dp)).clickable { open = true }.padding(4.dp).size(24.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = C.Card) {
            Text(title, color = C.Light, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            options.forEach { o ->
                DropdownMenuItem(
                    text = { Text(label(o), color = if (o == current) C.Acc else C.Text, fontWeight = if (o == current) FontWeight.Bold else FontWeight.Normal) },
                    leadingIcon = { if (o == current) Icon(Icons.Filled.Check, null, tint = C.Acc) else Spacer(Modifier.size(24.dp)) },
                    onClick = { open = false; onPick(o) },
                )
            }
        }
    }
}


/** Abre el perfil de Instagram de jolunepa: en la app si está instalada; si no, en el navegador. */
fun openInstagram(ctx: android.content.Context) {
    val uri = android.net.Uri.parse("https://www.instagram.com/jolunepa/")
    val view = android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
    try { ctx.startActivity(android.content.Intent(view).setPackage("com.instagram.android")) }
    catch (e: Exception) { runCatching { ctx.startActivity(view) } }
}


/** Botones Teléfono / Mis Aves para elegir qué carpetas ver. */
@Composable
fun ModeToggle(tlf: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(99.dp)).background(C.Bar).padding(4.dp),
    ) {
        for (isTlf in listOf(true, false)) {
            val on = isTlf == tlf
            val fg = if (on) C.Bg else C.Sub
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(99.dp)).background(if (on) C.Acc else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { onChange(isTlf) }.padding(vertical = 9.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isTlf) Icon(Icons.Outlined.PhoneAndroid, null, tint = fg, modifier = Modifier.size(26.dp))
                else Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    // Carpeta grande con el pajarito dentro
                    Icon(Icons.Filled.Folder, null, tint = fg, modifier = Modifier.size(38.dp))
                    Icon(Icons.Filled.FlutterDash, null, tint = if (on) C.Acc else C.Bar, modifier = Modifier.size(22.dp).offset(y = 2.5.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (isTlf) "Teléfono" else "Mi Galería", color = fg, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}
