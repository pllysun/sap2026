package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.SapPalette

internal enum class PersonalizationLayout(val label: String, val description: String) {
    Grid("七列周表", "按节次横向查看"),
    DayCards("双栏周卡", "分两列按天阅读"),
    Timeline("日期轴周程", "沿日期纵向浏览"),
}

internal fun paletteLabel(palette: SapPalette): String = paletteLabels.getValue(palette)

private val paletteLabels = mapOf(
    SapPalette.Forest to "墨绿",
    SapPalette.Moss to "苔绿",
    SapPalette.Teal to "松石",
    SapPalette.Mist to "雾蓝",
    SapPalette.Iris to "灰紫",
    SapPalette.Berry to "烟粉",
    SapPalette.Clay to "陶橙",
    SapPalette.Amber to "琥珀",
)

@Composable
internal fun PersonalizationLayoutOptions(
    selection: PersonalizationLayout,
    onSelect: (PersonalizationLayout) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PersonalizationLayout.entries.forEach { layout ->
            val selected = selection == layout
            val colors = MaterialTheme.colorScheme
            val shape = MaterialTheme.shapes.medium
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape)
                    .background(if (selected) colors.primaryContainer else colors.surface)
                    .border(1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(layout) })
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RadioButton(selected = selected, onClick = null)
                Column(Modifier.weight(1f)) {
                    Text(layout.label, style = MaterialTheme.typography.titleSmall)
                    Text(layout.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun PersonalizationPaletteOptions(selection: SapPalette, onSelect: (SapPalette) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val columns = if (maxWidth >= 280.dp && LocalDensity.current.fontScale <= 1.3f) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SapPalette.entries.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { palette ->
                        val selected = selection == palette
                        Column(
                            Modifier.weight(1f).heightIn(min = 56.dp).clip(shape)
                                .background(if (selected) colors.primaryContainer else colors.surface)
                                .border(1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
                                .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(palette) })
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                Modifier.size(26.dp).background(palette.paper, CircleShape)
                                    .border(1.dp, palette.accent, CircleShape).padding(3.dp)
                                    .background(palette.accent, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) Icon(AppIcons.Check, null, Modifier.size(15.dp), tint = Color.White)
                            }
                            Text(
                                paletteLabels.getValue(palette),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PersonalizationAccentRow(accent: Color, hex: String, isCustom: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics {
            stateDescription = if (isCustom) "自定义辅色" else "使用主体配色的默认辅色"
        },
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
        color = colors.surface,
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(24.dp).background(accent, CircleShape).border(1.dp, colors.outline, CircleShape))
            Column(Modifier.weight(1f)) {
                Text("打开取色盘", style = MaterialTheme.typography.titleSmall)
                Text(hex, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(AppIcons.ChevronRight, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    }
}
