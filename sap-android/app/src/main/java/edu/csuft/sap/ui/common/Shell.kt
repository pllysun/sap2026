package edu.csuft.sap.ui.common

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.unit.dp
import edu.csuft.sap.ui.icons.AnimatedAppIcon
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.SapDateFont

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
    backEnabled: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    SapTopBarLayout(
        modifier = modifier,
        leading = {
            if (onBack != null) IconButton(onClick = onBack, enabled = backEnabled) { Icon(AppIcons.Back, "返回") }
        },
        actions = actions,
    ) {
        Text(
            title,
            modifier = Modifier.padding(start = if (onBack == null) 8.dp else 0.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            fontFamily = SapDateFont,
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
    onRefresh: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val actionColors = IconButtonDefaults.iconButtonColors(contentColor = colors.onSurfaceVariant)
    val hasWeekIndicator = title != "课表" || onWeekClick != null
    val weekLabel = when {
        onWeekClick == null -> title
        !showPicker -> "回到本周"
        title == "课表" -> "选周"
        else -> title
    }
    val weekAction = if (onWeekClick == null) Modifier else Modifier.clickable(
        role = Role.Button,
        onClickLabel = if (showPicker) "选择教学周" else "回到本周",
        onClick = onWeekClick,
    )
    SapTopBarLayout(
        actions = {
            if (onRefresh != null) {
                IconButton(onClick = onRefresh, colors = actionColors) {
                    Icon(AppIcons.Refresh, "刷新当前周", Modifier.size(22.dp))
                }
            }
            IconButton(onClick = onShare, enabled = canShare, colors = actionColors) {
                Icon(AppIcons.Share, "分享课表", Modifier.size(22.dp))
            }
            IconButton(onClick = onSettings, colors = actionColors) {
                Icon(AppIcons.Settings, "课表设置", Modifier.size(22.dp))
            }
        },
    ) {
        Box(
            Modifier.padding(start = 4.dp)
                .widthIn(min = 48.dp).heightIn(min = 48.dp)
                .clip(shape).then(weekAction)
                .semantics { heading() },
            contentAlignment = Alignment.CenterStart,
        ) {
            val indicator = if (hasWeekIndicator) {
                Modifier.background(colors.secondaryContainer, shape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            } else Modifier
            val labelColor = if (hasWeekIndicator) colors.onSecondaryContainer else colors.onSurface
            Row(
                indicator,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    weekLabel,
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = SapDateFont,
                    color = labelColor,
                )
                if (hasWeekIndicator && showPicker) {
                    Icon(AppIcons.DropDown, null, Modifier.size(18.dp), tint = labelColor)
                }
            }
        }
    }
}

@Composable
internal fun SapAddCourseButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier,
        containerColor = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        elevation = FloatingActionButtonDefaults.elevation(
            defaultElevation = 1.dp,
            pressedElevation = 2.dp,
            focusedElevation = 2.dp,
            hoveredElevation = 2.dp,
        ),
    ) {
        Icon(AppIcons.Add, "添加课程")
    }
}
