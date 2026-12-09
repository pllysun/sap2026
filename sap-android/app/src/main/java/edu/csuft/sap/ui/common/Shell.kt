package edu.csuft.sap.ui.common

import java.time.LocalDate
import edu.csuft.sap.ui.icons.AppLogo
import androidx.compose.foundation.layout.widthIn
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
    visibleDates: List<LocalDate>,
    showPicker: Boolean,
    onWeekClick: (() -> Unit)?,
    onShare: () -> Unit,
    onSettings: () -> Unit,
    canShare: Boolean = true,
    weekSummary: (@Composable () -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.background)) {
        SapTopBarLayout(
            actions = {
                if (onRefresh != null) {
                    IconButton(onClick = onRefresh) {
                        Icon(AppIcons.Refresh, "刷新当前周", tint = colors.onSurfaceVariant)
                    }
                }
                IconButton(onClick = onShare, enabled = canShare) {
                    Icon(AppIcons.Share, "分享课表")
                }
                IconButton(onClick = onSettings) {
                    Icon(AppIcons.Settings, "课表设置", tint = colors.primary)
                }
            },
        ) {
            Row(
                Modifier.padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppLogo(Modifier.size(24.dp), description = null)
                Text("软协课表", style = MaterialTheme.typography.titleMedium)
            }
        }
        if (weekSummary != null) {
            weekSummary()
            return@Column
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "课表",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.semantics { heading() },
                )
                scheduleDateRange(visibleDates)?.let {
                    Text(it.withSapDateDigits(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (title != "课表" || onWeekClick != null) {
                val action = if (onWeekClick == null) Modifier else Modifier.clickable(
                    role = Role.Button,
                    onClickLabel = if (showPicker) "选择教学周" else "回到本周",
                    onClick = onWeekClick,
                )
                val shape = MaterialTheme.shapes.small
                Box(
                    Modifier.widthIn(max = 144.dp).heightIn(min = 48.dp).clip(shape).then(action),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier.background(colors.secondaryContainer, shape).padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            (if (title == "课表" && onWeekClick != null) {
                                if (showPicker) "选周" else "回到本周"
                            } else title).withSapDateDigits(),
                            modifier = Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSecondaryContainer,
                        )
                        if (showPicker) Icon(AppIcons.DropDown, null, Modifier.size(18.dp), tint = colors.onSecondaryContainer)
                    }
                }
            }
        }
    }
}

internal fun scheduleDateRange(dates: List<LocalDate>): String? {
    val first = dates.minOrNull() ?: return null
    val last = dates.maxOrNull() ?: return null
    fun fullDate(date: LocalDate) = "${date.monthValue} 月 ${date.dayOfMonth} 日"
    if (first == last) return fullDate(first)
    val end = if (first.month == last.month) "${last.dayOfMonth} 日" else fullDate(last)
    return "${fullDate(first)} — $end"
}
