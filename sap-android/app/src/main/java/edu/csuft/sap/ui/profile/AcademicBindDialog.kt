package edu.csuft.sap.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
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

@Composable
internal fun AcademicBindDialog(vm: ProfileViewModel, onBound: () -> Unit, onDismiss: () -> Unit) {
    val state by vm.state.collectAsState()
    DisposableEffect(vm) { onDispose(vm::cancelBinding) }
    LaunchedEffect(state.bindSuccess) {
        if (state.bindSuccess) {
            vm.consumeBindResult()
            onBound()
        }
    }
    BindDialog(
        loading = state.bindLoading,
        resending = state.bindResending,
        error = state.bindError,
        captchaImage = state.captchaImage,
        mfaPhone = state.mfaPhone,
        challengeId = state.mfaChallenge ?: state.captchaChallenge,
        notice = state.bindNotice,
        onEdit = vm::clearBindError,
        onConfirm = vm::bind,
        onSubmitCaptcha = vm::submitCaptcha,
        onSubmitMfa = vm::submitMfa,
        onResendMfa = vm::resendMfa,
        onDismiss = {
            vm.cancelBinding()
            onDismiss()
        },
    )
}

@Composable
private fun BindDialog(
    loading: Boolean,
    resending: Boolean,
    error: String?,
    captchaImage: String?,
    mfaPhone: String?,
    challengeId: String?,
    notice: String?,
    onEdit: () -> Unit,
    onConfirm: (String, String) -> Unit,
    onSubmitCaptcha: (String) -> Unit,
    onSubmitMfa: (String) -> Unit,
    onResendMfa: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val needCaptcha = captchaImage != null
    val needMfa = mfaPhone != null
    val enabled = !loading && !resending
    var account by remember { mutableStateOf("") }
    var password by remember(challengeId) { mutableStateOf("") }
    var passwordVisible by remember(challengeId) { mutableStateOf(false) }
    var code by remember(challengeId, resending) { mutableStateOf("") }
    val title = when {
        needCaptcha -> "输入教务验证码"
        needMfa -> "教务短信二次验证"
        else -> "绑定教务账号"
    }
    val description = when {
        needCaptcha -> "请照图输入验证码。"
        needMfa -> if (mfaPhone.isNullOrBlank()) "验证码已发送至你的安全手机。"
            else "验证码已发送至 $mfaPhone。"
        else -> "使用你的学校统一身份认证（教务）账号密码。"
    }

    AuthDialog(onDismiss = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AuthHeader(title, description, AppIcons.Academic)
            notice?.let { AuthStatus(it) }
            if (captchaImage != null) {
                CaptchaImage(captchaImage)
                SapTextField(
                    value = code, onValueChange = { code = it; onEdit() }, label = "图形验证码",
                    enabled = enabled, errorMessage = error, modifier = Modifier.fillMaxWidth(),
                )
            } else if (needMfa) {
                AuthCodeField(
                    label = "短信验证码",
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(16); onEdit() },
                    enabled = enabled,
                    error = error,
                )
                AuthAction("没收到？重新发送", onResendMfa, enabled = enabled)
            } else {
                SapTextField(
                    value = account, onValueChange = { account = it; onEdit() }, label = "学校账号",
                    enabled = enabled, modifier = Modifier.fillMaxWidth(),
                )
                SapTextField(
                    value = password, onValueChange = { password = it; onEdit() }, label = "学校密码",
                    enabled = enabled, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { PasswordVisibilityButton(passwordVisible, enabled) { passwordVisible = !passwordVisible } },
                    trailingIconLabel = passwordVisibilityLabel(passwordVisible),
                    onTrailingIconClick = { passwordVisible = !passwordVisible },
                )
                error?.let { AuthStatus(it, error = true) }
            }
            SapPrimaryButton(
                label = if (needCaptcha || needMfa) "验证" else "绑定",
                onClick = {
                    focus.clearFocus()
                    keyboard?.hide()
                    passwordVisible = false
                    when {
                        needCaptcha -> onSubmitCaptcha(code.trim())
                        needMfa -> onSubmitMfa(code.trim())
                        else -> onConfirm(account.trim(), password)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled && if (needCaptcha || needMfa) code.isNotBlank()
                    else account.isNotBlank() && password.isNotBlank(),
                loadingLabel = when {
                    resending -> "正在发送验证码"
                    loading && (needCaptcha || needMfa) -> "正在验证"
                    loading -> "正在绑定教务账号"
                    else -> null
                },
            )
            AuthAction("取消", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun CaptchaImage(base64: String) {
    val bitmap = remember(base64) {
        runCatching {
            val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "验证码",
            modifier = Modifier.padding(top = 10.dp).size(width = 150.dp, height = 56.dp),
        )
    }
}
