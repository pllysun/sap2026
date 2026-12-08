package edu.csuft.sap.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.account.JwMfaState
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.di.Graph
import edu.csuft.sap.ui.auth.AuthAction
import edu.csuft.sap.ui.auth.AuthCodeField
import edu.csuft.sap.ui.auth.AuthDialog
import edu.csuft.sap.ui.auth.AuthHeader
import edu.csuft.sap.ui.auth.AuthStatus
import edu.csuft.sap.ui.icons.AppIcons
import kotlinx.coroutines.launch

/**
 * 全局教务短信二次验证(MFA)弹框：任何拉教务数据触发 MFA（后端 428）时由顶层弹出。
 * 用户输短信码 → 调 /api/jw/bind/mfa 续登缓存会话 → [JwMfaState.passed] 触发各数据页自动重试。
 */
@Composable
fun JwMfaGate() {
    val challenge by JwMfaState.challenge.collectAsState()
    val ch = challenge ?: return
    val scope = rememberCoroutineScope()
    var code by remember(ch.challengeId) { mutableStateOf("") }
    var loading by remember(ch.challengeId) { mutableStateOf(false) }
    var resending by remember(ch.challengeId) { mutableStateOf(false) }
    var resent by remember(ch.challengeId) { mutableStateOf(false) }
    var error by remember(ch.challengeId) { mutableStateOf<String?>(null) }

    JwMfaContent(
        phone = ch.phone,
        code = code,
        loading = loading,
        resending = resending,
        resent = resent,
        error = error,
        onCodeChange = {
            code = it
            if (error == INVALID_JW_CODE) error = null
        },
        onDismiss = { if (!loading) JwMfaState.dismiss() },
        onResend = {
            if (!loading && !resending) {
                resending = true
                scope.launch {
                    try {
                        val result = Graph.jwRepository.bindMfaResend(ch.challengeId)
                        error = (result as? Outcome.Error)?.message
                        resent = error == null
                    } finally {
                        resending = false
                    }
                }
            }
        },
        onVerify = {
            if (!loading && !resending) {
                loading = true
                error = null
                scope.launch {
                    when (val result = Graph.jwRepository.bindMfa(ch.challengeId, code.trim())) {
                        is Outcome.Success -> JwMfaState.passed()
                        is Outcome.Error -> { error = result.message; loading = false }
                    }
                }
            }
        },
    )
}

private const val INVALID_JW_CODE = "短信验证码错误或已失效，请重新输入"

@Composable
internal fun JwMfaContent(
    phone: String,
    code: String,
    loading: Boolean,
    error: String?,
    onCodeChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onResend: () -> Unit,
    onVerify: () -> Unit,
    resending: Boolean = false,
    resent: Boolean = false,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val enabled = !loading && !resending
    val fieldError = error.takeIf { it == INVALID_JW_CODE }
    AuthDialog(onDismiss = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AuthHeader(
                title = "短信二次验证",
                description = if (phone.isBlank()) "教务登录需短信验证，验证码已发送至你的安全手机，请输入："
                    else "教务登录需短信验证，验证码已发送至 ${phone}，请输入：",
                icon = AppIcons.Academic,
            )
            if (resent) AuthStatus("验证码已重新发送")
            AuthCodeField(
                label = "短信验证码", value = code, enabled = enabled, error = fieldError,
                onValueChange = { onCodeChange(it.filter(Char::isDigit).take(16)) },
            )
            AuthAction("没收到？重新发送", onResend, enabled = enabled)
            AuthAction("取消", onDismiss, enabled = !loading)
            error?.takeUnless { fieldError != null }?.let { AuthStatus(it, error = true) }
            SapPrimaryButton(
                label = "验证",
                onClick = {
                    focus.clearFocus()
                    keyboard?.hide()
                    onVerify()
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled && code.isNotBlank(),
                loadingLabel = when {
                    loading -> "正在验证"
                    resending -> "正在发送验证码"
                    else -> null
                },
            )
        }
    }
}
