package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import edu.csuft.sap.data.schedule.*
import edu.csuft.sap.ui.common.SapContentState
import edu.csuft.sap.ui.common.SapStateContent
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.delay

private data class CalendarCourseSelection(
    val course: DisplayCourse,
    val source: ResolvedPortalCourse?,
    val week: PortalWeek,
)

@Composable
internal fun QuickCalendarScreen(
    owner: String,
    vm: QuickScheduleViewModel,
    modifier: Modifier = Modifier,
    initialDate: LocalDate? = null,
    onBack: (() -> Unit)? = null,
) {
    var today by remember { mutableStateOf(LocalDate.now(PORTAL_ZONE)) }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now(PORTAL_ZONE)
            delay(30_000)
        }
    }
    var selected by rememberSaveable(owner, initialDate) { mutableStateOf((initialDate ?: today).toString()) }
    var monthValue by rememberSaveable(owner, initialDate) { mutableStateOf(YearMonth.from(initialDate ?: today).toString()) }
    var monthView by rememberSaveable(owner) { mutableStateOf(false) }
    var previousToday by remember { mutableStateOf(today) }
    LaunchedEffect(today) {
        if (initialDate == null && previousToday != today && selected == previousToday.toString()) {
            selected = today.toString()
            monthValue = YearMonth.from(today).toString()
        }
        previousToday = today
    }

    val date = LocalDate.parse(selected)
    val month = YearMonth.parse(monthValue)
    LaunchedEffect(owner, monthView, date, month) {
        if (monthView) vm.openCalendarMonth(owner, month) else vm.selectCalendarDate(owner, date)
    }

    val current by vm.calendarState.collectAsState()
    val state = current.takeIf {
        it.owner == owner && (if (monthView) it.month == month else it.date == date)
    }
        ?: QuickScheduleDateView.State(date = date, month = month, loading = true)
    var loginMethod by remember(owner) { mutableStateOf<QuickPortalLoginMethod?>(null) }
    var detail by remember(owner, state.identity, date) { mutableStateOf<CalendarCourseSelection?>(null) }
    var editing by remember(owner, state.identity, date) { mutableStateOf<CalendarCourseSelection?>(null) }
    fun selectDate(value: LocalDate) {
        selected = value.toString()
        monthValue = YearMonth.from(value).toString()
        monthView = false
    }
    QuickCalendarContent(state, date, today, month, monthView,
        onView = { if (it) { monthValue = YearMonth.from(date).toString(); monthView = true } else selectDate(today) },
        onDate = ::selectDate, onMonth = { monthValue = it.toString() },
        onLogin = { loginMethod = it }, onRetry = { vm.retryCalendarDate(owner) },
        onCourse = { detail = CalendarCourseSelection(it, state.editablePortalCourses[it.sourceId], PortalWeek.onDate(date)) },
        modifier = modifier,
        onBack = onBack,
    )
    detail?.let { selection ->
        val source = selection.source
        CourseDetailSheet(
            courses = listOf(selection.course),
            onEdit = {
                editing = selection
                detail = null
            },
            onDismiss = { detail = null },
            sourceBadge = { "已编辑".takeIf { source?.isEdited == true } },
            canEdit = { source != null },
            isChanged = { it.sourceId in state.changedCourseIds },
            onHide = source?.let { item ->
                {
                    vm.hideCourse(owner, item.base, selection.week, state.identity)
                    detail = null
                }
            },
            onRestore = source?.takeIf { it.isEdited }?.let { item ->
                {
                    vm.restoreCourse(owner, item.base, selection.week, state.identity)
                    detail = null
                }
            },
            canRestore = { source?.isEdited == true },
            restoreLabel = "恢复门户版本",
        )
    }
    editing?.let { selection ->
        val source = selection.source
        if (source != null) {
            QuickPortalCourseEditor(
                course = selection.course,
                settings = state.settings,
                onSave = { vm.editCourse(owner, source.base, it, selection.week, state.identity) },
                onHide = { vm.hideCourse(owner, source.base, selection.week, state.identity) },
                onRestore = if (source.isEdited) {
                    { vm.restoreCourse(owner, source.base, selection.week, state.identity) }
                } else null,
                onDismiss = { editing = null },
            )
        }
    }
    loginMethod?.let { initialMethod ->
        val attempt = remember(owner) { vm.beginLogin(owner) }
        QuickPortalLoginDialog(owner, onDismiss = { loginMethod = null }, initialMethod = initialMethod) { session ->
            vm.authenticatedCalendar(attempt, session)
            loginMethod = null
        }
    }
}

@Composable
internal fun QuickCalendarContent(
    state: QuickScheduleDateView.State, date: LocalDate, today: LocalDate, month: YearMonth, monthView: Boolean,
    onView: (Boolean) -> Unit, onDate: (LocalDate) -> Unit, onMonth: (YearMonth) -> Unit,
    onLogin: (QuickPortalLoginMethod) -> Unit, onRetry: () -> Unit, onCourse: (DisplayCourse) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val counts = remember(state.monthDays) {
        state.monthDays.filter { it.status != QuickCalendarDayStatus.UNSYNCED }.associate { it.date to it.courseCount }
    }
    CalendarPage(date, today, month, monthView, onView,
        onStep = { if (monthView) onMonth(month.plusMonths(it)) else onDate(date.plusDays(it)) },
        onToday = { onDate(today) }, modifier = modifier, onBack = onBack,
        summary = state.dayCourses.takeIf { it.isNotEmpty() }?.let { "${it.size} 门课程" },
    ) {
        if (monthView || state.offline) item {
            Text(if (state.offline) "当前离线，只能查看已缓存周" else "月历显示已缓存的周，点日期可获取该周课表",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            state.needsLogin && state.identity != null -> item {
                QuickPortalReloginCard(
                    message = if (!monthView && state.snapshot != null) "当前显示缓存课表，重新登录后可更新" else "门户登录已失效",
                    onRelogin = { onLogin(QuickPortalLoginMethod.Sms) })
            }
            !monthView && state.needsLogin -> item {
                OutlinedButton(onClick = { onLogin(QuickPortalLoginMethod.Password) }) { Text("登录学校门户") }
            }
            !monthView && state.error != null -> item {
                SapStateContent("获取课表失败", state = SapContentState.Error, detail = state.error, onAction = onRetry)
            }
        }
        if (!monthView && state.loading && (state.snapshot != null || state.dayCourses.isNotEmpty())) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        when {
            monthView -> item { CalendarMonthGrid(month, today, date, counts::get, onDate, onMonth) }
            state.snapshot == null && state.dayCourses.isEmpty() -> item {
                if (state.loading) SapStateContent("正在获取该周课表…", state = SapContentState.Loading)
                else SapStateContent("未同步", detail = when {
                    state.offline -> "该周尚未缓存，联网后可获取课表"
                    state.needsLogin -> "登录学校门户后可获取该周课表"
                    else -> "该日期所在周尚未缓存"
                })
            }
            state.dayCourses.isEmpty() -> item { SapStateContent("当日无课", detail = "已同步的课表中，这一天没有课程安排") }
            else -> items(state.dayCourses) { course ->
                DayCourseCard(course, { onCourse(course) }, changed = course.sourceId in state.changedCourseIds)
            }
        }
    }
}
