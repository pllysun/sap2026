package edu.csuft.sap.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalCourseOverride
import edu.csuft.sap.data.schedule.PortalRequestException
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.PortalWeekSnapshot
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.ResolvedPortalWeek
import edu.csuft.sap.data.schedule.resolvePortalWeek
import edu.csuft.sap.di.Graph
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class QuickScheduleViewModel(
    private val storeProvider: () -> QuickScheduleStore,
    private val fetchWeek: suspend (PortalSession, PortalWeek) -> List<PortalCourse>,
    private val now: () -> Instant = Instant::now,
) : ViewModel() {
    constructor() : this(
        storeProvider = { Graph.quickScheduleStore },
        fetchWeek = { session, week -> withContext(Dispatchers.IO) { Graph.quickScheduleClient.fetchWeek(session, week) } },
        now = Instant::now,
    )

    data class UiState(
        val owner: String? = null,
        val week: PortalWeek = PortalWeek.containing(Instant.now()),
        val snapshot: PortalWeekSnapshot? = null,
        val overrides: List<PortalCourseOverride> = emptyList(),
        val loading: Boolean = false,
        val needsLogin: Boolean = false,
        val error: String? = null,
    ) {
        val resolved: ResolvedPortalWeek
            get() = resolvePortalWeek(snapshot?.courses.orEmpty(), overrides)
    }

    private val store: QuickScheduleStore get() = storeProvider()
    private val _state = MutableStateFlow(UiState(week = PortalWeek.containing(now())))
    val state = _state.asStateFlow()
    private var request: Job? = null

    fun open(owner: String) {
        val week = PortalWeek.containing(now())
        if (_state.value.owner == owner && _state.value.week == week) return
        load(owner, week)
    }

    fun close() {
        request?.cancel()
        _state.value = UiState(week = PortalWeek.containing(now()))
    }

    fun authenticated(owner: String, session: PortalSession) {
        if (CurrentAccount.key != owner) return
        store.saveSession(owner, session)
        retry(owner)
    }

    fun retry(owner: String) = load(owner, PortalWeek.containing(now()), force = true)

    fun editCourse(owner: String, target: PortalCourse, edit: PortalCourseEdit) =
        updateOverrides(owner) { week -> store.saveOverride(owner, week, target, edit) }

    fun hideCourse(owner: String, target: PortalCourse) =
        updateOverrides(owner) { week -> store.hideCourse(owner, week, target) }

    fun restoreCourse(owner: String, target: PortalCourse) =
        updateOverrides(owner) { week -> store.restoreCourse(owner, week, target) }

    fun restoreWeek(owner: String) =
        updateOverrides(owner) { week -> store.restoreWeek(owner, week) }

    private fun updateOverrides(owner: String, mutate: (PortalWeek) -> List<PortalCourseOverride>) {
        if (CurrentAccount.key != owner || _state.value.owner != owner) return
        _state.value = _state.value.copy(overrides = mutate(_state.value.week))
    }

    private fun load(owner: String, week: PortalWeek, force: Boolean = false) {
        if (CurrentAccount.key != owner) return
        request?.cancel()
        val cached = store.snapshot(owner, week)
        val overrides = store.overrides(owner, week)
        val session = store.session(owner)
        _state.value = UiState(owner, week, cached, overrides, needsLogin = session == null)
        if (session == null || (!force && cached != null)) return

        _state.value = _state.value.copy(loading = true)
        request = viewModelScope.launch {
            try {
                val courses = fetchWeek(session, week)
                if (CurrentAccount.key != owner) return@launch
                val snapshot = store.saveWeek(owner, session, week, courses, now()) ?: return@launch
                _state.value = _state.value.copy(
                    snapshot = snapshot,
                    overrides = store.overrides(owner, week),
                    loading = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (CurrentAccount.key != owner) return@launch
                val expired = (e as? PortalRequestException)?.sessionExpired == true
                if (expired) store.expireSession(owner, session)
                _state.value = _state.value.copy(
                    loading = false,
                    needsLogin = expired,
                    error = (e as? PortalRequestException)?.userMessage ?: "获取本周课表失败，请检查网络后重试",
                )
            }
        }
    }
}
