package edu.csuft.sap.ui.schedule

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.displayPeriodCount
import edu.csuft.sap.data.schedule.resolveTiming
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun QuickScheduleScreen(owner: String, vm: QuickScheduleViewModel, modifier: Modifier = Modifier) {
    val current by vm.state.collectAsState()
    val state = current.takeIf { it.owner == owner } ?: QuickScheduleViewModel.UiState()
    LaunchedEffect(owner) { vm.open(owner) }

    val identity = state.selectedIdentity
    var showLogin by remember(owner) { mutableStateOf(false) }
    var showAppearance by remember(owner, identity) { mutableStateOf(false) }
    var showPeriodTimes by remember(owner, identity) { mutableStateOf(false) }
    var detail by remember(owner, identity) { mutableStateOf<List<PortalCourse>>(emptyList()) }
    val week = state.week
    val dates = remember(week) { (0L..6L).map(week.monday::plusDays) }
    val snapshot = state.snapshot
    val courses = remember(snapshot) { snapshot?.courses.orEmpty() }
    val periods = state.periodTimes ?: Periods.current
    val timings = remember(courses, periods) { courses.associateWith { it.resolveTiming(periods) } }
    val placed = remember(courses, timings) {
        courses.mapNotNull { course ->
            val timing = timings.getValue(course)
            val nodes = timing.nodes ?: return@mapNotNull null
            DisplayCourse(
                name = course.name,
                teacher = course.teacher,
                location = course.location,
                day = LocalDate.parse(course.date).dayOfWeek.value,
                startNode = nodes.first,
                endNode = nodes.last,
                weeks = listOf(1),
                colorIndex = colorIndexOf(course.name),
                isCustom = false,
                timing = timing.time,
            ) to course
        }
    }
    val displayed = remember(placed) { placed.map { it.first } }
    val settings = state.settings
    val days = remember(settings.showWeekend, settings.weekStartSunday) { settings.displayDays() }
    val visibleCourses = remember(courses, days) {
        courses.filter { LocalDate.parse(it.date).dayOfWeek.value in days }
    }
    val unslotted = remember(visibleCourses, placed) { visibleCourses - placed.map { it.second }.toSet() }
    val periodCount = settings.displayPeriodCount(displayed)

    if (showPeriodTimes && identity != null) {
        val initial = Periods.tableFor(periodCount, periods)
        PeriodTimesScreen(
            initial = initial,
            onSave = { edited ->
                if (edited != initial) vm.savePeriodTimes(owner, identity, edited + periods.drop(edited.size))
            },
            onReset = { vm.savePeriodTimes(owner, identity, Periods.FULL_TEMPLATE) },
            onBack = { showPeriodTimes = false },
            instructions = "点时间可修改；返回即保存到当前学生账号。",
            saveOnSystemBack = true,
        )
        return
    }
    if (showAppearance && identity != null) {
        BackHandler { showAppearance = false }
        SchedulePersonalizationScreen(
            settings = settings,
            courses = displayed,
            selectedWeek = 1,
            onSave = { vm.saveSettings(owner, identity, it) },
            onBack = { showAppearance = false },
            fixedWeekStart = week.monday,
            periods = periods,
            onEditPeriodTimes = { showPeriodTimes = true },
        )
        return
    }
    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text("快速课表", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (identity != null) TextButton(onClick = { showAppearance = true }) { Text("个性化") }
            }
            Text("本周 · ${week.monday} 至 ${week.sunday}（北京时间）", style = MaterialTheme.typography.bodyMedium)
            Text("来源：学校校园门户", style = MaterialTheme.typography.bodySmall)
            val updated = snapshot?.let { successfulTime.format(Instant.ofEpochMilli(it.updatedAtMillis)) }
            Text("本周最近成功更新：${updated ?: "尚未同步"}", style = MaterialTheme.typography.bodySmall)
            Text("如有出入，请到学校教务系统核实课程安排。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (state.needsLogin) {
                OutlinedButton(onClick = { showLogin = true }) { Text("登录学校门户") }
            } else if (state.error != null) {
                OutlinedButton(onClick = { vm.retry(owner) }) { Text("重试") }
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        ScheduleWeekHeader(days, dates, settings, today = LocalDate.now(PORTAL_ZONE))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            ScheduleBackgroundLayer(settings, Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                if (snapshot == null || visibleCourses.isEmpty()) {
                    val message = when {
                        state.loading || state.owner == null -> "正在获取本周课表…"
                        snapshot == null -> "本周课表尚未同步"
                        courses.isEmpty() -> "本周没有课程"
                        else -> "显示的日期没有课程"
                    }
                    Text(message, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                } else {
                    if (displayed.any { it.day in days }) {
                        ScheduleGrid(
                            days = days, courses = displayed, periodCount = periodCount,
                            showNowLine = settings.showNowLine, settings = settings, weekDates = dates,
                            onCourseClick = { item ->
                                detail = placed.filter { (course, _) ->
                                    course.day == item.day &&
                                        course.startNode <= item.endNode && item.startNode <= course.endNode
                                }.map { it.second }
                            },
                            onEmptyClick = { _, _ -> },
                            timeZone = PORTAL_ZONE,
                            periods = periods,
                        )
                    }
                    unslotted.forEach { course ->
                        TextButton(onClick = { detail = listOf(course) }, modifier = Modifier.padding(horizontal = 10.dp)) {
                            val label = timings.getValue(course).time.label().ifBlank { course.sections }
                            Text(listOf(course.date, label, course.name).filter(String::isNotBlank).joinToString(" · "))
                        }
                    }
                }
            }
        }
    }
    if (detail.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { detail = emptyList() },
            title = { Text("课程详情") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    detail.forEach { course ->
                        val timing = timings[course] ?: course.resolveTiming(periods)
                        val label = timing.time.label().ifBlank { course.sections }
                        Text(listOf(course.name, course.date, label, course.location, course.teacher)
                            .filter(String::isNotBlank).joinToString("\n"))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detail = emptyList() }) { Text("关闭") } },
        )
    }
    if (showLogin) {
        QuickPortalLoginDialog(owner, onDismiss = { showLogin = false }) { session ->
            vm.authenticated(owner, session)
            detail = emptyList()
            showLogin = false
        }
    }
}

private val successfulTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(PORTAL_ZONE)
