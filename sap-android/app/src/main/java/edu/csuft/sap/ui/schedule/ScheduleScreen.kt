package edu.csuft.sap.ui.schedule

import android.os.Build
import android.view.WindowManager.LayoutParams
import edu.csuft.sap.ui.common.SapScheduleTopBar
import edu.csuft.sap.ui.theme.SapDateFont
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.data.account.AppMode
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.Remark
import edu.csuft.sap.data.schedule.WeekUtil
import edu.csuft.sap.data.schedule.displayPeriodCount
import edu.csuft.sap.di.Graph
import edu.csuft.sap.share.ScheduleShareRenderer
import edu.csuft.sap.ui.common.ErrorRetry
import edu.csuft.sap.ui.common.LoadingBox
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.icons.ModeIcon
import edu.csuft.sap.ui.icons.SyncIcon
import edu.csuft.sap.ui.theme.colorIndexOf
import edu.csuft.sap.ui.theme.paletteColor
import java.time.LocalDate
import edu.csuft.sap.webview.WebImportScreen
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

private sealed interface Route {
    data object None : Route
    data class Edit(
        val initial: CustomCourse?,
        val day: Int? = null,
        val startNode: Int? = null,
        val prefillName: String? = null,
        val prefillTeacher: String? = null,
        val prefillWeeks: Set<Int>? = null,
        val prefillLocation: String? = null,
        val prefillEndNode: Int? = null,
        val prefillColorIndex: Int? = null,
    ) : Route
    data object Settings : Route
    data object WebImport : Route
    data object ClassPicker : Route
}

