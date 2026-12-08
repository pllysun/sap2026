package edu.csuft.sap.design

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import edu.csuft.sap.data.schedule.*
import edu.csuft.sap.ui.common.SapDestination
import edu.csuft.sap.ui.common.SapNavigationBar
import edu.csuft.sap.ui.schedule.CourseDetailSheet
import edu.csuft.sap.ui.schedule.QuickCalendarContent
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/** Offline gallery samples for the production calendar and course sheet. */
@Composable
internal fun CalendarStatesPreview(screen: String) {
    val today = LocalDate.of(2026, 12, 7)
    val startDay = when (screen) {
        "agenda-empty" -> 9
        "agenda-unsynced" -> 21
        "agenda-cache" -> 10
        else -> 8
    }
    var selected by rememberSaveable { mutableStateOf(today.withDayOfMonth(startDay).toString()) }
    val date = LocalDate.parse(selected)
    var monthValue by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = YearMonth.parse(monthValue)
    var monthView by rememberSaveable { mutableStateOf(screen == "agenda-month") }
    var detail by remember { mutableStateOf<DisplayCourse?>(null) }
    fun select(value: LocalDate) {
        selected = value.toString()
        monthValue = YearMonth.from(value).toString()
        monthView = false
    }
    fun dayCount(value: LocalDate): Int? = when {
        value !in today.minusDays(6)..today.plusDays(6) -> null
        value.dayOfWeek.value in listOf(1, 2, 4) -> 2
        else -> 0
    }
    val count = dayCount(date)
    val courses = if (count == 2) listOf(
        DisplayCourse("信息系统分析与设计综合课程实践", "李明远", "博文楼 402", date.dayOfWeek.value, 1, 2,
            emptyList(), 0, false, weeksLabel = date.toString(), sourceId = "portal:0",
            timing = CourseTime(LocalTime.of(8, 0), LocalTime.of(9, 40))),
        DisplayCourse("数据结构", "陈晓", "明理楼 205", date.dayOfWeek.value, 5, 6, emptyList(), 1, false,
            weeksLabel = date.toString(), timing = CourseTime(LocalTime.of(14, 0), LocalTime.of(15, 40))),
    ) else emptyList()
    val state = QuickScheduleDateView.State(
        date = date, month = month, identity = "sample",
        snapshot = count?.let { PortalWeekSnapshot(emptyList(), 0) },
        dayCourses = courses, changedCourseIds = setOf("portal:0"),
        needsLogin = date == today.plusDays(3), offline = count == null,
        monthDays = (1..month.lengthOfMonth()).map {
            val d = month.atDay(it)
            val n = dayCount(d)
            QuickCalendarDay(d, when (n) {
                null -> QuickCalendarDayStatus.UNSYNCED
                0 -> QuickCalendarDayStatus.FREE
                else -> QuickCalendarDayStatus.HAS_COURSES
            }, n ?: 0)
        },
    )
    Scaffold(Modifier.safeDrawingPadding(), bottomBar = {
        SapNavigationBar(SapDestination.entries, SapDestination.Calendar) {}
    }) { padding ->
        QuickCalendarContent(state, date, today, month, monthView,
            onView = { if (it) monthView = true else select(today) },
            onDate = ::select, onMonth = { monthValue = it.toString() },
            onLogin = {}, onRetry = {}, onCourse = { detail = it }, modifier = Modifier.padding(padding))
    }
    detail?.let { course ->
        CourseDetailSheet(listOf(course), onEdit = {}, onDismiss = { detail = null },
            sourceBadge = { null }, canEdit = { false }, isChanged = { it.sourceId in state.changedCourseIds })
    }
}
