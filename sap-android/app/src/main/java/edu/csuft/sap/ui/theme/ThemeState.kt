package edu.csuft.sap.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import edu.csuft.sap.widget.ScheduleWidgetProvider

internal data class ThemePreference(
    val palette: SapPalette = SapPalette.Forest,
    val customAccent: Color? = null,
) {
    val accent: Color get() = customAccent ?: palette.accent

    fun selectPalette(next: SapPalette): ThemePreference =
        if (next == palette) this else ThemePreference(next)

    companion object {
        fun fromSaved(paletteId: String?, accent: Int?): ThemePreference = ThemePreference(
            palette = SapPalette.entries.firstOrNull { it.name == paletteId } ?: SapPalette.Forest,
            customAccent = accent?.let { Color(it) },
        )
    }
}

/** 主体配色和可选的辅色覆盖是全 App 共用的本机偏好。 */
internal object ThemeState {
    private const val PREFS = "sap_theme"
    private const val PALETTE = "palette"
    // 旧版本已用此键保存用户选择。缺少键表示使用预设辅色。
    private const val ACCENT = "accent"

    /** 旧主题色入口的辅色快捷项，与主体配色各自独立。 */
    val PRESETS: List<Pair<String, Color>> = listOf(
        "晴蓝" to Color(0xFF3564DC),
        "宝蓝" to Color(0xFF3B5BDB),
        "青绿" to Color(0xFF12B886),
        "薄荷" to Color(0xFF20C997),
        "活力橙" to Color(0xFFFF922B),
        "珊瑚红" to Color(0xFFFF6B6B),
        "玫红" to Color(0xFFE64980),
        "葡萄紫" to Color(0xFF7C5CFC),
        "薰衣草" to Color(0xFF9775FA),
        "墨黑" to Color(0xFF2B2F38),
    )

    var preference by mutableStateOf(ThemePreference())
        private set

    val accent: Color get() = preference.accent

    fun load(context: Context) {
        preference = read(context)
    }

    fun read(context: Context): ThemePreference {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return ThemePreference.fromSaved(
            paletteId = preferences.getString(PALETTE, null),
            accent = if (preferences.contains(ACCENT)) preferences.getInt(ACCENT, 0) else null,
        )
    }

    fun setPalette(context: Context, palette: SapPalette) {
        save(context, preference.selectPalette(palette))
    }

    fun setAccent(context: Context, color: Color) {
        save(context, preference.copy(customAccent = color))
    }

    fun reset(context: Context) {
        save(context, ThemePreference())
    }

    private fun save(context: Context, next: ThemePreference) {
        if (next == preference) return
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(PALETTE, next.palette.name)
        val override = next.customAccent
        if (override == null) edit.remove(ACCENT) else edit.putInt(ACCENT, override.toArgb())
        edit.apply()
        preference = next
        ScheduleWidgetProvider.notifyChanged(context)
    }
}