@Composable
internal fun ScheduleScreen(
    modifier: Modifier = Modifier,
    vm: ScheduleViewModel = viewModel(),
    savedScrollOffsets: MutableMap<Triple<WeekLayout, String?, Int>, Int> = remember { mutableStateMapOf() },
) {
    val state by vm.state.collectAsState()
    val accounts by Graph.accountManager.accounts.collectAsState()
    var route by remember { mutableStateOf<Route>(Route.None) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var settingsSubRoute by rememberSaveable { mutableStateOf(ScheduleSettingsSubRoute.None) }
    var detail by remember(state.account, state.activeProfileId) { mutableStateOf<List<DisplayCourse>?>(null) }
    var dayDate by rememberSaveable(state.account, state.activeProfileId) { mutableStateOf<String?>(null) }
    var showWeekPicker by remember { mutableStateOf(false) }
    var showSaveAs by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    ScheduleUsageEffect(state, enabled = route != Route.WebImport)

    val s = state.settings
    val layout = PersonalizationState.layout
    val hasSchedule = state.activeProfileId != null
    val showAddButton = !state.isClassSource || hasSchedule
    val periodCount = remember(s.dailyPeriods, state.display) { s.displayPeriodCount(state.display) }
    val days = remember(s.showWeekend, s.weekStartSunday) { s.displayDays() }
    val totalWeeks = s.totalWeeks.coerceAtLeast(1)
    val pagerState = androidx.compose.runtime.key(state.account, state.activeProfileId, s.semesterStartDate, totalWeeks) {
        rememberPagerState(
            initialPage = (state.selectedWeek - 1).coerceIn(0, totalWeeks - 1),
            pageCount = { totalWeeks },
        )
    }
    // 顶部周数与日期跟随正在滑过的页实时变化；ViewModel 的选周只在手势结束后持久化。
    val visibleWeek = pagerState.currentPage + 1
    val visibleDates = WeekUtil.datesOfWeek(s.semesterStartDate, visibleWeek)
    val openDay: ((LocalDate) -> Unit)? = if (hasSchedule) {
        { date -> if (!pagerState.isScrollInProgress) dayDate = date.toString() }
    } else null

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            val shareCtx = LocalContext.current
            SapScheduleTopBar(
                title = if (!hasSchedule && (state.loading || state.scanning)) "课表" else "第 $visibleWeek 周",
                visibleDates = days.mapNotNull { visibleDates?.getOrNull(it - 1) },
                onSettings = { settingsSubRoute = ScheduleSettingsSubRoute.None; showSettings = true },
                onWeekClick = { showWeekPicker = true },
                showPicker = true,
                weekSummary = if (layout != WeekLayout.Grid && hasSchedule) {
                    {
                        ScheduleWeekSummary(
                            layout, "第 $visibleWeek 周", days, visibleDates, s, LocalDate.now(),
                            showPicker = true, onWeekClick = { showWeekPicker = true }, onDateClick = openDay,
                        )
                    }
                } else null,
                onShare = {
                    val wk = visibleWeek
                    val weekCourses = state.display.filter { it.occursInWeek(wk) }
                        .map { it.copy(isThisWeek = true) }
                    ScheduleShareRenderer.renderAndShare(
                        shareCtx,
                        title = state.activeProfileName.ifBlank { "课程表" },
                        week = wk,
                        days = days,
                        periodCount = periodCount,
                        courses = weekCourses,
                        settings = s,
                    )
                },
            )
            if (layout == WeekLayout.Grid || !hasSchedule) {
                ScheduleWeekHeader(days, visibleDates, s, onDateClick = openDay)
            }
            if (state.scanning && hasSchedule) LinearProgressIndicator(Modifier.fillMaxWidth())
            Box(Modifier.weight(1f)) {
                when {
                    state.scanning && !hasSchedule -> RescanLoading()
                    state.loading && !hasSchedule && state.display.isEmpty() -> LoadingBox()
                    state.isClassSource && state.activeProfileId == null ->
                        ClassSchedulePickerHint { route = Route.ClassPicker }
                    state.isLocalSource && state.display.isEmpty() ->
                        LocalImportHint { route = Route.WebImport }
                    state.error != null && state.display.isEmpty() -> ErrorRetry(state.error!!, vm::retry)
                    else -> {
                        LaunchedEffect(pagerState, state.selectedWeek) {
                            val target = (state.selectedWeek - 1).coerceIn(0, totalWeeks - 1)
                            if (pagerState.settledPage != target) pagerState.scrollToPage(target)
                            // Settled page also covers accessibility paging. A cancelled gesture keeps the same week.
                            val page = snapshotFlow { pagerState.settledPage }.first { it != target }
                            val current = vm.state.value
                            if (current.account == state.account && current.activeProfileId == state.activeProfileId &&
                                current.selectedWeek == state.selectedWeek
                            ) {
                                vm.selectWeek(page + 1)
                            }
                        }
                        Box(Modifier.fillMaxSize()) {
                            ScheduleBackgroundLayer(s, Modifier.fillMaxSize())
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                            ) { page ->
                                val week = page + 1
                                // 只在源数据、教学周或显示设置变化时重算课表。
                                val weekCourses = remember(state.display, week, s.showNonWeek) {
                                    state.display.mapNotNull { course ->
                                        val thisWeek = course.occursInWeek(week)
                                        when {
                                            thisWeek -> course.copy(isThisWeek = true)
                                            s.showNonWeek -> course.copy(isThisWeek = false)
                                            else -> null
                                        }
                                    }
                                }
                                val weekRemarks = remember(state.remarks, state.display, week) {
                                    val placedNames = state.display.filter { it.isCustom }.map { it.name }.toSet()
                                    state.remarks.filter { remark ->
                                        if (remark.name in placedNames) return@filter false
                                        val weeks = WeekUtil.parseWeeks(remark.weeks)
                                        weeks.isEmpty() || week in weeks
                                    }
                                }
                                val scrollKey = Triple(layout, state.activeProfileId, week)
                                val pageScrollState = androidx.compose.runtime.key(scrollKey) {
                                    rememberScrollState(initial = savedScrollOffsets[scrollKey] ?: 0)
                                }
                                LaunchedEffect(pageScrollState, scrollKey) {
                                    snapshotFlow { pageScrollState.value }.collect { offset ->
                                        savedScrollOffsets[scrollKey] = offset
                                    }
                                }
                                ScheduleGridViewport(
                                    showAddButton = showAddButton,
                                    scrollState = pageScrollState,
                                    beforeGrid = {
                                        if (s.semesterStartDate == null) SetupHint {
                                            settingsSubRoute = ScheduleSettingsSubRoute.None
                                            showSettings = true
                                        }
                                    },
                                    afterGrid = {
                                        if (weekRemarks.isNotEmpty()) WeekRemarks(weekRemarks) { remark ->
                                            route = Route.Edit(
                                                initial = null,
                                                prefillName = remark.name,
                                                prefillTeacher = remark.teacher,
                                                prefillWeeks = WeekUtil.parseWeeks(remark.weeks).toSet().ifEmpty { null },
                                            )
                                        }
                                    },
                                ) { minimumHeight ->
                                    ScheduleWeekLayout(
                                        days = days,
                                        courses = weekCourses,
                                        periodCount = periodCount,
                                        showNowLine = s.showNowLine,
                                        settings = s,
                                        weekDates = WeekUtil.datesOfWeek(s.semesterStartDate, week),
                                        onCourseClick = { c -> detail = slotCourses(state.display, c, week, s.showOtherWeekInDetail) },
                                        onEmptyClick = { day, node -> route = Route.Edit(null, day, node) },
                                        modifier = Modifier.padding(top = 2.dp),
                                        minimumHeight = (minimumHeight - 2.dp).coerceAtLeast(0.dp),
                                        layout = layout,
                                        onDateClick = openDay,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showAddButton) {
            FloatingActionButton(
                onClick = { route = Route.Edit(null, null, null) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Icon(AppIcons.Add, "添加课程") }
        }
    }

    dayDate?.let { value ->
        val close = { dayDate = null }
        FullScreenDialogSurface(onDismiss = close) {
            CalendarScreen(vm = vm, initialDate = LocalDate.parse(value), onBack = close)
        }
    }

    detail?.let { list ->
        CourseDetailSheet(
            courses = list,
            onEdit = { c ->
                // 自建课按 ID 更新；导入课程按底本标识覆盖，不能当作新增而留下原课。
                route = if (c.customId != null || c.sourceId != null) {
                    Route.Edit(initial = c.toCustom())
                } else {
                    Route.Edit(
                        initial = null,
                        day = c.day,
                        startNode = c.startNode,
                        prefillName = c.name,
                        prefillTeacher = c.teacher,
                        prefillWeeks = c.weeks.toSet().ifEmpty { null },
                        prefillLocation = c.location,
                        prefillEndNode = c.endNode,
                        prefillColorIndex = c.colorIndex,
                    )
                }
                detail = null
            },
            onAdd = {
                val c = list.first()
                route = Route.Edit(null, c.day, c.startNode)
                detail = null
            },
            onDismiss = { detail = null },
        )
    }

    when (val r = route) {
        is Route.Edit -> FullScreen(onDismiss = { route = Route.None }) {
            EditCourseScreen(
                initial = r.initial,
                prefillDay = r.day,
                prefillStartNode = r.startNode,
                prefillName = r.prefillName,
                prefillTeacher = r.prefillTeacher,
                prefillWeeks = r.prefillWeeks,
                prefillLocation = r.prefillLocation,
                prefillEndNode = r.prefillEndNode,
                prefillColorIndex = r.prefillColorIndex,
                maxWeeks = totalWeeks,
                visibleWeek = visibleWeek,
                maxNodes = periodCount,
                settings = s,
                onSave = { vm.upsertCourse(it); route = Route.None },
                onDelete = { vm.deleteCourse(it); route = Route.None },
                onBack = { route = Route.None },
            )
        }
        Route.Settings -> Unit
        Route.WebImport -> FullScreen(onDismiss = { route = Route.None }) {
            WebImportScreen(onClose = { route = Route.None }, onImported = { route = Route.None })
        }
        Route.ClassPicker -> FullScreen(onDismiss = { route = Route.None }) {
            ClassSchedulePickerScreen(onBack = { route = Route.None }, onSelected = { route = Route.None })
        }
        Route.None -> Unit
    }

    if (showSettings) {
        FullScreen(
            onDismiss = {
                val previous = resolveScheduleSettingsBack(settingsSubRoute)
                if (previous != null) {
                    settingsSubRoute = previous
                } else {
                    showSettings = false
                }
            },
        ) {
            val previewContext = remember(state, visibleWeek) {
                resolveStandardPersonalizationContext(state, visibleWeek)
            }
            ScheduleSettingsScreen(
                settings = s,
                accounts = accounts,
                activeAccount = state.account,
                onSwitchAccount = { Graph.accountManager.setActive(it) },
                profiles = state.profiles,
                activeProfileId = state.activeProfileId,
                onSelectProfile = vm::selectProfile,
                onSaveAs = { settingsSubRoute = ScheduleSettingsSubRoute.None; showSettings = false; showSaveAs = true },
                onRename = { settingsSubRoute = ScheduleSettingsSubRoute.None; showSettings = false; showRename = true },
                onDelete = { settingsSubRoute = ScheduleSettingsSubRoute.None; showSettings = false; showDelete = true },
                onRescan = { settingsSubRoute = ScheduleSettingsSubRoute.None; showSettings = false; vm.rescan() },
                onWebImport = { settingsSubRoute = ScheduleSettingsSubRoute.None; showSettings = false; route = Route.WebImport },
                onClassPicker = { settingsSubRoute = ScheduleSettingsSubRoute.None; showSettings = false; route = Route.ClassPicker },
                previewCourses = state.display,
                previewWeek = visibleWeek,
                onSave = vm::saveSettings,
                onBack = { settingsSubRoute = ScheduleSettingsSubRoute.None; showSettings = false },
                previewContext = previewContext,
                subRoute = settingsSubRoute,
                onSubRouteChange = { settingsSubRoute = it },
            )
        }
    }

    if (showWeekPicker) {
        WeekPickerDialog(
            state = ScheduleWeekState.from(s.semesterStartDate, s.totalWeeks),
            selected = state.selectedWeek,
            onPick = { vm.selectWeek(it); showWeekPicker = false },
            onDismiss = { showWeekPicker = false },
        )
    }
    if (showSaveAs) NameDialog("另存为新课表", "保存当前课表（教务课 + 自建课）为独立课表，重新拉取教务不会覆盖它。",
        state.activeProfileName + " 副本", "保存", { vm.saveAsNew(it); showSaveAs = false }, { showSaveAs = false })
    if (showRename) NameDialog("重命名课表", null, state.activeProfileName, "保存",
        { name -> state.activeProfileId?.let { vm.renameProfile(it, name) }; showRename = false }, { showRename = false })
    if (showDelete) AlertDialog(
        onDismissRequest = { showDelete = false },
        title = { Text("删除课表") },
        text = { Text("确定删除「${state.activeProfileName}」？教务课表可在「重新扫描」时恢复；自定义课表删除后无法找回。") },
        confirmButton = {
            TextButton(onClick = { state.activeProfileId?.let(vm::deleteProfile); showDelete = false }) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { showDelete = false }) { Text("取消") } },
    )
}

/**
 * 该格全部课程：与点中课同一天、节次相交。从**全量**课程取（不受"是否显示非本周"影响），
 * 含本周与「非本周」(灰显)，并按选中周重新标记 isThisWeek。
 * 这样点一节课能看到同一时间段、不同周的所有课（如上/下半学期同时段不同课），方便对照修改。
 */
private fun slotCourses(
    all: List<DisplayCourse>,
    clicked: DisplayCourse,
    week: Int,
    showOtherWeeks: Boolean,
): List<DisplayCourse> =
    all.filter { it.day == clicked.day && it.startNode <= clicked.endNode && clicked.startNode <= it.endNode }
        .map { it.copy(isThisWeek = it.occursInWeek(week)) }
        .filter { showOtherWeeks || it.isThisWeek }
        .sortedByDescending { it.isThisWeek }
        .withClickedCourseFirst(clicked)

private fun DisplayCourse.toCustom(): CustomCourse? =
    (customId ?: sourceId)?.let { id -> CustomCourse(
        id = id, name = name, teacher = teacher, location = location,
        day = day, startNode = startNode, endNode = endNode, weeks = weeks, colorIndex = colorIndex,
        customColor = customColor,
    ) }

@Composable
internal fun FullScreenDialogSurface(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.SideEffect {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { window ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                window.clearFlags(LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(0f)
                window.addFlags(LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = true
                    isAppearanceLightNavigationBars = true
                }
            }
        }
        Surface(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .displayCutoutPadding()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = MaterialTheme.colorScheme.background,
        ) { content() }
    }
}

@Composable
private fun FullScreen(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    FullScreenDialogSurface(onDismiss = onDismiss, content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeekPickerDialog(
    state: ScheduleWeekState,
    selected: Int?,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    shortcutLabel: String = state.shortcutLabel,
    onShortcut: () -> Unit = { onPick(state.defaultWeek) },
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择周次") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val currentWeekBg = MaterialTheme.colorScheme.secondaryContainer
                val pastWeekBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.94f)
                BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
                    val columns = ((maxWidth.value + 8f) / 56f).toInt().coerceIn(1, 5)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        (1..state.totalWeeks).chunked(columns).forEach { week ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                week.forEach { w ->
                                    val sel = w == selected
                                    val status = state.statusOf(w)
                                    val isCur = status == WeekStatus.CURRENT
                                    val past = status == WeekStatus.PAST
                                    val outlined = !sel && (status == WeekStatus.UPCOMING || status == WeekStatus.UNKNOWN)
                                    val bg = when {
                                        sel -> MaterialTheme.colorScheme.primary
                                        isCur -> currentWeekBg
                                        past -> pastWeekBg
                                        else -> MaterialTheme.colorScheme.surface
                                    }
                                    val fg = when {
                                        sel -> MaterialTheme.colorScheme.onPrimary
                                        isCur -> MaterialTheme.colorScheme.onSecondaryContainer
                                        past -> MaterialTheme.colorScheme.onSurface
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                    Box(
                                        Modifier.weight(1f).heightIn(min = 48.dp)
                                            .clip(MaterialTheme.shapes.small)
                                            .background(bg)
                                            .then(
                                                if (outlined) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                                                else Modifier,
                                            )
                                            .selectable(selected = sel, role = Role.RadioButton, onClick = { onPick(w) })
                                            .semantics {
                                                stateDescription = when (status) {
                                                    WeekStatus.CURRENT -> "本周"
                                                    WeekStatus.PAST -> "已过"
                                                    WeekStatus.UPCOMING -> "未到"
                                                    WeekStatus.UNKNOWN -> "未设置开学日期"
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "$w",
                                            fontFamily = SapDateFont,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (sel || isCur) FontWeight.SemiBold else FontWeight.Normal,
                                            color = fg,
                                        )
                                    }
                                }
                                repeat(columns - week.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LegendItem(MaterialTheme.colorScheme.primary, "选中", false)
                    LegendItem(currentWeekBg, "本周", false)
                    LegendItem(pastWeekBg, "已过", false)
                    LegendItem(MaterialTheme.colorScheme.surface, "未到", true)
                }
                state.statusText?.let {
                    Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onShortcut) { Text(shortcutLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun LegendItem(color: androidx.compose.ui.graphics.Color, label: String, border: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(12.dp)
                .background(color, RoundedCornerShape(3.dp))
                .then(
                    if (border) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(3.dp))
                    else Modifier,
                ),
        )
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 没有可显示的课表时，等待当前学期数据。 */
@Composable
private fun RescanLoading() {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        SyncIcon(running = true, modifier = Modifier.size(42.dp))
        Text(
            "正在获取当前学期课表…",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 18.dp),
        )
    }
}

/** 本地「网页课表」源还没数据时的引导：去 WebView 导入。 */
@Composable
private fun LocalImportHint(onClick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ModeIcon(AppMode.WEB, Modifier.padding(bottom = 20.dp), size = 64.dp)
        Text("还没有课表数据", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(
            "通过学校统一身份认证登录教务，端上直接导入课表（不经服务器）",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Button(
            onClick = onClick,
            modifier = Modifier.padding(top = 20.dp),
        ) { Text("导入课表", modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) }
    }
}

@Composable
private fun ClassSchedulePickerHint(onClick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ModeIcon(AppMode.CLASS, Modifier.padding(bottom = 20.dp), size = 64.dp)
        Text("还没有班级课表", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(
            "选择学期、学院、专业和班级即可查看公共课表；已下载的班级支持离线切换",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Button(onClick = onClick, modifier = Modifier.padding(top = 20.dp)) {
            Text("选择班级", modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
        }
    }
}

@Composable
private fun SetupHint(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("设置开始上课时间，自动定位当前周并显示日期", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
        Text("去设置", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/**
 * 本周的“无固定时间”课：教务因没有固定时间格而放进备注的课（实验/实习/集中实践/选修），
 * 这里按当前周过滤后作为课卡融入课表，跟着翻周显示。点击任意一条可去“新增课程”给它设时间。
 */
@Composable
private fun WeekRemarks(remarks: List<Remark>, onClick: (Remark) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)) {
        remarks.forEach { r ->
            val color = paletteColor(colorIndexOf(r.name))
            val teacher = r.teacher.split(",", "，").map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString("、")
            val sub = listOf(r.weeks, teacher, r.clazz).filter { it.isNotBlank() }.joinToString("  ·  ")
            Row(
                Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    .background(color.container, RoundedCornerShape(8.dp))
                    .clickable { onClick(r) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(r.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = color.onContainer,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (sub.isNotBlank()) {
                        Text(sub, fontSize = 10.sp, color = color.onContainer.copy(alpha = 0.8f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                Text("点击设时间", fontSize = 9.sp, color = color.onContainer.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
internal fun NameDialog(
    title: String,
    hint: String?,
    initial: String,
    confirmText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                hint?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                OutlinedTextField(name, { name = it }, label = { Text("课表名称") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = if (hint != null) 10.dp else 0.dp))
            }
        },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
