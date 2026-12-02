package edu.csuft.sap.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalRequestException
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.PortalWeekSnapshot
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.QuickScheduleWeekCourses
import edu.csuft.sap.di.Graph
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class QuickScheduleViewModel internal constructor(
    private val store: QuickScheduleStore,
    private val fetchWeek: suspend (PortalSession, PortalWeek) -> List<PortalCourse>,
    private val currentAccountKey: () -> String?,
    private val clock: () -> Instant,
    private val calendarDates: () -> Map<String, String>,
    private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {
    constructor() : this(
        store = Graph.quickScheduleStore,
        fetchWeek = { session, week -> Graph.quickScheduleClient.fetchWeek(session, week) },
        currentAccountKey = { CurrentAccount.key },
        clock = Instant::now,
        calendarDates = { Graph.academicCalendarRepository.cached() },
        ioDispatcher = Dispatchers.IO,
    )

    data class UiState(
        val owner: String? = null,
        val identity: String? = null,
        val week: PortalWeek = PortalWeek.containing(Instant.now()),
        val snapshot: PortalWeekSnapshot? = null,
        val customCourses: List<CustomCourse> = emptyList(),
        val semesterStartDate: String? = null,
        val loading: Boolean = false,
        val needsLogin: Boolean = false,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState(week = PortalWeek.containing(clock())))
    val state = _state.asStateFlow()
    private var request: Job? = null

    fun open(owner: String) {
        val week = PortalWeek.containing(clock())
        if (_state.value.owner == owner && _state.value.week == week && _state.value.identity == store.selectedIdentity(owner)) return
        load(owner, week)
    }

    fun close() {
        request?.cancel()
        _state.value = UiState(week = PortalWeek.containing(clock()))
    }

    fun authenticated(owner: String, session: PortalSession) {
        if (currentAccountKey() != owner) return
        store.saveSession(owner, session)
        load(owner, PortalWeek.containing(clock()), force = true)
    }

    fun selectWeek(owner: String, week: PortalWeek) = load(owner, week, force = true)

    fun shiftWeek(owner: String, deltaWeeks: Long) {
        val base = _state.value.takeIf { it.owner == owner }?.week ?: PortalWeek.containing(clock())
        selectWeek(owner, PortalWeek(base.monday.plusWeeks(deltaWeeks)))
    }

    fun retry(owner: String) {
        val week = _state.value.takeIf { it.owner == owner }?.week ?: PortalWeek.containing(clock())
        load(owner, week, force = true)
    }

    fun upsertCustomCourse(owner: String, course: CustomCourse) =
        updateCustomCourses(owner) { store.upsertCustomCourse(owner, course) }

    fun deleteCustomCourse(owner: String, courseId: String) =
        updateCustomCourses(owner) { store.deleteCustomCourse(owner, courseId) }

    private fun updateCustomCourses(owner: String, update: () -> List<CustomCourse>?) {
        if (currentAccountKey() != owner) return
        val updated = update() ?: return
        if (_state.value.owner == owner) {
            _state.value = _state.value.copy(customCourses = updated)
        }
    }

    private fun isCurrentContext(owner: String, identity: String, week: PortalWeek): Boolean =
        _state.value.owner == owner && _state.value.identity == identity && _state.value.week == week

    private fun load(owner: String, week: PortalWeek, force: Boolean = false) {
        if (currentAccountKey() != owner) return
        request?.cancel()
        val identity = store.selectedIdentity(owner)
        val cached = store.snapshot(owner, week)
        val custom = store.customCourses(owner)
        val session = store.session(owner)
        val semesterStart = QuickScheduleWeekCourses.resolveSemesterStartDate(calendarDates(), week)
        _state.value = UiState(
            owner = owner,
            identity = identity,
            week = week,
            snapshot = cached,
            customCourses = custom,
            semesterStartDate = semesterStart,
            needsLogin = session == null,
        )
        if (session == null || (!force && cached != null)) return

        _state.value = _state.value.copy(loading = true)
        request = viewModelScope.launch {
            try {
                val courses = withContext(ioDispatcher) { fetchWeek(session, week) }
                if (currentAccountKey() != owner) return@launch
                val snapshot = store.saveWeek(owner, session, week, courses, clock()) ?: return@launch
                if (isCurrentContext(owner, session.identity, week)) {
                    _state.value = _state.value.copy(snapshot = snapshot, loading = false, error = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (currentAccountKey() != owner) return@launch
                val expired = (e as? PortalRequestException)?.sessionExpired == true
                if (expired) store.expireSession(owner, session)
                if (isCurrentContext(owner, session.identity, week)) {
                    _state.value = _state.value.copy(
                        loading = false,
                        needsLogin = expired,
                        error = (e as? PortalRequestException)?.userMessage ?: "获取本周课表失败，请检查网络后重试",
                    )
                }
            }
        }
    }
}
