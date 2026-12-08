package edu.csuft.sap.ui.auth

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.ui.common.SapPrimaryButton
import edu.csuft.sap.ui.common.SapTextField
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.profile.PrivacyScreen

@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    onOffline: () -> Unit = {},
    vm: AuthViewModel = viewModel(),
    onRegister: () -> Unit = {},
    registeredStudentId: String? = null,
    onRegistrationConsumed: () -> Unit = {},
    recoveredStudentId: String? = null,
    onRecoveryConsumed: () -> Unit = {},
    onForgotPassword: (String) -> Unit = {},
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    var studentId by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var registrationMessage by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(registeredStudentId) {
        registeredStudentId?.let {
            studentId = it
            password = ""
            registrationMessage = "注册成功，请使用新账号登录"
            vm.clearError()
            onRegistrationConsumed()
        }
    }
    LaunchedEffect(recoveredStudentId) {
        recoveredStudentId?.let {
            studentId = it
            password = ""
            registrationMessage = "密码已重置，请使用新密码登录"
            vm.clearError()
            onRecoveryConsumed()
        }
    }

    // Consume terminal signals: the activity-scoped VM is reused after logout.
    LaunchedEffect(state.success) {
        if (state.success) { onLoggedIn(); vm.consumeSuccess() }
    }
    LaunchedEffect(state.offline) {
        if (state.offline) {
            Toast.makeText(context, "网络不可用，已进入离线模式", Toast.LENGTH_SHORT).show()
            onOffline(); vm.consumeOffline()
        }
    }
    LoginContent(
        state, studentId, password,
        onStudentIdChange = { studentId = it; if (state.error != null) vm.clearError() },
        onPasswordChange = { password = it; if (state.error != null) vm.clearError() },
        onLogin = {
            registrationMessage = null
            if (!state.loading) vm.login(studentId.trim(), password)
        },
        onAcceptMemberPrivacy = vm::acceptMemberPrivacy,
        onDeclineMemberPrivacy = vm::declineMemberPrivacy,
        onRegister = { registrationMessage = null; vm.clearError(); onRegister() },
        registrationMessage = registrationMessage,
        onForgotPassword = { password = ""; registrationMessage = null; vm.clearError(); onForgotPassword(studentId.trim()) },
    )
}

/** Stateless UI is also rendered by the debug gallery, without auth or network calls. */
@Composable
internal fun LoginContent(
    state: AuthViewModel.UiState,
    studentId: String,
    password: String,
    onStudentIdChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onLogin: () -> Unit,
    onAcceptMemberPrivacy: () -> Unit = {},
    onDeclineMemberPrivacy: () -> Unit = {},
    onRegister: () -> Unit = {},
    registrationMessage: String? = null,
    onForgotPassword: () -> Unit = {},
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val privacyFocus = remember { FocusRequester() }
    var passwordVisible by remember { mutableStateOf(false) }
    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    var restorePrivacyFocus by remember { mutableStateOf(false) }
    val enabled = !state.loading && !state.consentRequired

    LaunchedEffect(showPrivacy) {
        if (!showPrivacy && restorePrivacyFocus) {
            restorePrivacyFocus = false
            privacyFocus.requestFocus()
        }
    }
    val submit = {
        if (enabled) {
            focus.clearFocus()
            keyboard?.hide()
            onLogin()
        }
    }

    if (showPrivacy || state.consentRequired) {
        val needsConsent = state.consentRequired
        val dismiss = {
            if (showPrivacy) restorePrivacyFocus = true
            showPrivacy = false
            if (needsConsent) onDeclineMemberPrivacy()
        }
        AuthDialog(onDismiss = dismiss, modifier = Modifier.fillMaxHeight(0.88f)) {
            Column {
                PrivacyScreen(modifier = Modifier.weight(1f), onBack = dismiss, member = state.memberConsentRequired)
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (needsConsent) state.error?.let { AuthStatus(it, error = true) }
                    AuthAction(if (needsConsent) "不同意" else "关闭", dismiss, Modifier.fillMaxWidth())
                    if (needsConsent) {
                        SapPrimaryButton(
                            label = "同意并进入",
                            onClick = { if (!state.loading) onAcceptMemberPrivacy() },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !state.loading,
                        )
                    }
                }
            }
        }
    }

    val loginError = state.error.takeUnless { state.consentRequired }
    val missingFields = loginError == "请输入学号和密码"
    val studentIdError = loginError.takeIf { missingFields && studentId.isBlank() }
    val passwordError = loginError.takeIf { missingFields && password.isBlank() }
    val formError = loginError.takeUnless { studentIdError != null || passwordError != null }

    AuthPage {
        AuthHeader("软协课表", "使用软件协会账号登录")
        AuthFormCard {
            registrationMessage?.let { AuthStatus(it) }
            if (state.offline) AuthStatus("网络不可用，已进入离线模式")

            SapTextField(
                value = studentId,
                onValueChange = onStudentIdChange,
                label = "学号",
                leadingIcon = { Icon(AppIcons.Profile, null, Modifier.size(20.dp)) },
                enabled = enabled,
                errorMessage = studentIdError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }),
                modifier = Modifier.fillMaxWidth(),
                persistentLabel = true,
            )
            SapTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = "密码",
                leadingIcon = { Icon(AppIcons.Lock, null, Modifier.size(20.dp)) },
                trailingIcon = { PasswordVisibilityButton(passwordVisible, enabled) { passwordVisible = !passwordVisible } },
                trailingIconLabel = passwordVisibilityLabel(passwordVisible),
                onTrailingIconClick = { passwordVisible = !passwordVisible },
                enabled = enabled,
                errorMessage = passwordError,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
                persistentLabel = true,
            )
            Column {
                AuthAction(
                    "忘记密码？",
                    onClick = { focus.clearFocus(); keyboard?.hide(); onForgotPassword() },
                    enabled = enabled,
                )
                AuthAction(
                    "还没有账号？注册账号",
                    onClick = { focus.clearFocus(); keyboard?.hide(); onRegister() },
                    enabled = enabled,
                )
                AuthAction(
                    "隐私协议",
                    onClick = {
                        focus.clearFocus()
                        keyboard?.hide()
                        showPrivacy = true
                    },
                    modifier = Modifier.focusRequester(privacyFocus),
                    enabled = enabled,
                )
            }
            formError?.let { AuthStatus(it, error = true) }
            SapPrimaryButton(
                label = "登录",
                onClick = submit,
                loadingLabel = if (state.loading) "正在登录" else null,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AuthStatus("App 仅供内部使用，禁止分享")
            if (loginError != null) {
                Text(
                    "QQ 填写有误或密码仍不正确，请联系管理员。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "中南林业科技大学软件协会",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
