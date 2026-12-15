package es.jolunepa.misaves

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 18 colores de la paleta. */
val PALETTE: List<Int> = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFF9E9E9E, 0xFF5DCAA5, 0xFF042C53, 0xFF185FA5, 0xFF4FC3F7, 0xFF2E7D32, 0xFF8BC34A,
    0xFFFFD166, 0xFFFF9800, 0xFFF44336, 0xFFE91E63, 0xFF9C27B0, 0xFF795548, 0xFFD7CCC8, 0xFFC0A062, 0xFF00BCD4,
).map { it.toInt() }

object RecentColors {
    fun get(ctx: Context): List<Int> = (ctx.getSharedPreferences("misaves", Context.MODE_PRIVATE).getString("recentColors", "") ?: "")
        .split(',').mapNotNull { it.toLongOrNull(16)?.toInt() }
    fun add(ctx: Context, c: Int) {
        val l = (listOf(c) + get(ctx).filter { it != c }).take(8)
        ctx.getSharedPreferences("misaves", Context.MODE_PRIVATE).edit()
            .putString("recentColors", l.joinToString(",") { (it.toLong() and 0xFFFFFFFFL).toString(16) }).apply()
    }
}

/** Paleta de 18 colores + botón "Más colores…". */
@Composable
fun ColorPalette(selected: Int, onPick: (Int) -> Unit) {
    val ctx = LocalContext.current
    var picker by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in PALETTE.chunked(9)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { c ->
                    val on = c == selected
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                            .border(if (on) 3.dp else 1.5.dp, if (on) C.Acc else C.Card2, CircleShape)
                            .clickable { onPick(c) },
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(RoundedCornerShape(99.dp)).background(C.Card2).border(1.5.dp, C.Acc, RoundedCornerShape(99.dp))
                    .clickable { picker = true }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))))
                Spacer(Modifier.width(8.dp)); Text("Más colores…", color = C.Text, fontSize = 13.sp)
            }
            Spacer(Modifier.width(10.dp))
            if (selected !in PALETTE) Box(Modifier.size(28.dp).clip(CircleShape).background(Color(selected)).border(3.dp, C.Acc, CircleShape))
        }
    }
    if (picker) ColorPickerDialog(selected, onDismiss = { picker = false }) { c -> picker = false; RecentColors.add(ctx, c); onPick(c) }
}

/** Selector de cualquier color: cuadro de luz/intensidad + barra de tonos + recientes. */
@Composable
fun ColorPickerDialog(initial: Int, onDismiss: () -> Unit, onOk: (Int) -> Unit) {
    val ctx = LocalContext.current
    val hsv0 = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var h by remember { mutableFloatStateOf(hsv0[0]) }
    var s by remember { mutableFloatStateOf(hsv0[1]) }
    var v by remember { mutableFloatStateOf(hsv0[2]) }
    val cur = android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))
    val recent = remember { RecentColors.get(ctx) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.Card, titleContentColor = C.Light,
        title = { Text("Elige un color") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // cuadro: horizontal = intensidad, vertical = luz
                Canvas(
                    Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            fun set(o: Offset) { s = (o.x / size.width).coerceIn(0f, 1f); v = 1f - (o.y / size.height).coerceIn(0f, 1f) }
                            detectTapGestures { set(it) }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { ch, _ -> ch.consume(); s = (ch.position.x / size.width).coerceIn(0f, 1f); v = 1f - (ch.position.y / size.height).coerceIn(0f, 1f) }
                        },
                ) {
                    val hue = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, 1f)))
                    drawRect(Brush.horizontalGradient(listOf(Color.White, hue)))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    drawCircle(Color.White, 11.dp.toPx(), Offset(s * size.width, (1 - v) * size.height), style = Stroke(3.dp.toPx()))
                }
                // barra de tonos
                Canvas(
                    Modifier.fillMaxWidth().height(28.dp)
                        .pointerInput(Unit) { detectTapGestures { h = (it.x / size.width).coerceIn(0f, 1f) * 360f } }
                        .pointerInput(Unit) { detectDragGestures { ch, _ -> ch.consume(); h = (ch.position.x / size.width).coerceIn(0f, 1f) * 360f } },
                ) {
                    val cols = (0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }
                    drawRoundRect(Brush.horizontalGradient(cols), cornerRadius = CornerRadius(size.height / 2))
                    val x = h / 360f * size.width
                    drawCircle(Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, 1f))), size.height * 0.62f, Offset(x, size.height / 2))
                    drawCircle(Color.White, size.height * 0.62f, Offset(x, size.height / 2), style = Stroke(3.dp.toPx()))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 54.dp, height = 34.dp).clip(RoundedCornerShape(8.dp)).background(Color(cur)))
                    Spacer(Modifier.width(10.dp))
                    Text("#%06X".format(cur and 0xFFFFFF), color = C.Text, fontWeight = FontWeight.Bold)
                }
                if (recent.isNotEmpty()) {
                    Text("Usados hace poco", color = C.Sub, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        recent.forEach { c ->
                            Box(Modifier.size(28.dp).clip(CircleShape).background(Color(c)).border(1.5.dp, C.Card2, CircleShape).clickable {
                                val t = FloatArray(3); android.graphics.Color.colorToHSV(c, t); h = t[0]; s = t[1]; v = t[2]
                            })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onOk(cur) }) { Text("Aceptar", color = C.Acc, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = C.Sub) } },
    )
}
