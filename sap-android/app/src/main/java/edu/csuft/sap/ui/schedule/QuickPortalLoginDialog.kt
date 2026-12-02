package edu.csuft.sap.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    val busy = request != null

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

    fun runRequest(action: suspend () -> Unit) {
        if (request != null) return
        error = null
        request = scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: PortalMfaException) {
                if (e.restartLogin) clearMfa() else clearMfaChallenge()
                error = e.userMessage
            } catch (e: PortalMfaUnboundException) {
                unboundMethods = unboundMethods + e.method
                method = (mfa?.methods.orEmpty() - unboundMethods).singleOrNull()
                error = e.userMessage
            } catch (e: Exception) {
                error = (e as? PortalRequestException)?.userMessage ?: "学校登录请求失败，请检查网络后重试"
            } finally {
                request = null
            }
        }
    }

    fun showResult(result: PortalLoginResult) {
        if (CurrentAccount.key != owner) return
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
    val title = when {
        choosing != null -> "选择学校门户身份"
        verification != null -> "学校二次验证"
        else -> "登录学校校园门户"
    }
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    choosing != null -> LoginOptions(choosing.identities, selected, busy, PortalIdentity::label) {
                        selected = it
                    }
                    verification != null -> {
                        if (activeChallenge == null) {
                            if (availableMethods.isNotEmpty()) {
                                LoginOptions(availableMethods, activeMethod, busy, PortalMfaMethod::label) {
                                    method = it
                                    error = null
                                }
                            }
                        } else {
                            Text("${activeChallenge.method.label} · ${activeChallenge.contact}")
                            TextButton(enabled = !busy, onClick = {
                                code = ""
                                runRequest {
                                    withContext(Dispatchers.IO) { client.sendMfaCode(activeChallenge) }
                                    mfaCodeSent = true
                                }
                            }) { Text(if (mfaCodeSent) "重新获取验证码" else "获取验证码") }
                            if (mfaCodeSent) {
                                Text("验证码已发送。", style = MaterialTheme.typography.bodySmall)
                                OutlinedTextField(
                                    value = code,
                                    onValueChange = { if (it.length <= 6) code = it },
                                    label = { Text("二次验证码") }, singleLine = true, enabled = !busy,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (availableMethods.size > 1) {
                                TextButton(enabled = !busy, onClick = {
                                    clearMfaChallenge()
                                    error = null
                                }) { Text("更换验证方式") }
                            }
                        }
                        TextButton(enabled = !busy, onClick = {
                            clearMfa()
                            error = null
                        }) { Text("重新登录") }
                    }
                    sms -> {
                        Text("使用学校账号绑定的手机号。")
                        OutlinedTextField(
                            value = mobile, onValueChange = {
                                if (it.all { ch -> ch in '0'..'9' } && it.length <= 11) {
                                    mobile = it
                                    challenge = null
                                    code = ""
                                }
                            },
                            label = { Text("手机号") }, singleLine = true, enabled = !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(
                            enabled = mobile.length == 11 && !busy,
                            onClick = {
                                val number = mobile
                                runRequest {
                                    challenge = withContext(Dispatchers.IO) { client.sendSms(number) }
                                    code = ""
                                }
                            },
                        ) { Text(if (challenge == null) "获取验证码" else "重新获取验证码") }
                        if (challenge != null) {
                            Text("验证码已发送。", style = MaterialTheme.typography.bodySmall)
                        }
                        if (challenge != null || initialMethod == QuickPortalLoginMethod.Sms) {
                            OutlinedTextField(
                                value = code, onValueChange = { if (it.all { ch -> ch in '0'..'9' }) code = it },
                                label = { Text("短信验证码") }, singleLine = true, enabled = challenge != null && !busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    else -> {
                        Text("手机直接向学校认证。学校密码仅用于本次登录。")
                        OutlinedTextField(
                            value = username, onValueChange = { username = it },
                            label = { Text("学校账号") }, singleLine = true, enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password, onValueChange = { password = it },
                            label = { Text("学校密码") }, singleLine = true, enabled = !busy,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (choosing == null && verification == null) {
                    TextButton(enabled = !busy, onClick = {
                        sms = !sms
                        password = ""
                        code = ""
                        challenge = null
                        error = null
                    }) { Text(if (sms) "使用学校账号密码" else "使用短信验证码") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        dismissButton = { TextButton(onClick = cancel) { Text("取消") } },
        confirmButton = {
            val identity = selected
            val smsChallenge = challenge
            val canSubmit = when {
                choosing != null -> identity != null
                activeChallenge != null -> mfaCodeSent && code.isNotBlank()
                verification != null -> activeMethod != null
                sms -> smsChallenge != null && code.isNotBlank()
                else -> username.isNotBlank() && password.isNotEmpty()
            }
            TextButton(enabled = canSubmit && !busy, onClick = {
                when {
                    choosing != null && identity != null -> runRequest {
                        val session = withContext(Dispatchers.IO) { client.chooseIdentity(choosing, identity) }
                        if (CurrentAccount.key == owner) onAuthenticated(session)
                    }
                    activeChallenge != null -> {
                        val submittedCode = code.trim()
                        code = ""
                        runRequest {
                            showResult(withContext(Dispatchers.IO) { client.verifyMfa(activeChallenge, submittedCode) })
                        }
                    }
                    verification != null && activeMethod != null -> runRequest {
                        mfaChallenge = withContext(Dispatchers.IO) { client.initMfa(verification, activeMethod) }
                    }
                    sms && smsChallenge != null -> {
                        val submittedCode = code
                        code = ""
                        runRequest {
                            showResult(withContext(Dispatchers.IO) { client.loginWithSms(smsChallenge, submittedCode) })
                        }
                    }
                    !sms -> {
                        val schoolAccount = username.trim()
                        val schoolPassword = password
                        password = ""
                        runRequest {
                            showResult(withContext(Dispatchers.IO) { client.login(schoolAccount, schoolPassword) })
                        }
                    }
                }
            }) {
                Text(when {
                    choosing != null -> "确认身份"
                    activeChallenge != null -> "验证并登录"
                    verification != null -> "继续"
                    else -> "登录"
                })
            }
        },
    )
}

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
                Modifier.fillMaxWidth().selectable(
                    selected = option == selected, enabled = !busy, role = Role.RadioButton,
                    onClick = { onSelect(option) },
                ).padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioButton(selected = option == selected, onClick = null, enabled = !busy)
                Text(label(option))
            }
        }
    }
}
