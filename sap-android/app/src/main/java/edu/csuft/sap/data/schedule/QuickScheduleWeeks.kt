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
    private val cachedCalendar: () -> Map<String, String> = { emptyMap() },
    private val refreshCalendar: suspend () -> Map<String, String> = { cachedCalendar() },
) {
    data class State(
        val week: PortalWeek,
        val today: LocalDate,
        val owner: String? = null,
        val identity: String? = null,
        val snapshot: PortalWeekSnapshot? = null,
        val overrides: List<PortalCourseOverride> = emptyList(),
        val customCourses: List<CustomCourse> = emptyList(),
        val copies: List<QuickScheduleCopy> = emptyList(),
        val loading: Boolean = false,
        val needsLogin: Boolean = false,
        val hasIdentity: Boolean = false,
        val offline: Boolean = false,
        val error: String? = null,
        val calendar: QuickCalendarDisplay = QuickCalendarDisplay(),
        val students: List<PortalIdentity> = emptyList(),
        val settings: ScheduleSettings? = null,
        val periodTimes: List<Period>? = null,
    ) {
        val resolved: ResolvedPortalWeek
            get() = resolvePortalWeek(snapshot?.courses.orEmpty(), overrides)
        val semesterStartDate: String?
            get() = calendar.startDate?.toString()
    }

    private val _state = MutableStateFlow(emptyState())
    val state: StateFlow<State> = _state.asStateFlow()

    private data class RequestKey(val owner: String, val identity: String, val week: PortalWeek)

    private class PendingRequest(val id: Long, val job: Job)

    private val requests = mutableMapOf<RequestKey, PendingRequest>()
    private var requestId = 0L
    private val syncErrors = mutableMapOf<RequestKey, String>()
    private val _syncRevision = MutableStateFlow(0L)
    val syncRevision = _syncRevision.asStateFlow()
    private var sharedCalendar: Map<String, String> = emptyMap()
    private var selectedTerm: String? = null
    private var calendarJob: Job? = null

    fun onForeground(owner: String) {
        if (!isCurrentOwner(owner)) return
        val current = _state.value
        val sameOwner = current.owner == owner
        if (!sameOwner) {
            close()
            sharedCalendar = cachedCalendar()
        }
        val sameStudent = sameOwner && current.identity == store.selectedIdentity(owner)
        checkCurrentWeek(owner, keepDisplayedWeek = sameStudent)
        syncSharedCalendar(owner)
    }

    private fun checkCurrentWeek(owner: String, keepDisplayedWeek: Boolean = false) {
        val today = today()
        val week = PortalWeek.onDate(today)
        val updatedOn = store.snapshot(owner, week)?.let {
            Instant.ofEpochMilli(it.updatedAtMillis).atZone(PORTAL_ZONE).toLocalDate()
        }
        val refresh = updatedOn == null || updatedOn.isBefore(today)
        if (keepDisplayedWeek && !refresh) {
            _state.value = _state.value.copy(
                today = today,
                offline = !isOnline(),
                needsLogin = store.session(owner) == null,
            )
            return
        }
        selectedTerm = null
        display(owner, week, refresh = refresh)
    }

    private fun emptyState(): State {
        val today = today()
        return State(week = PortalWeek.onDate(today), today = today)
    }

    fun show(owner: String, week: PortalWeek) {
        if (!isCurrentOwner(owner)) return
        selectedTerm = null
        display(owner, week)
    }

    fun previewWeek(visible: State, week: PortalWeek): State {
        val owner = visible.owner ?: return visible.copy(week = week)
        val identity = visible.identity
        val cache = store.cachedSchedule(owner)?.takeIf { it.identity == identity }
        val key = week.monday.toString()
        return visible.copy(
            week = week,
            snapshot = cache?.weeks?.get(key),
            overrides = cache?.overrides?.get(key).orEmpty(),
            loading = identity != null && isSyncing(owner, identity, week),
            error = identity?.let { syncError(owner, it, week) },
            calendar = QuickScheduleCalendar.resolve(
                sharedCalendar, cache?.termSettings.orEmpty(), null, week, visible.today,
            ),
        )
    }

    fun fetchIfUncached(owner: String, week: PortalWeek) {
        if (!isCurrentOwner(owner) || !isOnline() || store.snapshot(owner, week) != null) return
        val session = store.session(owner) ?: return
        request(owner, session, week)
    }

    fun isSyncing(owner: String, identity: String, week: PortalWeek) =
        requests[RequestKey(owner, identity, week)]?.job?.isActive == true

    fun syncError(owner: String, identity: String, week: PortalWeek) =
        syncErrors[RequestKey(owner, identity, week)]

    fun calendarFor(owner: String, week: PortalWeek, termSettings: Map<String, QuickTermSettings>): QuickCalendarDisplay {
        val visible = _state.value
        if (visible.owner == owner && visible.week == week) return visible.calendar
        return QuickScheduleCalendar.resolve(
            sharedCalendar.ifEmpty(cachedCalendar), termSettings, null, week, week.monday,
        )
    }

    fun goToCurrentWeek(owner: String) {
        if (!isCurrentOwner(owner)) return
        selectedTerm = null
        display(owner, PortalWeek.containing(now()))
    }

    fun selectTerm(owner: String, term: String) {
        if (!isCurrentOwner(owner)) return
        selectedTerm = term
        val targetWeek = QuickScheduleCalendar.targetWeekForTerm(
            sharedCalendar = sharedCalendar,
            personalSettings = store.termSettings(owner),
            term = term,
            today = today(),
        ) ?: displayedWeek(owner)
        display(owner, targetWeek)
    }

    fun selectTeachingWeek(owner: String, teachingWeek: Int) {
        if (!isCurrentOwner(owner)) return
        val resolved = resolveCalendar(owner, displayedWeek(owner))
        val startDate = resolved.startDate ?: return
        val target = QuickScheduleCalendar.weekForTeachingWeek(
            startDate = startDate,
            teachingWeek = teachingWeek.coerceIn(1, resolved.totalWeeks),
        )
        display(owner, target)
    }

    fun updateTermSettings(owner: String, manualStartDate: String?, totalWeeks: Int) {
        if (!isCurrentOwner(owner)) return
        val week = displayedWeek(owner)
        val resolved = resolveCalendar(owner, week)
        if (resolved.selectedTerm != null) selectedTerm = resolved.selectedTerm
        val termKey = QuickScheduleCalendar.settingsKeyFor(resolved.selectedTerm)
        store.saveTermSettings(owner, termKey, QuickTermSettings(manualStartDate, totalWeeks))
        if (_state.value.owner == owner) {
            _state.value = _state.value.copy(calendar = resolveCalendar(owner, week))
        }
    }

    fun refreshDisplayedWeek(owner: String) {
        if (!isCurrentOwner(owner) || _state.value.owner != owner) return
        display(owner, _state.value.week)
        if (sharedCalendar.isEmpty()) syncSharedCalendar(owner)
    }

    fun editCourse(
        owner: String,
        target: PortalCourse,
        edit: PortalCourseEdit,
        week: PortalWeek = _state.value.week,
        identity: String? = _state.value.identity,
    ) = updateOverrides(owner, week, identity) { store.saveOverride(owner, it, target, edit) }

    fun hideCourse(
        owner: String,
        target: PortalCourse,
        week: PortalWeek = _state.value.week,
        identity: String? = _state.value.identity,
    ) = updateOverrides(owner, week, identity) { store.hideCourse(owner, it, target) }

    fun restoreCourse(
        owner: String,
        target: PortalCourse,
        week: PortalWeek = _state.value.week,
        identity: String? = _state.value.identity,
    ) = updateOverrides(owner, week, identity) { store.restoreCourse(owner, it, target) }

    fun restoreWeek(owner: String) =
        updateOverrides(owner) { week -> store.restoreWeek(owner, week) }

    fun upsertCustomCourse(owner: String, course: CustomCourse) =
        updateCustomCourses(owner) { store.upsertCustomCourse(owner, course) }

    fun deleteCustomCourse(owner: String, courseId: String) =
        updateCustomCourses(owner) { store.deleteCustomCourse(owner, courseId) }

    fun prepareCopy(owner: String): QuickScheduleCopy? {
        val current = _state.value
        val identity = current.identity ?: return null
        if (current.owner != owner || !isCurrentOwner(owner)) return null
        return store.prepareCopy(owner, identity, current.calendar, current.week, PortalWeek.containing(now()))
    }

    fun saveCopy(owner: String, identity: String, copy: QuickScheduleCopy): Boolean =
        updateCopies(owner, identity) { store.saveCopy(owner, identity, copy) }

    fun updateCopyCourse(
        owner: String,
        identity: String,
        copyId: String,
        monday: String,
        courseId: String,
        course: CustomCourse?,
    ): Boolean = updateCopies(owner, identity) {
        store.updateCopyCourse(owner, identity, copyId, monday, courseId, course)
    }

    private fun updateCopies(
        owner: String,
        identity: String,
        update: () -> List<QuickScheduleCopy>?,
    ): Boolean {
        val current = _state.value
        if (current.owner != owner || current.identity != identity || !isCurrentOwner(owner)) return false
        val updated = update() ?: return false
        _state.value = current.copy(copies = updated)
        return true
    }

    private fun updateOverrides(
        owner: String,
        week: PortalWeek = _state.value.week,
        identity: String? = _state.value.identity,
        mutate: (PortalWeek) -> List<PortalCourseOverride>,
    ) {
        val current = _state.value
        if (!isCurrentOwner(owner) || current.owner != owner || identity == null ||
            store.selectedIdentity(owner) != identity
        ) return
        val overrides = mutate(week)
        if (current.week == week && current.identity == identity) {
            _state.value = current.copy(overrides = overrides)
        } else {
            _syncRevision.value++
        }
    }

    private fun updateCustomCourses(owner: String, update: () -> List<CustomCourse>?) {
        if (!isCurrentOwner(owner)) return
        val updated = update() ?: return
        if (_state.value.owner == owner) {
            _state.value = _state.value.copy(customCourses = updated)
        }
    }

    fun selectIdentity(owner: String, identity: String) {
        if (!isCurrentOwner(owner) || store.selectedIdentity(owner) == identity) return
        if (!store.selectIdentity(owner, identity)) return
        checkCurrentWeek(owner)
    }

    fun saveSettings(owner: String, identity: String, settings: ScheduleSettings): Boolean {
        val current = _state.value
        if (!isCurrentOwner(owner) || current.owner != owner || current.identity != identity) return false
        if (!store.saveSettings(owner, identity, settings)) return false
        _state.value = current.copy(settings = settings)
        return true
    }

    fun resetAppearance(owner: String, identity: String, fallback: ScheduleSettings): Boolean {
        val current = _state.value
        if (!isCurrentOwner(owner) || current.owner != owner || current.identity != identity) return false
        val saved = store.settings(owner, identity) ?: current.settings ?: fallback
        return saveSettings(owner, identity, saved.withDefaultQuickAppearance())
    }

    fun savePeriodTimes(owner: String, identity: String, periods: List<Period>) {
        val current = _state.value
        if (!isCurrentOwner(owner) || current.owner != owner || current.identity != identity) return
        store.savePeriodTimes(owner, identity, periods)
        _state.value = current.copy(periodTimes = periods)
    }

    fun beginLogin(owner: String) = store.beginLogin(owner)

    /** 门户登录成功后接入该账号；切换学生时定位本周。 */
    fun authenticated(attempt: QuickScheduleStore.LoginAttempt, session: PortalSession): Boolean {
        val owner = attempt.owner
        if (!isCurrentOwner(owner) || !store.saveSession(attempt, session)) return false
        val current = _state.value
        if (current.owner != owner) close()
        cancelRequests(owner, session.identity)
        val sameStudent = current.owner == owner && current.identity == session.identity
        if (!sameStudent) selectedTerm = null
        display(owner, if (sameStudent) current.week else PortalWeek.containing(now()))
        return true
    }

    fun removeIdentity(owner: String, identity: String): Boolean {
        val current = _state.value
        if (!isCurrentOwner(owner) || current.owner != owner || !store.removeIdentity(owner, identity)) return false
        cancelRequests(owner, identity)
        if (current.identity == identity) {
            checkCurrentWeek(owner)
        } else {
            _state.value = current.copy(students = store.identities(owner))
        }
        return true
    }

    fun close() {
        requests.values.forEach { it.job.cancel() }
        requests.clear()
        syncErrors.clear()
        _syncRevision.value++
        calendarJob?.cancel()
        calendarJob = null
        selectedTerm = null
        _state.value = emptyState()
    }

    private fun displayedWeek(owner: String): PortalWeek =
        _state.value.takeIf { it.owner == owner }?.week ?: PortalWeek.containing(now())

    private fun cancelRequests(owner: String, identity: String) {
        requests.keys.filter { it.owner == owner && it.identity == identity }.forEach { key ->
            requests.remove(key)?.job?.cancel()
        }
        syncErrors.keys.removeAll { it.owner == owner && it.identity == identity }
        _syncRevision.value++
    }

    private fun display(owner: String, week: PortalWeek, refresh: Boolean = true) {
        if (!isCurrentOwner(owner)) return
        if (sharedCalendar.isEmpty()) sharedCalendar = cachedCalendar()
        val identity = store.selectedIdentity(owner)
        val cached = store.snapshot(owner, week)
        val overrides = store.overrides(owner, week)
        val customCourses = store.customCourses(owner)
        val session = store.session(owner)
        val calendar = resolveCalendar(owner, week)
        _state.value = State(
            owner = owner,
            identity = identity,
            week = week,
            today = today(),
            snapshot = cached,
            overrides = overrides,
            customCourses = customCourses,
            copies = identity?.let { store.copies(owner, it) }.orEmpty(),
            loading = session != null && requests[RequestKey(owner, session.identity, week)]?.job?.isActive == true,
            needsLogin = session == null,
            hasIdentity = identity != null,
            offline = !isOnline(),
            calendar = calendar,
            students = store.identities(owner),
            settings = identity?.let { store.settings(owner, it) },
            periodTimes = identity?.let { store.periodTimes(owner, it) },
        )
        if (!refresh || session == null || _state.value.offline) return
        request(owner, session, week)
    }

    private fun syncSharedCalendar(owner: String) {
        calendarJob?.cancel()
        if (!isOnline()) return
        calendarJob = scope.launch {
            val latest = runCatching { refreshCalendar() }.getOrElse { return@launch }
            sharedCalendar = latest
            if (isCurrentOwner(owner) && _state.value.owner == owner) {
                _state.value = _state.value.copy(calendar = resolveCalendar(owner, _state.value.week))
            }
        }
    }

    private fun resolveCalendar(owner: String, week: PortalWeek): QuickCalendarDisplay =
        QuickScheduleCalendar.resolve(
            sharedCalendar = sharedCalendar,
            personalSettings = store.termSettings(owner),
            selectedTerm = selectedTerm,
            week = week,
            today = today(),
        )

    private fun today() = now().atZone(PORTAL_ZONE).toLocalDate()

    private fun request(owner: String, session: PortalSession, week: PortalWeek) {
        if (isShowing(owner, session.identity, week)) _state.value = _state.value.copy(loading = true)
        val key = RequestKey(owner, session.identity, week)
        if (requests[key]?.job?.isActive == true) return

        syncErrors.remove(key)
        val id = ++requestId
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val courses = portal.fetchWeek(session, week)
                if (requests[key]?.id != id) return@launch
                val snapshot = store.saveWeek(owner, session, week, courses, now())
                if (snapshot != null && shouldUpdate(owner, session.identity, week)) {
                    _state.value = _state.value.copy(
                        snapshot = snapshot,
                        overrides = store.overrides(owner, week),
                        loading = false,
                        needsLogin = false,
                        error = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requests[key]?.id != id) return@launch
                val portalError = e as? PortalRequestException
                if (portalError?.sessionExpired == true) {
                    if (!store.expireSession(owner, session)) return@launch
                    cancelRequests(owner, session.identity)
                    syncErrors[key] = portalError.userMessage
                    _syncRevision.value++
                    if (isCurrentOwner(owner) && _state.value.owner == owner && _state.value.identity == session.identity) {
                        _state.value = _state.value.copy(loading = false, needsLogin = true, error = portalError.userMessage)
                    }
                } else {
                    val message = portalError?.userMessage ?: "获取该周课表失败，请检查网络后重试"
                    syncErrors[key] = message
                    if (shouldUpdate(owner, session.identity, week)) {
                        _state.value = _state.value.copy(loading = false, error = message)
                    }
                }
            } finally {
                if (requests[key]?.id == id) {
                    requests.remove(key)
                    _syncRevision.value++
                }
            }
        }
        requests[key] = PendingRequest(id, job)
        job.start()
        _syncRevision.value++
    }

    private fun shouldUpdate(owner: String, identity: String, week: PortalWeek) =
        isCurrentOwner(owner) && isShowing(owner, identity, week)

    private fun isShowing(owner: String, identity: String, week: PortalWeek) =
        _state.value.owner == owner && _state.value.identity == identity && _state.value.week == week
}
