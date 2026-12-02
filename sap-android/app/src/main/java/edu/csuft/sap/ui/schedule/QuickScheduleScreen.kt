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
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.ResolvedPortalCourse
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.portalNodeRange
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private data class QuickCourseEntry(
    val key: String,
    val resolved: ResolvedPortalCourse,
    val display: DisplayCourse,
    val slotted: Boolean,
)

@Composable
internal fun QuickScheduleScreen(owner: String, vm: QuickScheduleViewModel, modifier: Modifier = Modifier) {
    val current by vm.state.collectAsState()
    val state = current.takeIf { it.owner == owner } ?: QuickScheduleViewModel.UiState()
    var showLogin by remember(owner) { mutableStateOf(false) }
    var detail by remember(owner) { mutableStateOf<List<QuickCourseEntry>>(emptyList()) }
    var editing by remember(owner) { mutableStateOf<QuickCourseEntry?>(null) }
    var showOverridesDialog by remember(owner) { mutableStateOf(false) }
    LaunchedEffect(owner) { vm.open(owner) }

    val week = state.week
    val dates = remember(week) { (0L..6L).map(week.monday::plusDays) }
    val snapshot = state.snapshot
    val resolved = remember(snapshot, state.overrides) { state.resolved }
    val visibleEntries = remember(resolved, week) {
        resolved.visible.mapIndexed { index, item ->
            val stableKey = item.override?.id ?: "base:${item.base.hashCode()}:$index"
            item.toQuickCourseEntry(stableKey, week)
        }
    }
    val placed = remember(visibleEntries) { visibleEntries.filter { it.slotted } }
    val unslotted = remember(visibleEntries) { visibleEntries.filterNot { it.slotted } }
    LaunchedEffect(showOverridesDialog, resolved.modified.isEmpty()) {
        if (showOverridesDialog && resolved.modified.isEmpty()) showOverridesDialog = false
    }
    val settings = remember(placed) {
        ScheduleSettings(showWeekend = true, periodsPerDay = maxOf(10, placed.maxOfOrNull { it.display.endNode } ?: 0))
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
            if (resolved.modified.isNotEmpty()) {
                val editedCount = resolved.visible.count { it.isEdited }
                val hiddenCount = resolved.hidden.size
                val summary = buildList {
                    if (editedCount > 0) add("已编辑 $editedCount 节")
                    if (hiddenCount > 0) add("已隐藏 $hiddenCount 节")
                }.joinToString(" · ")
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "本周门户课程：$summary",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    TextButton(onClick = { showOverridesDialog = true }) { Text("查看/恢复") }
                }
            }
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
            if (snapshot == null || visibleEntries.isEmpty()) {
                val message = when {
                    state.loading || state.owner == null -> "正在获取本周课表…"
                    snapshot == null -> "本周课表尚未同步"
                    resolved.hidden.isNotEmpty() -> "本周门户课程已全部隐藏，可在上方「查看/恢复」还原门户版本"
                    else -> "本周没有课程"
                }
                Text(message, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                if (placed.isNotEmpty()) {
                    ScheduleGrid(
                        days = days, courses = placed.map { it.display }, periodCount = settings.dailyPeriods,
                        showNowLine = false, settings = settings, weekDates = dates,
                        onCourseClick = { item ->
                            detail = placed.filter { entry ->
                                entry.display.day == item.day &&
                                    entry.display.startNode <= item.endNode &&
                                    item.startNode <= entry.display.endNode
                            }
                        },
                        onEmptyClick = { _, _ -> },
                    )
                }
                unslotted.forEach { entry ->
                    val course = entry.resolved.base
                    TextButton(onClick = { detail = listOf(entry) }, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text(listOf(course.date, course.timeLabel(), entry.display.name)
                            .filter(String::isNotBlank).joinToString(" · "))
                    }
                }
            }
        }
    }
    if (detail.isNotEmpty()) {
        fun findDetailEntry(course: DisplayCourse): QuickCourseEntry? =
            course.sourceId?.let { id -> detail.firstOrNull { it.key == id } }
                ?: detail.firstOrNull { it.display == course }

        CourseDetailSheet(
            courses = detail.map { it.display },
            onEdit = { course ->
                findDetailEntry(course)?.let { editing = it }
                detail = emptyList()
            },
            onDismiss = { detail = emptyList() },
            sourceBadge = { course ->
                if (findDetailEntry(course)?.resolved?.isEdited == true) "已编辑" else "门户"
            },
            onHide = { course ->
                findDetailEntry(course)?.let { vm.hideCourse(owner, it.resolved.base) }
                detail = emptyList()
            },
            onRestore = { course ->
                findDetailEntry(course)?.let { vm.restoreCourse(owner, it.resolved.base) }
                detail = emptyList()
            },
            canRestore = { course -> findDetailEntry(course)?.resolved?.isEdited == true },
            restoreLabel = "恢复门户版本",
        )
    }
    editing?.let { target ->
        Dialog(
            onDismissRequest = { editing = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val display = target.display
                val initial = CustomCourse(
                    id = target.key,
                    name = display.name,
                    teacher = display.teacher,
                    location = display.location,
                    day = display.day.coerceIn(1, 7),
                    startNode = display.startNode.coerceAtLeast(1),
                    endNode = display.endNode.coerceAtLeast(display.startNode.coerceAtLeast(1)),
                    weeks = listOf(1),
                    colorIndex = display.colorIndex,
                    customColor = display.customColor,
                )
                EditCourseScreen(
                    initial = initial,
                    prefillDay = initial.day,
                    prefillStartNode = initial.startNode,
                    maxWeeks = 1,
                    visibleWeek = 1,
                    maxNodes = settings.dailyPeriods,
                    settings = settings,
                    showWeekPicker = false,
                    deleteCopy = EditCourseDeleteCopy(
                        buttonLabel = "隐藏门户课程",
                        dialogTitle = "隐藏门户课程？",
                        dialogMessage = "将从当前周隐藏这节门户课程；门户刷新后若仍确认是同一次课将继续隐藏，可随时恢复门户版本。",
                        confirmLabel = "隐藏",
                    ),
                    restoreLabel = "恢复门户版本",
                    onRestore = if (target.resolved.isEdited) {
                        {
                            vm.restoreCourse(owner, target.resolved.base)
                            editing = null
                        }
                    } else null,
                    onSave = { saved ->
                        vm.editCourse(
                            owner,
                            target.resolved.base,
                            PortalCourseEdit(
                                name = saved.name,
                                teacher = saved.teacher,
                                location = saved.location,
                                day = saved.day,
                                startNode = saved.startNode,
                                endNode = saved.endNode,
                                colorIndex = saved.colorIndex,
                                customColor = saved.customColor,
                            ),
                        )
                        editing = null
                    },
                    onDelete = {
                        vm.hideCourse(owner, target.resolved.base)
                        editing = null
                    },
                    onBack = { editing = null },
                )
            }
        }
    }
    if (showOverridesDialog && resolved.modified.isNotEmpty()) {
        val modified = resolved.modified
        AlertDialog(
            onDismissRequest = { showOverridesDialog = false },
            title = { Text("已编辑与隐藏的门户课程") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    modified.forEach { item ->
                        val base = item.base
                        val status = if (item.isHidden) "已隐藏" else "已编辑"
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${base.name}（$status）", style = MaterialTheme.typography.titleSmall)
                            Text(
                                listOf(base.date, base.timeLabel(), base.location, base.teacher)
                                    .filter(String::isNotBlank)
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { vm.restoreCourse(owner, base) }) {
                                Text("恢复门户版本")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showOverridesDialog = false }) { Text("关闭") }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.restoreWeek(owner)
                    showOverridesDialog = false
                }) { Text("全部恢复") }
            },
        )
    }
    if (showLogin) {
        QuickPortalLoginDialog(owner, onDismiss = { showLogin = false }) { session ->
            vm.authenticated(owner, session)
            detail = emptyList()
            editing = null
            showLogin = false
        }
    }
}

