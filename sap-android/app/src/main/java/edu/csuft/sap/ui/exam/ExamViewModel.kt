package edu.csuft.sap.ui.exam

import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.AccountManager
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.JwMfaState
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.data.remote.dto.ExamDto
import edu.csuft.sap.data.remote.dto.TermDto
import edu.csuft.sap.di.Graph
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * 考试安排：进页面只读本地缓存（学期列表 + 各学期考试都缓存），不打教务。
 * 首次（无缓存）或切到未缓存学期才自动拉一次；用户点「同步」刷新学期 + 当前学期考试。
 */
class ExamViewModel : ViewModel() {

    data class UiState(
        val syncing: Boolean = false,
        val error: String? = null,
        val noAccount: Boolean = false,
        val terms: List<TermDto> = emptyList(),
        val selectedTerm: String? = null,
        val exams: List<ExamDto> = emptyList(),
        val syncedAt: Long? = null, // 当前学期考试的缓存时间
        val needsVerification: Boolean = false,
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
        viewModelScope.launch {
            JwMfaState.passedTick.drop(1).collect { if (_state.value.needsVerification) sync() }
        }
    }

    fun open() { pageOpen.value = true }

    fun close() {
        pageOpen.value = false
        syncJob?.cancel()
        syncJob = null
    }

    private fun loadCache() {
        syncJob?.cancel()
        syncJob = null
        if (!pageOpen.value) return
        val account = currentAccount()
        if (account == null) {
            _state.value = UiState(noAccount = true, error = "请先在「我的」里绑定教务账号")
            return
        }
        val tc = cache.terms(account)
        val terms = tc?.items ?: emptyList()
        val sel = pickTerm(terms, _state.value.selectedTerm)
        val ec = sel?.let { cache.exams(account, it) }
        _state.value = UiState(
            terms = terms,
            selectedTerm = sel,
            exams = ec?.items ?: emptyList(),
            syncedAt = ec?.syncedAt?.takeIf { it > 0 },
        )
        if (tc == null) sync()
        else if (sel != null && ec == null) syncExams(sel)
    }

    fun selectTerm(term: String) {
        if (term == _state.value.selectedTerm) return
        val account = currentAccount() ?: return
        syncJob?.cancel()
        syncJob = null
        val ec = cache.exams(account, term)
        _state.value = _state.value.copy(
            syncing = false,
            selectedTerm = term,
            exams = ec?.items ?: emptyList(),
            syncedAt = ec?.syncedAt?.takeIf { it > 0 },
            error = null,
            needsVerification = false,
        )
        if (ec == null) syncExams(term) // 该学期从未缓存 → 首次自动拉一次
    }

    /** 手动同步：刷新学期列表 + 当前选中学期的考试。 */
    fun sync() {
        val account = currentAccount() ?: return
        if (_state.value.syncing) return
        val owner = CurrentAccount.key
        _state.value = _state.value.copy(syncing = true, error = null, needsVerification = false)
        syncJob = viewModelScope.launch {
            val response = jw.terms(account)
            if (!isCurrent(owner, account)) return@launch
            val terms = when (response) {
                is Outcome.Success -> {
                    cache.saveTerms(account, response.data)
                    response.data
                }
                is Outcome.Error -> {
                    showError(response)
                    return@launch
                }
            }
            val previousTerm = _state.value.selectedTerm
            val sel = pickTerm(terms, previousTerm)
            val cached = cache.exams(account, sel)
            _state.value = _state.value.copy(
                terms = terms, selectedTerm = sel,
                exams = cached?.items.orEmpty(), syncedAt = cached?.syncedAt?.takeIf { it > 0 },
            )
            loadExams(owner, account, sel)
        }
    }

    private fun syncExams(term: String) {
        val account = currentAccount() ?: return
        val owner = CurrentAccount.key
        _state.value = _state.value.copy(syncing = true, error = null, needsVerification = false)
        syncJob = viewModelScope.launch { loadExams(owner, account, term) }
    }

    private suspend fun loadExams(owner: String, account: String, term: String?) {
        val response = jw.exams(account, term)
        if (!isCurrent(owner, account) || _state.value.selectedTerm != term) return
        when (response) {
            is Outcome.Success -> {
                val at = cache.saveExams(account, term, response.data)
                _state.value = _state.value.copy(syncing = false, exams = response.data, syncedAt = at)
            }
            is Outcome.Error -> showError(response)
        }
    }

    private fun showError(error: Outcome.Error) {
        _state.value = _state.value.copy(syncing = false, error = error.message, needsVerification = error.code == 428)
    }

    private fun currentAccount(): String? = acc.activeAccount?.takeIf {
        pageOpen.value && MemberState.canUseAcademicServices && MemberState.canShowGrades &&
            !AccountManager.isLocalOrClass(it)
    }

    private fun isCurrent(owner: String, account: String): Boolean =
        owner == CurrentAccount.key && account == currentAccount()

    private fun pickTerm(terms: List<TermDto>, prev: String?): String? =
        prev?.takeIf { p -> terms.any { it.value == p } }
            ?: terms.firstOrNull { it.current }?.value
            ?: terms.firstOrNull()?.value
}
