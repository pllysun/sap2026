package edu.csuft.sap.widget

import android.content.Context
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import edu.csuft.sap.ui.theme.ThemeState

internal class WidgetPalette(context: Context) {
    private val accent = ThemeState.read(context).accent.toArgb()
    val tint = ColorUtils.blendARGB(accent, Color.WHITE, .88f)
    val ink: Int = run {
        var value = accent
        repeat(12) { if (ColorUtils.calculateContrast(value, Color.WHITE) < 4.5) value = ColorUtils.blendARGB(value, Color.BLACK, .12f) }
        value
    }
}
