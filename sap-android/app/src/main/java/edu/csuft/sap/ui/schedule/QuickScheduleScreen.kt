package edu.csuft.sap.ui.schedule

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import edu.csuft.sap.data.remote.dto.TermDto
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalIdentity
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickCalendarDisplay
import edu.csuft.sap.data.schedule.QuickScheduleCalendar
import edu.csuft.sap.data.schedule.QuickScheduleCopy
import edu.csuft.sap.data.schedule.QuickScheduleWeekCourses
import edu.csuft.sap.data.schedule.QuickScheduleWeekDisplay
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.QuickTermSettings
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
import edu.csuft.sap.ui.common.TermSelector
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickScheduleScreen(owner: String, vm: QuickScheduleViewModel, modifier: Modifier = Modifier) {
    val current by vm.state.collectAsState()
    val state = current.takeIf { it.owner == owner } ?: LocalDate.now(PORTAL_ZONE).let { today ->
        QuickScheduleWeeks.State(week = PortalWeek.onDate(today), today = today)
    }
    val currentWeek = PortalWeek.onDate(state.today)
    var showLogin by remember(owner) { mutableStateOf(false) }
    var showReminders by remember(owner) { mutableStateOf(false) }
    var showStudents by remember(owner) { mutableStateOf(false) }
    var removingStudent by remember(owner) { mutableStateOf<PortalIdentity?>(null) }
    var removalFailed by remember(owner) { mutableStateOf(false) }
    var showPeriodTimes by remember(owner, state.identity) { mutableStateOf(false) }
    var showAppearance by remember(owner, state.identity) { mutableStateOf(false) }
    var showWeekPicker by remember(owner) { mutableStateOf(false) }
    var showTermSettings by remember(owner) { mutableStateOf(false) }
    var showStartDatePicker by remember(owner) { mutableStateOf(false) }
    var showTotalWeeksPicker by remember(owner) { mutableStateOf(false) }
    var detail by remember(owner, state.identity, state.week) { mutableStateOf<List<DisplayCourse>>(emptyList()) }
    var editingPortal by remember(owner, state.identity, state.week) { mutableStateOf<QuickCourseEntry?>(null) }
    var editingCustom by remember(owner, state.identity) { mutableStateOf<QuickEditTarget?>(null) }
    var showOverridesDialog by remember(owner, state.identity) { mutableStateOf(false) }
    var copyDraft by remember(owner, state.identity) { mutableStateOf<QuickScheduleCopy?>(null) }
    var showCopies by remember(owner, state.identity) { mutableStateOf(false) }
    var activeCopyId by remember(owner, state.identity) { mutableStateOf<String?>(null) }
    var copyMessage by remember(owner, state.identity) { mutableStateOf<String?>(null) }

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
    if (showPeriodTimes && identity != null) {
        val initial = Periods.tableFor(periodCount, periods)
        PeriodTimesScreen(
            initial = initial,
            onSave = { edited ->
                if (edited != initial) vm.savePeriodTimes(owner, identity, edited + periods.drop(edited.size))
            },
            onReset = { vm.savePeriodTimes(owner, identity, Periods.FULL_TEMPLATE) },
            onBack = { showPeriodTimes = false },
            saveOnSystemBack = true,
        )
        return
    }
    if (showAppearance && identity != null) {
        BackHandler { showAppearance = false }
        SchedulePersonalizationScreen(
            settings = settings,
            courses = placed,
            selectedWeek = customWeekDisplay.editorWeek,
            onSave = { vm.saveSettings(owner, identity, it) },
            fixedWeekStart = week.monday,
            onEditPeriodTimes = { showPeriodTimes = true },
            periods = periods,
            onBack = { showAppearance = false },
        )
        return
    }
    val termDtos = remember(calendar.terms) {
        calendar.terms.map { TermDto(value = it.value, label = it.label, current = it.current) }
    }

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            quickScheduleShareContent(state, presentation)?.let {
                                ScheduleShareRenderer.renderAndShare(shareContext, it)
                            }
                        },
                        enabled = snapshot != null,
                    ) { Icon(AppIcons.Share, "分享课表") }
                    Text("快速课表", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { showReminders = true }) { Text("提醒") }
                    if (state.hasIdentity) {
                        TextButton(onClick = { showTermSettings = true }) { Text("学期设置") }
                    }
                }
                if (identity != null) {
                    val student = state.students.firstOrNull { it.id == identity }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showStudents = true }, modifier = Modifier.weight(1f)) {
                            Text(student?.label ?: "学生账号", maxLines = 1)
                        }
                        TextButton(onClick = { showAppearance = true }) { Text("个性化") }
                        TextButton(onClick = { showPeriodTimes = true }) { Text("节次时间") }
                    }
                }
                if (termDtos.isNotEmpty()) {
                    TermSelector(
                        terms = termDtos,
                        selected = calendar.selectedTerm,
                        onSelect = { vm.selectTerm(owner, it) },
                    )
                }
                if (identity != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = {
                            runCatching { vm.prepareCopy(owner) }.onSuccess { draft ->
                                if (draft != null) copyDraft = draft
                                else copyMessage = if (calendar.hasCalendar) {
                                    "当前学期没有已缓存的周"
                                } else {
                                    "当前显示周尚未缓存"
                                }
                            }.onFailure { copyMessage = "无法读取课表缓存，请重试" }
                        }) { Text("另存为") }
                        TextButton(onClick = { showCopies = true }) { Text("课表副本") }
                    }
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
                    Text(
                        "未设置开学日期，按实际日期显示",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("来源：学校校园门户，周次按北京时间", style = MaterialTheme.typography.bodySmall)
                val updated = snapshot?.let { quickUpdatedTime.format(Instant.ofEpochMilli(it.updatedAtMillis)) }
                Text("最近成功更新：${updated ?: "尚未同步"}", style = MaterialTheme.typography.bodySmall)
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
                } else if (state.owner == owner) {
                    OutlinedButton(onClick = { vm.refreshDisplayedWeek(owner) }) { Text("刷新当前周") }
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
    if (showReminders) {
        AlertDialog(
            onDismissRequest = { showReminders = false },
            title = { Text("课前提醒") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ScheduleReminderSettings()
                }
            },
            confirmButton = { TextButton(onClick = { showReminders = false }) { Text("完成") } },
        )
    }
    if (showStudents) {
        AlertDialog(
            onDismissRequest = { showStudents = false },
            title = { Text("切换学生账号") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    state.students.forEach { student ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                vm.selectIdentity(owner, student.id)
                                showStudents = false
                            }, modifier = Modifier.weight(1f)) {
                                Text(if (student.id == identity) "${student.label}（当前）" else student.label)
                            }
                            TextButton(onClick = {
                                showStudents = false
                                removalFailed = false
                                removingStudent = student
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
    removingStudent?.let { student ->
        AlertDialog(
            onDismissRequest = { removingStudent = null },
            title = { Text("移除学生账号") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("移除「${student.label}」会清除其在本机的门户会话、快速课表缓存和个性化设置。")
                    if (removalFailed) Text("移除失败，请重试。", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (runCatching { vm.removeIdentity(owner, student.id) }.getOrDefault(false)) {
                        removingStudent = null
                    } else {
                        removalFailed = true
                    }
                }) { Text("确认移除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removingStudent = null }) { Text("取消") } },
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
    copyDraft?.let { draft ->
        if (identity != null) NameDialog(
            title = "另存为新课表",
            hint = draft.coverageLabel,
            initial = draft.name,
            confirmText = "保存",
            onConfirm = { name ->
                val saved = runCatching { vm.saveCopy(owner, identity, draft.copy(name = name)) }.getOrDefault(false)
                if (saved) {
                    copyDraft = null
                    activeCopyId = draft.id
                } else {
                    copyDraft = null
                    copyMessage = "无法保存课表副本，请重试"
                }
            },
            onDismiss = { copyDraft = null },
        )
    }
    if (showCopies && state.copies.isNotEmpty()) {
        OptionSheet(
            title = "课表副本",
            options = state.copies,
            selected = null,
            label = { it.name },
            subLabel = { it.coverageLabel },
            onPick = { activeCopyId = it.id },
            onDismiss = { showCopies = false },
        )
    }
    val message = copyMessage ?: "当前学生尚无课表副本".takeIf { showCopies && state.copies.isEmpty() }
    if (message != null) {
        val dismiss = {
            copyMessage = null
            showCopies = false
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("课表副本") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = dismiss) { Text("确定") } },
        )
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
