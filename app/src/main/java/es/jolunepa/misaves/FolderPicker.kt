package es.jolunepa.misaves

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Elegir la carpeta de Mi Galería entre TODAS las carpetas del móvil, con buscador. */
@Composable
fun SetupScreen(state: AppState, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dirs by remember { mutableStateOf<List<String>?>(null) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        dirs = withContext(Dispatchers.IO) {
            val col = java.text.Collator.getInstance(java.util.Locale("es", "ES")).apply { strength = java.text.Collator.PRIMARY }
            Repo.allDirs().sortedWith { a, b ->
                val ra = if (normal(a.substringAfterLast('/')) == "mi galeria") 0 else 1
                val rb = if (normal(b.substringAfterLast('/')) == "mi galeria") 0 else 1
                if (ra != rb) ra - rb else col.compare(a, b)
            }
        }
    }
    val hasMiGaleria = dirs?.any { normal(it.substringAfterLast('/')) == "mi galeria" } == true
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(44); Spacer(Modifier.width(12.dp))
            Text("Mi Galería", color = C.Light, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Text("Elige la carpeta que quieres ver en la pestaña Mi Galería:", color = C.Text, fontSize = 15.sp)
        Spacer(Modifier.height(10.dp))
        FieldBox(q, { q = it }, "Buscar carpeta…")
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (dirs != null && !hasMiGaleria) BigButton("Crear carpeta Mi Galería", {
                scope.launch {
                    val r = withContext(Dispatchers.IO) { Repo.createMiGaleria() }
                    if (r != null) onPick(r) else toast(ctx, "No se ha podido crear la carpeta")
                }
            })
            BigButton("Ver Teléfono", { state.choosing = false; state.changeMode("tlf") }, bg = C.Card2, fg = C.Acc)
        }
        Spacer(Modifier.height(10.dp))
        val list = dirs
        if (list == null) Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Acc) }
        else {
            val nq = normal(q.trim())
            val shown = if (nq.isEmpty()) list else list.filter { normal(it).contains(nq) }
            Text("${shown.size} carpetas", color = C.Sub, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                items(shown, key = { it }) { path ->
                    val mg = normal(path.substringAfterLast('/')) == "mi galeria"
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (mg) C.Card2 else C.Card)
                            .clickable { onPick(path) }.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Folder, null, tint = if (mg) C.Acc else C.Sub, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(friendlyFolder(path), color = C.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(path, color = C.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
