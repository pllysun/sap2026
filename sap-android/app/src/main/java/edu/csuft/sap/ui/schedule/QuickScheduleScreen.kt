package edu.csuft.sap.ui.schedule

import edu.csuft.sap.ui.common.SapScheduleTopBar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.first

internal data class QuickCourseEntry(
    val key: String,
    val resolved: ResolvedPortalCourse,
    val display: DisplayCourse,
    val slotted: Boolean,
    val changed: Boolean,
)

private data class QuickEditTarget(
    val initial: CustomCourse?,
    val day: Int? = null,
    val startNode: Int? = null,
)

@Composable
internal fun QuickScheduleScreen(
    owner: String,
    vm: QuickScheduleViewModel,
    modifier: Modifier = Modifier,
    savedScrollOffsets: MutableMap<Triple<WeekLayout, String?, LocalDate>, Int> = remember { mutableStateMapOf() },
) {
    val layout = PersonalizationState.layout
    val current by vm.state.collectAsState()
    val state = current.takeIf { it.owner == owner } ?: LocalDate.now(PORTAL_ZONE).let { today ->
        QuickScheduleWeeks.State(week = PortalWeek.onDate(today), today = today)
    }
    val currentWeek = PortalWeek.onDate(state.today)
    var loginMethod by remember(owner) { mutableStateOf<QuickPortalLoginMethod?>(null) }
    var showSettings by rememberSaveable(owner) { mutableStateOf(false) }
    var showWeekPicker by remember(owner) { mutableStateOf(false) }
    var dayDate by rememberSaveable(owner, state.identity) { mutableStateOf<String?>(null) }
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
    val resolved = remember(state.snapshot, state.overrides) { state.resolved }
    val legacySettings = scheduleRoot.displaySettings?.let(defaultQuickScheduleSettings::withDisplaySettings)
        ?.copy(showWeekend = true)
    val baseSettings = state.settings ?: legacySettings ?: defaultQuickScheduleSettings
    val fallbackPeriods = Periods.current
    val presentation = remember(state, baseSettings, fallbackPeriods) {
        quickWeekPresentation(state, baseSettings, fallbackPeriods)
    }
    val periods = presentation.periods
    val portalByKey = remember(presentation.portalEntries) { presentation.portalEntries.associateBy { it.key } }
    val customWeekDisplay = presentation.customWeekDisplay
    val settings = presentation.settings
    val shareContext = LocalContext.current
    val pager = key(owner, state.identity) {
        rememberPagerState(initialPage = week.pageIndex()) { quickWeekPageCount }
    }
    LaunchedEffect(pager, week, state.owner) {
        val displayedPage = week.pageIndex()
        if (pager.settledPage != displayedPage) pager.scrollToPage(displayedPage)
        // Wait for the gesture and fling to finish. A cancelled swipe keeps the same page.
        val settledPage = snapshotFlow { pager.settledPage }.first { it != displayedPage }
        val displayed = vm.state.value
        if (displayed.owner == owner && displayed.identity == identity && displayed.week == week) {
            vm.show(owner, weekAtPage(settledPage))
        }
    }
    LaunchedEffect(showOverridesDialog, resolved.modified.isEmpty()) {
        if (showOverridesDialog && resolved.modified.isEmpty()) showOverridesDialog = false
    }
    Box(modifier.fillMaxSize()) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = state.owner == owner,
        ) { page ->
            val pageWeek = weekAtPage(page)
            val isDisplayed = pageWeek == week
            val pageState = if (isDisplayed) state else {
                val syncRevision by vm.syncRevision.collectAsState()
                remember(state, pageWeek, syncRevision) { vm.previewWeek(state, pageWeek) }
            }
            val pagePresentation = if (isDisplayed) presentation else {
                remember(pageState, baseSettings, fallbackPeriods) {
                    quickWeekPresentation(pageState, baseSettings, fallbackPeriods)
                }
            }
            val onWeekTitleClick: (() -> Unit)? = when {
                !isDisplayed -> null
                calendar.hasCalendar -> ({ showWeekPicker = true })
                week != currentWeek -> ({ vm.goToCurrentWeek(owner) })
                else -> null
            }
            val scrollKey = Triple(layout, identity, pageWeek.monday)
            val pageScrollState = key(scrollKey) {
                rememberScrollState(initial = savedScrollOffsets[scrollKey] ?: 0)
            }
            LaunchedEffect(pageScrollState, scrollKey) {
                snapshotFlow { pageScrollState.value }.collect { offset ->
                    savedScrollOffsets[scrollKey] = offset
                }
            }
            QuickScheduleWeekPage(
                state = pageState,
                presentation = pagePresentation,
                layout = layout,
                showAddButton = state.hasIdentity,
                scrollState = pageScrollState,
                onWeekTitleClick = onWeekTitleClick,
                onDateClick = if (isDisplayed) {
                    { date -> if (!pager.isScrollInProgress) dayDate = date.toString() }
                } else null,
                onShare = {
                    if (isDisplayed) quickScheduleShareContent(state, presentation)?.let {
                        ScheduleShareRenderer.renderAndShare(shareContext, it)
                    }
                },
                onSettings = { if (isDisplayed) showSettings = true },
                onLogin = { method -> if (isDisplayed) loginMethod = method },
                onShowOverrides = { if (isDisplayed) showOverridesDialog = true },
                onRefresh = if (isDisplayed && !state.needsLogin && state.owner != null) {
                    { vm.refreshDisplayedWeek(owner) }
                } else null,
                onCourseDetail = { if (isDisplayed) detail = it },
                onEmptyClick = { day, node ->
                    if (isDisplayed) editingCustom = QuickEditTarget(initial = null, day = day, startNode = node)
                },
            )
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

    dayDate?.let { value ->
        val close = { dayDate = null }
        FullScreenDialogSurface(onDismiss = close) {
            QuickCalendarScreen(owner, vm, initialDate = LocalDate.parse(value), onBack = close)
        }
    }

    if (showWeekPicker && calendar.startDate != null) {
        val pickerToday = LocalDate.now(PORTAL_ZONE)
        val pickerCurrentWeek = PortalWeek.onDate(pickerToday)
        val currentCalendar = remember(state, pickerToday) {
            vm.previewWeek(state.copy(today = pickerToday), pickerCurrentWeek).calendar
        }
        val currentTeachingWeek = currentCalendar.teachingWeek?.takeIf { currentCalendar.inTermRange }
        WeekPickerDialog(
            state = ScheduleWeekState.fromTeachingWeek(
                startDate = calendar.startDate,
                totalWeeks = calendar.totalWeeks,
                currentWeek = QuickScheduleCalendar.teachingWeekOf(calendar.startDate, pickerCurrentWeek),
            ),
            selected = calendar.teachingWeek?.takeIf { calendar.inTermRange },
            onPick = { w ->
                showWeekPicker = false
                vm.selectTeachingWeek(owner, w)
            },
            onDismiss = { showWeekPicker = false },
            shortcutLabel = currentTeachingWeek?.let { "回到本周（第 $it 周）" } ?: "回到本周",
            onShortcut = {
                showWeekPicker = false
                vm.goToCurrentWeek(owner)
            },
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
            isChanged = { it.sourceId in presentation.highlightedCourseIds },
        )
    }
    editingPortal?.let { target ->
        QuickPortalCourseEditor(
            course = target.display,
            settings = settings,
            onSave = { vm.editCourse(owner, target.resolved.base, it) },
            onHide = { vm.hideCourse(owner, target.resolved.base) },
            onRestore = if (target.resolved.isEdited) {
                { vm.restoreCourse(owner, target.resolved.base) }
            } else null,
            onDismiss = { editingPortal = null },
        )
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
            onAddStudent = { loginMethod = QuickPortalLoginMethod.Password },
            onOpenCopy = { id ->
                showSettings = false
                activeCopyId = id
            },
            onBack = { showSettings = false },
        )
    }
    loginMethod?.let { initialMethod ->
        val attempt = remember(owner) { vm.beginLogin(owner) }
        QuickPortalLoginDialog(owner, onDismiss = { loginMethod = null }, initialMethod = initialMethod) { session ->
            vm.authenticated(attempt, session)
            detail = emptyList()
            editingPortal = null
            editingCustom = null
            loginMethod = null
        }
    }

}

