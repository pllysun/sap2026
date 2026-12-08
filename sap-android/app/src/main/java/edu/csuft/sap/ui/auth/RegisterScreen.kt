package edu.csuft.sap.ui.auth

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.ui.common.SapPrimaryButton
import edu.csuft.sap.ui.common.SapTextField
import edu.csuft.sap.ui.icons.AppIcons

@Composable
fun RegisterScreen(
    onBack: () -> Unit,
    onRegistered: (String) -> Unit,
    vm: RegistrationViewModel = viewModel(),
) {
    val state by vm.state.collectAsState()
    LaunchedEffect(state.registeredStudentId) { state.registeredStudentId?.let(onRegistered) }
    // 显式处理注册页返回，避免导航组件在输入法收起/返回栈切换时重复处理预测返回。
    // 提交期间等待结果，防止服务端已注册而客户端丢失成功提示。
    BackHandler { if (!state.loading) onBack() }
    RegistrationContent(state, vm::edit, vm::submit, vm::refreshCaptcha, onBack, vm::captchaImageFailed, vm::sendEmailCode, vm::loadPolicy)
}

@Composable
internal fun RegistrationContent(
    state: RegistrationViewModel.UiState,
    onEdit: (RegistrationField, String) -> Unit,
    onSubmit: () -> Unit,
    onRefreshCaptcha: () -> Unit,
    onBack: () -> Unit,
    onCaptchaImageFailed: (String) -> Unit = {},
    onSendEmailCode: () -> Unit = {},
    onRetryPolicy: () -> Unit = {},
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val fields = remember { RegistrationField.entries.associateWith { FocusRequester() } }
    var passwordVisible by remember { mutableStateOf(false) }
    val captchaError = state.error?.takeIf { state.captchaRequired && it.startsWith("图形验证码错误") }
    val emailError = state.error?.takeIf { state.emailVerificationRequired && it.startsWith("邮箱验证码错误") }
    val submit = {
        if (state.canSubmit) {
            focus.clearFocus()
            keyboard?.hide()
            onSubmit()
        }
    }
    val sendEmail = {
        if (state.canSendEmail) {
            focus.clearFocus()
            keyboard?.hide()
            onSendEmailCode()
        }
    }
    val back = {
        if (!state.loading) {
            focus.clearFocus()
            keyboard?.hide()
            onBack()
        }
    }
    LaunchedEffect(state.validationAttempt) {
        state.fieldErrors.keys.firstOrNull { it != RegistrationField.GENDER }?.let { fields.getValue(it).requestFocus() }
    }
    LaunchedEffect(state.captcha?.id) {
        if (state.validationAttempt > 0 && state.captchaRequired && state.captcha != null)
            fields.getValue(RegistrationField.CAPTCHA).requestFocus()
    }
    LaunchedEffect(state.emailRequestId) {
        if (state.emailRequestId != null) fields.getValue(RegistrationField.EMAIL_CODE).requestFocus()
    }

    AuthPage {
        AuthHeader("创建账号", "加入中南林业科技大学软件协会")
        AuthAction("返回登录", back, enabled = !state.loading)
        AuthFormCard {
            AuthStatus(when {
                state.policyLoading -> "正在获取注册方式…"
                !state.policyLoaded -> "注册方式加载失败"
                state.emailVerificationRequired -> "验证 QQ 邮箱后即可创建账号"
                else -> "入会通道开放中 · 图形验证即可注册"
            })
            if (state.policyError != null) {
                AuthStatus(state.policyError, error = true)
                AuthAction("重新获取注册方式", onRetryPolicy, enabled = !state.busy)
            }
            state.emailNotice?.let { AuthStatus(it) }
            RegistrationTextField(
                "学号", state.form.studentId, { onEdit(RegistrationField.STUDENT_ID, it.take(20)) }, "请输入学号",
                state.fieldErrors[RegistrationField.STUDENT_ID], !state.busy, AppIcons.Profile,
                keyboardType = KeyboardType.Ascii,
                onNext = { fields.getValue(RegistrationField.PASSWORD).requestFocus() },
                modifier = Modifier.focusRequester(fields.getValue(RegistrationField.STUDENT_ID)),
            )
            RegistrationTextField(
                "密码", state.form.password, { onEdit(RegistrationField.PASSWORD, it.take(64)) }, "设置 6–64 位密码",
                state.fieldErrors[RegistrationField.PASSWORD], !state.busy, AppIcons.Lock,
                keyboardType = KeyboardType.Password,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { PasswordVisibilityButton(passwordVisible, !state.busy) { passwordVisible = !passwordVisible } },
                trailingIconLabel = passwordVisibilityLabel(passwordVisible),
                onTrailingIconClick = { passwordVisible = !passwordVisible },
                onNext = { fields.getValue(RegistrationField.NAME).requestFocus() },
                modifier = Modifier.focusRequester(fields.getValue(RegistrationField.PASSWORD)),
            )
            RegistrationTextField(
                "姓名", state.form.name, { onEdit(RegistrationField.NAME, it.take(50)) }, "请输入真实姓名",
                state.fieldErrors[RegistrationField.NAME], !state.busy, AppIcons.Profile,
                onNext = { fields.getValue(RegistrationField.QQ).requestFocus() },
                modifier = Modifier.focusRequester(fields.getValue(RegistrationField.NAME)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("性别", style = MaterialTheme.typography.labelLarge)
                val fieldError = state.fieldErrors[RegistrationField.GENDER]
                Row(
                    Modifier.fillMaxWidth().selectableGroup().semantics { if (fieldError != null) error(fieldError) },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    listOf(1 to "男", 0 to "女").forEach { (value, label) ->
                        val selected = state.form.gender == value
                        Row(
                            Modifier.weight(1f).heightIn(min = 48.dp)
                                .selectable(selected = selected, enabled = !state.busy, role = Role.RadioButton) {
                                    onEdit(RegistrationField.GENDER, value.toString())
                                }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RadioButton(selected, onClick = null, enabled = !state.busy)
                            Text(label)
                        }
                    }
                }
                fieldError?.let { AuthStatus(it, error = true) }
            }
            RegistrationTextField(
                "QQ 号", state.form.qq, { onEdit(RegistrationField.QQ, it.take(15)) }, "请输入 QQ 号",
                state.fieldErrors[RegistrationField.QQ], !state.busy, AppIcons.Feedback,
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
                onNext = { fields.getValue(if (state.captchaRequired) RegistrationField.CAPTCHA else RegistrationField.EMAIL_CODE).requestFocus() },
                modifier = Modifier.focusRequester(fields.getValue(RegistrationField.QQ)),
            )
            Text(
                when {
                    !state.emailVerificationRequired -> "请准确填写 QQ 号，用于联系和找回密码，无需收取注册邮件"
                    state.form.qq.trim().matches(Regex("[1-9][0-9]{4,14}")) -> "验证邮箱：${state.form.qq.trim()}@qq.com"
                    else -> "手机端注册需要验证 QQ 邮箱，请准确填写 QQ 号"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.captchaRequired) {
                AuthStatus(if (state.emailVerificationRequired) "发送邮箱验证码前，请完成图片验证" else "输入图中字符，即可完成注册")
                val captcha = state.captcha
                val bitmap = remember(captcha) {
                    captcha?.image?.let { bytes ->
                        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
                    }
                }
                LaunchedEffect(captcha, bitmap) {
                    if (captcha != null && bitmap == null) onCaptchaImageFailed(captcha.id)
                }
                AuthCaptcha(bitmap, state.captchaLoading, !state.busy, onRefreshCaptcha)
                state.captchaError?.let { AuthStatus(it, error = true) }
                RegistrationTextField(
                    "图形验证码", state.form.captchaCode, { onEdit(RegistrationField.CAPTCHA, it.take(6)) }, "请输入图中字符",
                    state.fieldErrors[RegistrationField.CAPTCHA] ?: captchaError, !state.busy && state.captcha != null, AppIcons.Shield,
                    keyboardType = KeyboardType.Password, visualTransformation = PasswordVisualTransformation(),
                    imeAction = ImeAction.Done, onDone = if (state.emailVerificationRequired) sendEmail else submit,
                    modifier = Modifier.focusRequester(fields.getValue(RegistrationField.CAPTCHA)),
                )
            }
            if (state.emailVerificationRequired) {
                AuthAction(
                    label = when {
                        state.emailLoading -> "正在申请验证码"
                        state.captchaLoading -> "加载图形验证码"
                        state.cooldownSeconds > 0 -> "${state.cooldownSeconds} 秒后可重新获取"
                        state.captchaRequired -> "发送邮箱验证码"
                        state.emailRequestId != null -> "重新获取邮箱验证码"
                        else -> "获取邮箱验证码"
                    },
                    onClick = sendEmail,
                    enabled = state.canSendEmail,
                )
                RegistrationTextField(
                    "邮箱验证码", state.form.emailCode,
                    { onEdit(RegistrationField.EMAIL_CODE, it.filter { ch -> ch in '0'..'9' }.take(6)) }, "QQ 邮箱中的六位验证码",
                    state.fieldErrors[RegistrationField.EMAIL_CODE] ?: emailError, !state.busy && state.emailRequestId != null, AppIcons.Shield,
                    keyboardType = KeyboardType.NumberPassword, visualTransformation = PasswordVisualTransformation(),
                    imeAction = ImeAction.Done, onDone = submit,
                    modifier = Modifier.focusRequester(fields.getValue(RegistrationField.EMAIL_CODE)),
                )
            }
            state.error?.takeUnless { captchaError != null || emailError != null }?.let { AuthStatus(it, error = true) }
            SapPrimaryButton(
                label = if (state.emailVerificationRequired) "验证邮箱并注册" else "创建账号",
                onClick = submit,
                enabled = state.canSubmit,
                loadingLabel = if (state.loading) "正在注册" else null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        AuthAction("已有账号？去登录", back, Modifier.fillMaxWidth(), enabled = !state.loading)
    }
}

@Composable
private fun RegistrationTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    error: String?,
    enabled: Boolean,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
    trailingIconLabel: String? = null,
    onTrailingIconClick: (() -> Unit)? = null,
    onNext: () -> Unit = {},
    onDone: () -> Unit = {},
) {
    SapTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        enabled = enabled,
        placeholder = placeholder,
        errorMessage = error,
        leadingIcon = { Icon(icon, null, Modifier.size(20.dp)) },
        trailingIcon = trailingIcon,
        trailingIconLabel = trailingIconLabel,
        onTrailingIconClick = onTrailingIconClick,
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType, imeAction = imeAction,
            capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onNext = { onNext() }, onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth(),
        fieldModifier = modifier.onPreviewKeyEvent { event ->
            // 清焦点前消费 Enter 的按下和抬起，避免抬起时意外触发返回。
            if (imeAction == ImeAction.Done && (event.key == Key.Enter || event.key == Key.NumPadEnter)) {
                if (event.type == KeyEventType.KeyUp) onDone()
                true
            } else false
        },
    )
}
