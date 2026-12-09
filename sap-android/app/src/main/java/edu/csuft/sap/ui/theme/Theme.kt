package edu.csuft.sap.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

internal enum class SapPalette(
    val accent: Color,
    val background: Color,
    val paper: Color,
    val ink: Color,
    val selection: Color,
) {
    Forest(Color(0xFF256455), Color(0xFFFAF8F3), Color(0xFFFFFEFA), Color(0xFF243B35), Color(0xFFEAF1EC)),
    Moss(Color(0xFF5E6535), Color(0xFFFAF8F0), Color(0xFFFEFDF8), Color(0xFF383C2C), Color(0xFFEEF0E1)),
    Teal(Color(0xFF2B6470), Color(0xFFF5F9F7), Color(0xFFFCFEFD), Color(0xFF283C40), Color(0xFFE4EFEE)),
    Mist(Color(0xFF416187), Color(0xFFF5F7FB), Color(0xFFFDFDFF), Color(0xFF2C3A4B), Color(0xFFE7EEF8)),
    Iris(Color(0xFF655679), Color(0xFFF8F6FA), Color(0xFFFEFCFF), Color(0xFF3B3345), Color(0xFFEEE9F3)),
    Berry(Color(0xFF825370), Color(0xFFFBF6F8), Color(0xFFFFFCFD), Color(0xFF463541), Color(0xFFF4E9F0)),
    Clay(Color(0xFF865338), Color(0xFFFBF7F1), Color(0xFFFFFDF9), Color(0xFF44372D), Color(0xFFF4E9DC)),
    Amber(Color(0xFF765923), Color(0xFFFAF7F0), Color(0xFFFFFDF8), Color(0xFF423A29), Color(0xFFF2EAD7)),
}

val PageBg = SapPalette.Forest.background
internal val SapCardPaper = Color.White

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

private fun readableAccent(accent: Color, against: Color): Color {
    if (contrastRatio(accent, against) >= 4.5f) return accent
    // Keep the saved swatch and darken its action/text role only as much as needed.
    var low = 0f
    var high = 1f
    repeat(10) {
        val amount = (low + high) / 2
        if (contrastRatio(lerp(accent, Color.Black, amount), against) >= 4.5f) high = amount
        else low = amount
    }
    return lerp(accent, Color.Black, high)
}

internal fun sapColorScheme(palette: SapPalette, accent: Color = palette.accent): ColorScheme {
    val fill = accent.copy(alpha = 1f)
    val selection = if (fill == palette.accent) palette.selection else lerp(fill, palette.paper, 0.86f)
    val field = lerp(palette.ink, palette.background, 0.94f)
    val muted = readableAccent(lerp(palette.ink, palette.paper, 0.29f), field)
    val line = lerp(palette.ink, palette.background, 0.82f)
    val actionSurface = if (selection.luminance() < field.luminance()) selection else field
    val action = readableAccent(fill, actionSurface)
    return lightColorScheme(
        primary = action,
        onPrimary = Color.White,
        primaryContainer = selection,
        onPrimaryContainer = palette.ink,
        secondary = muted,
        onSecondary = Color.White,
        secondaryContainer = selection,
        onSecondaryContainer = palette.ink,
        tertiary = action,
        onTertiary = Color.White,
        tertiaryContainer = selection,
        onTertiaryContainer = palette.ink,
        background = palette.background,
        onBackground = palette.ink,
        surface = palette.paper,
        onSurface = palette.ink,
        surfaceVariant = field,
        onSurfaceVariant = muted,
        surfaceTint = palette.paper,
        surfaceBright = palette.paper,
        surfaceDim = field,
        surfaceContainerLowest = palette.paper,
        surfaceContainerLow = palette.paper,
        surfaceContainer = palette.paper,
        surfaceContainerHigh = palette.paper,
        surfaceContainerHighest = field,
        outline = readableAccent(muted, field),
        outlineVariant = line,
        inverseSurface = palette.ink,
        inverseOnSurface = palette.paper,
        inversePrimary = selection,
        error = Color(0xFFA13731),
        onError = Color.White,
        errorContainer = Color(0xFFFBE9E5),
        onErrorContainer = Color(0xFF7F251F),
    )
}

@Composable
fun SapTheme(content: @Composable () -> Unit) {
    val preference = ThemeState.preference
    SapTheme(preference.palette, preference.accent, content)
}

@Composable
internal fun SapTheme(palette: SapPalette, accent: Color = palette.accent, content: @Composable () -> Unit) {
    val scheme = remember(palette, accent) { sapColorScheme(palette, accent) }
    MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
}
