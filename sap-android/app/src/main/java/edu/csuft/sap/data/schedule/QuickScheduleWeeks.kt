package edu.csuft.sap.data.schedule

import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 快速课表的读取端口：按学生账号会话请求目标周，由测试替身记录实际请求。 */
internal fun interface QuickPortal {
    suspend fun fetchWeek(session: PortalSession, week: PortalWeek): List<PortalCourse>
}

/**
 * 快速课表的翻周与周缓存状态。
 * 每次翻周先展示目标周缓存，再在联网且有会话时请求目标周；响应只回填发起请求时的账号与周，
 * 当前显示周由用户的选择决定。
 */
internal class QuickScheduleWeeks(
    private val store: QuickScheduleStore,
    private val portal: QuickPortal,
    private val scope: CoroutineScope,
    private val now: () -> Instant = Instant::now,
    private val isOnline: () -> Boolean = { true },
    private val isCurrentOwner: (String) -> Boolean = { true },
) {
    data class State(
        val week: PortalWeek,
        val today: LocalDate,
        val owner: String? = null,
        val selectedIdentity: String? = null,
        val identities: List<PortalIdentity> = emptyList(),
        val settings: ScheduleSettings = defaultQuickScheduleSettings,
        val snapshot: PortalWeekSnapshot? = null,
        val loading: Boolean = false,
        val needsLogin: Boolean = false,
        val offline: Boolean = false,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(emptyState())
    val state: StateFlow<State> = _state.asStateFlow()

    private data class RequestKey(val owner: String, val identity: String, val week: PortalWeek)

    private class PendingRequest(val id: Long, val job: Job)

    private val requests = mutableMapOf<RequestKey, PendingRequest>()
    private var requestId = 0L

    fun onForeground(owner: String) {
        if (!isCurrentOwner(owner)) return
        val identity = store.selectedIdentity(owner)
        val current = _state.value
        if (current.owner != owner) close()
        val sameStudent = current.owner == owner && current.selectedIdentity == identity
        checkCurrentWeek(owner, identity, keepDisplayedWeek = sameStudent)
    }

    fun show(owner: String, week: PortalWeek) {
        if (!isCurrentOwner(owner)) return
        display(owner, week, store.selectedIdentity(owner))
    }

    fun retry(owner: String) = show(owner, displayedWeek(owner))

    fun selectIdentity(owner: String, identity: String) {
        val current = _state.value
        if (!isCurrentOwner(owner) || current.owner != owner || current.selectedIdentity == identity) return
        if (store.selectIdentity(owner, identity)) checkCurrentWeek(owner, identity)
    }

    fun saveSettings(owner: String, identity: String, settings: ScheduleSettings) {
        val current = _state.value
        if (!isCurrentOwner(owner) || current.owner != owner || current.selectedIdentity != identity) return
        store.saveSettings(owner, identity, settings)
        _state.value = current.copy(settings = settings)
    }

    fun authenticated(owner: String, session: PortalSession) {
        if (!isCurrentOwner(owner)) return
        val current = _state.value
        if (current.owner != owner) close()
        store.saveSession(owner, session)
        requests.keys.filter { it.owner == owner && it.identity == session.identity }.forEach { key ->
            requests.remove(key)?.job?.cancel()
        }
        val week = if (current.owner == owner && current.selectedIdentity == session.identity) {
            current.week
        } else {
            PortalWeek.containing(now())
        }
        display(owner, week, session.identity)
    }

    fun close() {
        val activeRequests = requests.values.toList()
        requests.clear()
        activeRequests.forEach { it.job.cancel() }
        _state.value = emptyState()
    }

    private fun emptyState(): State {
        val today = now().atZone(PORTAL_ZONE).toLocalDate()
        return State(week = PortalWeek.containing(today), today = today)
    }

    private fun displayedWeek(owner: String): PortalWeek =
        _state.value.takeIf { it.owner == owner }?.week ?: PortalWeek.containing(now())

    private fun checkCurrentWeek(owner: String, identity: String?, keepDisplayedWeek: Boolean = false) {
        val today = now().atZone(PORTAL_ZONE).toLocalDate()
        val week = PortalWeek.containing(today)
        val cached = identity?.let { store.snapshot(owner, week, it) }
        val updatedOn = cached?.let { Instant.ofEpochMilli(it.updatedAtMillis).atZone(PORTAL_ZONE).toLocalDate() }
        val refresh = updatedOn == null || updatedOn.isBefore(today)
        if (keepDisplayedWeek && !refresh) {
            _state.value = _state.value.copy(
                today = today,
                offline = !isOnline(),
                needsLogin = store.session(owner, identity) == null,
            )
            return
        }
        display(owner, week, identity, today = today, cached = cached, refresh = refresh)
    }

    private fun display(
        owner: String,
        week: PortalWeek,
        identity: String?,
        today: LocalDate = now().atZone(PORTAL_ZONE).toLocalDate(),
        cached: PortalWeekSnapshot? = identity?.let { store.snapshot(owner, week, it) },
        refresh: Boolean = true,
    ) {
        val session = identity?.let { store.session(owner, it) }
        val active = identity != null && RequestKey(owner, identity, week) in requests
        _state.value = State(
            owner = owner,
            week = week,
            today = today,
            selectedIdentity = identity,
            identities = store.identities(owner),
            settings = identity?.let { store.settings(owner, it) } ?: defaultQuickScheduleSettings,
            snapshot = cached,
            loading = active,
            needsLogin = session == null,
            offline = !isOnline(),
        )
        if (session == null || _state.value.offline || !refresh) return
        request(owner, session, week)
    }

    private fun request(owner: String, session: PortalSession, week: PortalWeek) {
        val key = RequestKey(owner, session.identity, week)
        if (isShowing(key)) _state.value = _state.value.copy(loading = true)
        if (requests[key]?.job?.isActive == true) return

        val id = ++requestId
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val courses = portal.fetchWeek(session, week)
                if (requests[key]?.id != id) return@launch
                val snapshot = store.saveWeek(owner, session, week, courses, now())
                if (shouldUpdate(key)) {
                    _state.value = _state.value.copy(
                        snapshot = snapshot ?: _state.value.snapshot,
                        loading = false,
                        needsLogin = snapshot == null && store.session(owner, key.identity) == null,
                        error = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requests[key]?.id != id) return@launch
                val expired = (e as? PortalRequestException)?.sessionExpired == true
                if (expired) store.expireSession(owner, session)
                if (shouldUpdate(key)) {
                    _state.value = _state.value.copy(
                        loading = false,
                        needsLogin = expired || store.session(owner, key.identity) == null,
                        error = (e as? PortalRequestException)?.userMessage
                            ?: "获取该周课表失败，请检查网络后重试",
                    )
                }
            } finally {
                if (requests[key]?.id == id) requests.remove(key)
            }
        }
        requests[key] = PendingRequest(id, job)
        job.start()
    }

    private fun shouldUpdate(key: RequestKey) = isCurrentOwner(key.owner) && isShowing(key)

    private fun isShowing(key: RequestKey): Boolean {
        val current = _state.value
        return current.owner == key.owner && current.selectedIdentity == key.identity && current.week == key.week
    }
}