@Composable
private fun QuickScheduleWeekPage(
    state: QuickScheduleWeeks.State,
    presentation: QuickWeekPresentation,
    layout: WeekLayout,
    showAddButton: Boolean,
    scrollState: androidx.compose.foundation.ScrollState,
    onWeekTitleClick: (() -> Unit)?,
    onDateClick: ((LocalDate) -> Unit)?,
    onShare: () -> Unit,
    onSettings: () -> Unit,
    onLogin: (QuickPortalLoginMethod) -> Unit,
    onShowOverrides: () -> Unit,
    onRefresh: (() -> Unit)?,
    onCourseDetail: (List<DisplayCourse>) -> Unit,
    onEmptyClick: (Int, Int) -> Unit,
) {
    val calendar = state.calendar
    val snapshot = state.snapshot
    val resolved = remember(snapshot, state.overrides) { state.resolved }
    val periods = presentation.periods
    val dates = presentation.dates
    val customWeekDisplay = presentation.customWeekDisplay
    val settings = presentation.settings
    val placed = presentation.placed
    val placedPortal = presentation.placedPortal
    val days = settings.displayDays()
    val title = weekHeaderTitle(calendar)
    val showLayoutSummary = layout != WeekLayout.Grid && state.hasIdentity
    Column(Modifier.fillMaxSize()) {
        SapScheduleTopBar(
            title = title,
            visibleDates = days.mapNotNull { dates.getOrNull(it - 1) },
            showPicker = calendar.hasCalendar,
            canShare = snapshot != null,
            onShare = onShare,
            onWeekClick = onWeekTitleClick,
            onSettings = onSettings,
            weekSummary = if (showLayoutSummary) {
                {
                    ScheduleWeekSummary(
                        layout, title, days, dates, settings, state.today,
                        showPicker = calendar.hasCalendar, onWeekClick = onWeekTitleClick, onDateClick = onDateClick,
                    )
                }
            } else null,
            onRefresh = onRefresh,
        )
        if (state.offline || resolved.modified.isNotEmpty() || state.error != null ||
            state.needsLogin || state.loading
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (state.offline) {
                    Text("当前离线，只能查看已缓存周", style = MaterialTheme.typography.bodySmall)
                }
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
                        TextButton(onClick = onShowOverrides) { Text("查看/恢复") }
                    }
                }
                when {
                    state.needsLogin && state.hasIdentity -> {
                        QuickPortalReloginCard(
                            message = if (snapshot != null) "当前显示缓存课表，重新登录后可更新" else "门户登录已失效",
                            onRelogin = { onLogin(QuickPortalLoginMethod.Sms) },
                        )
                    }
                    state.needsLogin -> {
                        OutlinedButton(onClick = { onLogin(QuickPortalLoginMethod.Password) }) {
                            Text("登录学校门户")
                        }
                    }
                    else -> state.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (!showLayoutSummary) {
            ScheduleWeekHeader(days, dates, settings, today = state.today, onDateClick = onDateClick)
        }
        val statusMessage = when {
            state.loading || state.owner == null -> if (snapshot == null && placed.isEmpty()) "正在获取该周课表…" else null
            snapshot == null && state.offline -> if (placed.isEmpty()) "该周课表尚未同步（当前离线）" else "门户该周尚未同步（当前离线），当前仅显示自建课程"
            snapshot == null -> if (placed.isEmpty()) "该周课表尚未同步" else "门户该周尚未同步，当前仅显示自建课程"
            resolved.visible.isEmpty() && resolved.hidden.isNotEmpty() ->
                if (placed.isEmpty()) "本周门户课程已全部隐藏，可在上方「查看/恢复」还原门户版本" else null
            resolved.visible.isEmpty() -> if (placed.isEmpty()) "该周没有课程" else "门户该周无课程，当前显示自建课程"
            else -> null
        }
        ScheduleGridViewport(
            modifier = Modifier.weight(1f),
            showAddButton = showAddButton && state.hasIdentity,
            scrollState = scrollState,
            beforeGrid = {
                statusMessage?.let {
                    Text(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
            },
        ) { minimumHeight ->
            if (state.hasIdentity) {
                ScheduleWeekLayout(
                    days = days,
                    courses = placed,
                    periodCount = settings.dailyPeriods,
                    showNowLine = settings.showNowLine,
                    settings = settings,
                    weekDates = dates,
                    periods = periods,
                    highlightedCourseIds = presentation.highlightedCourseIds,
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
                        onCourseDetail(
                            (portalMatches + customMatches)
                                .sortedWith(compareByDescending<DisplayCourse> { it.isThisWeek }.thenBy { it.startNode })
                                .withClickedCourseFirst(item),
                        )
                    },
                    onEmptyClick = onEmptyClick,
                    minimumHeight = minimumHeight,
                    layout = layout,
                    timeZone = PORTAL_ZONE,
                    today = state.today,
                    onDateClick = onDateClick,
                )
            }
        }
    }
}

private fun weekHeaderTitle(calendar: QuickCalendarDisplay): String = when {
    !calendar.hasCalendar -> "课表"
    calendar.inTermRange -> "第 ${calendar.teachingWeek} 周"
    else -> "非教学周"
}

// Page indices cover the four-digit dates used by the portal, independent of term boundaries.
private val firstQuickWeek = PortalWeek.onDate(LocalDate.of(1, 1, 1))
private val lastQuickWeek = PortalWeek.onDate(LocalDate.of(9999, 12, 25))
private val quickWeekPageCount = lastQuickWeek.pageIndex() + 1

private fun PortalWeek.pageIndex(): Int = ChronoUnit.WEEKS.between(firstQuickWeek.monday, monday).toInt()

private fun weekAtPage(page: Int): PortalWeek = PortalWeek(firstQuickWeek.monday.plusWeeks(page.toLong()))

internal data class QuickWeekPresentation(
    val periods: List<Period>,
    val dates: List<LocalDate>,
    val customWeekDisplay: QuickScheduleWeekDisplay,
    val portalEntries: List<QuickCourseEntry>,
    val settings: ScheduleSettings,
) {
    val placedPortal = portalEntries.filter { it.slotted }
    val unslottedPortal = portalEntries.filterNot { it.slotted }
    val highlightedCourseIds = placedPortal.filter { it.changed }.mapTo(mutableSetOf()) { it.key }
    val placed = placedPortal.map { it.display } + customWeekDisplay.placed
}

internal fun quickWeekPresentation(
    state: QuickScheduleWeeks.State,
    baseSettings: ScheduleSettings = state.settings ?: defaultQuickScheduleSettings,
    fallbackPeriods: List<Period> = Periods.current,
): QuickWeekPresentation {
    val week = state.week
    val periods = state.periodTimes ?: fallbackPeriods
    val changedIndices = state.snapshot?.changedCourseIndices.orEmpty()
    val portal = state.resolved.items.mapIndexedNotNull { index, item ->
        if (item.isHidden) return@mapIndexedNotNull null
        val key = item.override?.id ?: "base:${item.base.hashCode()}:$index"
        item.toQuickCourseEntry(key, week, periods, changed = index in changedIndices)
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

private fun ResolvedPortalCourse.toQuickCourseEntry(
    key: String,
    week: PortalWeek,
    periods: List<Period>,
    changed: Boolean,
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
            changed = changed,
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
        changed = changed,
    )
}
