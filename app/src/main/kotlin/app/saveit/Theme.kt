package app.saveit

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A colour and what is written on it. The wash is the same colour behind ordinary text; it differs only in the dark. */
class Ink(val fill: Color, val on: Color, val wash: Color = fill)

/** What a thing is, told by colour. See DESIGN.md. */
class Formats(val panel: Ink, val video: Ink, val audio: Ink, val hidden: Ink)

private val Navy = Color(0xFF141A2E)
private val Citron = Color(0xFFDDF24A)

private val LightFormats = Formats(Ink(Citron, Navy), Ink(Citron, Navy), Ink(Color(0xFFB4DBFF), Navy), Ink(Color(0xFFD9CBFF), Navy))
private val DarkFormats = Formats(
    Ink(Color(0xFF1B2136), Color(0xFFE7EAF5)), Ink(Color(0xFFD6EA52), Navy, Color(0xFF52611A)),
    Ink(Color(0xFFA5D2FB), Navy, Color(0xFF1F5179)), Ink(Color(0xFFCBB9FF), Navy, Color(0xFF514390)),
)
val LocalFormats = staticCompositionLocalOf { LightFormats }

private val Light = lightColorScheme(
    primary = Navy, onPrimary = Color(0xFFEAF99A), primaryContainer = Citron, onPrimaryContainer = Navy,
    secondary = Color(0xFF4B5269), onSecondary = Color.White, secondaryContainer = Color(0xFFDDE1EC), onSecondaryContainer = Navy,
    tertiary = Color(0xFF1D5C93), onTertiary = Color.White, tertiaryContainer = Color(0xFFB4DBFF), onTertiaryContainer = Navy,
    background = Color(0xFFF0F2F8), onBackground = Navy, surface = Color(0xFFF0F2F8), onSurface = Navy,
    surfaceVariant = Color(0xFFDDE1EC), onSurfaceVariant = Color(0xFF4B5269), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF0F2F8),
    surfaceContainer = Color(0xFFE8EBF3), surfaceContainerHigh = Color(0xFFE2E6F0), surfaceContainerHighest = Color(0xFFDDE1EC),
    outline = Color(0xFF6B7287), outlineVariant = Color(0xFFC6CBD9), inverseSurface = Navy, inverseOnSurface = Color(0xFFF0F2F8), inversePrimary = Citron,
    error = Color(0xFFB3221C), onError = Color.White, errorContainer = Color(0xFFFFDAD5), onErrorContainer = Color(0xFF6A130F),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFD6EA52), onPrimary = Navy, primaryContainer = Color(0xFF55641A), onPrimaryContainer = Color(0xFFF6FCD0),
    secondary = Color(0xFFB9C0D6), onSecondary = Navy, secondaryContainer = Color(0xFF303853), onSecondaryContainer = Color(0xFFE7EAF5),
    tertiary = Color(0xFFA5D2FB), onTertiary = Navy, tertiaryContainer = Color(0xFF1F5179), onTertiaryContainer = Color(0xFFDCEEFF),
    background = Color(0xFF0F1322), onBackground = Color(0xFFE7EAF5), surface = Color(0xFF0F1322), onSurface = Color(0xFFE7EAF5),
    surfaceVariant = Color(0xFF303853), onSurfaceVariant = Color(0xFFB9C0D6), surfaceContainerLowest = Color(0xFF1B2136), surfaceContainerLow = Color(0xFF12172A),
    surfaceContainer = Color(0xFF1B2136), surfaceContainerHigh = Color(0xFF262D46), surfaceContainerHighest = Color(0xFF303853),
    outline = Color(0xFF8A92AB), outlineVariant = Color(0xFF3B4361), inverseSurface = Color(0xFFE7EAF5), inverseOnSurface = Navy, inversePrimary = Color(0xFF55641A),
    error = Color(0xFFFFB3AA), onError = Color(0xFF5E1A17), errorContainer = Color(0xFF6B211C), onErrorContainer = Color(0xFFFFDAD5),
)

private val Type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
        titleLarge = titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleMedium = titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
        bodyLarge = bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
    )
}

@Composable
fun SaveItTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(LocalFormats provides if (dark) DarkFormats else LightFormats) {
        MaterialTheme(if (dark) Dark else Light, Shapes(extraLarge = RoundedCornerShape(32.dp)), Type, content)
    }
}
