package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalRequestException
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.di.Graph
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun QuickPasswordLoginDialog(owner: String, onDismiss: () -> Unit, onAuthenticated: (PortalSession) -> Unit) {
    val scope = rememberCoroutineScope()
    var username by remember(owner) { mutableStateOf("") }
    var password by remember(owner) { mutableStateOf("") }
    var login by remember(owner) { mutableStateOf<Job?>(null) }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    val cancel = {
        login?.cancel()
        password = ""
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("登录学校校园门户") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("手机直接向学校认证。学校密码仅用于本次登录。")
                OutlinedTextField(
                    value = username, onValueChange = { username = it },
                    label = { Text("学校账号") }, singleLine = true, enabled = login == null,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it },
                    label = { Text("学校密码") }, singleLine = true, enabled = login == null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (login != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        dismissButton = { TextButton(onClick = cancel) { Text("取消") } },
        confirmButton = {
            TextButton(
                enabled = username.isNotBlank() && password.isNotEmpty() && login == null,
                onClick = {
                    val schoolAccount = username.trim()
                    val schoolPassword = password
                    password = ""
                    error = null
                    login = scope.launch {
                        try {
                            val session = withContext(Dispatchers.IO) {
                                Graph.quickScheduleClient.login(schoolAccount, schoolPassword)
                            }
                            if (CurrentAccount.key == owner) onAuthenticated(session)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = (e as? PortalRequestException)?.userMessage ?: "学校登录失败，请稍后重试"
                        } finally {
                            login = null
                        }
                    }
                },
            ) { Text("登录") }
        },
    )
}

@Composable
internal fun QuickScheduleScreen(owner: String, vm: QuickScheduleViewModel, modifier: Modifier = Modifier) {
    val current by vm.state.collectAsState()
    val state = current.takeIf { it.owner == owner } ?: QuickScheduleViewModel.UiState()
    var showLogin by remember(owner) { mutableStateOf(false) }
    var detail by remember(owner) { mutableStateOf<PortalCourse?>(null) }
    LaunchedEffect(owner) { vm.open(owner) }

    val week = state.week
    val dates = remember(week) { (0L..6L).map(week.monday::plusDays) }
    val snapshot = state.snapshot
    val courses = remember(snapshot) { snapshot?.courses.orEmpty() }
    val placed = remember(courses) {
        courses.mapIndexedNotNull { index, course ->
            course.displayCourse()?.copy(sourceId = index.toString())?.let { it to course }
        }
    }
    val unslotted = remember(courses, placed) { courses - placed.map { it.second }.toSet() }
    val settings = remember(placed) {
        ScheduleSettings(showWeekend = true, periodsPerDay = maxOf(10, placed.maxOfOrNull { it.first.endNode } ?: 0))
    }
    val days = remember { (1..7).toList() }
    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("快速课表", style = MaterialTheme.typography.headlineSmall)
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
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (snapshot == null || courses.isEmpty()) {
                val message = when {
                    state.loading || state.owner == null -> "正在获取本周课表…"
                    snapshot == null -> "本周课表尚未同步"
                    else -> "本周没有课程"
                }
                Text(message, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                if (placed.isNotEmpty()) {
                    ScheduleGrid(
                        days = days, courses = placed.map { it.first }, periodCount = settings.dailyPeriods,
                        showNowLine = false, settings = settings, weekDates = dates,
                        onCourseClick = { item -> detail = item.sourceId?.toIntOrNull()?.let(courses::getOrNull) },
                        onEmptyClick = { _, _ -> },
                    )
                }
                unslotted.forEach { course ->
                    TextButton(onClick = { detail = course }, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(listOf(course.date, course.timeLabel(), course.name).filter(String::isNotBlank).joinToString(" · "))
                    }
                }
            }
        }
    }
    detail?.let { course ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(course.name) },
            text = { Text(listOf(course.date, course.timeLabel(), course.location, course.teacher)
                .filter(String::isNotBlank).joinToString("\n")) },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("关闭") } },
        )
    }
    if (showLogin) {
        QuickPasswordLoginDialog(owner, onDismiss = { showLogin = false }) { session ->
            vm.authenticated(owner, session)
            detail = null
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
