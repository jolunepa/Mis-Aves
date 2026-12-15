package es.jolunepa.misaves

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val FAV_KEY = "★ Favoritas"

sealed class Screen {
    data object Home : Screen()
    data class Folder(val key: String) : Screen()
    data class Viewer(val key: String, val index: Int) : Screen()
    /** Elegir fotos para meterlas en una carpeta nueva (destRel) */
    data class Pick(val destRel: String, val name: String) : Screen()
    /** Editor de una foto */
    data class Edit(val photoId: Long) : Screen()
    /** Collage con varias fotos */
    data class Collage(val ids: List<Long>, val destRel: String) : Screen()
}

class AppState(private val ctx: Context) {
    var species by mutableStateOf<List<Species>>(emptyList())
    var phoneFolders by mutableStateOf<List<Species>>(emptyList())
    var mode by mutableStateOf(Prefs.mode(ctx))
    fun changeMode(v: String) { mode = v; Prefs.setMode(ctx, v) }
    /** Lo que se ve en el inicio según el botón elegido. */
    val shown: List<Species> get() = if (mode == "tlf") phoneFolders else species
    private val all: List<Species> get() = species + phoneFolders
    fun photoById(id: Long): Photo? = all.asSequence().flatMap { it.photos.asSequence() }.firstOrNull { it.id == id }
    fun titleOf(key: String): String = if (key == FAV_KEY) "Favoritas" else all.firstOrNull { it.folder == key }?.common ?: key.substringBefore(" (")
    var root by mutableStateOf(Prefs.root(ctx))
    var loading by mutableStateOf(true)
    /** true mientras el usuario está eligiendo carpeta (no se elige ninguna automáticamente) */
    var choosing by mutableStateOf(false)
    /** Fotos que hay en el disco dentro de la carpeta cuando Android no las muestra */
    var diskCount by mutableStateOf(0)
    var noMedia by mutableStateOf(false)
    private var rescannedFor: String? = null
    /** Android no deja ver los archivos: hace falta "Acceso a todos los archivos" */
    var needAllFiles by mutableStateOf(false)
    fun allFilesOk(): Boolean = android.os.Environment.isExternalStorageManager()
    /** Borra los .nomedia que ocultan la carpeta y vuelve a registrar las fotos */
    suspend fun removeNoMedia() {
        val r = root ?: return
        withContext(Dispatchers.IO) { Repo.noMediaFiles(r).forEach { runCatching { it.delete() } } }
        rescannedFor = null
        reload()
    }
    var favs by mutableStateOf(Prefs.favs(ctx))
    var cols by mutableIntStateOf(Prefs.cols(ctx))
    var speciesSort by mutableStateOf(Prefs.speciesSort(ctx))
    var photoSort by mutableStateOf(Prefs.photoSort(ctx))
    fun changeSpeciesSort(v: SpeciesSort) { speciesSort = v; Prefs.setSpeciesSort(ctx, v) }
    fun changePhotoSort(v: PhotoSort) { photoSort = v; Prefs.setPhotoSort(ctx, v) }

    fun photosFor(key: String): List<Photo> = sortPhotos(
        if (key == FAV_KEY) all.flatMap { it.photos }.filter { it.id.toString() in favs }.distinctBy { it.id }
        else all.firstOrNull { it.folder == key }?.photos ?: emptyList(),
        photoSort,
    )

    fun isFav(p: Photo) = p.id.toString() in favs
    fun toggleFav(p: Photo) {
        val id = p.id.toString()
        favs = if (id in favs) favs - id else favs + id
        Prefs.setFavs(ctx, favs)
    }
    var covers by mutableStateOf(Prefs.covers(ctx))
    fun speciesOf(p: Photo): Species? = all.firstOrNull { sp -> sp.photos.any { it.id == p.id } }
    /** Portada de la especie: la elegida a mano o, si no hay, la última foto tomada. */
    fun coverOf(sp: Species): Photo = covers[sp.folder]?.let { n -> sp.photos.firstOrNull { it.name == n } } ?: sp.cover
    fun isCover(p: Photo): Boolean = speciesOf(p)?.let { covers[it.folder] == p.name } ?: false
    fun toggleCover(p: Photo) {
        val sp = speciesOf(p) ?: return
        covers = if (covers[sp.folder] == p.name) covers - sp.folder else covers + (sp.folder to p.name)
        Prefs.setCovers(ctx, covers)
    }
    fun setColumns(n: Int) { cols = n.coerceIn(1, 7); Prefs.setCols(ctx, cols) }

