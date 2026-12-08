package edu.csuft.sap.design

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.PortalIdentity
import edu.csuft.sap.data.schedule.PortalMfaMethod
import edu.csuft.sap.ui.auth.AuthAction
import edu.csuft.sap.ui.auth.AuthPage
import edu.csuft.sap.ui.auth.AuthViewModel
import edu.csuft.sap.ui.auth.LoginContent
import edu.csuft.sap.ui.auth.PasswordRecoveryContent
import edu.csuft.sap.ui.auth.PasswordRecoveryViewModel
import edu.csuft.sap.ui.auth.RecoveryField
import edu.csuft.sap.ui.auth.RecoveryForm
import edu.csuft.sap.ui.common.AcademicPrivacyContent
import edu.csuft.sap.ui.common.JwMfaContent
import edu.csuft.sap.ui.schedule.PortalLoginContent
import edu.csuft.sap.ui.schedule.PortalLoginUi

private val authExamples = listOf(
    "App 账号" to listOf(
        "login" to "正常",
        "login-error" to "缺字段",
        "login-credentials" to "凭据错误",
        "login-loading" to "正在登录",
        "login-offline" to "离线",
        "login-registered" to "注册成功",
        "login-recovered" to "重置成功",
        "register" to "注册",
        "recovery" to "找回密码",
        "recovery-expired" to "找回密码 · 验证码过期",
    ),
    "校园门户" to listOf(
        "portal-password" to "账号密码",
        "portal-sms" to "手机号登录",
        "portal-identity" to "选择身份",
        "portal-mfa" to "选择二次验证方式",
        "portal-mfa-code" to "输入二次验证码",
        "portal-error" to "验证码错误",
        "portal-login-loading" to "正在登录",
        "portal-loading" to "正在验证",
        "portal-unbound" to "验证方式未绑定",
        "portal-expired" to "验证会话过期",
    ),
    "教务授权" to listOf(
        "academic-privacy" to "协议确认",
        "academic-privacy-error" to "协议保存失败",
        "academic-mfa" to "短信二次验证",
        "academic-error" to "验证码错误",
        "academic-loading" to "正在验证",
    ),
)

@Composable
internal fun AuthEntryGallery(initialScreen: String? = null) {
    var screen by rememberSaveable { mutableStateOf(initialScreen) }
    val current = screen
    val close = { screen = null }
    BackHandler(current != null && initialScreen == null, onBack = close)
    if (current == null || current.startsWith("portal") || current.startsWith("academic")) {
        AuthPage {
            Text(
                "账号入口样例",
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            for ((title, cases) in authExamples) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        title, Modifier.padding(start = 12.dp, bottom = 4.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    cases.forEach { (id, label) -> AuthAction(label, { screen = id }) }
                }
            }
        }
    }
    key(current) {
        when {
            current == null -> Unit
            current.startsWith("login") -> LoginPreview(
                current, onRegister = { screen = "register" }, onForgotPassword = { screen = "recovery" },
            )
            current.startsWith("register") -> RegistrationPreview(current)
            current.startsWith("recovery") -> RecoveryPreview(current, close)
            current.startsWith("portal") -> PortalPreview(current, close)
            current.startsWith("academic") -> AcademicPreview(current, close)
            else -> Unit
        }
    }
}

@Composable
private fun LoginPreview(screen: String, onRegister: () -> Unit, onForgotPassword: () -> Unit) {
    val populated = screen in setOf("login-credentials", "login-loading")
    var studentId by rememberSaveable { mutableStateOf(if (populated) "20260001" else "") }
    var password by remember { mutableStateOf(if (populated) "sample123" else "") }
    var error by rememberSaveable {
        mutableStateOf(when (screen) {
            "login-error" -> "请输入学号和密码"
            "login-long-error" -> "暂时无法验证你的登录信息，请检查学号和密码后重试。如仍无法登录，请联系软件协会管理员。"
            "login-credentials" -> "学号或密码有误，请重新输入"
            else -> null
        })
    }
    LoginContent(
        state = AuthViewModel.UiState(loading = screen == "login-loading", offline = screen == "login-offline", error = error),
        studentId = studentId,
        password = password,
        onStudentIdChange = { studentId = it; error = null },
        onPasswordChange = { password = it; error = null },
        onLogin = {
            error = if (studentId.isBlank() || password.isBlank()) "请输入学号和密码" else "学号或密码有误，请重新输入"
        },
        registrationMessage = when (screen) {
            "login-registered" -> "注册成功，请使用新账号登录"
            "login-recovered" -> "密码已重置，请使用新密码登录"
            else -> null
        },
        onRegister = onRegister,
        onForgotPassword = onForgotPassword,
    )
}

