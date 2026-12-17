package edu.csuft.sap.ui.grade

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.snapshotFlow
import edu.csuft.sap.data.account.AccountManager
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.JwMfaState
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.data.remote.dto.GradeDto
import edu.csuft.sap.di.Graph
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * 成绩：进页面只读本地缓存，不打教务；用户点「同步」才请求并回写缓存。
 * 首次（无缓存）自动同步一次，之后全走缓存——避免大量人员频繁请求触发风控。
 */
class GradeViewModel : ViewModel() {

    data class UiState(
        val syncing: Boolean = false,
        val error: String? = null,
        val noAccount: Boolean = false,
        val grades: List<GradeDto> = emptyList(),
        val exportSession: GradeExportSession? = null,
        val syncedAt: Long? = null, // 缓存时间；null = 从未同步
    )

    private val acc = Graph.accountManager
    private val cache = Graph.jwCacheStore
    private val jw = Graph.jwRepository

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private val pageOpen = MutableStateFlow(false)
    private var syncJob: Job? = null

    init {
        viewModelScope.launch {
            combine(acc.active, acc.contextVersion, CurrentAccount.uid, pageOpen,
                snapshotFlow { MemberState.canUseAcademicServices && MemberState.canShowGrades }) {
                    _, _, _, _, _ -> Unit
                }
                .collect { loadCache() }
        }
        // 教务短信验证通过后自动重试同步
        viewModelScope.launch { JwMfaState.passedTick.drop(1).collect { sync() } }
    }

    fun beginExport(): GradeExportSession? = state.value.exportSession?.takeIf(::isExportCurrent)

    /** 文件选择器返回时，页面可能还未收到切号通知，必须同时检查实时身份和页面快照。 */
    fun isExportCurrent(session: GradeExportSession): Boolean {
        val account = acc.activeAccount
        return session.isCurrent(
            state.value.exportSession, CurrentAccount.key, account, acc.contextVersion.value,
            authorized = canRead(account) && Graph.tokenStore.hasToken() &&
                acc.accounts.value.any { !it.isLocal && it.account == account },
        )
    }

    fun open() { pageOpen.value = true }

    fun close() {
        pageOpen.value = false
        syncJob?.cancel()
        syncJob = null
        _state.value = UiState()
    }

    /** 切账号/进页面：只读缓存。无缓存（首次）才自动同步一次。 */
    private fun loadCache() {
        syncJob?.cancel()
        syncJob = null
        if (!pageOpen.value) return
        val account = acc.activeAccount
        if (!canRead(account)) {
            _state.value = UiState(noAccount = true)
            return
        }
        val owner = CurrentAccount.key
        val version = acc.contextVersion.value
        val c = cache.grades(checkNotNull(account))
        val grades = c?.items.orEmpty()
        _state.value = UiState(
            grades = grades,
            exportSession = GradeExportSession(owner, account, version, grades),
            syncedAt = c?.syncedAt?.takeIf { it > 0 },
        )
        if (c == null) sync()
    }

    /** 手动同步：拉教务成绩并回写缓存；失败保留旧缓存只提示错误。 */
    fun sync() {
        val account = acc.activeAccount ?: return
        if (!canRead(account)) return
        if (_state.value.syncing) return
        val owner = CurrentAccount.key
        val version = acc.contextVersion.value
        _state.value = _state.value.copy(syncing = true, error = null)
        syncJob = viewModelScope.launch {
            val r = jw.grades(account)
            if (owner != CurrentAccount.key || account != acc.activeAccount ||
                version != acc.contextVersion.value || !canRead(account)) return@launch
            _state.value = when (r) {
                is Outcome.Success -> {
                    val at = cache.saveGrades(account, r.data)
                    _state.value.copy(
                        syncing = false, grades = r.data, syncedAt = at, error = null,
                        exportSession = GradeExportSession(owner, account, version, r.data),
                    )
                }
                is Outcome.Error -> _state.value.copy(syncing = false, error = r.message)
            }
        }
    }

    private fun canRead(account: String?): Boolean =
        pageOpen.value && MemberState.canShowGrades &&
            canSyncGrades(account, MemberState.canUseAcademicServices, ConnectivityState.online)
}

/** Activity 保留的成绩页不能把班级/Web 缓存槽当成教务学号发起同步。 */
internal fun canSyncGrades(account: String?, academicMode: Boolean, online: Boolean): Boolean =
    online && academicMode && !account.isNullOrBlank() && !AccountManager.isLocalOrClass(account)
