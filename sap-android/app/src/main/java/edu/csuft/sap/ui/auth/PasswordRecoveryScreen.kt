package edu.csuft.sap.ui.auth

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.ui.common.SapPrimaryButton
import edu.csuft.sap.ui.common.SapTextField

@Composable
fun PasswordRecoveryScreen(
    initialAccount: String,
    onBack: () -> Unit,
    onRecovered: (String) -> Unit,
    vm: PasswordRecoveryViewModel = viewModel(),
) {
    val state by vm.state.collectAsState()
    LaunchedEffect(initialAccount) { vm.prefill(initialAccount) }
    val leave = { if (state.done) onRecovered(state.form.account) else onBack() }
    BackHandler { if (!state.loading) leave() }
    PasswordRecoveryContent(state, vm::edit, vm::send, vm::reset, vm::refreshCaptcha, vm::requestAgain, leave)
}

@Composable
internal fun PasswordRecoveryContent(
    state: PasswordRecoveryViewModel.UiState,
    onEdit: (RecoveryField, String) -> Unit,
    onSend: () -> Unit,
    onReset: () -> Unit,
    onCaptcha: () -> Unit,
    onRequestAgain: () -> Unit,
    onBack: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val verifying = state.requestId != null
    val captchaError = state.error?.takeIf { !verifying && it.startsWith("图形验证码不正确") }
    val codeError = state.error?.takeIf {
        verifying && (it.startsWith("验证码无效") || it.startsWith("邮箱验证码已过期"))
    }
    val passwordError = state.error?.takeIf { verifying && it.startsWith("新密码需为") }
    val canSubmit = !state.loading && if (verifying) !state.expired else
        !state.captchaLoading && state.captcha != null && state.remaining == 0
    val submit = {
        if (canSubmit) {
            focus.clearFocus()
            keyboard?.hide()
            if (verifying) onReset() else onSend()
        }
    }
    val back = { focus.clearFocus(); keyboard?.hide(); onBack() }

    AuthPage {
        AuthHeader("找回密码", "找回软件协会账号，不修改学校教务密码")
        AuthAction("返回登录", back, enabled = !state.loading)
        AuthFormCard {
            if (state.done) {
                AuthStatus("密码已重置")
                Text(
                    "请使用新密码重新登录。这个账号在其他设备上的旧登录也已失效。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SapPrimaryButton("使用新密码登录", back, Modifier.fillMaxWidth())
            } else {
                if (verifying) {
                    AuthStatus("如账号存在且注册 QQ 有效，验证码将发送到该邮箱。请查收收件箱及垃圾箱，15 分钟内有效。")
                    Text("账号 ${state.form.account}", style = MaterialTheme.typography.labelLarge)
                    RecoveryInput(
                        label = "邮箱验证码",
                        value = state.form.code,
                        change = { onEdit(RecoveryField.CODE, it) },
                        error = state.fieldErrors[RecoveryField.CODE] ?: codeError,
                        enabled = !state.loading,
                        keyboard = KeyboardType.NumberPassword,
                    )
                    RecoveryInput(
                        label = "新密码",
                        value = state.form.password,
                        change = { onEdit(RecoveryField.PASSWORD, it) },
                        error = state.fieldErrors[RecoveryField.PASSWORD] ?: passwordError,
                        enabled = !state.loading,
                        keyboard = KeyboardType.Password,
                        supporting = "6–64 位，请勿与其他平台密码相同",
                    )
                    RecoveryInput(
                        label = "再次输入新密码",
                        value = state.form.confirmation,
                        change = { onEdit(RecoveryField.CONFIRMATION, it) },
                        error = state.fieldErrors[RecoveryField.CONFIRMATION],
                        enabled = !state.loading,
                        keyboard = KeyboardType.Password,
                        onDone = submit,
                    )
                    if (state.expired) AuthStatus("验证码已过期，请重新获取。", error = true)
                    AuthAction(
                        label = if (state.remaining > 0) "${state.remaining} 秒后可重新获取" else "重新获取验证码",
                        onClick = onRequestAgain,
                        enabled = !state.loading && state.remaining == 0,
                    )
                } else {
                    AuthStatus("验证码发送到账号资料中的 QQ 邮箱，无需填写或更换收件人。")
                    RecoveryInput(
                        label = "注册账号（学号）",
                        value = state.form.account,
                        change = { onEdit(RecoveryField.ACCOUNT, it) },
                        error = state.fieldErrors[RecoveryField.ACCOUNT],
                        enabled = !state.loading,
                        keyboard = KeyboardType.Ascii,
                    )
                    val bitmap = remember(state.captcha) {
                        state.captcha?.let {
                            runCatching { BitmapFactory.decodeByteArray(it.image, 0, it.image.size)?.asImageBitmap() }.getOrNull()
                        }
                    }
                    AuthCaptcha(bitmap, state.captchaLoading, !state.loading && !state.captchaLoading, onCaptcha)
                    RecoveryInput(
                        label = "图形验证码",
                        value = state.form.captcha,
                        change = { onEdit(RecoveryField.CAPTCHA, it) },
                        error = state.fieldErrors[RecoveryField.CAPTCHA] ?: captchaError,
                        enabled = !state.loading && !state.captchaLoading,
                        keyboard = KeyboardType.Password,
                        hideInput = true,
                    )
                }
                state.error?.takeUnless { captchaError != null || codeError != null || passwordError != null }
                    ?.let { AuthStatus(it, error = true) }
                SapPrimaryButton(
                    label = when {
                        verifying -> "验证并重置密码"
                        state.remaining > 0 -> "${state.remaining} 秒后可再次发送"
                        else -> "发送邮箱验证码"
                    },
                    onClick = submit,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = canSubmit,
                    loadingLabel = if (state.loading) {
                        if (verifying) "正在重置" else "正在申请"
                    } else null,
                )
            }
        }
        if (!state.done) {
            Text(
                "每 3 分钟可申请一次，同一账号或 QQ 邮箱 24 小时最多 3 次。QQ 填错或收不到邮件，请联系软件协会管理员。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecoveryInput(
    label: String,
    value: String,
    change: (String) -> Unit,
    error: String?,
    enabled: Boolean,
    keyboard: KeyboardType,
    supporting: String? = null,
    hideInput: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    val password = keyboard == KeyboardType.Password && !hideInput
    var visible by remember(label) { mutableStateOf(false) }
    SapTextField(
        value = value,
        onValueChange = change,
        label = label,
        enabled = enabled,
        errorMessage = error,
        supportingText = supporting,
        persistentLabel = true,
        visualTransformation = if (hideInput || keyboard == KeyboardType.NumberPassword || (password && !visible))
            PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (password) ({ PasswordVisibilityButton(visible, enabled) { visible = !visible } }) else null,
        trailingIconLabel = if (password) passwordVisibilityLabel(visible) else null,
        onTrailingIconClick = if (password) ({ visible = !visible }) else null,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboard,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(
            onNext = { focus.moveFocus(FocusDirection.Next) },
            onDone = { if (enabled) onDone?.invoke() },
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