    suspend fun reload() {
        val r0 = withContext(Dispatchers.IO) {
            val saved = root
            if (saved == null && choosing) return@withContext null
            val found = Repo.detectRoot(ctx)
            // Si existe una carpeta "Mi Galería", tiene preferencia sobre la antigua MIS AVES
            if (saved == null || (normal(saved.substringAfterLast('/')) == "mis aves" && found != null && normal(found.substringAfterLast('/')) == "mi galeria"))
                found?.also { Prefs.setRoot(ctx, it) } ?: saved
            else saved
        }
        var rr = r0
        var sp = if (rr != null) withContext(Dispatchers.IO) { Repo.load(ctx, rr) } else emptyList()
        if (sp.isEmpty() && rr != null && normal(rr.substringAfterLast('/')) != "mi galeria" && !Repo.dirExists(rr)) {
            // La carpeta guardada ya no tiene fotos (p. ej. se renombró MIS AVES a Mi Galería): buscarla de nuevo
            val again = withContext(Dispatchers.IO) { Repo.detectRoot(ctx) }
            if (again != null && again != rr) {
                rr = again; Prefs.setRoot(ctx, again)
                sp = withContext(Dispatchers.IO) { Repo.load(ctx, again) }
            }
        }
        // Si todo está dentro de una sola subcarpeta (p. ej. "Mi Galería/Mi Galería/especies"), bajar a ella
        var guard = 0
        while (rr != null && sp.size == 1 && sp[0].folder.isNotEmpty() && guard++ < 4) {
            val deeper = "$rr/${sp[0].folder}"
            val inner = withContext(Dispatchers.IO) { Repo.load(ctx, deeper) }
            if (inner.size <= 1 && inner.firstOrNull()?.folder?.isEmpty() != false) break
            rr = deeper; sp = inner; Prefs.setRoot(ctx, deeper)
        }
        if (sp.isEmpty() && rr != null) {
            val onDisk = withContext(Dispatchers.IO) { runCatching { Repo.filesOnDisk(rr) }.getOrDefault(emptyList()) }
            diskCount = onDisk.size
            noMedia = withContext(Dispatchers.IO) { runCatching { Repo.noMediaFiles(rr).isNotEmpty() }.getOrDefault(false) }
            needAllFiles = onDisk.isEmpty() && !allFilesOk()
            if (onDisk.isNotEmpty() && !noMedia && rescannedFor != rr) {
                rescannedFor = rr
                // Pedir a Android que añada esas fotos a su índice y volver a cargar
                val done = CompletableDeferred<Unit>(); var left = onDisk.size + onDisk.mapNotNull { it.parent }.distinct().size
                android.media.MediaScannerConnection.scanFile(ctx, (onDisk.mapNotNull { it.parent }.distinct() + onDisk.map { it.absolutePath }).toTypedArray(), null) { _, _ ->
                    if (--left <= 0) done.complete(Unit)
                }
                kotlinx.coroutines.withTimeoutOrNull(20000) { done.await() }
                sp = withContext(Dispatchers.IO) { Repo.load(ctx, rr) }
            }
        } else { diskCount = 0; needAllFiles = false }
        val r = rr
        root = r
        species = sp
        phoneFolders = withContext(Dispatchers.IO) { Repo.loadPhone(ctx, r) }
        loading = false
    }
}

fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

class MainActivity : ComponentActivity() {
    private var pending: CompletableDeferred<Boolean>? = null
    private val sysLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        pending?.complete(it.resultCode == RESULT_OK); pending = null
    }
    var resumeTick by mutableIntStateOf(0)

    /** Muestra el aviso del sistema (modificar o mandar a la papelera) y espera la respuesta. */
    suspend fun askSystem(pi: PendingIntent): Boolean {
        val d = CompletableDeferred<Boolean>()
        pending?.complete(false)
        pending = d
        sysLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        return d.await()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(C.Bg.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(C.Bg.toArgb()),
        )
        super.onCreate(savedInstanceState)
        setContent { MisAvesTheme { Root(this) } }
    }

    /** Cierra la app del todo: la quita de recientes y termina el proceso, como Pajareo Huelva. */
    fun exitCompletely() {
        finishAndRemoveTask()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 400)
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }
}

fun hasReadPermission(ctx: Context): Boolean {
    val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    return ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
}

