package es.jolunepa.misaves

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Colores "Marisma": azul noche y turquesa. */
object C {
    val Bg = Color(0xFF042C53)
    val Bar = Color(0xFF021E3A)
    val Card = Color(0xFF0C447C)
    val Card2 = Color(0xFF185FA5)
    val Acc = Color(0xFF5DCAA5)
    val Acc2 = Color(0xFF1D9E75)
    val Light = Color(0xFF9FE1CB)
    val Sub = Color(0xFF85B7EB)
    val Text = Color(0xFFE6F1FB)
    val Danger = Color(0xFFF09595)
}

@Composable
fun MisAvesTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = C.Acc,
        onPrimary = C.Bg,
        secondary = C.Light,
        onSecondary = C.Bg,
        background = C.Bg,
        onBackground = C.Text,
        surface = C.Card,
        onSurface = C.Text,
        surfaceVariant = C.Card2,
        onSurfaceVariant = C.Sub,
        surfaceContainer = C.Card,
        surfaceContainerLow = C.Card,
        surfaceContainerLowest = C.Bg,
        surfaceContainerHigh = C.Card,
        surfaceContainerHighest = C.Card2,
        outline = C.Card2,
        error = C.Danger,
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
