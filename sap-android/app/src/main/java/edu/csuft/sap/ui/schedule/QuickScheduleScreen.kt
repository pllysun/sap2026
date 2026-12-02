package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.remote.dto.TermDto
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickCalendarDisplay
import edu.csuft.sap.data.schedule.QuickScheduleCalendar
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.QuickTermSettings
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.ui.common.OptionSheet
import edu.csuft.sap.ui.common.TermSelector
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickScheduleScreen(owner: String, vm: QuickScheduleViewModel, modifier: Modifier = Modifier) {
    val current by vm.state.collectAsState()
    val currentWeek = PortalWeek.containing(Instant.now())
    val state = current.takeIf { it.owner == owner } ?: QuickScheduleWeeks.State(week = currentWeek)
    var showLogin by remember(owner) { mutableStateOf(false) }
    var showWeekPicker by remember(owner) { mutableStateOf(false) }
    var showTermSettings by remember(owner) { mutableStateOf(false) }
    var showStartDatePicker by remember(owner) { mutableStateOf(false) }
    var showTotalWeeksPicker by remember(owner) { mutableStateOf(false) }
    var detail by remember(owner) { mutableStateOf<List<PortalCourse>>(emptyList()) }
    LaunchedEffect(owner) { vm.open(owner) }

    val week = state.week
    val calendar = state.calendar
    val dates = remember(week) { (0L..6L).map(week.monday::plusDays) }
    val snapshot = state.snapshot
    val courses = remember(snapshot) { snapshot?.courses.orEmpty() }
    val placed = remember(courses) {
        courses.mapNotNull { course -> course.displayCourse()?.let { it to course } }
    }
    val unslotted = remember(courses, placed) { courses - placed.map { it.second }.toSet() }
    val settings = remember(placed) {
        ScheduleSettings(showWeekend = true, periodsPerDay = maxOf(10, placed.maxOfOrNull { it.first.endNode } ?: 0))
    }
    val days = remember { (1..7).toList() }
    val termDtos = remember(calendar.terms) {
        calendar.terms.map { TermDto(value = it.value, label = it.label, current = it.current) }
    }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("快速课表", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.weight(1f))
                if (state.hasIdentity) {
                    TextButton(onClick = { showTermSettings = true }) { Text("学期设置") }
                }
            }
            if (termDtos.isNotEmpty()) {
                TermSelector(
                    terms = termDtos,
                    selected = calendar.selectedTerm,
                    onSelect = { vm.selectTerm(owner, it) },
                )
            }
            WeekNavigation(
                title = weekHeaderTitle(week, currentWeek, calendar),
                dateRange = "${week.monday} 至 ${week.sunday}",
                canPickWeek = calendar.hasCalendar,
                showCurrent = week != currentWeek,
                onPickWeek = { if (calendar.hasCalendar) showWeekPicker = true },
                onPrevious = { vm.show(owner, week.previous()) },
                onNext = { vm.show(owner, week.next()) },
                onCurrent = { vm.goToCurrentWeek(owner) },
            )
            if (!calendar.hasCalendar) {
                Text("未设置开学日期，按实际日期显示", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("来源：学校校园门户，周次按北京时间", style = MaterialTheme.typography.bodySmall)
            val updated = snapshot?.let { successfulTime.format(Instant.ofEpochMilli(it.updatedAtMillis)) }
            Text("最近成功更新：${updated ?: "尚未同步"}", style = MaterialTheme.typography.bodySmall)
            if (state.offline) {
                Text("当前离线，只能查看已缓存周", style = MaterialTheme.typography.bodySmall)
            }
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
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (snapshot == null || courses.isEmpty()) {
                val message = when {
                    state.loading || state.owner == null -> "正在获取该周课表…"
                    snapshot == null && state.offline -> "该周课表尚未同步（当前离线）"
                    snapshot == null -> "该周课表尚未同步"
                    else -> "该周没有课程"
                }
                Text(message, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                if (placed.isNotEmpty()) {
                    ScheduleGrid(
                        days = days, courses = placed.map { it.first }, periodCount = settings.dailyPeriods,
                        showNowLine = false, settings = settings, weekDates = dates,
                        onCourseClick = { item ->
                            detail = placed.filter { (course, _) ->
                                course.day == item.day && course.startNode <= item.endNode && item.startNode <= course.endNode
                            }.map { it.second }
                        },
                        onEmptyClick = { _, _ -> },
                    )
                }
                unslotted.forEach { course ->
                    TextButton(onClick = { detail = listOf(course) }, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(listOf(course.date, course.timeLabel(), course.name).filter(String::isNotBlank).joinToString(" · "))
                    }
                }
            }
        }
    }
    if (showWeekPicker && calendar.startDate != null) {
        val startDate = calendar.startDate
        OptionSheet(
            title = "选择教学周",
            options = (1..calendar.totalWeeks).toList(),
            selected = calendar.teachingWeek?.takeIf { calendar.inTermRange },
            label = { "第 $it 周" },
            subLabel = { w ->
                val target = QuickScheduleCalendar.weekForTeachingWeek(startDate, w)
                "${target.monday} 至 ${target.sunday}"
            },
            badge = { w -> if (w == calendar.currentTeachingWeek) "本周" else null },
            onPick = { w ->
                showWeekPicker = false
                vm.selectTeachingWeek(owner, w)
            },
            onDismiss = { showWeekPicker = false },
        )
    }
    if (showTermSettings) {
        AlertDialog(
            onDismissRequest = { showTermSettings = false },
            title = { Text(calendar.termLabel?.let { "$it · 学期设置" } ?: "学期设置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val startDesc = when {
                        calendar.isManualStartDate && calendar.startDate != null -> "${calendar.startDate}（手动设置）"
                        calendar.startDate != null -> "${calendar.startDate}（共享校历）"
                        else -> "未设置"
                    }
                    Text("开学日期：$startDesc", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            showTermSettings = false
                            showStartDatePicker = true
                        }) { Text("选择开学日") }
                        if (calendar.isManualStartDate) {
                            TextButton(onClick = {
                                vm.updateTermSettings(owner, manualStartDate = null, totalWeeks = calendar.totalWeeks)
                            }) { Text("恢复默认") }
                        }
                    }
                    Text("本学期总周数：${calendar.totalWeeks} 周", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = {
                        showTermSettings = false
                        showTotalWeeksPicker = true
                    }) { Text("修改总周数") }
                }
            },
            confirmButton = { TextButton(onClick = { showTermSettings = false }) { Text("完成") } },
        )
    }
    if (showStartDatePicker) {
        val initialMillis = calendar.startDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showStartDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val date = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        vm.updateTermSettings(owner, manualStartDate = date.toString(), totalWeeks = calendar.totalWeeks)
                    }
                    showStartDatePicker = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showStartDatePicker = false }) { Text("取消") } },
        ) { DatePicker(state = pickerState) }
    }
    if (showTotalWeeksPicker) {
        OptionSheet(
            title = "本学期总周数",
            options = (QuickTermSettings.MIN_TOTAL_WEEKS..QuickTermSettings.MAX_TOTAL_WEEKS).toList(),
            selected = calendar.totalWeeks,
            label = { "$it 周" },
            onPick = { weeksCount ->
                val manual = if (calendar.isManualStartDate) calendar.startDate?.toString() else null
                vm.updateTermSettings(owner, manualStartDate = manual, totalWeeks = weeksCount)
                showTotalWeeksPicker = false
            },
            onDismiss = { showTotalWeeksPicker = false },
        )
    }
    if (detail.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { detail = emptyList() },
            title = { Text("课程详情") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    detail.forEach { course ->
                        Text(listOf(course.name, course.date, course.timeLabel(), course.location, course.teacher)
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

@Composable
private fun WeekNavigation(
    title: String,
    dateRange: String,
    canPickWeek: Boolean,
    showCurrent: Boolean,
    onPickWeek: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onCurrent: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onPrevious) { Text("上一周") }
            Column(
                Modifier
                    .weight(1f)
                    .clickable(enabled = canPickWeek, onClick = onPickWeek),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(dateRange, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onNext) { Text("下一周") }
        }
        if (showCurrent) {
            TextButton(onClick = onCurrent, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("回到本周")
            }
        }
    }
}

private fun weekHeaderTitle(week: PortalWeek, current: PortalWeek, calendar: QuickCalendarDisplay): String {
    val teachingWeek = calendar.teachingWeek ?: return weekPositionLabel(week, current)
    return when {
        teachingWeek < 1 -> "学期尚未开始"
        teachingWeek > calendar.totalWeeks -> "本学期已结束（共 ${calendar.totalWeeks} 周）"
        week == current -> "第 $teachingWeek 周（本周）"
        else -> "第 $teachingWeek 周"
    }
}

private fun weekPositionLabel(week: PortalWeek, current: PortalWeek): String {
    val offset = ChronoUnit.WEEKS.between(current.monday, week.monday).toInt()
    return when (offset) {
        0 -> "本周"
        -1 -> "上一周"
        1 -> "下一周"
        else -> if (offset < 0) "${-offset} 周前" else "$offset 周后"
    }
}

private val successfulTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(PORTAL_ZONE)
private val sectionRange = Regex("""^\s*(\d+)\s*(?:[-~至—－]\s*(\d+))?\s*节?\s*$""")
private fun PortalCourse.displayCourse(): DisplayCourse? {
    val section = sectionRange.matchEntire(sections)?.groupValues
    val start = section?.get(1)?.toIntOrNull() ?: startTime.toIntOrNull()
        ?: Periods.FULL_TEMPLATE.firstOrNull { it.start == time(startTime) }?.node ?: return null
    val end = if (section != null) section[2].toIntOrNull() ?: start else endTime.toIntOrNull()
        ?: Periods.FULL_TEMPLATE.firstOrNull { it.end == time(endTime) }?.node ?: return null
    if (start !in 1..Periods.MAX_NODES || end !in start..Periods.MAX_NODES) return null
    return DisplayCourse(name, teacher, location, LocalDate.parse(date).dayOfWeek.value, start, end,
        listOf(1), colorIndexOf(name), isCustom = false)
}

private fun time(value: String): String = runCatching { LocalTime.parse(value).toString().take(5) }.getOrDefault(value)

private fun PortalCourse.timeLabel() =
    listOf(startTime, endTime).filter(String::isNotBlank).map(::time).distinct().joinToString("–").ifBlank { sections }
