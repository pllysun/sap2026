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
import edu.csuft.sap.data.repository.GradeSnapshot
import edu.csuft.sap.di.Graph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 进入成绩页只读本机缓存。手动同步成功后更新成绩，并显示教务端的原刷新时间。
 */
class GradeViewModel internal constructor(
    private val active: StateFlow<String?>,
    private val contextVersion: StateFlow<Long>,
    private val cache: JwCacheStore,
    private val fetchGrades: suspend (String) -> Outcome<GradeSnapshot>,
    private val hasAccess: () -> Boolean,
    private val canExport: () -> Boolean = { true },
) : ViewModel() {
    constructor() : this(
        active = Graph.accountManager.active,
        contextVersion = Graph.accountManager.contextVersion,
        cache = Graph.jwCacheStore,
        fetchGrades = Graph.jwRepository::grades,
        hasAccess = { MemberState.canReadGradeCache },
        canExport = {
            Graph.tokenStore.hasToken() && Graph.accountManager.accounts.value.any {
                !it.isLocal && it.account == Graph.accountManager.active.value
            }
        },
    )

    data class UiState(
        val syncing: Boolean = false,
        val error: String? = null,
        val noAccount: Boolean = false,
        val grades: List<GradeDto> = emptyList(),
        val exportSession: GradeExportSession? = null,
        val syncedAt: Long? = null,
        val challenge: JwMfaState.Challenge? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var pageOpen = false
    private var accountObserver: Job? = null
    private var syncJob: Job? = null

    private data class VerificationAnswer(val verified: Boolean, val reason: String?)
    private var verification: CompletableDeferred<VerificationAnswer>? = null

    fun open() {
        if (pageOpen) return
        pageOpen = true
        // 每次进入都重新读取缓存。旋转屏幕时，同一条 StateFlow 可能合并连续的关闭和打开事件。
        accountObserver = viewModelScope.launch {
            combine(active, contextVersion, CurrentAccount.uid, snapshotFlow { hasAccess() to ConnectivityState.online }) {
                _, _, _, _ -> Unit
            }.collect { loadCache() }
        }
    }

    fun beginExport(): GradeExportSession? = state.value.exportSession?.takeIf(::isExportCurrent)

    /** 文件选择器返回时，页面可能还未收到切号通知，必须同时检查实时身份和页面快照。 */
    fun isExportCurrent(session: GradeExportSession): Boolean {
        val account = active.value
        return session.isCurrent(
            state.value.exportSession, CurrentAccount.key, account, contextVersion.value,
            authorized = canRead(account) && canExport(),
        )
    }

    fun close() {
        pageOpen = false
        accountObserver?.cancel()
        accountObserver = null
        syncJob?.cancel()
        syncJob = null
        verification = null
        _state.value = UiState()
    }

    /** 切账号和进页面只读取本机缓存。 */
    private fun loadCache() {
        syncJob?.cancel()
        syncJob = null
        verification = null
        if (!pageOpen) return
        val account = active.value
        if (!canRead(account)) {
            _state.value = UiState(noAccount = true)
            return
        }
        val owner = CurrentAccount.key
        val version = contextVersion.value
        val c = cache.grades(checkNotNull(account))
        val grades = c?.items.orEmpty()
        _state.value = UiState(
            grades = grades,
            exportSession = GradeExportSession(owner, account, version, grades),
            syncedAt = c?.syncedAt?.takeIf { it > 0 },
        )
    }

    /** 手动同步：拉教务成绩并回写缓存；失败保留旧缓存只提示错误。 */
    fun sync() {
        val account = active.value ?: return
        if (!canQuery(account) || _state.value.syncing) return
        val owner = CurrentAccount.key
        val version = contextVersion.value
        _state.value = _state.value.copy(syncing = true, error = null)
        syncJob = viewModelScope.launch {
            fun current(): Boolean {
                ensureActive()
                return owner == CurrentAccount.key && version == contextVersion.value &&
                    account == active.value && canQuery(account)
            }

            if (!current()) {
                loadCache()
                return@launch
            }
            var result = fetchGrades(account)
            if (!current()) {
                loadCache()
                return@launch
            }

            val challenge = (result as? Outcome.Error)?.jwChallenge
            if (challenge != null) {
                val answer = CompletableDeferred<VerificationAnswer>()
                verification = answer
                _state.value = _state.value.copy(challenge = challenge)
                val decision = answer.await()
                verification = null
                if (!current()) {
                    loadCache()
                    return@launch
                }
                _state.value = _state.value.copy(challenge = null)
                if (!decision.verified) {
                    _state.value = _state.value.copy(syncing = false, error = decision.reason)
                    return@launch
                }
                result = fetchGrades(account)
                if (!current()) {
                    loadCache()
                    return@launch
                }
            }
            applyResult(account, result)
        }
    }

    fun finishVerification(challenge: JwMfaState.Challenge, verified: Boolean, reason: String? = null) {
        if (_state.value.challenge === challenge) {
            verification?.complete(VerificationAnswer(verified, reason))
        }
    }

    private fun applyResult(account: String, result: Outcome<GradeSnapshot>) {
        val previous = _state.value
        _state.value = when (result) {
            is Outcome.Success -> {
                val snapshot = result.data
                val at = cache.saveGrades(account, snapshot.items, snapshot.refreshedAt)
                previous.copy(
                    syncing = false, grades = snapshot.items, syncedAt = at, error = null,
                    exportSession = GradeExportSession(CurrentAccount.key, account, contextVersion.value, snapshot.items),
                )
            }
            is Outcome.Error -> {
                val reason = result.message.ifBlank { "请稍后重试" }
                val error = if (previous.grades.isEmpty()) reason else "刷新失败，已保留上次同步的成绩。$reason"
                previous.copy(syncing = false, error = error)
            }
        }
    }

    private fun canRead(account: String?): Boolean =
        pageOpen && CurrentAccount.uid.value != null && canSyncGrades(account, hasAccess(), online = true)

    private fun canQuery(account: String?): Boolean = canRead(account) && ConnectivityState.online
}

/** Activity 保留的成绩页不能把班级/Web 缓存槽当成教务学号发起同步。 */
internal fun canSyncGrades(account: String?, academicMode: Boolean, online: Boolean): Boolean =
    online && academicMode && !account.isNullOrBlank() && !AccountManager.isLocalOrClass(account)