@Composable
fun Root(act: MainActivity) {
    val ctx = LocalContext.current
    val state = remember { AppState(ctx) }
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(hasReadPermission(ctx)) }
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    // Aviso con el último error (si la app se cerró sola), para poder mandárselo a quien la arregla
    var crash by remember { mutableStateOf(runCatching { java.io.File(act.filesDir, "ultimo_error.txt").takeIf { it.exists() }?.readText() }.getOrNull()) }
    crash?.let { txt ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { java.io.File(act.filesDir, "ultimo_error.txt").delete(); crash = null },
            containerColor = C.Card, titleContentColor = C.Light, textContentColor = C.Text,
            title = { Text("La app se cerró por un error") },
            text = { Text("Puedes enviar este informe para que se corrija.\n\n" + txt.take(400), fontSize = 12.sp) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, txt)
                    runCatching { act.startActivity(android.content.Intent.createChooser(i, "Enviar informe")) }
                    java.io.File(act.filesDir, "ultimo_error.txt").delete(); crash = null
                }) { Text("Enviar informe", color = C.Acc) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { java.io.File(act.filesDir, "ultimo_error.txt").delete(); crash = null }) { Text("Cerrar", color = C.Sub) } },
        )
    }
    var release by remember { mutableStateOf<Updater.Release?>(null) }
    var checked by remember { mutableStateOf(false) }
    var askExit by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasReadPermission(ctx)
    }

    // Quien ya tenía la app: pedir también el permiso de vídeos una vez
    var askedVideo by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(granted) {
        if (granted && !askedVideo && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
            askedVideo = true
            permLauncher.launch(arrayOf(Manifest.permission.READ_MEDIA_VIDEO))
        }
    }
    LaunchedEffect(act.resumeTick) {
        granted = hasReadPermission(ctx)
        if (granted) state.reload()
    }
    LaunchedEffect(Unit) {
        if (!checked) {
            checked = true
            release = withContext(Dispatchers.IO) { Updater.check() }
        }
    }

    val checkUpdates: () -> Unit = {
        scope.launch {
            toast(ctx, "Buscando actualización…")
            val r = withContext(Dispatchers.IO) { Updater.check() }
            if (r != null) release = r else toast(ctx, "Ya tienes la última versión")
        }
    }

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        when {
            !granted -> PermissionScreen {
                val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION)
                else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                permLauncher.launch(perms)
            }
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Acc) }
            state.mode == "aves" && state.root == null && stack.last() == Screen.Home -> SetupScreen(state) { r ->
                Prefs.setRoot(ctx, r); state.root = r; state.choosing = false; scope.launch { state.reload() }
            }
            else -> {
                when (val s = stack.last()) {
                    is Screen.Home -> HomeScreen(
                        act = act, state = state,
                        onOpen = { stack.add(Screen.Folder(it)) },
                        onNewFolder = { rel, name -> stack.add(Screen.Pick(rel, name)) },
                        onCheckUpdates = checkUpdates,
                        onChangeFolder = { state.choosing = true; Prefs.setRoot(ctx, null); state.root = null; state.species = emptyList(); state.changeMode("aves") },
                    )
                    is Screen.Folder -> FolderScreen(
                        act = act, state = state, key = s.key,
                        onBack = { stack.removeAt(stack.lastIndex) },
                        onOpenPhoto = { i -> stack.add(Screen.Viewer(s.key, i)) },
                        onCollage = { ids, rel -> stack.add(Screen.Collage(ids, rel)) },
                    )
                    is Screen.Collage -> {
                        val ps = s.ids.mapNotNull { state.photoById(it) }
                        if (ps.size < 2) LaunchedEffect(Unit) { stack.removeAt(stack.lastIndex) }
                        else CollageScreen(act, state, ps, s.destRel) { stack.removeAt(stack.lastIndex) }
                    }
                    is Screen.Pick -> PickScreen(
                        act = act, state = state, destRel = s.destRel, name = s.name,
                        onBack = { stack.removeAt(stack.lastIndex) },
                    )
                    is Screen.Viewer -> ViewerScreen(
                        act = act, state = state, key = s.key, start = s.index,
                        onBack = { stack.removeAt(stack.lastIndex) },
                        onEdit = { ph -> stack.add(Screen.Edit(ph.id)) },
                    )
                    is Screen.Edit -> {
                        val ph = state.photoById(s.photoId)
                        if (ph == null) LaunchedEffect(Unit) { stack.removeAt(stack.lastIndex) }
                        else EditorScreen(act, state, ph) { stack.removeAt(stack.lastIndex) }
                    }
                }
                BackHandler(enabled = stack.size > 1 && stack.last() !is Screen.Edit && stack.last() !is Screen.Collage) { stack.removeAt(stack.lastIndex) }
                BackHandler(enabled = stack.size == 1) { askExit = true }
            }
        }
        release?.let { rel -> UpdateDialog(rel) { release = null } }
        if (askExit) ExitDialog(onDismiss = { askExit = false }) { act.exitCompletely() }
    }
}

