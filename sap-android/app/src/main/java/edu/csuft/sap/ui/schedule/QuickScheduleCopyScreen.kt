package edu.csuft.sap.ui.schedule

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import edu.csuft.sap.data.schedule.CourseTime
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleCopy
import edu.csuft.sap.data.schedule.QuickScheduleCopyCourse
import edu.csuft.sap.data.schedule.ScheduleDisplaySettings
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.displayPeriodCount
import edu.csuft.sap.data.schedule.parseCourseClockTime
import edu.csuft.sap.data.schedule.withDisplaySettings
import edu.csuft.sap.ui.common.OptionSheet
import edu.csuft.sap.ui.icons.AppIcons
import java.time.LocalDate

@Composable
internal fun QuickScheduleCopyScreen(
    copy: QuickScheduleCopy,
    initialWeek: PortalWeek,
    sharedSettings: ScheduleDisplaySettings?,
    onUpdate: (monday: String, courseId: String, course: CustomCourse?) -> Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    var weekIndex by remember(copy.id) {
        mutableIntStateOf(copy.weeks.indexOfFirst { it.monday == initialWeek.monday.toString() }.coerceAtLeast(0))
    }
    var showWeeks by remember(copy.id) { mutableStateOf(false) }
    val week = copy.weeks[weekIndex]
    var detail by remember(copy.id, week.monday) { mutableStateOf<List<DisplayCourse>>(emptyList()) }
    var editor by remember(copy.id, week.monday) { mutableStateOf<CopyEditTarget?>(null) }
    var saveError by remember(copy.id) { mutableStateOf(false) }
    val monday = week.dates.monday
    val days = (1..7).toList()
    val dates = days.map { monday.plusDays((it - 1).toLong()) }
    val coursesById = week.courses.associateBy { it.course.id }
    val periods = copy.periodTimes ?: Periods.current
    val displays = week.courses.map { it.asCopyDisplay(monday, periods) }
    val placed = displays.filter { it.startNode > 0 }
    val base = ScheduleSettings(showWeekend = true)
    val displaySettings = sharedSettings?.let(base::withDisplaySettings) ?: base
    val settings = displaySettings.copy(periodsPerDay = displaySettings.displayPeriodCount(placed))

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(AppIcons.Back, "返回快速课表") }
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(copy.name, style = MaterialTheme.typography.titleLarge)
                    Text(copy.coverageLabel, style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { weekIndex-- }, enabled = weekIndex > 0) { Text("上一周") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (week.teachingWeek != null || copy.weeks.size > 1) {
                        TextButton(onClick = { showWeeks = true }, enabled = copy.weeks.size > 1) {
                            Text(week.label)
                        }
                    }
                    Text(week.dateRange, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { weekIndex++ }, enabled = weekIndex < copy.weeks.lastIndex) { Text("下一周") }
            }
            ScheduleWeekHeader(days, dates, settings, today = LocalDate.now(PORTAL_ZONE))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (displays.isEmpty()) {
                    Text("该周没有课程", modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                ScheduleGrid(
                    days = days,
                    courses = placed,
                    periodCount = settings.dailyPeriods,
                    showNowLine = false,
                    settings = settings,
                    weekDates = dates,
                    periods = periods,
                    onCourseClick = { clicked ->
                        detail = placed.filter {
                            it.day == clicked.day && it.startNode <= clicked.endNode && clicked.startNode <= it.endNode
                        }
                    },
                    onEmptyClick = { day, node -> editor = CopyEditTarget(day = day, node = node) },
                )
                for (item in displays.filter { it.startNode == 0 }) {
                    val time = coursesById[item.customId]?.portalTime
                    TextButton(onClick = { detail = listOf(item) }, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(listOfNotNull(item.weeksLabel, time, item.name).filter(String::isNotBlank).joinToString(" · "))
                    }
                }
                Spacer(Modifier.height(80.dp))
            }
        }
        FloatingActionButton(
            onClick = { editor = CopyEditTarget() },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) { Icon(AppIcons.Add, "添加课程") }
    }
    if (showWeeks) {
        OptionSheet(
            title = "副本覆盖周",
            options = copy.weeks.indices.toList(),
            selected = weekIndex,
            label = { copy.weeks[it].label },
            subLabel = { index -> copy.weeks[index].takeIf { it.teachingWeek != null }?.dateRange },
            onPick = { weekIndex = it },
            onDismiss = { showWeeks = false },
        )
    }
    if (detail.isNotEmpty()) {
        CourseDetailSheet(
            courses = detail,
            onEdit = { display ->
                coursesById[display.customId]?.let { editor = CopyEditTarget(initial = it) }
                detail = emptyList()
            },
            onDismiss = { detail = emptyList() },
        )
    }
    editor?.let { target ->
        fun update(courseId: String, course: CustomCourse?) {
            if (runCatching { onUpdate(week.monday, courseId, course) }.getOrDefault(false)) {
                editor = null
            } else {
                saveError = true
            }
        }

        Dialog(
            onDismissRequest = { editor = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                EditCourseScreen(
                    initial = target.initial?.course,
                    prefillDay = target.day,
                    prefillStartNode = target.node,
                    maxWeeks = 1,
                    visibleWeek = 1,
                    maxNodes = settings.dailyPeriods,
                    settings = settings,
                    showWeekPicker = false,
                    fixedTimeLabel = target.initial?.takeIf { it.course.startNode == 0 }?.let {
                        it.portalTime.orEmpty().ifBlank { "节次未标明" }
                    },
                    onSave = { update(it.id, it) },
                    onDelete = { update(it, null) },
                    onBack = { editor = null },
                )
            }
        }
    }
    if (saveError) {
        AlertDialog(
            onDismissRequest = { saveError = false },
            title = { Text("无法更新课表副本") },
            text = { Text("请重试。") },
            confirmButton = { TextButton(onClick = { saveError = false }) { Text("确定") } },
        )
    }
}

private data class CopyEditTarget(
    val initial: QuickScheduleCopyCourse? = null,
    val day: Int? = null,
    val node: Int? = null,
)

private fun QuickScheduleCopyCourse.asCopyDisplay(monday: LocalDate, periods: List<Period>): DisplayCourse {
    val times = portalTime?.split('–').orEmpty().mapNotNull(::parseCourseClockTime)
    val timing = if (times.isEmpty()) {
        CourseTime.fromPeriods(course.startNode, course.endNode, periods)
    } else {
        CourseTime(times.first(), times.getOrNull(1))
    }
    return with(course) {
        DisplayCourse(
            name = name,
            teacher = teacher,
            location = location,
            day = day,
            startNode = startNode,
            endNode = endNode,
            weeks = emptyList(),
            colorIndex = colorIndex,
            isCustom = true,
            customId = id,
            weeksLabel = monday.plusDays((day - 1).toLong()).toString(),
            customColor = customColor,
            timing = timing,
        )
    }
}