@Composable
private fun PortalPreview(screen: String, onDismiss: () -> Unit) {
    val identities = remember { listOf(PortalIdentity("student", "本科生"), PortalIdentity("staff", "教职工")) }
    val methods = remember { PortalMfaMethod.entries }
    var state by remember {
        mutableStateOf(when (screen) {
            "portal-sms" -> PortalLoginUi(sms = true, mobile = "13800000000", showSmsCode = true)
            "portal-identity" -> PortalLoginUi(identities = identities)
            "portal-login-loading" -> PortalLoginUi(username = "20260001", password = "sample123", progress = "正在登录")
            "portal-mfa" -> PortalLoginUi(mfaMethods = methods)
            "portal-mfa-code", "portal-error", "portal-loading" -> PortalLoginUi(
                mfaMethods = methods,
                selectedMethod = PortalMfaMethod.PHONE,
                mfaContact = "安全手机 · 138****0000",
                code = if (screen == "portal-mfa-code") "" else "123456",
                mfaCodeSent = true,
                error = if (screen == "portal-error") "验证码验证失败，请核对验证码后重试" else null,
                progress = if (screen == "portal-loading") "正在验证" else null,
            )
            "portal-unbound" -> PortalLoginUi(
                mfaMethods = listOf(PortalMfaMethod.EMAIL),
                selectedMethod = PortalMfaMethod.EMAIL,
                error = "学校账号未绑定安全手机，请到学校校园门户核实",
            )
            "portal-expired" -> PortalLoginUi(
                username = "20260001",
                restartLogin = true,
                error = "学校二次验证已过期，请重新登录",
            )
            else -> PortalLoginUi(username = "20260001")
        })
    }
    PortalLoginContent(
        state, onDismiss,
        onUsernameChange = { state = state.copy(username = it) },
        onPasswordChange = { state = state.copy(password = it) },
        onMobileChange = { input ->
            state = state.copy(mobile = input.filter(Char::isDigit).take(11), smsCodeSent = false, code = "")
        },
        onCodeChange = { state = state.copy(code = it, error = null) },
        onIdentitySelected = { state = state.copy(selectedIdentity = it) },
        onMethodSelected = { state = state.copy(selectedMethod = it, error = null) },
        onSendCode = {
            state = if (state.mfaContact != null) state.copy(code = "", mfaCodeSent = true)
                else state.copy(code = "", showSmsCode = true, smsCodeSent = true)
        },
        onChangeMethod = { state = state.copy(mfaContact = null, mfaCodeSent = false, error = null) },
        onRestartLogin = { state = PortalLoginUi(username = state.username) },
        onToggleSms = { state = PortalLoginUi(sms = !state.sms, showSmsCode = !state.sms, username = state.username) },
        onSubmit = {
            val method = state.selectedMethod
            when {
                state.identities != null -> onDismiss()
                method != null && state.mfaContact == null -> state = state.copy(mfaContact = when (method) {
                    PortalMfaMethod.PHONE -> "安全手机 · 138****0000"
                    PortalMfaMethod.EMAIL -> "安全邮箱 · s***@example.com"
                })
                else -> state = PortalLoginUi(identities = identities)
            }
        },
    )
}

@Composable
private fun AcademicPreview(screen: String, onDismiss: () -> Unit) {
    if (screen.startsWith("academic-privacy")) {
        val error = if (screen == "academic-privacy-error") "无法保存协议确认，请重试" else null
        AcademicPrivacyContent(error, onDismiss, onAccept = onDismiss)
    } else {
        var code by remember { mutableStateOf(if (screen == "academic-mfa") "" else "123456") }
        var resent by remember { mutableStateOf(false) }
        var error by remember {
            mutableStateOf(if (screen == "academic-error") "短信验证码错误或已失效，请重新输入" else null)
        }
        JwMfaContent(
            phone = "138****0000", code = code, loading = screen == "academic-loading", error = error,
            onCodeChange = { code = it; error = null },
            onDismiss = onDismiss,
            onResend = { resent = true; error = null },
            onVerify = onDismiss,
            resent = resent,
        )
    }
}

@Composable
private fun RecoveryPreview(screen: String, onBack: () -> Unit) {
    var state by remember {
        mutableStateOf(PasswordRecoveryViewModel.UiState(
            form = RecoveryForm(account = "20260001"),
            requestId = if (screen == "recovery-expired") "preview-recovery" else null,
            expired = screen == "recovery-expired",
        ))
    }
    PasswordRecoveryContent(
        state,
        onEdit = { field, text ->
            val form = state.form
            state = state.copy(form = when (field) {
                RecoveryField.ACCOUNT -> form.copy(account = text.take(20))
                RecoveryField.CAPTCHA -> form.copy(captcha = text.take(8))
                RecoveryField.CODE -> form.copy(code = text.filter(Char::isDigit).take(6))
                RecoveryField.PASSWORD -> form.copy(password = text.take(64))
                RecoveryField.CONFIRMATION -> form.copy(confirmation = text.take(64))
            }, fieldErrors = state.fieldErrors - field)
        },
        onSend = { state = state.copy(requestId = "preview-recovery", captcha = null) },
        onReset = { state = state.copy(done = true, requestId = null) },
        onCaptcha = { state = state.copy(captcha = sampleCaptcha(), form = state.form.copy(captcha = "")) },
        onRequestAgain = { state = PasswordRecoveryViewModel.UiState(form = RecoveryForm(account = state.form.account)) },
        onBack = onBack,
    )
}