private val successfulTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(PORTAL_ZONE)

private fun ResolvedPortalCourse.toQuickCourseEntry(key: String, week: PortalWeek): QuickCourseEntry {
    val edit = override?.edit
    if (edit != null) {
        val dateLabel = runCatching { week.monday.plusDays((edit.day - 1).coerceIn(0, 6).toLong()).toString() }
            .getOrDefault(base.date)
        return QuickCourseEntry(
            key = key,
            resolved = this,
            display = DisplayCourse(
                name = edit.name,
                teacher = edit.teacher,
                location = edit.location,
                day = edit.day,
                startNode = edit.startNode,
                endNode = edit.endNode,
                weeks = listOf(1),
                colorIndex = edit.colorIndex,
                isCustom = false,
                weeksLabel = dateLabel,
                customColor = edit.customColor,
                sourceId = key,
            ),
            slotted = true,
        )
    }
    val day = runCatching { LocalDate.parse(base.date).dayOfWeek.value }.getOrDefault(1)
    val range = base.portalNodeRange()
    val label = if (range != null) base.date else listOf(base.date, base.timeLabel()).filter(String::isNotBlank).joinToString(" · ")
    return QuickCourseEntry(
        key = key,
        resolved = this,
        display = DisplayCourse(
            name = base.name,
            teacher = base.teacher,
            location = base.location,
            day = day,
            startNode = range?.first ?: 0,
            endNode = range?.second ?: 0,
            weeks = listOf(1),
            colorIndex = colorIndexOf(base.name),
            isCustom = false,
            weeksLabel = label,
            sourceId = key,
        ),
        slotted = range != null,
    )
}

private fun time(value: String): String = runCatching { LocalTime.parse(value).toString().take(5) }.getOrDefault(value)

private fun PortalCourse.timeLabel() =
    listOf(startTime, endTime).filter(String::isNotBlank).map(::time).distinct().joinToString("–").ifBlank { sections }
