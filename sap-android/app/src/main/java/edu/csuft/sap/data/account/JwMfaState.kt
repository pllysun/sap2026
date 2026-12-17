package edu.csuft.sap.data.account

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 全局「教务短信二次验证(MFA)」状态。
 * 课表、考试等请求收到验证挑战后，网络层调用 [require]，由顶层 [edu.csuft.sap.ui.AppRoot] 显示输入框。
 * 验证通过后，[passed] 关闭弹框并通过 [passedTick] 通知订阅页面。
 * 成绩页单独持有本次主动同步的挑战，由发起请求的页面续查。
 */
object JwMfaState {
    data class Challenge(val challengeId: String, val phone: String)

    private val _challenge = MutableStateFlow<Challenge?>(null)
    val challenge: StateFlow<Challenge?> = _challenge.asStateFlow()

    /** 每次 MFA 验证通过自增；数据页 collect 后自动重试。 */
    private val _passedTick = MutableStateFlow(0L)
    val passedTick: StateFlow<Long> = _passedTick.asStateFlow()

    fun require(challengeId: String, phone: String) {
        if (challengeId.isBlank()) return
        if (_challenge.value?.challengeId == challengeId) return // 同一挑战不重复弹
        _challenge.value = Challenge(challengeId, phone)
    }

    fun dismiss() { _challenge.value = null }

    fun passed() {
        _challenge.value = null
        _passedTick.value = _passedTick.value + 1
    }
}
