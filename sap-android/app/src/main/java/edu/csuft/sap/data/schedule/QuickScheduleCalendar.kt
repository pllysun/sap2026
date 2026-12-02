package edu.csuft.sap.data.schedule

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
internal class QuickScheduleCalendar(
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
        val dayCourses: List<PortalCourse> = emptyList(),
        val loading: Boolean = false,
        val needsLogin: Boolean = false,
        val offline: Boolean = false,
        val error: String? = null,
    )

    private val initialDate = now().atZone(PORTAL_ZONE).toLocalDate()
    private val _state = MutableStateFlow(State(date = initialDate, month = YearMonth.from(initialDate)))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        scope.launch {
            weeks.activity.collect { refresh() }
        }
    }

    fun openMonth(owner: String, month: YearMonth) {
        if (!isCurrentOwner(owner)) return
        _state.value = buildState(owner, _state.value.date, month)
    }

    fun selectDate(owner: String, date: LocalDate) {
        if (!isCurrentOwner(owner)) return
        val month = YearMonth.from(date)
        val week = PortalWeek.containing(date)
        weeks.fetchIfUncached(owner, week)
        _state.value = buildState(owner, date, month)
    }

    fun retryDate(owner: String) {
        if (!isCurrentOwner(owner)) return
        val date = _state.value.date
        weeks.fetchIfUncached(owner, PortalWeek.containing(date))
        _state.value = buildState(owner, date, YearMonth.from(date))
    }

    fun authenticated(owner: String, session: PortalSession) {
        if (!isCurrentOwner(owner)) return
        weeks.saveSession(owner, session)
        val current = _state.value
        val date = current.takeIf { it.owner == owner }?.date ?: now().atZone(PORTAL_ZONE).toLocalDate()
        val month = current.takeIf { it.owner == owner }?.month ?: YearMonth.from(date)
        weeks.fetchIfUncached(owner, PortalWeek.containing(date))
        _state.value = buildState(owner, date, month)
    }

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
        val week = PortalWeek.containing(date)
        val snapshot = store.snapshot(owner, week)
        val target = QuickScheduleWeeks.RequestKey(owner, week)
        val activity = weeks.activity.value
        return State(
            owner = owner,
            date = date,
            month = month,
            monthDays = projectMonth(owner, month),
            snapshot = snapshot,
            dayCourses = snapshot?.courses
                .orEmpty()
                .filter { it.date == date.toString() }
                .sortedWith(compareBy({ it.startTime }, { it.endTime }, { it.sections }, { it.name })),
            loading = target in activity.inFlight,
            needsLogin = store.session(owner) == null,
            offline = !isOnline(),
            error = activity.errors[target],
        )
    }

    private fun projectMonth(owner: String, month: YearMonth): List<QuickCalendarDay> {
        val snapshots = mutableMapOf<PortalWeek, PortalWeekSnapshot?>()
        return (1..month.lengthOfMonth()).map { day ->
            val date = month.atDay(day)
            val week = PortalWeek.containing(date)
            val snapshot = snapshots.getOrPut(week) { store.snapshot(owner, week) }
            if (snapshot == null) {
                QuickCalendarDay(date, QuickCalendarDayStatus.UNSYNCED, 0)
            } else {
                val count = snapshot.courses.count { it.date == date.toString() }
                if (count == 0) QuickCalendarDay(date, QuickCalendarDayStatus.FREE, 0)
                else QuickCalendarDay(date, QuickCalendarDayStatus.HAS_COURSES, count)
            }
        }
    }
}
