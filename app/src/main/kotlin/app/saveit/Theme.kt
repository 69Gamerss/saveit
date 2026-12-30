package app.saveit

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF00595C), onPrimary = Color.White, primaryContainer = Color(0xFFBCEBEC), onPrimaryContainer = Color(0xFF002021),
    secondary = Color(0xFF3F5E5F), onSecondary = Color.White, secondaryContainer = Color(0xFFD3E6E6), onSecondaryContainer = Color(0xFF0C2022),
    background = Color(0xFFF4FBFA), onBackground = Color(0xFF151D1D), surface = Color(0xFFF4FBFA), onSurface = Color(0xFF151D1D),
    surfaceVariant = Color(0xFFDAE5E4), onSurfaceVariant = Color(0xFF3E4949), surfaceContainerLow = Color(0xFFEBF4F3), surfaceContainer = Color(0xFFE4EEED),
    surfaceContainerHigh = Color(0xFFDEE8E7), surfaceContainerHighest = Color(0xFFD8E3E2), outline = Color(0xFF667372), outlineVariant = Color(0xFFBEC9C8), error = Color(0xFFB3261E),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF7FD4D6), onPrimary = Color(0xFF003738), primaryContainer = Color(0xFF004F52), onPrimaryContainer = Color(0xFFBCEBEC),
    secondary = Color(0xFFB3CACA), onSecondary = Color(0xFF1E3435), secondaryContainer = Color(0xFF2B4142), onSecondaryContainer = Color(0xFFD3E6E6),
    background = Color(0xFF0E1515), onBackground = Color(0xFFDDE4E3), surface = Color(0xFF0E1515), onSurface = Color(0xFFDDE4E3),
    surfaceVariant = Color(0xFF3E4949), onSurfaceVariant = Color(0xFFBEC9C8), surfaceContainerLow = Color(0xFF161D1D), surfaceContainer = Color(0xFF1A2222),
    surfaceContainerHigh = Color(0xFF252C2C), surfaceContainerHighest = Color(0xFF303737), outline = Color(0xFF889392), outlineVariant = Color(0xFF3E4949), error = Color(0xFFFFB4AB),
)

@Composable
fun SaveItTheme(content: @Composable () -> Unit) = MaterialTheme(if (isSystemInDarkTheme()) Dark else Light, content = content)
