package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.calendarMonthCells
import edu.csuft.sap.ui.common.SapSectionCard
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.SapCardPaper
import edu.csuft.sap.ui.theme.SapDateFont
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val weekdays = listOf("一", "二", "三", "四", "五", "六", "日")
internal val calendarDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)

@Composable
internal fun CalendarPage(
    date: LocalDate, today: LocalDate, month: YearMonth, monthView: Boolean,
    onView: (Boolean) -> Unit, onStep: (Long) -> Unit, onToday: () -> Unit,
    modifier: Modifier = Modifier, profile: String? = null, summary: String? = null,
    onBack: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale > 1.4f
    val dayTitle = date.format(calendarDateFormat).let { if (largeText) it.replace(' ', '\n') else it }
    val showToday = if (monthView) month != YearMonth.from(today) || date != today else date != today
    key(monthView) {
        LazyColumn(modifier.fillMaxSize().background(colors.background),
            contentPadding = PaddingValues(horizontal = if (monthView) 8.dp else 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(Modifier.padding(horizontal = if (monthView) 8.dp else 0.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onBack != null) {
                            IconButton(onClick = onBack) { Icon(AppIcons.Back, "返回课表") }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                "日历",
                                Modifier.semantics { heading() },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = SapDateFont,
                            )
                            if (!profile.isNullOrBlank()) Text(profile, style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant)
                        }
                        if (showToday) TextButton(onClick = onToday) { Text("回到今天") }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(MaterialTheme.shapes.large)
                        .background(colors.surfaceVariant).padding(4.dp).selectableGroup()) {
                        listOf(false to (if (date == today || monthView) "今日" else "当天"), true to "月历").forEach { (isMonth, title) ->
                            val active = monthView == isMonth
                            Box(Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                                .background(if (active) SapCardPaper else Color.Transparent)
                                .selectable(active, role = Role.Tab, onClick = { onView(isMonth) })
                                .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                Text(title, color = if (active) colors.primary else colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val nextLabel = if (monthView) "下个月" else "后一天"
                    IconButton(onClick = { onStep(-1) }) {
                        Icon(AppIcons.ChevronRight, if (monthView) "上个月" else "前一天", Modifier.rotate(180f))
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (monthView) "${month.year}年${month.monthValue}月" else dayTitle,
                            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                            fontFamily = SapDateFont, textAlign = TextAlign.Center)
                        if (!monthView && summary != null) Text(summary, style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                    IconButton(onClick = { onStep(1) }) { Icon(AppIcons.ChevronRight, nextLabel) }
                }
            }
            content()
        }
    }
}

@Composable
internal fun CalendarMonthGrid(
    month: YearMonth, today: LocalDate, selected: LocalDate, countOn: (LocalDate) -> Int?,
    onDate: (LocalDate) -> Unit, onMonth: (YearMonth) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val changeMonth by rememberUpdatedState(onMonth)
    val weeks = remember(month) { calendarMonthCells(month).chunked(7) }
    SapSectionCard(borderless = true) {
        BoxWithConstraints(Modifier.fillMaxWidth().pointerInput(month) {
            var distance = 0f
            detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                changeMonth(monthAfterSwipe(month, distance, 48.dp.toPx()))
            }) { change, amount -> change.consume(); distance += amount }
        }) {
            val compact = maxWidth < 336.dp || density.fontScale > 1.4f
            Column(Modifier.padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("今天", style = MaterialTheme.typography.labelMedium, color = colors.primary,
                        textDecoration = TextDecoration.Underline)
                    Text("已选日期", Modifier.background(colors.primary, MaterialTheme.shapes.small)
                        .padding(horizontal = 8.dp, vertical = 2.dp), color = colors.onPrimary,
                        style = MaterialTheme.typography.labelMedium)
                }
                if (!compact) Row {
                    weekdays.forEach { Text(it, Modifier.weight(1f).padding(vertical = 6.dp),
                        textAlign = TextAlign.Center, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium) }
                }
                weeks.forEach { week ->
                    HorizontalDivider(color = colors.outlineVariant)
                    val columns = if (compact) 3 else 7
                    val rows = if (compact) week.filterNotNull().chunked(columns) else listOf(week)
                    rows.forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { cell ->
                                if (cell == null) Spacer(Modifier.weight(1f)) else {
                                    CalendarDateCell(cell, cell == today, cell == selected, countOn(cell), compact,
                                        Modifier.weight(1f), onClick = { onDate(cell) })
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDateCell(
    date: LocalDate, today: Boolean, active: Boolean, count: Int?, compact: Boolean,
    modifier: Modifier, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val status = when (count) { null -> "未同步"; 0 -> "无课"; else -> "${count}课" }
    val spoken = listOfNotNull(date.format(calendarDateFormat), "今天".takeIf { today }, status).joinToString("，")
    val interactions = remember { MutableInteractionSource() }
    val hasFocus by interactions.collectIsFocusedAsState()
    val shape = MaterialTheme.shapes.small
    Column(modifier.clip(shape)
        .then(if (hasFocus) Modifier.border(2.dp, colors.primary, shape) else Modifier)
        .clearAndSetSemantics {
            contentDescription = spoken
            role = Role.Button
            selected = active
            focused = hasFocus
            this.onClick(label = "查看当天安排") { onClick(); true }
        }
        .selectable(active, interactionSource = interactions, indication = LocalIndication.current, onClick = onClick)
        .heightIn(min = 48.dp).padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (compact) Text("周${weekdays[date.dayOfWeek.value - 1]}", style = MaterialTheme.typography.labelSmall)
        Text(date.dayOfMonth.toString(), Modifier.background(if (active) colors.primary else Color.Transparent,
            MaterialTheme.shapes.small).padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (active || today) FontWeight.Bold else FontWeight.Normal,
            textDecoration = if (today) TextDecoration.Underline else null,
            color = when { active -> colors.onPrimary; today -> colors.primary; else -> colors.onSurface })
        Text(status, style = MaterialTheme.typography.labelSmall,
            color = if (count != null && count > 0) colors.primary else colors.onSurfaceVariant)
    }
}

@Composable
internal fun CourseChangeLabel() {
    Text("课程有变更", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DayCourseCard(
    course: DisplayCourse,
    onClick: () -> Unit,
    location: String? = formatLocation(course.location),
    teacher: String = course.teacher,
    changed: Boolean = false,
    arrangementCount: Int = 1,
) {
    val colors = MaterialTheme.colorScheme
    SapSectionCard(onClick = onClick, borderless = true) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val time = course.effectiveTiming().label().ifBlank { "时间待定" }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(time, style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                if (course.startNode > 0) {
                    Text(
                        course.periodLabel(),
                        modifier = Modifier.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Text(course.name, style = MaterialTheme.typography.titleMedium)
            Text(
                "教室 · ${location ?: "待定"}",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (location == null) FontWeight.Normal else FontWeight.SemiBold,
                color = if (location == null) colors.onSurfaceVariant else colors.onSurface,
            )
            Text("教师 · ${teacher.ifBlank { "待定" }}", style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
            if (changed) CourseChangeLabel()
            if (arrangementCount > 1) Text("${arrangementCount}组授课安排", style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
        }
    }
}
