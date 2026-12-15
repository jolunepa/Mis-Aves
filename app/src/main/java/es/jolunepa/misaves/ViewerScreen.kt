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
                if (!current.isVideo) BottomAction(Icons.Outlined.Edit, "Editar", tint = C.Acc) { onEdit(current) }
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
        androidx.media3.exoplayer.ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(p.uri)); prepare(); playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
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
