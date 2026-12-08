package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.ui.common.scheduleDateRange
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.SapDateFont
import edu.csuft.sap.ui.theme.withSapDateDigits
import edu.csuft.sap.ui.theme.scheduleCourseColor
import java.time.LocalDate
import java.time.ZoneId

internal enum class WeekLayout(val preferenceId: String, val label: String, val description: String) {
    Grid("grid", "七列周表", "按节次横向查看"),
    DayCards("day_cards", "双栏周卡", "分两列按天阅读"),
    Timeline("timeline", "日期轴周程", "沿日期纵向浏览");

    companion object {
        fun fromPreference(value: String?): WeekLayout = entries.firstOrNull { it.preferenceId == value } ?: Grid
    }
}

@Composable
internal fun ScheduleWeekSummary(
    layout: WeekLayout,
    title: String,
    days: List<Int>,
    dates: List<LocalDate>?,
    settings: ScheduleSettings,
    today: LocalDate,
    teachingWeek: Int? = null,
    showPicker: Boolean = false,
    onWeekClick: (() -> Unit)? = null,
    onDateClick: ((LocalDate) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val dateRange = scheduleDateRange(days.mapNotNull { dates?.getOrNull(it - 1) })
    val weekAction = if (onWeekClick == null) Modifier else Modifier.heightIn(min = 48.dp)
        .clip(MaterialTheme.shapes.small)
        .clickable(role = Role.Button, onClickLabel = if (showPicker) "选择教学周" else "回到本周", onClick = onWeekClick)
    val weekLabel: @Composable (Modifier, Boolean) -> Unit = { modifier, isCards ->
        Row(
            modifier.then(weekAction).semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val text = when {
                onWeekClick != null && !showPicker -> "回到本周"
                isCards && onWeekClick == null && teachingWeek != null -> "$teachingWeek 教学周"
                else -> title
            }
            Text(
                text.withSapDateDigits(),
                modifier = Modifier.weight(1f, fill = false),
                style = if (isCards) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (isCards) colors.onSurface else colors.onSecondaryContainer,
            )
            if (showPicker && onWeekClick != null) {
                Icon(AppIcons.DropDown, null, Modifier.size(18.dp), tint = colors.primary)
            }
        }
    }
    if (layout == WeekLayout.DayCards) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            weekLabel(Modifier.weight(1f), true)
            if (dateRange != null) {
                Text(
                    dateRange.withSapDateDigits(),
                    modifier = Modifier.weight(1f, fill = false).padding(bottom = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
    if (layout == WeekLayout.Timeline) {
        val shape = MaterialTheme.shapes.medium
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                .background(colors.secondaryContainer, shape).border(1.dp, colors.outlineVariant, shape)
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                weekLabel(Modifier.weight(1f), false)
                if (dateRange != null) {
                    Text(
                        dateRange.withSapDateDigits(),
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSecondaryContainer,
                    )
                }
            }
            ScheduleWeekHeader(days, dates, settings, today = today, hasPeriodAxis = false, onDateClick = onDateClick)
        }
    }
}

/** Renders a caller's existing week. The caller owns the pager, scroll state and navigation. */
@Composable
internal fun ScheduleWeekLayout(
    days: List<Int>,
    courses: List<DisplayCourse>,
    periodCount: Int,
    showNowLine: Boolean,
    settings: ScheduleSettings,
    weekDates: List<LocalDate>?,
    onCourseClick: (DisplayCourse) -> Unit,
    onEmptyClick: (day: Int, startNode: Int) -> Unit,
    modifier: Modifier = Modifier,
    timeZone: ZoneId = ZoneId.systemDefault(),
    periods: List<Period> = Periods.current,
    highlightedCourseIds: Set<String> = emptySet(),
    minimumHeight: Dp = 0.dp,
    layout: WeekLayout = WeekLayout.Grid,
    today: LocalDate? = null,
    onDateClick: ((LocalDate) -> Unit)? = null,
    showEmptyDayLabel: Boolean = true,
) {
    if (layout == WeekLayout.Grid) {
        ScheduleGrid(
            days = days, courses = courses, periodCount = periodCount, showNowLine = showNowLine,
            settings = settings, weekDates = weekDates, onCourseClick = onCourseClick,
            onEmptyClick = onEmptyClick, modifier = modifier, timeZone = timeZone,
            periods = periods, highlightedCourseIds = highlightedCourseIds, minimumHeight = minimumHeight, today = today,
        )
        return
    }

    val referenceDate = today ?: LocalDate.now(timeZone)
    val byDay = remember(courses, periods) {
        courses.groupBy(DisplayCourse::day).mapValues { (_, events) ->
            events.sortedWith(
                compareBy<DisplayCourse> { it.startNode }
                    .thenBy { it.effectiveTiming(periods).start }
                    .thenByDescending { it.isThisWeek }
                    .thenBy { it.endNode },
            )
        }
    }
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        val stackTime = maxWidth < 360.dp || LocalDensity.current.fontScale >= 1.3f
        when (layout) {
            WeekLayout.DayCards -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                days.chunked(2).forEach { pair ->
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (day in pair) {
                            val date = weekDates?.getOrNull(day - 1)
                            val isToday = date == referenceDate
                            Surface(
                                modifier = Modifier.weight(1f).fillMaxHeight().border(
                                    1.dp, if (isToday) colors.primary.copy(alpha = 0.38f) else colors.outlineVariant, shape,
                                ),
                                color = if (isToday) colors.secondaryContainer else colors.surface,
                                shape = shape,
                            ) {
                                Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                                    WeekDayLabel(day, date, isToday, inline = !stackTime, onDateClick = onDateClick)
                                    WeekDayCourses(
                                        byDay[day].orEmpty(), periods, settings, highlightedCourseIds,
                                        stackTime = stackTime, timeline = false, onCourseClick = onCourseClick,
                                        showEmptyDayLabel = showEmptyDayLabel,
                                    )
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            WeekLayout.Timeline -> Column {
                for ((index, day) in days.withIndex()) {
                    if (index != 0) HorizontalDivider(color = colors.outlineVariant)
                    val date = weekDates?.getOrNull(day - 1)
                    val isToday = date == referenceDate
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (isToday) colors.secondaryContainer else colors.surface)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WeekDayLabel(day, date, isToday, Modifier.width(72.dp), inline = false, onDateClick = onDateClick)
                        Column(Modifier.weight(1f)) {
                            WeekDayCourses(
                                byDay[day].orEmpty(), periods, settings, highlightedCourseIds,
                                stackTime = stackTime, timeline = true, onCourseClick = onCourseClick,
                                showEmptyDayLabel = showEmptyDayLabel,
                            )
                        }
                    }
                }
            }
            WeekLayout.Grid -> Unit
        }
    }
}

@Composable
private fun WeekDayLabel(
    day: Int,
    date: LocalDate?,
    isToday: Boolean,
    modifier: Modifier = Modifier,
    inline: Boolean,
    onDateClick: ((LocalDate) -> Unit)?,
) {
    val weekday = scheduleDayNames[day - 1]
    val colors = MaterialTheme.colorScheme
    val labelColor = if (isToday) colors.onSecondaryContainer else colors.onSurfaceVariant
    val semanticLabel = modifier.then(scheduleDateAction(date, onDateClick)).clearAndSetSemantics {
        heading()
        contentDescription = date?.let { "${it.monthValue}月${it.dayOfMonth}日，$weekday" } ?: weekday
        if (isToday) stateDescription = "今天"
    }
    val number: @Composable () -> Unit = {
        date?.let {
            Text(
                it.dayOfMonth.toString(),
                fontFamily = SapDateFont,
                style = MaterialTheme.typography.headlineSmall,
                color = if (isToday) colors.primary else colors.onSurface,
            )
        }
    }
    val label: @Composable () -> Unit = {
        Text(
            if (isToday) "$weekday · 今天" else weekday,
            style = MaterialTheme.typography.labelMedium,
            color = labelColor,
        )
    }
    if (inline) {
        Row(
            semanticLabel.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            number()
            label()
        }
    } else {
        Column(semanticLabel.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
            number()
            label()
        }
    }
}

@Composable
internal fun scheduleDateAction(date: LocalDate?, onDateClick: ((LocalDate) -> Unit)?): Modifier =
    if (date == null || onDateClick == null) Modifier else Modifier
        .heightIn(min = 48.dp)
        .clip(MaterialTheme.shapes.small)
        .clickable(role = Role.Button, onClickLabel = "查看当天安排") { onDateClick(date) }

@Composable
private fun WeekDayCourses(
    courses: List<DisplayCourse>,
    periods: List<Period>,
    settings: ScheduleSettings,
    highlightedCourseIds: Set<String>,
    stackTime: Boolean,
    timeline: Boolean,
    onCourseClick: (DisplayCourse) -> Unit,
    showEmptyDayLabel: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    if (courses.isEmpty() && showEmptyDayLabel) {
        Text(
            "无课",
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
    for ((index, course) in courses.withIndex()) {
        if (index != 0) HorizontalDivider(color = colors.outlineVariant)
        val changed = !course.isCustom && course.sourceId in highlightedCourseIds
        val timing = course.effectiveTiming(periods)
        val time = if (timeline) timing.label() else timing.start?.toString().orEmpty()
        val period = course.periodLabel()
        val status = when {
            changed -> "课程有变更"
            !course.isThisWeek -> "非本周"
            else -> null
        }
        val description = listOfNotNull(
            course.name,
            course.location.takeIf { !settings.hideLocation && it.isNotBlank() },
            course.teacher.takeIf { !settings.hideTeacher && it.isNotBlank() },
            period,
            timing.label().takeIf(String::isNotBlank),
        ).joinToString("，")
        val row = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClickLabel = "查看课程详情") { onCourseClick(course) }
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(description, status).joinToString("，")
            }
            .padding(vertical = 6.dp)
        val timeLabel: @Composable () -> Unit = {
            Text(time.ifBlank { period }, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        val courseLabel: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (timeline) {
                    val marker = when {
                        changed -> colors.error
                        course.isThisWeek -> scheduleCourseColor(course, settings).onContainer
                        else -> colors.outline
                    }
                    Box(Modifier.padding(top = 6.dp).size(6.dp).background(marker, CircleShape))
                }
                Column {
                    Text(
                        course.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (course.isThisWeek) colors.onSurface else colors.onSurfaceVariant,
                    )
                    if (!settings.hideLocation && course.location.isNotBlank()) {
                        Text(course.location, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    if (!settings.hideTeacher && course.teacher.isNotBlank()) {
                        Text(course.teacher, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    if (status != null) {
                        Text(
                            if (changed) "有变更" else status,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (changed) colors.error else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (stackTime) {
            Column(row, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                timeLabel()
                courseLabel()
            }
        } else {
            Row(row, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.width(if (timeline) 76.dp else 33.dp)) { timeLabel() }
                Column(Modifier.weight(1f)) { courseLabel() }
            }
        }
    }
}

internal fun DisplayCourse.periodLabel(): String =
    if (startNode == endNode) "第 ${startNode} 节" else "第 ${startNode}–${endNode} 节"
