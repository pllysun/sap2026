package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickCalendarDisplay
import edu.csuft.sap.data.schedule.QuickScheduleCalendar
import edu.csuft.sap.data.schedule.QuickScheduleWeekCourses
import edu.csuft.sap.data.schedule.QuickScheduleWeekDisplay
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.ResolvedPortalCourse
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.courseTime
import edu.csuft.sap.data.schedule.dateIn
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import edu.csuft.sap.data.schedule.displayPeriodCount
import edu.csuft.sap.data.schedule.resolveTiming
import edu.csuft.sap.data.schedule.withDisplaySettings
import edu.csuft.sap.di.Graph
import edu.csuft.sap.share.ScheduleShareContent
import edu.csuft.sap.share.ScheduleShareRenderer
import edu.csuft.sap.ui.common.OptionSheet
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal data class QuickCourseEntry(
    val key: String,
    val resolved: ResolvedPortalCourse,
    val display: DisplayCourse,
    val slotted: Boolean,
)

private data class QuickEditTarget(
    val initial: CustomCourse?,
    val day: Int? = null,
    val startNode: Int? = null,
)

@Composable
internal fun QuickScheduleScreen(owner: String, vm: QuickScheduleViewModel, modifier: Modifier = Modifier) {
    val current by vm.state.collectAsState()
    val state = current.takeIf { it.owner == owner } ?: LocalDate.now(PORTAL_ZONE).let { today ->
        QuickScheduleWeeks.State(week = PortalWeek.onDate(today), today = today)
    }
    val currentWeek = PortalWeek.onDate(state.today)
    var showLogin by remember(owner) { mutableStateOf(false) }
    var showSettings by remember(owner) { mutableStateOf(false) }
    var showWeekPicker by remember(owner) { mutableStateOf(false) }
    var detail by remember(owner, state.identity, state.week) { mutableStateOf<List<DisplayCourse>>(emptyList()) }
    var editingPortal by remember(owner, state.identity, state.week) { mutableStateOf<QuickCourseEntry?>(null) }
    var editingCustom by remember(owner, state.identity) { mutableStateOf<QuickEditTarget?>(null) }
    var showOverridesDialog by remember(owner, state.identity) { mutableStateOf(false) }
    var activeCopyId by remember(owner, state.identity) { mutableStateOf<String?>(null) }

    val scheduleRoot by Graph.scheduleStore.root.collectAsState()
    val identity = state.identity
    val activeCopy = state.copies.firstOrNull { it.id == activeCopyId }
    if (activeCopy != null && identity != null) {
        QuickScheduleCopyScreen(
            copy = activeCopy,
            initialWeek = state.week,
            sharedSettings = scheduleRoot.displaySettings,
            onUpdate = { monday, id, course ->
                vm.updateCopyCourse(owner, identity, activeCopy.id, monday, id, course)
            },
            onBack = { activeCopyId = null },
            modifier = modifier,
        )
        return
    }

    val week = state.week
    val calendar = state.calendar
    val snapshot = state.snapshot
    val resolved = remember(snapshot, state.overrides) { state.resolved }
    val legacySettings = scheduleRoot.displaySettings?.let(defaultQuickScheduleSettings::withDisplaySettings)
        ?.copy(showWeekend = true)
    val baseSettings = state.settings ?: legacySettings ?: defaultQuickScheduleSettings
    val fallbackPeriods = Periods.current
    val presentation = remember(state, baseSettings, fallbackPeriods) {
        quickWeekPresentation(state, baseSettings, fallbackPeriods)
    }
    val periods = presentation.periods
    val dates = presentation.dates
    val portalByKey = remember(presentation.portalEntries) { presentation.portalEntries.associateBy { it.key } }
    val placedPortal = presentation.placedPortal
    val unslottedPortal = presentation.unslottedPortal
    val placed = presentation.placed
    val customWeekDisplay = presentation.customWeekDisplay
    val settings = presentation.settings
    val periodCount = settings.dailyPeriods
    val days = settings.displayDays()
    val shareContext = LocalContext.current
    LaunchedEffect(showOverridesDialog, resolved.modified.isEmpty()) {
        if (showOverridesDialog && resolved.modified.isEmpty()) showOverridesDialog = false
    }
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            QuickScheduleTopBar(
                title = weekHeaderTitle(week, currentWeek, calendar),
                dateRange = "${week.monday} 至 ${week.sunday}",
                canPickWeek = calendar.hasCalendar,
                canShare = snapshot != null,
                onShare = {
                    quickScheduleShareContent(state, presentation)?.let {
                        ScheduleShareRenderer.renderAndShare(shareContext, it)
                    }
                },
                onPickWeek = { showWeekPicker = true },
                onPrevious = { vm.show(owner, week.previous()) },
                onNext = { vm.show(owner, week.next()) },
                onSettings = { showSettings = true },
            )
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val updated = snapshot?.let { quickUpdatedTime.format(Instant.ofEpochMilli(it.updatedAtMillis)) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("来源：学校校园门户，周次按北京时间", style = MaterialTheme.typography.bodySmall)
                        Text("最近成功更新：${updated ?: "尚未同步"}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (week != currentWeek) {
                        TextButton(onClick = { vm.goToCurrentWeek(owner) }) { Text("回到本周") }
                    }
                    if (!state.needsLogin && state.owner == owner) {
                        IconButton(onClick = { vm.refreshDisplayedWeek(owner) }) {
                            Icon(AppIcons.Refresh, "刷新当前周", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (!calendar.hasCalendar) {
                    Text(
                        "未设置开学日期，按实际日期显示",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.offline) {
                    Text("当前离线，只能查看已缓存周", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "课表来自学校校园门户。如有出入，请到学校教务系统核实课程安排。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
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
                    OutlinedButton(onClick = { showLogin = true }) {
                        Text(if (state.hasIdentity) "重新登录学校门户" else "登录学校门户")
                    }
                }
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            ScheduleWeekHeader(days, dates, settings, today = state.today)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                val statusMessage = when {
                    state.loading || state.owner == null -> if (snapshot == null && placed.isEmpty()) "正在获取该周课表…" else null
                    snapshot == null && state.offline -> if (placed.isEmpty()) "该周课表尚未同步（当前离线）" else "门户该周尚未同步（当前离线），当前仅显示自建课程"
                    snapshot == null -> if (placed.isEmpty()) "该周课表尚未同步" else "门户该周尚未同步，当前仅显示自建课程"
                    resolved.visible.isEmpty() && resolved.hidden.isNotEmpty() ->
                        if (placed.isEmpty()) "本周门户课程已全部隐藏，可在上方「查看/恢复」还原门户版本" else null
                    resolved.visible.isEmpty() -> if (placed.isEmpty()) "该周没有课程" else "门户该周无课程，当前显示自建课程"
                    else -> null
                }
                statusMessage?.let {
                    Text(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
                if (state.hasIdentity) {
                    ScheduleGrid(
                        days = days,
                        courses = placed,
                        periodCount = settings.dailyPeriods,
                        showNowLine = settings.showNowLine,
                        settings = settings,
                        weekDates = dates,
                        periods = periods,
                        onCourseClick = { item ->
                            val portalMatches = placedPortal.filter { entry ->
                                entry.display.day == item.day &&
                                    entry.display.startNode <= item.endNode &&
                                    item.startNode <= entry.display.endNode
                            }.map { it.display }
                            val customMatches = QuickScheduleWeekCourses.slotCourses(
                                display = customWeekDisplay,
                                customCourses = state.customCourses,
                                clicked = item,
                                showOtherWeekInDetail = settings.showOtherWeekInDetail,
                                anchorWeekUsed = true,
                            ).filter { it.isCustom }
                            detail = (portalMatches + customMatches)
                                .sortedWith(compareByDescending<DisplayCourse> { it.isThisWeek }.thenBy { it.startNode })
                        },
                        onEmptyClick = { day, node ->
                            editingCustom = QuickEditTarget(initial = null, day = day, startNode = node)
                        },
                    )
                    unslottedPortal.filter { it.display.day in days }.forEach { entry ->
                        val course = entry.resolved.base
                        TextButton(onClick = { detail = listOf(entry.display) }, modifier = Modifier.padding(horizontal = 10.dp)) {
                            Text(
                                listOf(course.date, entry.display.effectiveTiming(periods).label(), entry.display.name)
                                    .filter(String::isNotBlank)
                                    .joinToString(" · "),
                            )
                        }
                    }
                    Spacer(Modifier.height(80.dp))
                }
            }
        }
        if (state.hasIdentity) {
            FloatingActionButton(
                onClick = { editingCustom = QuickEditTarget(initial = null) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Icon(AppIcons.Add, "添加课程") }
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
    if (detail.isNotEmpty()) {
        fun findPortalEntry(course: DisplayCourse): QuickCourseEntry? =
            course.sourceId?.let(portalByKey::get)

        CourseDetailSheet(
            courses = detail.map { it.copy(timing = it.effectiveTiming(periods)) },
            onEdit = { course ->
                if (course.isCustom) {
                    val custom = course.customId?.let { id -> state.customCourses.firstOrNull { it.id == id } }
                    if (custom != null) editingCustom = QuickEditTarget(initial = custom)
                } else {
                    findPortalEntry(course)?.let { editingPortal = it }
                }
                detail = emptyList()
            },
            onAdd = {
                val first = detail.firstOrNull()
                editingCustom = QuickEditTarget(initial = null, day = first?.day, startNode = first?.startNode)
                detail = emptyList()
            },
            onDismiss = { detail = emptyList() },
            sourceBadge = { course ->
                when {
                    course.isCustom -> null
                    findPortalEntry(course)?.resolved?.isEdited == true -> "已编辑"
                    else -> "门户"
                }
            },
            onHide = { course ->
                findPortalEntry(course)?.let { vm.hideCourse(owner, it.resolved.base) }
                detail = emptyList()
            },
            canHide = { course -> !course.isCustom && findPortalEntry(course) != null },
            onRestore = { course ->
                findPortalEntry(course)?.let { vm.restoreCourse(owner, it.resolved.base) }
                detail = emptyList()
            },
            canRestore = { course -> !course.isCustom && findPortalEntry(course)?.resolved?.isEdited == true },
            restoreLabel = "恢复门户版本",
        )
    }
    editingPortal?.let { target ->
        Dialog(
            onDismissRequest = { editingPortal = null },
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
                            editingPortal = null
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
                        editingPortal = null
                    },
                    onDelete = {
                        vm.hideCourse(owner, target.resolved.base)
                        editingPortal = null
                    },
                    onBack = { editingPortal = null },
                )
            }
        }
    }
    editingCustom?.let { target ->
        Dialog(
            onDismissRequest = { editingCustom = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                EditCourseScreen(
                    initial = target.initial,
                    prefillDay = target.day,
                    prefillStartNode = target.startNode,
                    maxWeeks = settings.totalWeeks,
                    visibleWeek = customWeekDisplay.editorWeek,
                    maxNodes = settings.dailyPeriods,
                    settings = settings,
                    onSave = { course ->
                        vm.upsertCustomCourse(owner, course)
                        editingCustom = null
                    },
                    onDelete = { courseId ->
                        vm.deleteCustomCourse(owner, courseId)
                        editingCustom = null
                    },
                    onBack = { editingCustom = null },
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
                                listOf(base.date, base.resolveTiming(periods).time.label().ifBlank { base.sections }, base.location, base.teacher)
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
    if (showSettings) {
        QuickScheduleSettingsDialog(
            owner = owner,
            state = state,
            presentation = presentation,
            vm = vm,
            onAddStudent = { showLogin = true },
            onOpenCopy = { id ->
                showSettings = false
                activeCopyId = id
            },
            onBack = { showSettings = false },
        )
    }
    if (showLogin) {
        val attempt = remember(owner) { vm.beginLogin(owner) }
        QuickPortalLoginDialog(owner, onDismiss = { showLogin = false }) { session ->
            vm.authenticated(attempt, session)
            detail = emptyList()
            editingPortal = null
            editingCustom = null
            showLogin = false
        }
    }

}

@Composable
private fun QuickScheduleTopBar(
    title: String,
    dateRange: String,
    canPickWeek: Boolean,
    canShare: Boolean,
    onShare: () -> Unit,
    onPickWeek: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSettings: () -> Unit,
) {
    val iconColor = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onShare, enabled = canShare) {
            Icon(AppIcons.Share, "分享课表")
        }
        IconButton(onClick = onPrevious) {
            Icon(AppIcons.ChevronRight, "上一周", Modifier.rotate(180f), tint = iconColor)
        }
        Column(
            Modifier.weight(1f).clickable(enabled = canPickWeek, onClick = onPickWeek),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                if (canPickWeek) Icon(AppIcons.DropDown, "选择周", tint = iconColor)
            }
            Text(dateRange, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
        IconButton(onClick = onNext) {
            Icon(AppIcons.ChevronRight, "下一周", tint = iconColor)
        }
        IconButton(onClick = onSettings) {
            Icon(AppIcons.Settings, "课表设置", tint = iconColor)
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

internal data class QuickWeekPresentation(
    val periods: List<Period>,
    val dates: List<LocalDate>,
    val customWeekDisplay: QuickScheduleWeekDisplay,
    val portalEntries: List<QuickCourseEntry>,
    val settings: ScheduleSettings,
) {
    val placedPortal = portalEntries.filter { it.slotted }
    val unslottedPortal = portalEntries.filterNot { it.slotted }
    val placed = placedPortal.map { it.display } + customWeekDisplay.placed
}

internal fun quickWeekPresentation(
    state: QuickScheduleWeeks.State,
    baseSettings: ScheduleSettings = state.settings ?: defaultQuickScheduleSettings,
    fallbackPeriods: List<Period> = Periods.current,
): QuickWeekPresentation {
    val week = state.week
    val periods = state.periodTimes ?: fallbackPeriods
    val portal = state.resolved.visible.mapIndexed { index, item ->
        val key = item.override?.id ?: "base:${item.base.hashCode()}:$index"
        item.toQuickCourseEntry(key, week, periods)
    }
    val custom = QuickScheduleWeekCourses.build(
        week = week,
        portalCourses = emptyList(),
        customCourses = state.customCourses,
        semesterStartDate = state.semesterStartDate,
        totalWeeks = state.calendar.totalWeeks,
        showNonWeek = baseSettings.showNonWeek,
        anchorWeek = PortalWeek.onDate(state.today),
    )
    val periodCount = baseSettings.displayPeriodCount(portal.filter { it.slotted }.map { it.display } + custom.placed)
    return QuickWeekPresentation(
        periods, (0L..6L).map(week.monday::plusDays), custom, portal,
        baseSettings.copy(periodsPerDay = periodCount, totalWeeks = state.calendar.totalWeeks),
    )
}

internal fun quickScheduleShareContent(
    state: QuickScheduleWeeks.State,
    display: QuickWeekPresentation = quickWeekPresentation(state),
): ScheduleShareContent? {
    if (state.snapshot == null) return null
    val week = state.week
    val days = display.settings.displayDays()
    return ScheduleShareContent(
        title = "快速课表",
        subtitle = "${week.monday} 至 ${week.sunday}",
        fileKey = week.monday.toString(),
        days = days,
        weekDates = display.dates,
        periodCount = display.settings.dailyPeriods,
        courses = display.placed.filter { it.day in days },
        settings = display.settings,
        periods = display.periods,
        notes = display.unslottedPortal.filter { it.display.day in days }.map { entry ->
            val item = entry.display
            listOfNotNull(item.weeksLabel, item.effectiveTiming(display.periods).label(), item.name)
                .filter(String::isNotBlank).joinToString(" · ")
        },
    )
}

internal val quickUpdatedTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(PORTAL_ZONE)

private fun ResolvedPortalCourse.toQuickCourseEntry(
    key: String,
    week: PortalWeek,
    periods: List<Period>,
): QuickCourseEntry {
    val edit = override?.edit
    if (edit != null) {
        val dateLabel = dateIn(week)?.toString() ?: base.date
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
                timing = courseTime(periods),
            ),
            slotted = true,
        )
    }
    val day = dateIn(week)?.dayOfWeek?.value ?: 1
    val timing = base.resolveTiming(periods)
    val range = timing.nodes
    return QuickCourseEntry(
        key = key,
        resolved = this,
        display = DisplayCourse(
            name = base.name,
            teacher = base.teacher,
            location = base.location,
            day = day,
            startNode = range?.first ?: 0,
            endNode = range?.last ?: 0,
            weeks = listOf(1),
            colorIndex = colorIndexOf(base.name),
            isCustom = false,
            weeksLabel = base.date,
            sourceId = key,
            timing = timing.time,
        ),
        slotted = range != null,
    )
}
