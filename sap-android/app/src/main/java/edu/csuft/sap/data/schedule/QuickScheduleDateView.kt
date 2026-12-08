package edu.csuft.sap.data.schedule

import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal enum class QuickCalendarDayStatus {
    UNSYNCED,
    FREE,
    HAS_COURSES,
}

internal data class QuickCalendarDay(
    val date: LocalDate,
    val status: QuickCalendarDayStatus,
    val courseCount: Int = 0,
)

/**
 * 快速课表的日期视图与月历状态。
 * 月历只读取本机已缓存周，不预取整月；进入未缓存日期时只请求该日期所在的一周。
 */
internal class QuickScheduleDateView(
    private val store: QuickScheduleStore,
    private val weeks: QuickScheduleWeeks,
    scope: CoroutineScope,
    private val now: () -> Instant = Instant::now,
    private val isOnline: () -> Boolean = { true },
    private val isCurrentOwner: (String) -> Boolean = { true },
) {
    data class State(
        val owner: String? = null,
        val date: LocalDate,
        val month: YearMonth,
        val monthDays: List<QuickCalendarDay> = emptyList(),
        val snapshot: PortalWeekSnapshot? = null,
        val identity: String? = null,
        val dayCourses: List<DisplayCourse> = emptyList(),
        val editablePortalCourses: Map<String, ResolvedPortalCourse> = emptyMap(),
        val changedCourseIds: Set<String> = emptySet(),
        val settings: ScheduleSettings = defaultQuickScheduleSettings,
        val loading: Boolean = false,
        val needsLogin: Boolean = false,
        val offline: Boolean = false,
        val error: String? = null,
    )

    private data class CalendarWeek(
        val courses: List<DisplayCourse> = emptyList(),
        val editablePortalCourses: Map<String, ResolvedPortalCourse> = emptyMap(),
        val changedCourseIds: Set<String> = emptySet(),
    )

    private val initialDate = today()
    private val _state = MutableStateFlow(State(date = initialDate, month = YearMonth.from(initialDate)))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        scope.launch {
            combine(weeks.state, weeks.syncRevision) { _, _ -> Unit }.collect { refresh() }
        }
    }

    fun openMonth(owner: String, month: YearMonth) {
        if (!isCurrentOwner(owner)) return
        _state.value = buildState(owner, _state.value.date, month)
    }

    fun selectDate(owner: String, date: LocalDate) {
        if (!isCurrentOwner(owner)) return
        val month = YearMonth.from(date)
        val week = PortalWeek.onDate(date)
        weeks.fetchIfUncached(owner, week)
        _state.value = buildState(owner, date, month)
    }

    fun retryDate(owner: String) {
        if (!isCurrentOwner(owner)) return
        val date = _state.value.date
        weeks.fetchIfUncached(owner, PortalWeek.onDate(date))
        _state.value = buildState(owner, date, YearMonth.from(date))
    }

    fun authenticated(attempt: QuickScheduleStore.LoginAttempt, session: PortalSession) {
        if (!weeks.authenticated(attempt, session)) return
        val owner = attempt.owner
        val current = _state.value
        val date = current.takeIf { it.owner == owner }?.date ?: today()
        val month = current.takeIf { it.owner == owner }?.month ?: YearMonth.from(date)
        weeks.fetchIfUncached(owner, PortalWeek.onDate(date))
        _state.value = buildState(owner, date, month)
    }

    private fun today(): LocalDate = now().atZone(PORTAL_ZONE).toLocalDate()

    fun close() {
        val today = now().atZone(PORTAL_ZONE).toLocalDate()
        _state.value = State(date = today, month = YearMonth.from(today))
    }

    private fun refresh() {
        val current = _state.value
        val owner = current.owner ?: return
        if (!isCurrentOwner(owner)) return
        _state.value = buildState(owner, current.date, current.month)
    }

    private fun buildState(owner: String, date: LocalDate, month: YearMonth): State {
        val week = PortalWeek.onDate(date)
        val cache = store.cachedSchedule(owner)
        val identity = cache?.identity
        val byWeek = mutableMapOf<PortalWeek, CalendarWeek>()
        fun coursesIn(target: PortalWeek) = byWeek.getOrPut(target) { coursesIn(owner, cache, target) }
        fun snapshot(target: PortalWeek) = cache?.weeks?.get(target.monday.toString())
        val selectedWeek = coursesIn(week)

        return State(
            owner = owner,
            identity = identity,
            date = date,
            month = month,
            monthDays = (1..month.lengthOfMonth()).map { day ->
                val monthDate = month.atDay(day)
                val target = PortalWeek.onDate(monthDate)
                if (snapshot(target) == null) {
                    QuickCalendarDay(monthDate, QuickCalendarDayStatus.UNSYNCED)
                } else {
                    val count = coursesIn(target).courses.count { it.day == monthDate.dayOfWeek.value }
                    val status = if (count == 0) QuickCalendarDayStatus.FREE else QuickCalendarDayStatus.HAS_COURSES
                    QuickCalendarDay(monthDate, status, count)
                }
            },
            snapshot = snapshot(week),
            dayCourses = selectedWeek.courses.filter { it.day == date.dayOfWeek.value },
            editablePortalCourses = selectedWeek.editablePortalCourses,
            changedCourseIds = selectedWeek.changedCourseIds,
            settings = identity?.let { store.settings(owner, it) } ?: defaultQuickScheduleSettings,
            loading = identity != null && weeks.isSyncing(owner, identity, week),
            needsLogin = store.session(owner, identity) == null,
            offline = !isOnline(),
            error = identity?.let { weeks.syncError(owner, it, week) },
        )
    }

    private fun coursesIn(owner: String, cache: QuickScheduleCache?, week: PortalWeek): CalendarWeek {
        if (cache == null) return CalendarWeek()
        val key = week.monday.toString()
        val periods = cache.periodTimes ?: Periods.current
        val calendar = weeks.calendarFor(owner, week, cache.termSettings)
        val editable = mutableMapOf<String, ResolvedPortalCourse>()
        val snapshot = cache.weeks[key]
        val changed = mutableSetOf<String>()
        val portal = resolvePortalWeek(snapshot?.courses.orEmpty(), cache.overrides[key].orEmpty())
            .items.mapIndexedNotNull { index, item ->
                if (item.isHidden) return@mapIndexedNotNull null
                val date = item.dateIn(week) ?: return@mapIndexedNotNull null
                val edit = item.override?.edit
                val nodes = item.base.resolveTiming(periods).nodes
                // Courses without a portal slot are managed here because they have no regular grid entry.
                val sourceId = "portal:$index"
                if (index in snapshot?.changedCourseIndices.orEmpty()) changed += sourceId
                if (nodes == null) editable[sourceId] = item
                DisplayCourse(
                    name = edit?.name ?: item.base.name,
                    teacher = edit?.teacher ?: item.base.teacher,
                    location = edit?.location ?: item.base.location,
                    day = date.dayOfWeek.value,
                    startNode = edit?.startNode ?: nodes?.first ?: 0,
                    endNode = edit?.endNode ?: nodes?.last ?: 0,
                    weeks = emptyList(),
                    colorIndex = edit?.colorIndex ?: colorIndexOf(item.base.name),
                    isCustom = false,
                    weeksLabel = date.toString(),
                    customColor = edit?.customColor,
                    sourceId = sourceId,
                    timing = item.courseTime(periods),
                )
            }
        val custom = QuickScheduleWeekCourses.build(
            week, emptyList(), cache.customCourses, calendar.startDate?.toString(), calendar.totalWeeks,
            anchorWeek = PortalWeek.onDate(today()),
        ).placed.map { item ->
            item.copy(
                weeksLabel = week.monday.plusDays((item.day - 1).toLong()).toString(),
                timing = item.effectiveTiming(periods),
            )
        }
        return CalendarWeek(
            (portal + custom).sortedWith(compareBy({ it.effectiveTiming().start ?: LocalTime.MAX }, { it.name })),
            editable, changed,
        )
    }
}
