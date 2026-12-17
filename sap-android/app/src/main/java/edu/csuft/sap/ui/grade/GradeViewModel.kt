package edu.csuft.sap.ui.grade

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.snapshotFlow
import edu.csuft.sap.data.account.AccountManager
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.JwMfaState
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.data.local.JwCacheStore
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.data.remote.dto.GradeDto
import edu.csuft.sap.di.Graph
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * 首次没有缓存时自动同步一次。之后进入页面读取缓存，手动同步成功才替换成绩和时间。
 */
class GradeViewModel internal constructor(
    private val active: StateFlow<String?>,
    private val contextVersion: StateFlow<Long>,
    private val cache: JwCacheStore,
    private val fetchGrades: suspend (String) -> Outcome<List<GradeDto>>,
    private val hasAccess: () -> Boolean,
) : ViewModel() {
    constructor() : this(
        active = Graph.accountManager.active,
        contextVersion = Graph.accountManager.contextVersion,
        cache = Graph.jwCacheStore,
        fetchGrades = Graph.jwRepository::grades,
        hasAccess = { MemberState.canUseAcademicServices && MemberState.canShowGrades },
    )

    data class UiState(
        val syncing: Boolean = false,
        val error: String? = null,
        val noAccount: Boolean = false,
        val grades: List<GradeDto> = emptyList(),
        val syncedAt: Long? = null, // 缓存时间；null = 从未同步
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var pageOpen = false
    private var accountObserver: Job? = null
    private var syncJob: Job? = null

    init {
        // 教务短信验证通过后自动重试同步
        viewModelScope.launch { JwMfaState.passedTick.drop(1).collect { sync() } }
    }

    fun open() {
        if (pageOpen) return
        pageOpen = true
        // 每次进入都重新读取缓存。旋转屏幕时，同一条 StateFlow 可能合并连续的关闭和打开事件。
        accountObserver = viewModelScope.launch {
            combine(active, contextVersion, CurrentAccount.uid, snapshotFlow(hasAccess)) {
                _, _, _, _ -> Unit
            }.collect { loadCache() }
        }
    }

    fun close() {
        pageOpen = false
        accountObserver?.cancel()
        accountObserver = null
        syncJob?.cancel()
        syncJob = null
        _state.value = UiState()
    }

    /** 切账号/进页面：只读缓存。无缓存（首次）才自动同步一次。 */
    private fun loadCache() {
        syncJob?.cancel()
        syncJob = null
        if (!pageOpen) return
        val account = active.value
        if (!canRead(account)) {
            _state.value = UiState(noAccount = true)
            return
        }
        val c = cache.grades(checkNotNull(account))
        _state.value = UiState(
            grades = c?.items ?: emptyList(),
            syncedAt = c?.syncedAt?.takeIf { it > 0 },
        )
        if (c == null) sync()
    }

    /** 手动同步：拉教务成绩并回写缓存；失败保留旧缓存只提示错误。 */
    fun sync() {
        val account = active.value ?: return
        if (!canRead(account)) return
        if (_state.value.syncing) return
        val owner = CurrentAccount.key
        _state.value = _state.value.copy(syncing = true, error = null)
        syncJob = viewModelScope.launch {
            val r = fetchGrades(account)
            // 取消后即使又切回原账号，旧请求也不能覆盖新页面及缓存。
            ensureActive()
            if (owner != CurrentAccount.key || account != active.value) return@launch
            if (!canRead(account)) {
                // 网络状态可能先于快照观察者改变。丢弃结果的同时结束这一轮同步。
                _state.value = _state.value.copy(syncing = false)
                return@launch
            }
            _state.value = when (r) {
                is Outcome.Success -> {
                    val at = cache.saveGrades(account, r.data)
                    _state.value.copy(syncing = false, grades = r.data, syncedAt = at, error = null)
                }
                is Outcome.Error -> {
                    val previous = _state.value
                    val reason = r.message.ifBlank { "请稍后重试" }
                    val error = if (previous.grades.isEmpty()) reason else "刷新失败，已保留上次同步的成绩。$reason"
                    previous.copy(syncing = false, error = error)
                }
            }
        }
    }

    private fun canRead(account: String?): Boolean =
        pageOpen && canSyncGrades(account, hasAccess(), ConnectivityState.online)
}

/** Activity 保留的成绩页不能把班级/Web 缓存槽当成教务学号发起同步。 */
internal fun canSyncGrades(account: String?, academicMode: Boolean, online: Boolean): Boolean =
    online && academicMode && !account.isNullOrBlank() && !AccountManager.isLocalOrClass(account)
