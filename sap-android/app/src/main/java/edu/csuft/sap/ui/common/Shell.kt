package edu.csuft.sap.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import edu.csuft.sap.ui.icons.AnimatedAppIcon
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.withSapDateDigits

internal enum class SapDestination(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Calendar("日历", AppIcons.Calendar, AppIcons.CalendarFilled),
    Schedule("课表", AppIcons.Schedule, AppIcons.ScheduleFilled),
    Grade("成绩", AppIcons.Grades, AppIcons.GradesFilled),
    Profile("我的", AppIcons.Profile, AppIcons.ProfileFilled),
}

@Composable
internal fun SapNavigationBar(
    destinations: List<SapDestination>,
    selected: SapDestination,
    onSelect: (SapDestination) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = colors.onSecondaryContainer,
        selectedTextColor = colors.onSurface,
        indicatorColor = colors.secondaryContainer,
        unselectedIconColor = colors.onSurfaceVariant,
        unselectedTextColor = colors.onSurfaceVariant,
    )
    Column {
        HorizontalDivider(color = colors.outlineVariant)
        NavigationBar(containerColor = colors.surface, tonalElevation = 0.dp) {
            destinations.forEach { destination ->
                val active = destination == selected
                NavigationBarItem(
                    selected = active,
                    onClick = { onSelect(destination) },
                    icon = {
                        AnimatedAppIcon(
                            icon = destination.icon, selectedIcon = destination.selectedIcon,
                            selected = active, tint = LocalContentColor.current, modifier = Modifier.size(24.dp),
                        )
                    },
                    label = {
                        Text(
                            destination.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    colors = itemColors,
                )
            }
        }
    }
}

@Composable
internal fun SapTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    SapTopBarLayout(
        modifier = modifier,
        leading = {
            if (onBack != null) IconButton(onClick = onBack) { Icon(AppIcons.Back, "返回") }
        },
        actions = actions,
    ) {
        Text(
            title,
            modifier = Modifier.padding(start = if (onBack == null) 8.dp else 0.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
    }
}

@Composable
internal fun SapTopBarLayout(
    modifier: Modifier = Modifier,
    leading: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    title: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), color = colors.surface) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading()
                Box(Modifier.weight(1f)) { title() }
                actions()
            }
            HorizontalDivider(color = colors.outlineVariant)
        }
    }
}

@Composable
internal fun SapScheduleTopBar(
    title: String,
    showPicker: Boolean,
    onWeekClick: (() -> Unit)?,
    onShare: () -> Unit,
    onSettings: () -> Unit,
    canShare: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    SapTopBarLayout(
        leading = {
            IconButton(onClick = onShare, enabled = canShare) {
                Icon(AppIcons.Share, "分享课表", tint = if (canShare) colors.onSurfaceVariant else LocalContentColor.current)
            }
        },
        actions = {
            IconButton(onClick = onSettings) {
                Icon(AppIcons.Settings, "课表设置", tint = colors.onSurfaceVariant)
            }
        },
    ) {
        val action = if (onWeekClick == null) Modifier else Modifier.clickable(
            role = Role.Button,
            onClickLabel = if (showPicker) "选择教学周" else "回到本周",
            onClick = onWeekClick,
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small).then(action).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                title.withSapDateDigits(),
                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            if (showPicker) Icon(AppIcons.DropDown, null, tint = colors.onSurfaceVariant)
        }
    }
}
