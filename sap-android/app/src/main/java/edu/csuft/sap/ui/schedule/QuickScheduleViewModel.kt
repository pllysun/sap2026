package edu.csuft.sap.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.PortalRequestException
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.PortalWeekSnapshot
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import edu.csuft.sap.di.Graph
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class QuickScheduleViewModel : ViewModel() {
    data class UiState(
        val owner: String? = null,
        val week: PortalWeek = PortalWeek.containing(Instant.now()),
        val snapshot: PortalWeekSnapshot? = null,
        val loading: Boolean = false,
        val needsLogin: Boolean = false,
        val error: String? = null,
        val selectedIdentity: String? = null,
        val settings: ScheduleSettings = defaultQuickScheduleSettings,
        val periodTimes: List<Period>? = null,
    )

    private val store = Graph.quickScheduleStore
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()
    private var request: Job? = null

    fun open(owner: String) {
        val week = PortalWeek.containing(Instant.now())
        if (_state.value.owner == owner && _state.value.week == week) return
        load(owner, week)
    }

    fun close() {
        request?.cancel()
        _state.value = UiState()
    }

    fun authenticated(owner: String, session: PortalSession) {
        if (CurrentAccount.key != owner) return
        store.saveSession(owner, session)
        retry(owner)
    }

    fun retry(owner: String) = load(owner, PortalWeek.containing(Instant.now()), force = true)

    fun saveSettings(owner: String, identity: String, settings: ScheduleSettings) {
        val current = _state.value
        if (CurrentAccount.key != owner || current.owner != owner || current.selectedIdentity != identity) return
        store.saveSettings(owner, identity, settings)
        _state.value = current.copy(settings = settings)
    }

    fun savePeriodTimes(owner: String, identity: String, periods: List<Period>) {
        val current = _state.value
        if (CurrentAccount.key != owner || current.owner != owner || current.selectedIdentity != identity) return
        store.savePeriodTimes(owner, identity, periods)
        _state.value = current.copy(periodTimes = periods)
    }

    private fun load(owner: String, week: PortalWeek, force: Boolean = false) {
        if (CurrentAccount.key != owner) return
        request?.cancel()
        val cached = store.snapshot(owner, week)
        val session = store.session(owner)
        val identity = store.selectedIdentity(owner)
        _state.value = UiState(
            owner = owner,
            week = week,
            snapshot = cached,
            needsLogin = session == null,
            selectedIdentity = identity,
            settings = identity?.let { store.settings(owner, it) } ?: defaultQuickScheduleSettings,
            periodTimes = identity?.let { store.periodTimes(owner, it) },
        )
        if (session == null || (!force && cached != null)) return

        _state.value = _state.value.copy(loading = true)
        request = viewModelScope.launch {
            try {
                val courses = withContext(Dispatchers.IO) { Graph.quickScheduleClient.fetchWeek(session, week) }
                if (CurrentAccount.key != owner) return@launch
                val snapshot = store.saveWeek(owner, session, week, courses, Instant.now()) ?: return@launch
                _state.value = _state.value.copy(snapshot = snapshot, loading = false)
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
