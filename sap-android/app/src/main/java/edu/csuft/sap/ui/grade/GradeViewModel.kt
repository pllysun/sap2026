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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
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
        val exportReady: Boolean = false,
        val exportNotice: String? = null,
        val retryExport: Boolean = false,
        val syncedAt: Long? = null,
        val challenge: JwMfaState.Challenge? = null,
    )

    private val jw get() = Graph.jwRepository

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var pageOpen = false
    private var accountObserver: Job? = null
    private var syncJob: Job? = null
    private var noticeJob: Job? = null
    private var exportRequested = false

    private data class VerificationAnswer(val verified: Boolean, val reason: String?)
    private var verification: CompletableDeferred<VerificationAnswer>? = null

    fun open() {
        if (pageOpen) return
        pageOpen = true
        // 每次进入都重新读取缓存。旋转屏幕时，同一条 StateFlow 可能合并连续的关闭和打开事件。
        accountObserver = viewModelScope.launch {
            combine(active, contextVersion, CurrentAccount.uid, snapshotFlow { hasAccess() }) {
                _, _, _, _ -> Unit
            }.collect { loadCache() }
        }
    }

    fun requestExport() {
        val account = active.value
        if (!canRead(account) || !canExport()) {
            showExportNotice("账号或授权已变化，请重新导出")
            return
        }
        if (exportRequested || state.value.exportReady) return
        exportRequested = true
        query(checkNotNull(account))
    }

    fun takeExport(): GradeExportSession? {
        val current = state.value
        if (!current.exportReady) return null
        _state.value = current.copy(exportReady = false)
        return current.exportSession?.takeIf(::isExportCurrent)
    }

    /** 文件选择器返回时，页面可能还未收到切号通知，必须同时检查实时身份和页面快照。 */
    fun isExportCurrent(session: GradeExportSession): Boolean {
        val account = active.value
        return session.isCurrent(
            state.value.exportSession, CurrentAccount.key, account, contextVersion.value,
            authorized = canRead(account) && canExport(),
        )
    }

    internal suspend fun createShare(
        session: GradeExportSession,
        format: GradeExportFormat,
        term: String?,
        report: GradeExportReport,
        content: ByteArray,
    ): Outcome<GradeShareLink> {
        val token = Graph.tokenStore.token?.takeIf { isExportCurrent(session) }
            ?: return Outcome.Error("账号或授权已变化，请重新导出")
        val caller = coroutineContext[Job]
        fun stillAuthorized() = caller?.isActive != false &&
            Graph.tokenStore.token == token && isExportCurrent(session)

        return withContext(NonCancellable) {
            if (!stillAuthorized()) {
                return@withContext Outcome.Error("账号或授权已变化，请重新导出")
            }
            when (val result = jw.createGradeShare(token, session.academicAccount, format.extension,
                format.fileName(term), report.range, content)) {
                is Outcome.Error -> result
                is Outcome.Success -> {
                    val link = gradeShareLink(result.data)
                    if (!stillAuthorized() || link == null) {
                        // 请求可能已到服务器。使用原登录凭据回收尚未交给用户的链接。
                        jw.deleteGradeShare(token, session.academicAccount, result.data.id)
                        caller?.ensureActive()
                        Outcome.Error("无法完成分享，请重新导出")
                    } else {
                        Outcome.Success(link)
                    }
                }
            }
        }
    }

    internal suspend fun listShares(session: GradeExportSession): Outcome<List<GradeShareListing>> {
        val token = Graph.tokenStore.token?.takeIf { isExportCurrent(session) }
            ?: return Outcome.Error("账号或授权已变化，请重新导出", 403)
        val result = jw.gradeShares(token, session.academicAccount)
        if (!isExportCurrent(session) || Graph.tokenStore.token != token) {
            return Outcome.Error("账号或授权已变化，请重新导出", 403)
        }
        return when (result) {
            is Outcome.Error -> result
            is Outcome.Success -> Outcome.Success(result.data.map { dto ->
                gradeShareListing(dto) ?: return Outcome.Error("无法读取有效链接")
            }.distinguishMatchingRows())
        }
    }

    internal suspend fun deleteShare(session: GradeExportSession, link: GradeShareLink): Outcome<Unit> {
        val token = Graph.tokenStore.token?.takeIf { isExportCurrent(session) }
            ?: return Outcome.Error("账号或授权已变化，请重新导出")
        return jw.deleteGradeShare(token, session.academicAccount, link.id)
    }

    fun close() {
        pageOpen = false
        accountObserver?.cancel()
        accountObserver = null
        resetQuery()
        _state.value = UiState()
    }

    private fun resetQuery() {
        syncJob?.cancel()
        syncJob = null
        noticeJob?.cancel()
        noticeJob = null
        verification = null
        exportRequested = false
    }

    /** 切账号和进页面只读取本机缓存。 */
    private fun loadCache() {
        resetQuery()
        if (!pageOpen) return
        val account = active.value
        if (!canRead(account)) {
            _state.value = UiState(noAccount = true)
            return
        }
        val c = cache.grades(checkNotNull(account))
        _state.value = UiState(
            grades = c?.items.orEmpty(),
            syncedAt = c?.syncedAt?.takeIf { it > 0 },
        )
    }

    /** 手动同步：拉教务成绩并回写缓存；失败保留旧缓存只提示错误。 */
    fun sync() {
        val account = active.value ?: return
        if (!canQuery(account)) return
        query(account)
    }

    private fun query(account: String) {
        if (_state.value.syncing) return
        val owner = CurrentAccount.key
        val version = contextVersion.value
        _state.value = _state.value.copy(syncing = true, error = null, retryExport = false)
        syncJob = viewModelScope.launch {
            fun current(): Boolean {
                ensureActive()
                return owner == CurrentAccount.key && version == contextVersion.value &&
                    account == active.value && canRead(account) && (!exportRequested || canExport())
            }

            if (!current()) {
                loadCache()
                return@launch
            }
            var result = if (ConnectivityState.online) fetchGrades(account)
                else Outcome.Error("无法连接服务器，请检查网络后重试", offline = true)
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
                    exportRequested = false
                    _state.value = _state.value.copy(syncing = false, error = decision.reason)
                    return@launch
                }
                result = fetchGrades(account)
                if (!current()) {
                    loadCache()
                    return@launch
                }
            }
            if (!ConnectivityState.online && !exportRequested) {
                loadCache()
                return@launch
            }
            if (!ConnectivityState.online && result is Outcome.Success) {
                result = Outcome.Error("无法连接服务器，请检查网络后重试", offline = true)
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
        val export = exportRequested
        exportRequested = false
        val previous = _state.value
        when (result) {
            is Outcome.Success -> {
                val snapshot = result.data
                val at = cache.saveGrades(account, snapshot.items, snapshot.refreshedAt)
                _state.value = previous.copy(
                    syncing = false, grades = snapshot.items, syncedAt = at, error = null,
                )
                if (export && canExport()) prepareExport(account, snapshot.items)
            }
            is Outcome.Error -> {
                val reason = result.message.ifBlank { "请稍后重试" }
                val canUseCachedGrades = permitsCachedExport(result.code)
                if (export && canExport() && canUseCachedGrades) {
                    val stored = cache.grades(account)
                    if (stored != null && stored.items.isNotEmpty()) {
                        _state.value = previous.copy(syncing = false)
                        showExportNotice("刷新失败，已使用上次同步的成绩")
                        prepareExport(account, stored.items)
                        return
                    }
                }
                val error = if (previous.grades.isEmpty()) reason else "刷新失败，已保留上次同步的成绩。$reason"
                _state.value = previous.copy(
                    syncing = false,
                    error = error,
                    retryExport = export,
                    exportSession = previous.exportSession.takeIf { canUseCachedGrades },
                    exportReady = previous.exportReady && canUseCachedGrades,
                )
            }
        }
    }

    private fun prepareExport(account: String, grades: List<GradeDto>) {
        if (grades.isEmpty()) {
            showExportNotice("暂无成绩")
            return
        }
        _state.value = _state.value.copy(
            exportSession = GradeExportSession(CurrentAccount.key, account, contextVersion.value, grades),
            exportReady = true,
        )
    }

    private fun showExportNotice(message: String) {
        noticeJob?.cancel()
        _state.value = _state.value.copy(exportNotice = message)
        noticeJob = viewModelScope.launch {
            delay(3000)
            _state.value = _state.value.copy(exportNotice = null)
        }
    }

    private fun canRead(account: String?): Boolean =
        pageOpen && CurrentAccount.uid.value != null && canSyncGrades(account, hasAccess(), online = true)

    private fun canQuery(account: String?): Boolean = canRead(account) && ConnectivityState.online
}

/** Activity 保留的成绩页不能把班级/Web 缓存槽当成教务学号发起同步。 */
internal fun canSyncGrades(account: String?, academicMode: Boolean, online: Boolean): Boolean =
    online && academicMode && !account.isNullOrBlank() && !AccountManager.isLocalOrClass(account)

/** 鉴权、教务绑定或验证失败时，不能继续导出本机成绩。 */
private fun permitsCachedExport(code: Int): Boolean = when (code) {
    401, 403, 428 -> false
    else -> true
}
