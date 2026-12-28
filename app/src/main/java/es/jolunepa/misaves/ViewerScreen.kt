package es.jolunepa.misaves

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import kotlinx.coroutines.sync.withLock
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.ZoomSpec
import androidx.compose.ui.layout.onSizeChanged
import me.saket.telephoto.zoomable.coil.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

@Composable
fun ViewerScreen(act: MainActivity, state: AppState, key: String, start: Int, onBack: () -> Unit, onEdit: (Photo) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos = remember(state.species, state.phoneFolders, key, state.photoSort) { state.photosFor(key) }
    if (photos.isEmpty()) { LaunchedEffect(Unit) { onBack() }; return }
    val pager = rememberPagerState(initialPage = start.coerceIn(0, photos.lastIndex)) { photos.size }
    var showUi by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var dest by remember { mutableStateOf<DestMode?>(null) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val current = photos[pager.currentPage.coerceIn(0, photos.lastIndex)]
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Pantalla completa: se ocultan las barras del sistema mientras no se muestren los botones.
    DisposableEffect(showUi) {
        val ctl = WindowCompat.getInsetsController(act.window, act.window.decorView)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (showUi) ctl.show(WindowInsetsCompat.Type.systemBars()) else ctl.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { }
    }
    DisposableEffect(Unit) {
        onDispose {
            WindowCompat.getInsetsController(act.window, act.window.decorView).show(WindowInsetsCompat.Type.systemBars())
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        HorizontalPager(state = pager, key = { photos[it].id }, beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize()) { page ->
            val p = photos[page]
            var view by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
            if (p.isVideo) {
                VideoPage(p, active = pager.currentPage == page, barsShown = showUi) { showUi = it }
                return@HorizontalPager
            }
            if (p.isPdf) {
                PdfPage(p, barsShown = showUi) { showUi = !showUi }
                return@HorizontalPager
            }
            ZoomableAsyncImage(
                model = p.uri,
                contentDescription = p.name,
                state = rememberZoomableImageState(rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = 10f))),
                modifier = Modifier.fillMaxSize().onSizeChanged { view = it },
                onClick = { showUi = !showUi },
                // Doble toque: la foto llena toda la pantalla (sin bordes), en vertical u horizontal.
                // Otro doble toque la devuelve a verse entera. Ampliar más se hace con los dedos.
                onDoubleClick = { st, _ ->
                    val b = st.transformedContentBounds
                    if ((st.zoomFraction ?: 0f) > 0.001f || b.width <= 0f || b.height <= 0f || view.width == 0) st.resetZoom()
                    else {
                        val f = maxOf(view.width / b.width, view.height / b.height)
                        if (f > 1.01f) st.zoomBy(f, centroid = androidx.compose.ui.geometry.Offset(view.width / 2f, view.height / 2f))
                    }
                },
                onLongClick = { sheet = true },
            )
        }

        if (showUi) {
            Row(
                Modifier.fillMaxWidth().background(C.Bg.copy(alpha = 0.85f)).statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = C.Text) }
                Column(Modifier.weight(1f)) {
                    Text(current.name, color = C.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${pager.currentPage + 1} / ${photos.size}", color = C.Sub, fontSize = 12.sp)
                }
                IconButton(onClick = {
                    act.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }) { Icon(Icons.Outlined.ScreenRotation, "Girar", tint = C.Text) }
                IconButton(onClick = { sheet = true }) { Icon(Icons.Outlined.Info, "Datos EXIF", tint = C.Text) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Más", tint = C.Text) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = C.Card) {
                        DropdownMenuItem(text = { Text("Copiar a…", color = C.Text) }, onClick = { menu = false; dest = DestMode.COPY })
                        DropdownMenuItem(text = { Text("Mover a…", color = C.Text) }, onClick = { menu = false; dest = DestMode.MOVE })
                        DropdownMenuItem(text = { Text("Cambiar nombre", color = C.Text) }, onClick = { menu = false; rename = true })
                        DropdownMenuItem(text = { Text("Borrar", color = C.Danger) }, onClick = { menu = false; confirmDelete = true })
                    }
                }
            }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(C.Bg.copy(alpha = 0.85f))
                    .navigationBarsPadding().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                val fav = state.isFav(current)
                BottomAction(if (fav) Icons.Filled.Star else Icons.Outlined.StarBorder, "Favorita") { state.toggleFav(current) }
                if (!current.isVideo && !current.isPdf) BottomAction(Icons.Outlined.Edit, "Editar", tint = C.Acc) { onEdit(current) }
                BottomAction(Icons.Outlined.Info, "EXIF") { sheet = true }
                BottomAction(Icons.Outlined.Share, "Compartir") { Actions.share(ctx, listOf(current)) }
                BottomAction(Icons.Outlined.Delete, "Borrar", tint = C.Danger) { confirmDelete = true }
            }
        }
    }

    if (sheet) PhotoSheet(
        act, state, current, onDismiss = { sheet = false },
        onCopy = { dest = DestMode.COPY }, onMove = { dest = DestMode.MOVE },
        onRename = { rename = true }, onDelete = { confirmDelete = true },
    )
    dest?.let { mode ->
        DestinationDialog(state, mode, onDismiss = { dest = null }) { rel ->
            dest = null
            val p = current
            scope.launch {
                val n = if (mode == DestMode.COPY) Actions.copy(ctx, listOf(p), rel) else Actions.move(act, listOf(p), rel)
                toast(ctx, if (n == 0) "No se ha podido" else if (mode == DestMode.COPY) "Foto copiada" else "Foto movida")
                state.reload()
            }
        }
    }
    if (rename) RenameDialog(current, onDismiss = { rename = false }) { name ->
        rename = false
        val p = current
        scope.launch {
            val err = Actions.rename(act, p, name)
            toast(ctx, err ?: "Nombre cambiado")
            state.reload()
        }
    }
    if (confirmDelete) ConfirmDialog(
        title = "Borrar foto",
        text = "Se borrará definitivamente del móvil. No se podrá recuperar.",
        ok = "Borrar", onDismiss = { confirmDelete = false },
    ) {
        confirmDelete = false
        val p = current
        scope.launch { if (Actions.trash(act, listOf(p))) { toast(ctx, "Borrada"); state.reload() } }
    }
}

