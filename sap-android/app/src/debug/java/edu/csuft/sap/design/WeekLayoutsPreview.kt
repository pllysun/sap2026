package edu.csuft.sap.design

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.ui.common.SapDestination
import edu.csuft.sap.ui.common.SapNavigationBar
import edu.csuft.sap.ui.common.SapScheduleTopBar
import edu.csuft.sap.ui.schedule.CourseDetailSheet
import edu.csuft.sap.ui.schedule.ScheduleGridViewport
import edu.csuft.sap.ui.schedule.ScheduleWeekHeader
import edu.csuft.sap.ui.schedule.ScheduleWeekLayout
import edu.csuft.sap.ui.schedule.ScheduleWeekSummary
import edu.csuft.sap.ui.schedule.WeekLayout
import java.time.LocalDate

@Composable
internal fun WeekLayoutsPreview(variant: String?, scenario: String?) {
    val layout = WeekLayout.entries.firstOrNull { it.name.equals(variant, ignoreCase = true) } ?: WeekLayout.Grid
    val days = (1..7).toList()
    val dates = days.map { LocalDate.of(2026, 12, 6 + it) }
    val today = dates[1]
    val settings = ScheduleSettings(
        showWeekend = true, hideTeacher = true, rowHeight = 44, sidebarWidth = 34, cardColorIntensityPercent = 32,
    )
    val courses = when (scenario) {
        "empty" -> emptyList()
        "busy" -> busyWeek
        else -> regularWeek
    }
    var detail by remember { mutableStateOf<DisplayCourse?>(null) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                SapScheduleTopBar(
                    title = "第 15 周",
                    visibleDates = dates,
                    showPicker = false,
                    canShare = false,
                    onWeekClick = null,
                    onShare = {},
                    onSettings = {},
                    weekSummary = if (layout == WeekLayout.Grid) null else {
                        { ScheduleWeekSummary(layout, "第 15 周", days, dates, settings, today, teachingWeek = 15) }
                    },
                )
                if (layout == WeekLayout.Grid) {
                    ScheduleWeekHeader(days, dates, settings, today = today)
                }
            }
        },
        bottomBar = { SapNavigationBar(SapDestination.entries, SapDestination.Schedule) {} },
    ) { insets ->
        ScheduleGridViewport(
            modifier = Modifier.padding(insets).consumeWindowInsets(insets),
            beforeGrid = {
                if (scenario == "empty") {
                    Text(
                        "本周无课",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            },
        ) { minimumHeight ->
            ScheduleWeekLayout(
                days = days,
                courses = courses,
                periodCount = 12,
                showNowLine = false,
                settings = settings,
                weekDates = dates,
                onCourseClick = { detail = it },
                onEmptyClick = { _, _ -> },
                highlightedCourseIds = changedCourseIds,
                minimumHeight = minimumHeight,
                layout = layout,
                today = today,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
    detail?.let { course ->
        CourseDetailSheet(
            courses = listOf(course),
            onEdit = {},
            onDismiss = { detail = null },
            canEdit = { false },
            isChanged = { it.sourceId in changedCourseIds },
        )
    }
}

private val changedCourseIds = setOf("network")
private val regularWeek = listOf(
    sample("数据结构", "博文楼 402", 1, 1, 2, 0),
    sample("大学英语", "博文楼 203", 1, 4, 5, 6),
    sample("思想道德与法治", "逸夫楼 108", 1, 7, 8, 9),
    sample("离散数学", "博文楼 302", 2, 3, 4, 4),
    sample("体育", "东区田径场", 2, 6, 7, 6),
    sample("数据库原理", "博文楼 309", 2, 10, 11, 0),
    sample("高等数学", "逸夫楼 210", 3, 1, 2, 4),
    sample("数据结构", "博文楼 402", 3, 5, 6, 0),
    sample("大学生职业发展", "逸夫楼 102", 3, 10, 11, 9),
    sample("计算机组成原理", "实验楼 305", 4, 3, 4, 8),
    sample("计算机网络", "博文楼 506", 4, 8, 9, 6, "network"),
    sample("大学英语", "博文楼 203", 5, 1, 2, 6),
    sample("软件工程实践", "实验楼 504", 5, 6, 8, 0),
    sample("程序设计实训", "实验楼 206", 6, 5, 6, 0),
)
private val busyWeek = regularWeek + listOf(
    sample("面向复杂系统的分布式软件工程综合实践", "信息楼 601", 1, 3, 3, 8),
    sample("数据可视化与交互设计", "实验楼 208", 1, 9, 10, 6),
    sample("学术写作", "逸夫楼 303", 2, 1, 2, 9),
    sample("人工智能导论", "实验楼 501", 2, 8, 9, 4),
    sample("机器学习", "信息楼 504", 3, 7, 8, 8),
    sample("操作系统", "实验楼 406", 5, 9, 10, 4),
)

private fun sample(name: String, room: String, day: Int, start: Int, end: Int, tone: Int, id: String? = null) =
    DisplayCourse(
        name = name, teacher = "陈老师", location = room, day = day, startNode = start, endNode = end,
        weeks = listOf(15), colorIndex = tone, isCustom = false, sourceId = id,
    )
