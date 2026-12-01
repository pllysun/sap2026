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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalIdentity
import edu.csuft.sap.data.schedule.displayPeriodCount
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
internal fun QuickScheduleScreen(owner: String, vm: QuickScheduleViewModel, modifier: Modifier = Modifier) {
    val current by vm.state.collectAsState()
    val state = current.takeIf { it.owner == owner } ?: QuickScheduleViewModel.UiState()
    LaunchedEffect(owner) { vm.open(owner) }
    key(owner, state.selectedIdentity) {
        QuickScheduleContent(owner, state, vm, modifier)
    }
}

@Composable
private fun QuickScheduleContent(
    owner: String,
    state: QuickScheduleViewModel.UiState,
    vm: QuickScheduleViewModel,
    modifier: Modifier,
) {
    var showStudents by remember { mutableStateOf(false) }
    var removingStudent by remember { mutableStateOf<PortalIdentity?>(null) }
    var removalFailed by remember { mutableStateOf(false) }
    var showLogin by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<List<PortalCourse>>(emptyList()) }

    val identity = state.selectedIdentity
    val student = state.identities.firstOrNull { it.id == identity }
    val week = state.week
    val dates = remember(week) { (0L..6L).map(week.monday::plusDays) }
    val snapshot = state.snapshot
    val courses = remember(snapshot) { snapshot?.courses.orEmpty() }
    val placed = remember(courses) {
        courses.mapNotNull { course -> course.displayCourse()?.let { it to course } }
    }
    val displayed = remember(placed) { placed.map { it.first } }
    val settings = state.settings
    val days = remember(settings.showWeekend) { (1..if (settings.showWeekend) 7 else 5).toList() }
    val visibleCourses = remember(courses, days) {
        courses.filter { LocalDate.parse(it.date).dayOfWeek.value in days }
    }
    val unslotted = remember(visibleCourses, placed) { visibleCourses - placed.map { it.second }.toSet() }
    if (showAppearance && identity != null) {
        BackHandler { showAppearance = false }
        SchedulePersonalizationScreen(
            settings = settings,
            courses = displayed,
            selectedWeek = 1,
            onSave = { vm.saveSettings(owner, identity, it) },
            onBack = { showAppearance = false },
            fixedWeekStart = week.monday,
        )
        return
    }
    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("快速课表", style = MaterialTheme.typography.headlineSmall)
            if (student != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { showStudents = true }, modifier = Modifier.weight(1f, fill = false)) {
                        Text("学生账号 · ${student.label}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { showAppearance = true }) { Text("个性化") }
                }
            }
            Text("本周 · ${week.monday} 至 ${week.sunday}（北京时间）", style = MaterialTheme.typography.bodyMedium)
            Text("来源：学校校园门户", style = MaterialTheme.typography.bodySmall)
            val updated = snapshot?.let { successfulTime.format(Instant.ofEpochMilli(it.updatedAtMillis)) }
            Text("本周最近成功更新：${updated ?: "尚未同步"}", style = MaterialTheme.typography.bodySmall)
            Text("如有出入，请到学校教务系统核实课程安排。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (state.needsLogin) {
                if (student != null && state.error == null) {
                    Text("请重新登录学校门户以更新课表。", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = { showLogin = true }) {
                    Text(if (student == null) "登录学校门户" else "重新登录学校门户")
                }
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
                    if (placed.any { (course, _) -> course.day in days }) {
                        ScheduleGrid(
                            days = days, courses = displayed, periodCount = settings.displayPeriodCount(displayed),
                            showNowLine = false, settings = settings, weekDates = dates,
                            onCourseClick = { item ->
                                detail = placed.filter { (course, _) ->
                                    course.day == item.day &&
                                        course.startNode <= item.endNode && item.startNode <= course.endNode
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
    }
    if (showStudents) {
        AlertDialog(
            onDismissRequest = { showStudents = false },
            title = { Text("切换学生账号") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    state.identities.forEach { option ->
                        val selected = option.id == identity
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).selectable(selected, role = Role.RadioButton) {
                                    vm.selectIdentity(owner, option.id)
                                    showStudents = false
                                }.padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = selected, onClick = null)
                                Text(option.label)
                            }
                            TextButton(onClick = {
                                showStudents = false
                                removalFailed = false
                                removingStudent = option
                            }) { Text("移除") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showStudents = false
                    showLogin = true
                }) { Text("添加学生账号") }
            },
            dismissButton = { TextButton(onClick = { showStudents = false }) { Text("取消") } },
        )
    }
    removingStudent?.let { option ->
        AlertDialog(
            onDismissRequest = { removingStudent = null },
            title = { Text("移除学生账号") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("移除「${option.label}」会退出该学生账号，并删除其在这台设备上的快速课表缓存和个性化设置。")
                    if (removalFailed) Text("移除失败，请重试。", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (runCatching { vm.removeIdentity(owner, option.id) }.getOrDefault(false)) {
                        removingStudent = null
                    } else {
                        removalFailed = true
                    }
                }) { Text("确认移除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removingStudent = null }) { Text("取消") } },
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
        val attempt = remember(owner) { vm.beginLogin(owner) }
        QuickPortalLoginDialog(owner, onDismiss = { showLogin = false }) { session ->
            vm.authenticated(attempt, session)
            detail = emptyList()
            showLogin = false
        }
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