@Composable
fun RowScope.BottomAction(icon: ImageVector, label: String, tint: androidx.compose.ui.graphics.Color = C.Text, onClick: () -> Unit) {
    // cada botón ocupa lo mismo, así caben todos y el texto no se parte
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            label, color = if (tint == C.Text) C.Sub else tint, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
        )
    }
}


/** Reproductor de vídeo (Media3): controles propios; al mostrarse, también aparecen las barras de la app. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoPage(p: Photo, active: Boolean, barsShown: Boolean, onControls: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    if (!active) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            coil.compose.AsyncImage(Thumb(p.uri, 1080), p.name, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize())
            Icon(Icons.Filled.PlayArrow, null, tint = C.Text, modifier = Modifier.size(72.dp).clip(CircleShape).background(C.Bg.copy(alpha = 0.6f)).padding(10.dp))
        }
        return
    }
    val player = remember(p.id) {
        // si el descodificador principal del móvil no puede, se prueba con otro
        val rf = androidx.media3.exoplayer.DefaultRenderersFactory(ctx).setEnableDecoderFallback(true)
        androidx.media3.exoplayer.ExoPlayer.Builder(ctx, rf).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(p.uri)); prepare(); playWhenReady = true
        }
    }
    var failed by remember(p.id) { mutableStateOf(false) }
    var why by remember(p.id) { mutableStateOf("") }
    var triedFile by remember(p.id) { mutableStateOf(false) }
    DisposableEffect(player) {
        val l = object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // segundo intento: abrir el archivo directamente (con "Acceso a todos los archivos")
                val f = java.io.File(Repo.ext, "${p.relPath}/${p.name}")
                if (!triedFile && android.os.Environment.isExternalStorageManager() && f.canRead()) {
                    triedFile = true
                    player.setMediaItem(androidx.media3.common.MediaItem.fromUri(android.net.Uri.fromFile(f))); player.prepare(); player.play()
                    return
                }
                why = error.errorCodeName; failed = true
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    if (failed) {
        // formato que el reproductor de la app no sabe abrir: se ofrece otra app del móvil
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            coil.compose.AsyncImage(Thumb(p.uri, 720), p.name, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(220.dp))
            Spacer(Modifier.height(16.dp))
            Text("Este vídeo (${p.name.substringAfterLast('.', "?").uppercase()}) no se puede reproducir aquí.", color = C.Text, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (why.isNotEmpty()) Text("Motivo: $why", color = C.Sub, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            BigButton("Abrir con otra app", { openWith(ctx, p) })
        }
        return
    }
    var pv by remember { mutableStateOf<androidx.media3.ui.PlayerView?>(null) }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { c ->
            SwipePlayerView(c).also { pv = it }.apply {
                this.player = player
                setShowNextButton(false); setShowPreviousButton(false)
                setBackgroundColor(C.Bg.toArgb())
                setControllerVisibilityListener(androidx.media3.ui.PlayerView.ControllerVisibilityListener { v -> onControls(v == android.view.View.VISIBLE) })
            }
        },
        // Deja sitio a las barras de la app para que no tapen los controles del vídeo
        modifier = Modifier.fillMaxSize().padding(top = if (barsShown) 64.dp else 0.dp, bottom = if (barsShown) 76.dp else 0.dp)
            // Un toque en el vídeo muestra u oculta los controles; deslizar sigue pasando al vídeo/foto siguiente
            .pointerInput(Unit) {
                detectTapGestures(onTap = {
                    pv?.let { v -> if (v.isControllerFullyVisible) v.hideController() else v.showController() }
                })
            },
    )
}

/** PlayerView que no se queda con los toques del fondo, para poder deslizar entre fotos y vídeos. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SwipePlayerView(c: android.content.Context) : androidx.media3.ui.PlayerView(c) {
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean = false
}


/** Abre el archivo con otra app del móvil (reproductor, lector de PDF…). */
fun openWith(ctx: android.content.Context, p: Photo) {
    val i = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(p.uri, p.mime)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(android.content.Intent.createChooser(i, "Abrir con")) }
}

