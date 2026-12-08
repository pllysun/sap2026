package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.PortalIdentity
import edu.csuft.sap.data.schedule.PortalLoginResult
import edu.csuft.sap.data.schedule.PortalMfaChallenge
import edu.csuft.sap.data.schedule.PortalMfaException
import edu.csuft.sap.data.schedule.PortalMfaMethod
import edu.csuft.sap.data.schedule.PortalMfaUnboundException
import edu.csuft.sap.data.schedule.PortalRequestException
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalSmsChallenge
import edu.csuft.sap.di.Graph
import edu.csuft.sap.ui.auth.AuthAction
import edu.csuft.sap.ui.auth.AuthCodeField
import edu.csuft.sap.ui.auth.AuthDialog
import edu.csuft.sap.ui.auth.AuthHeader
import edu.csuft.sap.ui.auth.AuthStatus
import edu.csuft.sap.ui.auth.PasswordVisibilityButton
import edu.csuft.sap.ui.auth.passwordVisibilityLabel
import edu.csuft.sap.ui.common.SapPrimaryButton
import edu.csuft.sap.ui.common.SapTextField
import edu.csuft.sap.ui.icons.AppIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class QuickPortalLoginMethod { Password, Sms }

@Composable
internal fun QuickPortalLoginDialog(
    owner: String,
    onDismiss: () -> Unit,
    initialMethod: QuickPortalLoginMethod = QuickPortalLoginMethod.Password,
    onAuthenticated: (PortalSession) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val client = Graph.quickScheduleClient
    var sms by remember(owner, initialMethod) { mutableStateOf(initialMethod == QuickPortalLoginMethod.Sms) }
    var username by remember(owner) { mutableStateOf("") }
    var password by remember(owner) { mutableStateOf("") }
    var mobile by remember(owner) { mutableStateOf("") }
    var code by remember(owner) { mutableStateOf("") }
    var challenge by remember(owner) { mutableStateOf<PortalSmsChallenge?>(null) }
    var mfa by remember(owner) { mutableStateOf<PortalLoginResult.VerifyMfa?>(null) }
    var method by remember(owner) { mutableStateOf<PortalMfaMethod?>(null) }
    var unboundMethods by remember(owner) { mutableStateOf(emptySet<PortalMfaMethod>()) }
    var mfaChallenge by remember(owner) { mutableStateOf<PortalMfaChallenge?>(null) }
    var mfaCodeSent by remember(owner) { mutableStateOf(false) }
    var choices by remember(owner) { mutableStateOf<PortalLoginResult.ChooseIdentity?>(null) }
    var selected by remember(owner) { mutableStateOf<PortalIdentity?>(null) }
    var request by remember(owner) { mutableStateOf<Job?>(null) }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    var progress by remember(owner) { mutableStateOf<String?>(null) }
    var restartLogin by remember(owner) { mutableStateOf(false) }

    fun clearMfaChallenge() {
        mfaChallenge = null
        mfaCodeSent = false
        code = ""
    }

    fun clearMfa() {
        clearMfaChallenge()
        method = null
        mfa = null
        unboundMethods = emptySet()
    }

    fun runRequest(label: String, action: suspend () -> Unit) {
        if (request != null) return
        error = null
        restartLogin = false
        progress = label
        request = scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: PortalMfaException) {
                restartLogin = e.restartLogin
                if (e.restartLogin) clearMfa() else clearMfaChallenge()
                error = e.userMessage
            } catch (e: PortalMfaUnboundException) {
                unboundMethods = unboundMethods + e.method
                method = (mfa?.methods.orEmpty() - unboundMethods).singleOrNull()
                error = e.userMessage
            } catch (e: Exception) {
                error = (e as? PortalRequestException)?.userMessage ?: "学校登录请求失败，请检查网络后重试"
            } finally {
                progress = null
                request = null
            }
        }
    }

    fun showResult(result: PortalLoginResult) {
        if (CurrentAccount.key != owner) return
        password = ""
        code = ""
        when (result) {
            is PortalLoginResult.Authenticated -> {
                clearMfa()
                val session = result.session
                val label = if (sms) "手机号尾号 ${mobile.takeLast(4)}" else username.trim()
                onAuthenticated(PortalSession(session.identity, session.token, session.label ?: label))
            }
            is PortalLoginResult.ChooseIdentity -> {
                challenge = null
                clearMfa()
                choices = result
                selected = null
            }
            is PortalLoginResult.VerifyMfa -> {
                clearMfaChallenge()
                mfa = result
                method = result.methods.singleOrNull()
            }
        }
    }

    val cancel = {
        request?.cancel()
        password = ""
        code = ""
        challenge = null
        clearMfa()
        choices = null
        onDismiss()
    }
    val choosing = choices
    val verification = mfa
    val availableMethods = verification?.methods.orEmpty() - unboundMethods
    val activeMethod = method
    val activeChallenge = mfaChallenge
    val identity = selected
    val smsChallenge = challenge
    PortalLoginContent(
        state = PortalLoginUi(
            sms = sms,
            username = username,
            password = password,
            mobile = mobile,
            code = code,
            smsCodeSent = smsChallenge != null,
            showSmsCode = smsChallenge != null || initialMethod == QuickPortalLoginMethod.Sms,
            identities = choosing?.identities,
            selectedIdentity = identity,
            mfaMethods = availableMethods.takeIf { verification != null },
            selectedMethod = activeMethod,
            mfaContact = activeChallenge?.let { "${it.method.label} · ${it.contact}" },
            mfaCodeSent = mfaCodeSent,
            progress = progress,
            error = error,
            restartLogin = restartLogin,
        ),
        onDismiss = cancel,
        onUsernameChange = { username = it; error = null; restartLogin = false },
        onPasswordChange = { password = it; error = null; restartLogin = false },
        onMobileChange = {
            if (it != mobile && it.all { ch -> ch in '0'..'9' } && it.length <= 11) {
                mobile = it
                error = null
                restartLogin = false
                challenge = null
                code = ""
            }
        },
        onCodeChange = {
            code = it
            if (error.isPortalCodeError()) error = null
        },
        onIdentitySelected = { selected = it },
        onMethodSelected = { method = it; error = null },
        onSendCode = {
            if (activeChallenge != null) {
                code = ""
                runRequest("正在发送验证码") {
                    withContext(Dispatchers.IO) { client.sendMfaCode(activeChallenge) }
                    mfaCodeSent = true
                }
            } else {
                val number = mobile
                runRequest("正在发送验证码") {
                    challenge = withContext(Dispatchers.IO) { client.sendSms(number) }
                    code = ""
                }
            }
        },
        onChangeMethod = { clearMfaChallenge(); error = null },
        onRestartLogin = { clearMfa(); error = null },
        onToggleSms = {
            sms = !sms
            password = ""
            code = ""
            challenge = null
            error = null
            restartLogin = false
        },
        onSubmit = {
            when {
                choosing != null && identity != null -> runRequest("正在确认身份") {
                    val session = withContext(Dispatchers.IO) { client.chooseIdentity(choosing, identity) }
                    if (CurrentAccount.key == owner) onAuthenticated(session)
                }
                activeChallenge != null -> {
                    val submittedCode = code.trim()
                    runRequest("正在验证") {
                        showResult(withContext(Dispatchers.IO) { client.verifyMfa(activeChallenge, submittedCode) })
                    }
                }
                verification != null && activeMethod != null -> runRequest("正在验证") {
                    mfaChallenge = withContext(Dispatchers.IO) { client.initMfa(verification, activeMethod) }
                }
                sms && smsChallenge != null -> {
                    val submittedCode = code
                    code = ""
                    runRequest("正在登录") {
                        showResult(withContext(Dispatchers.IO) { client.loginWithSms(smsChallenge, submittedCode) })
                    }
                }
                !sms -> {
                    val schoolAccount = username.trim()
                    val schoolPassword = password
                    runRequest("正在登录") {
                        showResult(withContext(Dispatchers.IO) { client.login(schoolAccount, schoolPassword) })
                    }
                }
            }
        },
    )
}

