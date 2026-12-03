package cc.bw3h.twinink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Scheme = darkColorScheme(
    primary = InkVermilion,
    onPrimary = InkPaper,
    secondary = InkMuted,
    onSecondary = InkNight,
    background = InkNight,
    onBackground = InkPaper,
    surface = Color(0xFF16151A),
    onSurface = InkPaper,
    surfaceVariant = Color(0xFF24222A),
    onSurfaceVariant = InkMuted,
    error = InkDanger,
    onError = InkPaper,
    outline = Color(0xFF3A3734),
)

@Composable
fun TwininkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Scheme,
        typography = TwininkTypography,
        content = content,
    )
}
