package edu.csuft.sap.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickPortal
import edu.csuft.sap.data.schedule.QuickScheduleCopy
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.QuickScheduleDateView
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.di.Graph
import java.time.LocalDate
import java.time.YearMonth
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 把快速课表的翻周状态接到应用依赖和 ViewModel 生命周期上。 */
internal class QuickScheduleViewModel(
    storeProvider: () -> QuickScheduleStore,
    fetchWeek: suspend (PortalSession, PortalWeek) -> List<PortalCourse>,
    now: () -> Instant = Instant::now,
    isOnline: () -> Boolean = { true },
    isCurrentOwner: (String) -> Boolean = { CurrentAccount.key == it },
    cachedCalendar: () -> Map<String, String> = { emptyMap() },
    refreshCalendar: suspend () -> Map<String, String> = { cachedCalendar() },
) : ViewModel() {
    constructor() : this(
        storeProvider = { Graph.quickScheduleStore },
        fetchWeek = { session, week -> withContext(Dispatchers.IO) { Graph.quickScheduleClient.fetchWeek(session, week) } },
        now = Instant::now,
        isOnline = { ConnectivityState.online },
        isCurrentOwner = { CurrentAccount.key == it },
        cachedCalendar = { Graph.academicCalendarRepository.cached() },
        refreshCalendar = { Graph.academicCalendarRepository.dates() },
    )

    private val store = storeProvider()
    private val weeks = QuickScheduleWeeks(
        store = store,
        portal = QuickPortal { session, week -> fetchWeek(session, week) },
        scope = viewModelScope,
        now = now,
        isOnline = isOnline,
        isCurrentOwner = isCurrentOwner,
        cachedCalendar = cachedCalendar,
        refreshCalendar = refreshCalendar,
    )

    private val dateView = QuickScheduleDateView(store, weeks, viewModelScope, now, isOnline, isCurrentOwner)

    val state = weeks.state
    val syncRevision = weeks.syncRevision
    val calendarState = dateView.state

    fun onForeground(owner: String) = weeks.onForeground(owner)

    fun show(owner: String, week: PortalWeek) = weeks.show(owner, week)

    fun previewWeek(visible: QuickScheduleWeeks.State, week: PortalWeek) = weeks.previewWeek(visible, week)

    fun shiftWeek(owner: String, deltaWeeks: Long) {
        val current = state.value.takeIf { it.owner == owner }?.week ?: PortalWeek.onDate(state.value.today)
        weeks.show(owner, PortalWeek(current.monday.plusWeeks(deltaWeeks)))
    }

    fun goToCurrentWeek(owner: String) = weeks.goToCurrentWeek(owner)

    fun selectTerm(owner: String, term: String) = weeks.selectTerm(owner, term)

    fun selectTeachingWeek(owner: String, teachingWeek: Int) = weeks.selectTeachingWeek(owner, teachingWeek)

    fun updateTermSettings(owner: String, manualStartDate: String?, totalWeeks: Int) =
        weeks.updateTermSettings(owner, manualStartDate, totalWeeks)

    fun refreshDisplayedWeek(owner: String) = weeks.refreshDisplayedWeek(owner)

    fun beginLogin(owner: String) = weeks.beginLogin(owner)

    fun authenticated(attempt: QuickScheduleStore.LoginAttempt, session: PortalSession) =
        weeks.authenticated(attempt, session)

    fun removeIdentity(owner: String, identity: String) = weeks.removeIdentity(owner, identity)

    fun editCourse(
        owner: String,
        target: PortalCourse,
        edit: PortalCourseEdit,
        week: PortalWeek = state.value.week,
        identity: String? = state.value.identity,
    ) = weeks.editCourse(owner, target, edit, week, identity)

    fun hideCourse(
        owner: String,
        target: PortalCourse,
        week: PortalWeek = state.value.week,
        identity: String? = state.value.identity,
    ) = weeks.hideCourse(owner, target, week, identity)

    fun restoreCourse(
        owner: String,
        target: PortalCourse,
        week: PortalWeek = state.value.week,
        identity: String? = state.value.identity,
    ) = weeks.restoreCourse(owner, target, week, identity)

    fun restoreWeek(owner: String) =
        weeks.restoreWeek(owner)

    fun upsertCustomCourse(owner: String, course: CustomCourse) =
        weeks.upsertCustomCourse(owner, course)

    fun deleteCustomCourse(owner: String, courseId: String) =
        weeks.deleteCustomCourse(owner, courseId)

    fun selectIdentity(owner: String, identity: String) = weeks.selectIdentity(owner, identity)

    fun saveSettings(owner: String, identity: String, settings: ScheduleSettings) =
        weeks.saveSettings(owner, identity, settings)

    fun resetAppearance(owner: String, identity: String, fallback: ScheduleSettings) =
        weeks.resetAppearance(owner, identity, fallback)

    fun savePeriodTimes(owner: String, identity: String, periods: List<Period>) =
        weeks.savePeriodTimes(owner, identity, periods)

    fun prepareCopy(owner: String) = weeks.prepareCopy(owner)

    fun saveCopy(owner: String, identity: String, copy: QuickScheduleCopy) =
        weeks.saveCopy(owner, identity, copy)

    fun updateCopyCourse(
        owner: String,
        identity: String,
        copyId: String,
        monday: String,
        courseId: String,
        course: CustomCourse?,
    ) = weeks.updateCopyCourse(owner, identity, copyId, monday, courseId, course)

    fun openCalendarMonth(owner: String, month: YearMonth) = dateView.openMonth(owner, month)

    fun selectCalendarDate(owner: String, date: LocalDate) = dateView.selectDate(owner, date)

    fun retryCalendarDate(owner: String) = dateView.retryDate(owner)

    fun authenticatedCalendar(attempt: QuickScheduleStore.LoginAttempt, session: PortalSession) =
        dateView.authenticated(attempt, session)

    fun close() {
        weeks.close()
        dateView.close()
    }
}
