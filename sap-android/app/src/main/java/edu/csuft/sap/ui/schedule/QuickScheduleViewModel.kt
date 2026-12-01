package edu.csuft.sap.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalIdentity
import edu.csuft.sap.data.schedule.PortalRequestException
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.PortalWeekSnapshot
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import edu.csuft.sap.di.Graph
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class QuickScheduleViewModel(
    private val store: QuickScheduleStore,
    private val fetchWeek: suspend (PortalSession, PortalWeek) -> List<PortalCourse>,
    private val now: () -> Instant,
) : ViewModel() {
    constructor() : this(
        Graph.quickScheduleStore,
        { session, week -> withContext(Dispatchers.IO) { Graph.quickScheduleClient.fetchWeek(session, week) } },
        Instant::now,
    )

    data class UiState(
        val owner: String? = null,
        val week: PortalWeek = PortalWeek.containing(Instant.now()),
        val selectedIdentity: String? = null,
        val identities: List<PortalIdentity> = emptyList(),
        val settings: ScheduleSettings = defaultQuickScheduleSettings,
        val snapshot: PortalWeekSnapshot? = null,
        val loading: Boolean = false,
        val needsLogin: Boolean = false,
        val error: String? = null,
    )

    private data class WeekRequest(val owner: String, val identity: String, val week: PortalWeek)

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()
    private val requests = mutableMapOf<WeekRequest, Job>()

    fun open(owner: String) {
        if (CurrentAccount.key != owner) return
        val identity = store.selectedIdentity(owner)
        val week = PortalWeek.containing(now())
        val current = _state.value
        if (current.owner == owner && current.selectedIdentity == identity && current.week == week) return
        if (current.owner != owner) close()
        load(owner, identity, week)
    }

    fun close() {
        val activeRequests = requests.values.toList()
        requests.clear()
        activeRequests.forEach { it.cancel() }
        _state.value = UiState()
    }

    fun authenticated(owner: String, session: PortalSession) {
        if (CurrentAccount.key != owner) return
        if (_state.value.owner != owner) close()
        store.saveSession(owner, session)
        val week = PortalWeek.containing(now())
        requests.remove(WeekRequest(owner, session.identity, week))?.cancel()
        load(owner, session.identity, week, force = true)
    }

    fun selectIdentity(owner: String, identity: String) {
        if (CurrentAccount.key != owner || _state.value.owner != owner) return
        if (_state.value.selectedIdentity == identity || !store.selectIdentity(owner, identity)) return
        load(owner, identity, PortalWeek.containing(now()))
    }

    fun saveSettings(owner: String, identity: String, settings: ScheduleSettings) {
        val current = _state.value
        if (CurrentAccount.key != owner || current.owner != owner || current.selectedIdentity != identity) return
        store.saveSettings(owner, identity, settings)
        _state.value = current.copy(settings = settings)
    }

    fun retry(owner: String) {
        val current = _state.value
        if (CurrentAccount.key != owner || current.owner != owner) return
        load(owner, current.selectedIdentity, PortalWeek.containing(now()), force = true)
    }

    private fun load(owner: String, identity: String?, week: PortalWeek, force: Boolean = false) {
        val cached = identity?.let { store.snapshot(owner, week, it) }
        val session = identity?.let { store.session(owner, it) }
        val key = identity?.let { WeekRequest(owner, it, week) }
        val active = key != null && key in requests
        val cachedOn = cached?.let { Instant.ofEpochMilli(it.updatedAtMillis).atZone(PORTAL_ZONE).toLocalDate() }
        val refresh = session != null && (force || cachedOn != now().atZone(PORTAL_ZONE).toLocalDate())
        _state.value = UiState(
            owner = owner,
            week = week,
            selectedIdentity = identity,
            identities = store.identities(owner),
            settings = identity?.let { store.settings(owner, it) } ?: defaultQuickScheduleSettings,
            snapshot = cached,
            loading = active || refresh,
            needsLogin = session == null,
        )
        if (key == null || session == null || active || !refresh) return

        val request = viewModelScope.launch(start = CoroutineStart.LAZY) {
            fun updateVisible(update: (UiState) -> UiState) {
                val current = _state.value
                if (current.owner == key.owner && current.selectedIdentity == key.identity && current.week == key.week) {
                    _state.value = update(current)
                }
            }

            try {
                val courses = fetchWeek(session, week)
                ensureActive()
                if (CurrentAccount.key != owner) return@launch
                val snapshot = store.saveWeek(owner, session, week, courses, now()) ?: return@launch
                updateVisible { it.copy(snapshot = snapshot, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                if (CurrentAccount.key != owner) return@launch
                val expired = (e as? PortalRequestException)?.sessionExpired == true
                if (expired) store.expireSession(owner, session)
                updateVisible {
                    it.copy(
                        loading = false,
                        needsLogin = expired,
                        error = (e as? PortalRequestException)?.userMessage ?: "获取本周课表失败，请检查网络后重试",
                    )
                }
            } finally {
                requests.remove(key, coroutineContext.job)
            }
        }
        requests[key] = request
        request.start()
    }
}