/** Lector de PDF: páginas una debajo de otra; dos dedos para ampliar. */
@Composable
fun PdfPage(p: Photo, barsShown: Boolean, onTap: () -> Unit) {
    val ctx = LocalContext.current
    val width = (ctx.resources.displayMetrics.widthPixels * 1.6f).toInt()
    var count by remember(p.id) { mutableIntStateOf(-1) }
    LaunchedEffect(p.id) {
        count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { ctx.contentResolver.openFileDescriptor(p.uri, "r")!!.use { fd -> android.graphics.pdf.PdfRenderer(fd).use { it.pageCount } } }.getOrDefault(0)
        }
    }
    Box(Modifier.fillMaxSize().padding(top = if (barsShown) 64.dp else 0.dp)) {
        when {
            count < 0 -> CircularProgressIndicator(color = C.Acc, modifier = Modifier.align(Alignment.Center))
            count == 0 -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No se puede abrir este PDF.", color = C.Text)
                Spacer(Modifier.height(12.dp)); BigButton("Abrir con otra app", { openWith(ctx, p) })
            }
            else -> PinchBox(p.id, onTap) {
                androidx.compose.foundation.lazy.LazyColumn(
                    Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 90.dp),
                ) {
                    items(count) { i ->
                        var bmp by remember(p.id, i) { mutableStateOf<android.graphics.Bitmap?>(null) }
                        LaunchedEffect(p.id, i) {
                            bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                PdfLock.mutex.withLock { runCatching { pdfPage(ctx, p.uri, i, width) }.getOrNull() }
                            }
                        }
                        val b = bmp
                        if (b == null) Box(Modifier.fillMaxWidth().aspectRatio(0.707f).background(C.Card))
                        else androidx.compose.foundation.Image(b.asImageBitmap(), "Página ${i + 1}", modifier = Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height))
                        Text("${i + 1} / $count", color = C.Sub, fontSize = 11.sp, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
}

object PdfLock { val mutex = kotlinx.coroutines.sync.Mutex() }

/** Dos dedos amplían y desplazan; un dedo sigue desplazando la lista; un toque muestra/oculta las barras. */
@Composable
fun PinchBox(key: Any, onTap: () -> Unit, content: @Composable () -> Unit) {
    var scale by remember(key) { mutableFloatStateOf(1f) }
    var off by remember(key) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
            .pointerInput(key) { detectTapGestures(onTap = { onTap() }) }
            .pointerInput(key) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    while (true) {
                        val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        val pressed = ev.changes.count { it.pressed }
                        if (pressed == 0) break
                        if (pressed >= 2) {
                            val z = ev.calculateZoom(); val pan = ev.calculatePan(); val cen = ev.calculateCentroid(useCurrent = true)
                            val ns = (scale * z).coerceIn(1f, 5f)
                            var o = (off - cen) * (ns / scale) + cen + pan
                            o = androidx.compose.ui.geometry.Offset(o.x.coerceIn(size.width * (1 - ns), 0f), o.y.coerceIn(size.height * (1 - ns), 0f))
                            scale = ns; off = if (ns <= 1.001f) androidx.compose.ui.geometry.Offset.Zero else o
                            ev.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = off.x, translationY = off.y,
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f))) { content() }
    }
}
