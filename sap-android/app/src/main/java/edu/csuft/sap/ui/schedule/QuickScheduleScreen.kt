package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.share.ScheduleShareContent
import edu.csuft.sap.share.ScheduleShareRenderer
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
internal fun QuickScheduleScreen(owner: String, vm: QuickScheduleViewModel, modifier: Modifier = Modifier) {
    val current by vm.state.collectAsState()
    val currentWeek = PortalWeek.containing(Instant.now())
    val state = current.takeIf { it.owner == owner } ?: QuickScheduleWeeks.State(week = currentWeek)
    var showLogin by remember(owner) { mutableStateOf(false) }
    var detail by remember(owner) { mutableStateOf<List<PortalCourse>>(emptyList()) }
    LaunchedEffect(owner) { vm.open(owner) }

    val shareCtx = LocalContext.current
    val week = state.week
    val snapshot = state.snapshot
    val display = remember(week, snapshot) { quickWeekDisplay(week, snapshot) }
    val shareContent = remember(week, snapshot) { quickScheduleShareContent(state) }
    val dates = display.dates
    val courses = display.courses
    val placed = display.placed
    val unslotted = display.unslotted
    val settings = display.settings
    val days = display.days
    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { shareContent?.let { ScheduleShareRenderer.renderAndShare(shareCtx, it) } },
                    enabled = shareContent != null,
                ) {
                    Icon(AppIcons.Share, "分享课表", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("快速课表", style = MaterialTheme.typography.headlineSmall)
            }
            WeekNavigation(
                title = weekPositionLabel(week, currentWeek),
                dateRange = "${week.monday} 至 ${week.sunday}",
                showCurrent = week != currentWeek,
                onPrevious = { vm.show(owner, week.previous()) },
                onNext = { vm.show(owner, week.next()) },
                onCurrent = { vm.show(owner, currentWeek) },
            )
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
                        Text(course.summaryLabel())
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
    showCurrent: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onCurrent: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onPrevious) { Text("上一周") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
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

private fun weekPositionLabel(week: PortalWeek, current: PortalWeek): String {
    val offset = ChronoUnit.WEEKS.between(current.monday, week.monday).toInt()
    return when (offset) {
        0 -> "本周"
        -1 -> "上一周"
        1 -> "下一周"
        else -> if (offset < 0) "${-offset} 周前" else "$offset 周后"
    }
}

private data class QuickWeekDisplay(
    val dates: List<LocalDate>,
    val days: List<Int>,
    val courses: List<PortalCourse>,
    val placed: List<Pair<DisplayCourse, PortalCourse>>,
    val unslotted: List<PortalCourse>,
    val settings: ScheduleSettings,
)

private fun quickWeekDisplay(week: PortalWeek, snapshot: edu.csuft.sap.data.schedule.PortalWeekSnapshot?): QuickWeekDisplay {
    val courses = snapshot?.courses.orEmpty()
    val placed = courses.mapNotNull { course -> course.displayCourse()?.let { it to course } }
    val unslotted = courses - placed.map { it.second }.toSet()
    val periodCount = maxOf(10, placed.maxOfOrNull { it.first.endNode } ?: 0)
    return QuickWeekDisplay(
        dates = (0L..6L).map(week.monday::plusDays),
        days = (1..7).toList(),
        courses = courses,
        placed = placed,
        unslotted = unslotted,
        settings = ScheduleSettings(showWeekend = true, periodsPerDay = periodCount),
    )
}

internal fun quickScheduleShareContent(state: QuickScheduleWeeks.State): ScheduleShareContent? {
    val snapshot = state.snapshot ?: return null
    val week = state.week
    val display = quickWeekDisplay(week, snapshot)
    return ScheduleShareContent(
        title = "快速课表",
        subtitle = "${week.monday} 至 ${week.sunday}",
        fileKey = week.monday.toString(),
        days = display.days,
        weekDates = display.dates,
        periodCount = display.settings.dailyPeriods,
        courses = display.placed.map { it.first },
        settings = display.settings,
        notes = display.unslotted.map { it.summaryLabel() },
    )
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

private fun PortalCourse.summaryLabel() =
    listOf(date, timeLabel(), name).filter(String::isNotBlank).joinToString(" · ")