@Composable
fun ExitDialog(onDismiss: () -> Unit, onExit: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card, titleContentColor = C.Light, textContentColor = C.Text,
        title = { Text("¿Salir de la aplicación?") },
        text = { Text("Se cerrará Mi Galería por completo.") },
        confirmButton = { BigButton("Salir", onExit) },
        dismissButton = { BigButton("Cancelar", onDismiss, bg = C.Card2, fg = C.Acc) },
    )
}

@Composable
fun PermissionScreen(onAsk: () -> Unit) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(96)
        Spacer(Modifier.height(18.dp))
        Text("Mi Galería", color = C.Light, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Text(
            "Para enseñarte tus aves, la app necesita permiso para ver las fotos del móvil. Elige \"Permitir todo\" para que aparezcan todas.",
            color = C.Text, fontSize = 16.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        BigButton("Dar permiso", onAsk)
        Spacer(Modifier.height(12.dp))
        Text(
            "Abrir ajustes de la app", color = C.Sub, fontSize = 14.sp,
            modifier = Modifier.clickable {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }.padding(8.dp),
        )
    }
}

@Composable
fun AppIcon(size: Int) {
    Image(
        painterResource(R.drawable.icono), null,
        Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.25f).dp)),
    )
}

@Composable
fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, bg: Color = C.Acc, fg: Color = C.Bg) {
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(bg).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
}

@Composable
fun UpdateDialog(rel: Updater.Release, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var needPermission by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun start() {
        if (!Updater.canInstall(ctx)) { needPermission = true; return }
        needPermission = false; error = null; progress = 0f
        scope.launch {
            runCatching {
                val apk = withContext(Dispatchers.IO) { Updater.download(ctx, rel) { p -> progress = p } }
                Updater.install(ctx, apk)
                onClose()
            }.onFailure {
                progress = null
                error = "No se ha podido descargar. Comprueba la conexión e inténtalo de nuevo."
            }
        }
    }

    Dialog(onDismissRequest = { if (progress == null) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 380.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(C.Card)
                .border(2.dp, C.Acc, RoundedCornerShape(14.dp)).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon(60)
            Spacer(Modifier.height(10.dp))
            Text("Nueva versión disponible", color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            val mb = if (rel.size > 0) " · ${maxOf(1, Math.round(rel.size / 1e6))} MB" else ""
            Text("v${rel.version} · tienes la v${BuildConfig.VERSION_NAME}$mb", color = C.Sub, fontSize = 13.sp)
            if (rel.notes.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 170.dp).clip(RoundedCornerShape(8.dp)).background(C.Bg)
                        .border(1.dp, C.Card2, RoundedCornerShape(8.dp)).verticalScroll(rememberScrollState()).padding(12.dp)
                ) {
                    Text("Novedades", color = C.Acc, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(rel.notes.trim(), color = C.Text, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            val p = progress
            when {
                p != null -> {
                    LinearProgressIndicator(
                        progress = { p }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)),
                        color = C.Acc, trackColor = C.Card2,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Descargando… ${(p * 100).toInt()} %", color = C.Sub, fontSize = 14.sp)
                }
                needPermission -> {
                    Text(
                        "Para actualizar, Android necesita que permitas a Mi Galería instalar apps. Actívalo en la pantalla que se abre y vuelve aquí.",
                        color = C.Text, fontSize = 14.sp, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton("Abrir ajustes", { Updater.openInstallPermission(ctx) }, Modifier.weight(1f), bg = C.Card2, fg = C.Acc)
                        BigButton("Ya está", { start() }, Modifier.weight(1f))
                    }
                }
                else -> {
                    error?.let { Text(it, color = C.Danger, fontSize = 13.sp, textAlign = TextAlign.Center); Spacer(Modifier.height(8.dp)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton("Cancelar", onClose, Modifier.weight(1f), bg = C.Card2, fg = C.Acc)
                        BigButton("Actualizar", { start() }, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