internal data class PortalLoginUi(
    val sms: Boolean = false,
    val username: String = "",
    val password: String = "",
    val mobile: String = "",
    val code: String = "",
    val smsCodeSent: Boolean = false,
    val showSmsCode: Boolean = false,
    val identities: List<PortalIdentity>? = null,
    val selectedIdentity: PortalIdentity? = null,
    val mfaMethods: List<PortalMfaMethod>? = null,
    val selectedMethod: PortalMfaMethod? = null,
    val mfaContact: String? = null,
    val mfaCodeSent: Boolean = false,
    val progress: String? = null,
    val error: String? = null,
    val restartLogin: Boolean = false,
)

@Composable
internal fun PortalLoginContent(
    state: PortalLoginUi,
    onDismiss: () -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onMobileChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onIdentitySelected: (PortalIdentity) -> Unit,
    onMethodSelected: (PortalMfaMethod) -> Unit,
    onSendCode: () -> Unit,
    onChangeMethod: () -> Unit,
    onRestartLogin: () -> Unit,
    onToggleSms: () -> Unit,
    onSubmit: () -> Unit,
) {
    val enabled = state.progress == null
    val verifying = state.mfaMethods != null
    val choosing = state.identities != null
    val title = when {
        choosing -> "选择学校门户身份"
        verifying -> "学校二次验证"
        state.sms && state.smsCodeSent -> "短信验证码"
        else -> "登录学校校园门户"
    }
    val description = when {
        choosing -> null
        verifying -> state.mfaContact
        state.sms -> "使用学校账号绑定的手机号。"
        else -> "手机直接向学校认证。学校密码仅用于本次登录。"
    }
    val canSubmit = when {
        choosing -> state.selectedIdentity != null
        state.mfaContact != null -> state.mfaCodeSent && state.code.isNotBlank()
        verifying -> state.selectedMethod != null
        state.sms -> state.smsCodeSent && state.code.isNotBlank()
        else -> state.username.isNotBlank() && state.password.isNotEmpty()
    }
    val codeError = state.error.takeIf { it.isPortalCodeError() && (state.mfaCodeSent || state.smsCodeSent) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scroll = remember(title) { ScrollState(0) }
    var passwordVisible by remember(title, state.sms) { mutableStateOf(false) }

    AuthDialog(onDismiss = onDismiss) {
        Column(
            Modifier.verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AuthHeader(title, description, AppIcons.Web)
            if (state.mfaCodeSent || (!verifying && state.smsCodeSent)) AuthStatus("验证码已发送。")
            when {
                state.identities != null -> LoginOptions(
                    state.identities, state.selectedIdentity, !enabled, PortalIdentity::label, onIdentitySelected,
                )
                state.mfaMethods != null -> {
                    if (state.mfaContact == null) {
                        LoginOptions(state.mfaMethods, state.selectedMethod, !enabled, PortalMfaMethod::label, onMethodSelected)
                    } else {
                        if (state.mfaCodeSent) {
                            val numeric = state.selectedMethod != PortalMfaMethod.EMAIL
                            AuthCodeField(
                                label = "二次验证码", value = state.code, enabled = enabled, error = codeError, numeric = numeric,
                                onValueChange = { text ->
                                    onCodeChange(if (numeric) text.filter { it in '0'..'9' }.take(6) else text.take(6))
                                },
                            )
                        }
                        AuthAction(if (state.mfaCodeSent) "重新获取验证码" else "获取验证码", onSendCode, enabled = enabled)
                        if (state.mfaMethods.size > 1) AuthAction("更换验证方式", onChangeMethod, enabled = enabled)
                    }
                    AuthAction("重新登录", onRestartLogin, enabled = enabled)
                }
                state.sms -> {
                    SapTextField(
                        value = state.mobile, onValueChange = onMobileChange, label = "手机号",
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.showSmsCode) {
                        AuthCodeField(
                            label = "短信验证码", value = state.code, enabled = enabled && state.smsCodeSent, error = codeError,
                            supportingText = if (!state.smsCodeSent) "请先获取验证码" else null,
                            onValueChange = { text -> onCodeChange(text.filter { it in '0'..'9' }.take(6)) },
                        )
                    }
                    AuthAction(
                        label = when {
                            state.smsCodeSent -> "重新获取验证码"
                            state.mobile.length != 11 -> "输入 11 位手机号后获取验证码"
                            else -> "获取验证码"
                        },
                        onClick = onSendCode,
                        enabled = enabled && state.mobile.length == 11,
                    )
                }
                else -> {
                    SapTextField(
                        value = state.username, onValueChange = onUsernameChange, label = "学校账号",
                        enabled = enabled, modifier = Modifier.fillMaxWidth(),
                    )
                    SapTextField(
                        value = state.password, onValueChange = onPasswordChange, label = "学校密码",
                        enabled = enabled, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = { PasswordVisibilityButton(passwordVisible, enabled) { passwordVisible = !passwordVisible } },
                        trailingIconLabel = passwordVisibilityLabel(passwordVisible),
                        onTrailingIconClick = { passwordVisible = !passwordVisible },
                    )
                }
            }
            if (!choosing && !verifying) {
                AuthAction(if (state.sms) "使用学校账号密码" else "使用短信验证码", onToggleSms, enabled = enabled)
            }
            AuthAction("取消", onDismiss)
            state.error?.takeUnless { codeError != null }?.let { AuthStatus(it, error = true) }
            SapPrimaryButton(
                label = when {
                    choosing -> "确认身份"
                    state.mfaContact != null -> "验证并登录"
                    verifying -> "继续"
                    state.restartLogin -> "重新登录"
                    else -> "登录"
                },
                onClick = {
                    focus.clearFocus()
                    keyboard?.hide()
                    passwordVisible = false
                    onSubmit()
                },
                enabled = canSubmit && enabled,
                loadingLabel = state.progress,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun String?.isPortalCodeError() = this == "验证码验证失败，请核对验证码后重试" || this == "验证码验证失败，请检查验证码或重新获取"

@Composable
private fun <T> LoginOptions(
    options: List<T>,
    selected: T?,
    busy: Boolean,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(Modifier.selectableGroup()) {
        options.forEach { option ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                    selected = option == selected, enabled = !busy, role = Role.RadioButton,
                    onClick = { onSelect(option) },
                ).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioButton(selected = option == selected, onClick = null, enabled = !busy)
                Text(label(option))
            }
        }
    }
}
