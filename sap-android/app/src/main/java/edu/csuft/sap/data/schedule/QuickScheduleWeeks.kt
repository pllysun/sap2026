package edu.csuft.sap.data.schedule

import java.time.Instant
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
        val owner: String? = null,
        val snapshot: PortalWeekSnapshot? = null,
        val loading: Boolean = false,
        val needsLogin: Boolean = false,
        val offline: Boolean = false,
        val error: String? = null,
    )

    internal data class RequestKey(val owner: String, val week: PortalWeek)

    data class SyncActivity(
        val revision: Long = 0L,
        val inFlight: Set<RequestKey> = emptySet(),
        val errors: Map<RequestKey, String> = emptyMap(),
    )

    private val _state = MutableStateFlow(State(week = PortalWeek.containing(now())))
    val state: StateFlow<State> = _state.asStateFlow()

    private val _activity = MutableStateFlow(SyncActivity())
    val activity: StateFlow<SyncActivity> = _activity.asStateFlow()

    private class PendingRequest(val id: Long, val job: Job)

    private val requests = mutableMapOf<RequestKey, PendingRequest>()
    private var requestId = 0L

    fun open(owner: String) {
        // 同一账号重新进入页面时保留学生正在浏览的周；若该周仍未缓存且已具备联网与会话条件则补拉一次。
        val current = _state.value
        if (current.owner == owner) {
            if (current.snapshot == null && !current.loading && isOnline() && store.session(owner) != null) {
                display(owner, current.week)
            }
            return
        }
        display(owner, PortalWeek.containing(now()))
    }

    fun show(owner: String, week: PortalWeek) = display(owner, week)

    /** 仅当目标周没有本机缓存且联网有会话时才发起单周请求，不改变周课表当前浏览的周。 */
    fun fetchIfUncached(owner: String, week: PortalWeek) {
        if (!isCurrentOwner(owner)) return
        if (store.snapshot(owner, week) != null) return
        if (!isOnline()) return
        val session = store.session(owner) ?: return
        request(owner, session, week)
    }

    fun retry(owner: String) = display(owner, displayedWeek(owner))

    /** 保存门户会话并同步刷新周课表快照与错误状态，由周课表或日历按需发起请求。 */
    fun saveSession(owner: String, session: PortalSession) {
        if (!isCurrentOwner(owner)) return
        store.saveSession(owner, session)
        cancelRequests(owner)
        val current = _state.value
        if (current.owner == owner) {
            _state.value = current.copy(
                snapshot = store.snapshot(owner, current.week),
                loading = false,
                needsLogin = false,
                error = null,
            )
        }
        bumpActivity { activity ->
            activity.copy(
                inFlight = activity.inFlight.filterNot { it.owner == owner }.toSet(),
                errors = activity.errors.filterKeys { it.owner != owner },
            )
        }
    }

    /** 门户登录成功后接入该账号，并重新请求当前正在显示的周。 */
    fun authenticated(owner: String, session: PortalSession) {
        if (!isCurrentOwner(owner)) return
        saveSession(owner, session)
        display(owner, displayedWeek(owner))
    }

    fun close() {
        requests.values.forEach { it.job.cancel() }
        requests.clear()
        _state.value = State(week = PortalWeek.containing(now()))
        _activity.value = SyncActivity(revision = _activity.value.revision + 1)
    }

    private fun displayedWeek(owner: String): PortalWeek =
        _state.value.takeIf { it.owner == owner }?.week ?: PortalWeek.containing(now())

    private fun cancelRequests(owner: String) {
        requests.keys.filter { it.owner == owner }.forEach { key ->
            requests.remove(key)?.job?.cancel()
        }
    }

    private fun display(owner: String, week: PortalWeek) {
        if (!isCurrentOwner(owner)) return
        val cached = store.snapshot(owner, week)
        val session = store.session(owner)
        _state.value = State(
            owner = owner,
            week = week,
            snapshot = cached,
            needsLogin = session == null,
            offline = !isOnline(),
        )
        if (session == null || _state.value.offline) return
        request(owner, session, week)
    }

    private fun request(owner: String, session: PortalSession, week: PortalWeek) {
        if (isShowing(owner, week)) _state.value = _state.value.copy(loading = true)
        val key = RequestKey(owner, week)
        if (requests[key]?.job?.isActive == true) return

        val id = ++requestId
        bumpActivity { current ->
            current.copy(
                inFlight = current.inFlight + key,
                errors = current.errors - key,
            )
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val courses = portal.fetchWeek(session, week)
                if (requests[key]?.id != id) return@launch
                val snapshot = store.saveWeek(owner, session, week, courses, now())
                if (shouldUpdate(owner, week)) {
                    _state.value = _state.value.copy(
                        snapshot = snapshot ?: _state.value.snapshot,
                        loading = false,
                        needsLogin = false,
                        error = null,
                    )
                }
                bumpActivity { current ->
                    current.copy(
                        inFlight = current.inFlight - key,
                        errors = current.errors - key,
                    )
                }
            } catch (e: CancellationException) {
                if (requests[key]?.id == id) {
                    bumpActivity { current -> current.copy(inFlight = current.inFlight - key) }
                }
                throw e
            } catch (e: Exception) {
                if (requests[key]?.id != id) return@launch
                val expired = (e as? PortalRequestException)?.sessionExpired == true
                if (expired) store.expireSession(owner, session)
                val message = (e as? PortalRequestException)?.userMessage
                    ?: "获取该周课表失败，请检查网络后重试"
                if (shouldUpdate(owner, week)) {
                    _state.value = _state.value.copy(
                        loading = false,
                        needsLogin = expired || store.session(owner) == null,
                        error = message,
                    )
                }
                bumpActivity { current ->
                    current.copy(
                        inFlight = current.inFlight - key,
                        errors = current.errors + (key to message),
                    )
                }
            } finally {
                if (requests[key]?.id == id) requests.remove(key)
            }
        }
        requests[key] = PendingRequest(id, job)
        job.start()
    }

    private fun bumpActivity(update: (SyncActivity) -> SyncActivity) {
        val current = _activity.value
        _activity.value = update(current).copy(revision = current.revision + 1)
    }

    private fun shouldUpdate(owner: String, week: PortalWeek) =
        isCurrentOwner(owner) && isShowing(owner, week)

    private fun isShowing(owner: String, week: PortalWeek) =
        _state.value.owner == owner && _state.value.week == week
}
