package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.WeekUtil
import edu.csuft.sap.data.schedule.displayPeriodCount
import edu.csuft.sap.ui.theme.SapDateFont
import edu.csuft.sap.ui.theme.scheduleCourseColor
import edu.csuft.sap.ui.theme.withSapDateDigits
import java.time.LocalDate
import java.time.ZoneId

internal enum class PersonalizationPreviewSource { Schedule, Empty, Example }

@Composable
internal fun PersonalizationWeekPreview(
    settings: ScheduleSettings,
    sourceCourses: List<DisplayCourse>,
    week: Int,
    fixedWeekStart: LocalDate?,
    periods: List<Period>,
    source: PersonalizationPreviewSource,
    layout: PersonalizationLayout,
    highlightedCourseIds: Set<String>,
    contextDetail: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val dates = remember(fixedWeekStart, settings.semesterStartDate, week) {
        fixedWeekStart?.let { monday -> (0L..6L).map(monday::plusDays) }
            ?: WeekUtil.datesOfWeek(settings.semesterStartDate, week)
    }
    val courses = remember(source, sourceCourses, week, fixedWeekStart, settings.showNonWeek) {
        when (source) {
            PersonalizationPreviewSource.Empty -> emptyList()
            PersonalizationPreviewSource.Example -> personalizationExampleCourses
            PersonalizationPreviewSource.Schedule -> if (fixedWeekStart != null) sourceCourses else {
                sourceCourses.mapNotNull { course ->
                    val isThisWeek = course.occursInWeek(week)
                    course.copy(isThisWeek = isThisWeek).takeIf { isThisWeek || settings.showNonWeek }
                }
            }
        }
    }
    val days = settings.displayDays()
    val visibleCourses = courses.filter { it.day in days }
    val visibleDates = remember(dates, days) {
        days.mapNotNull { dates?.getOrNull(it - 1) }.takeIf { it.isNotEmpty() } ?: dates
    }
    val timeZone = if (fixedWeekStart != null) PORTAL_ZONE else ZoneId.systemDefault()
    Column(
        Modifier.fillMaxWidth().clip(shape).background(colors.surface).border(1.dp, colors.outlineVariant, shape),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("实时预览", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            val dateRange = visibleDates?.let {
                "${it.first().monthValue}月${it.first().dayOfMonth}日 — ${it.last().monthValue}月${it.last().dayOfMonth}日"
            }
            val subtitle = when (source) {
                PersonalizationPreviewSource.Example -> listOfNotNull(
                    "示例课表",
                    dateRange,
                    contextDetail ?: if (dateRange == null) "当前缺少可预览课表" else null,
                ).joinToString(" · ")
                PersonalizationPreviewSource.Schedule,
                PersonalizationPreviewSource.Empty -> listOfNotNull(
                    "当前浏览周",
                    contextDetail,
                    dateRange,
                ).joinToString(" · ")
            }
            Text(
                subtitle.withSapDateDigits(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        HorizontalDivider(color = colors.outlineVariant)

        if (source == PersonalizationPreviewSource.Empty || visibleCourses.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val emptyWeek = source == PersonalizationPreviewSource.Empty || courses.none { it.isThisWeek }
                Text(if (emptyWeek) "本周无课" else "当前显示范围内无课", style = MaterialTheme.typography.titleSmall)
                if (source == PersonalizationPreviewSource.Empty) {
                    Text("已确认该周没有课程。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        } else {
            Box(Modifier.fillMaxWidth().heightIn(max = 244.dp).clip(MaterialTheme.shapes.extraSmall)) {
                ScheduleBackgroundLayer(settings, Modifier.matchParentSize())
                key(layout, source, week, fixedWeekStart) {
                    when (layout) {
                        PersonalizationLayout.Grid -> Column {
                            ScheduleWeekHeader(days, dates, settings, today = LocalDate.now(timeZone))
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                ScheduleGrid(
                                    days = days,
                                    courses = visibleCourses,
                                    periodCount = settings.displayPeriodCount(visibleCourses),
                                    showNowLine = fixedWeekStart != null && settings.showNowLine,
                                    settings = settings,
                                    weekDates = dates,
                                    onCourseClick = {},
                                    onEmptyClick = { _, _ -> },
                                    timeZone = timeZone,
                                    periods = periods,
                                    highlightedCourseIds = highlightedCourseIds,
                                    readOnly = true,
                                )
                            }
                        }
                        PersonalizationLayout.DayCards,
                        PersonalizationLayout.Timeline -> PreviewScheduleDays(
                            days, dates, visibleCourses, settings, periods, highlightedCourseIds,
                            columns = if (layout == PersonalizationLayout.DayCards) 2 else 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewScheduleDays(
    days: List<Int>,
    dates: List<LocalDate>?,
    courses: List<DisplayCourse>,
    settings: ScheduleSettings,
    periods: List<Period>,
    highlightedCourseIds: Set<String>,
    columns: Int,
) {
    val colors = MaterialTheme.colorScheme
    val grouped = remember(courses) { courses.groupBy { it.day }.mapValues { (_, day) -> day.sortedBy { it.startNode } } }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        days.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { day ->
                    val date = dates?.getOrNull(day - 1)
                    val entries = grouped[day].orEmpty()
                    if (columns == 2) {
                        val shape = MaterialTheme.shapes.small
                        Column(
                            Modifier.weight(1f).background(colors.surface, shape)
                                .border(1.dp, colors.outlineVariant, shape).padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PreviewDayTitle(day, date)
                            PreviewDayEntries(entries, settings, periods, highlightedCourseIds)
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.widthIn(min = 48.dp)) { PreviewDayTitle(day, date) }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                PreviewDayEntries(entries, settings, periods, highlightedCourseIds)
                            }
                        }
                    }
                }
                if (columns == 2 && row.size == 1) Box(Modifier.weight(1f))
            }
            if (columns == 1 && row.last() != days.last()) HorizontalDivider(color = colors.outlineVariant)
        }
    }
}

@Composable
private fun PreviewDayTitle(day: Int, date: LocalDate?) {
    Column(Modifier.semantics { heading() }) {
        date?.let {
            Text(it.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium, fontFamily = SapDateFont)
        }
        Text(scheduleDayNames[day - 1], style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun PreviewDayEntries(
    courses: List<DisplayCourse>,
    settings: ScheduleSettings,
    periods: List<Period>,
    highlightedCourseIds: Set<String>,
) {
    val colors = MaterialTheme.colorScheme
    if (courses.isEmpty()) {
        Text("无课", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
    courses.forEach { course ->
        val changed = !course.isCustom && course.sourceId in highlightedCourseIds
        val color = scheduleCourseColor(course, settings)
        val foreground = when {
            changed -> colors.onErrorContainer
            !course.isThisWeek -> colors.onSurfaceVariant
            else -> color.onContainer
        }
        val background = when {
            changed -> colors.errorContainer
            !course.isThisWeek -> colors.surfaceVariant
            else -> color.container
        }
        val timing = course.effectiveTiming(periods)
        Column(
            Modifier.fillMaxWidth().background(background, MaterialTheme.shapes.small).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                if (changed) "课程变更 · ${course.name}" else course.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = foreground,
            )
            if (!settings.hideLocation && course.location.isNotBlank()) {
                Text(course.location, style = MaterialTheme.typography.bodySmall, color = foreground)
            }
            if (!settings.hideTeacher && course.teacher.isNotBlank()) {
                Text(course.teacher, style = MaterialTheme.typography.bodySmall, color = foreground)
            }
            val time = listOfNotNull(timing.start, timing.end).joinToString(" — ")
            if (time.isNotEmpty()) Text(time, style = MaterialTheme.typography.bodySmall, color = foreground)
        }
    }
}
