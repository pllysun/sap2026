package edu.csuft.sap.ui.schedule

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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleWeekCourses
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.displayPeriodCount
import edu.csuft.sap.data.schedule.withDisplaySettings
import edu.csuft.sap.di.Graph
import edu.csuft.sap.ui.icons.AppIcons
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private data class QuickEditTarget(
    val initial: CustomCourse?,
    val day: Int? = null,
    val startNode: Int? = null,
)

@Composable
internal fun QuickScheduleScreen(owner: String, vm: QuickScheduleViewModel, modifier: Modifier = Modifier) {
    val current by vm.state.collectAsState()
    val state = current.takeIf { it.owner == owner } ?: QuickScheduleViewModel.UiState()
    var showLogin by remember(owner) { mutableStateOf(false) }
    var detail by remember(owner, state.identity) { mutableStateOf<List<DisplayCourse>?>(null) }
    var unslottedDetail by remember(owner, state.identity) { mutableStateOf<List<PortalCourse>>(emptyList()) }
    var editTarget by remember(owner, state.identity) { mutableStateOf<QuickEditTarget?>(null) }
    LaunchedEffect(owner) { vm.open(owner) }

    val week = state.week
    val dates = remember(week) { (0L..6L).map(week.monday::plusDays) }
    val snapshot = state.snapshot
    val scheduleRoot by Graph.scheduleStore.root.collectAsState()
    val baseSettings = remember(scheduleRoot.displaySettings) {
        val shared = scheduleRoot.displaySettings
        val base = ScheduleSettings(showWeekend = true)
        (if (shared != null) base.withDisplaySettings(shared) else base).copy(showWeekend = true)
    }
    val currentWeek = remember { PortalWeek.containing(Instant.now()) }
    val weekDisplay = remember(week, snapshot, state.customCourses, state.semesterStartDate, baseSettings, currentWeek) {
        QuickScheduleWeekCourses.build(
            week = week,
            portalCourses = snapshot?.courses.orEmpty(),
            customCourses = state.customCourses,
            semesterStartDate = state.semesterStartDate,
            totalWeeks = baseSettings.totalWeeks,
            showNonWeek = baseSettings.showNonWeek,
            anchorWeek = currentWeek,
        )
    }
    val placed = weekDisplay.placed
    val unslotted = weekDisplay.unslottedPortal
    val periodCount = remember(baseSettings.dailyPeriods, placed) { baseSettings.displayPeriodCount(placed) }
    val settings = remember(baseSettings, periodCount) { baseSettings.copy(periodsPerDay = periodCount) }
    val days = remember { (1..7).toList() }
    val weekLabel = weekDisplay.teachingWeek?.let { "第 $it 周 · " }.orEmpty()

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("快速课表", style = MaterialTheme.typography.headlineSmall)
                    if (state.identity != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { vm.shiftWeek(owner, -1) }) { Text("上一周") }
                            if (week != currentWeek) {
                                TextButton(onClick = { vm.selectWeek(owner, currentWeek) }) { Text("本周") }
                            }
                            TextButton(onClick = { vm.shiftWeek(owner, 1) }) { Text("下一周") }
                        }
                    }
                }
                Text(
                    "$weekLabel${week.monday} 至 ${week.sunday}（北京时间）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("来源：学校校园门户", style = MaterialTheme.typography.bodySmall)
                val updated = snapshot?.let { successfulTime.format(Instant.ofEpochMilli(it.updatedAtMillis)) }
                Text("本显示周最近成功更新：${updated ?: "尚未同步"}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "课表来自学校校园门户。如有出入，请到学校教务系统核实课程安排。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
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
                val statusMessage = when {
                    state.loading || state.owner == null -> if (snapshot == null && placed.isEmpty()) "正在获取本周课表…" else null
                    snapshot == null -> if (placed.isEmpty()) "本周课表尚未同步" else "门户本周尚未同步，当前仅显示自建课程"
                    snapshot.courses.isEmpty() -> if (placed.isEmpty()) "本周没有课程" else "门户本周无课程，当前显示自建课程"
                    else -> null
                }
                statusMessage?.let {
                    Text(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
                if (state.identity != null) {
                    ScheduleGrid(
                        days = days,
                        courses = placed,
                        periodCount = settings.dailyPeriods,
                        showNowLine = false,
                        settings = settings,
                        weekDates = dates,
                        onCourseClick = { item ->
                            detail = QuickScheduleWeekCourses.slotCourses(
                                display = weekDisplay,
                                customCourses = state.customCourses,
                                clicked = item,
                                showOtherWeekInDetail = settings.showOtherWeekInDetail,
                                anchorWeekUsed = true,
                            )
                        },
                        onEmptyClick = { day, node ->
                            editTarget = QuickEditTarget(initial = null, day = day, startNode = node)
                        },
                    )
                    unslotted.forEach { course ->
                        TextButton(
                            onClick = { unslottedDetail = listOf(course) },
                            modifier = Modifier.padding(horizontal = 10.dp),
                        ) {
                            Text(
                                listOf(course.date, QuickScheduleWeekCourses.portalTimeLabel(course), course.name)
                                    .filter(String::isNotBlank)
                                    .joinToString(" · "),
                            )
                        }
                    }
                    Spacer(Modifier.height(80.dp))
                }
            }
        }

        if (state.identity != null) {
            FloatingActionButton(
                onClick = { editTarget = QuickEditTarget(initial = null) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Icon(AppIcons.Add, "添加课程") }
        }
    }

    detail?.let { list ->
        CourseDetailSheet(
            courses = list,
            sourceBadge = "门户",
            canEdit = { it.isCustom },
            onEdit = { course ->
                val custom = course.customId?.let { id -> state.customCourses.firstOrNull { it.id == id } }
                if (custom != null) {
                    editTarget = QuickEditTarget(initial = custom)
                    detail = null
                }
            },
            onAdd = {
                val first = list.firstOrNull()
                editTarget = QuickEditTarget(initial = null, day = first?.day, startNode = first?.startNode)
                detail = null
            },
            onDismiss = { detail = null },
        )
    }

    editTarget?.let { target ->
        Dialog(
            onDismissRequest = { editTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                EditCourseScreen(
                    initial = target.initial,
                    prefillDay = target.day,
                    prefillStartNode = target.startNode,
                    maxWeeks = settings.totalWeeks,
                    visibleWeek = weekDisplay.editorWeek,
                    maxNodes = settings.dailyPeriods,
                    settings = settings,
                    onSave = { course ->
                        vm.upsertCustomCourse(owner, course)
                        editTarget = null
                    },
                    onDelete = { courseId ->
                        vm.deleteCustomCourse(owner, courseId)
                        editTarget = null
                    },
                    onBack = { editTarget = null },
                )
            }
        }
    }

    if (unslottedDetail.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { unslottedDetail = emptyList() },
            title = { Text("课程详情") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    unslottedDetail.forEach { course ->
                        Text(
                            listOf(
                                course.name,
                                course.date,
                                QuickScheduleWeekCourses.portalTimeLabel(course),
                                course.location,
                                course.teacher,
                            ).filter(String::isNotBlank).joinToString("\n"),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { unslottedDetail = emptyList() }) { Text("关闭") } },
        )
    }

    if (showLogin) {
        QuickPortalLoginDialog(owner, onDismiss = { showLogin = false }) { session ->
            vm.authenticated(owner, session)
            detail = null
            unslottedDetail = emptyList()
            editTarget = null
            showLogin = false
        }
    }
}

private val successfulTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(PORTAL_ZONE)
