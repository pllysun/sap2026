package edu.csuft.sap.ui.profile

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.data.account.BoundAccount
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.ui.common.LoadingBox
import edu.csuft.sap.ui.common.SapActionTile
import edu.csuft.sap.ui.common.SapConfirmDialog
import edu.csuft.sap.ui.common.SapPrimaryButton
import edu.csuft.sap.ui.common.SapSectionCard
import edu.csuft.sap.ui.common.SapSectionDivider
import edu.csuft.sap.ui.common.SapSectionHeader
import edu.csuft.sap.ui.common.SapStatusBanner
import edu.csuft.sap.ui.common.SapTextField
import edu.csuft.sap.ui.common.SapTopBar
import edu.csuft.sap.ui.feedback.FeedbackScreen
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.icons.IconBadge
import edu.csuft.sap.ui.schedule.PersonalizationState
import kotlinx.coroutines.launch

private enum class ProfileRoute { NONE, PROFILE_EDIT, JW_ACCOUNTS, FEEDBACK, SETTINGS, MCP_KEYS, PERSONALIZATION, ANNOUNCEMENTS, PRIVACY, CHANGELOG, ABOUT }

@Composable
fun ProfileScreen(
    modifier: Modifier = Modifier,
    onLoggedOut: () -> Unit,
    vm: ProfileViewModel = viewModel(),
    openModePicker: Boolean = false,
    onModePickerOpened: () -> Unit = {},
    personalizationContent: @Composable (onBack: () -> Unit) -> Unit = { onBack ->
        ThemeScreen(modifier = modifier, onBack = onBack)
    },
) {
    val state by vm.state.collectAsState()
    val avatarBitmap by vm.avatar.collectAsState()
    LaunchedEffect(vm) { vm.refresh() }
    val ctx = LocalContext.current
    var route by rememberSaveable { mutableStateOf(ProfileRoute.NONE) }
    var personalizationReturnRoute by rememberSaveable { mutableStateOf(ProfileRoute.SETTINGS) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(openModePicker) {
        if (openModePicker) route = ProfileRoute.SETTINGS
    }

    // 拦截系统返回键：子页逐级回退（个性化返回原入口；其余设置子页→设置，设置→我的），避免一按返回就退到桌面
    BackHandler(enabled = route != ProfileRoute.NONE) {
        route = when (route) {
            ProfileRoute.PERSONALIZATION -> personalizationReturnRoute
            ProfileRoute.MCP_KEYS, ProfileRoute.ANNOUNCEMENTS, ProfileRoute.PRIVACY,
            ProfileRoute.CHANGELOG, ProfileRoute.ABOUT -> ProfileRoute.SETTINGS
            else -> ProfileRoute.NONE
        }
    }

    // 退出确认弹窗：放在路由判断之前，使「我的」页与「设置」页两个入口都能弹出
    if (showLogoutConfirm) {
        SapConfirmDialog(
            title = "退出登录",
            message = "退出后需重新输入平台账号密码登录。确定退出？",
            confirmLabel = "退出登录",
            destructive = true,
            onDismiss = { showLogoutConfirm = false },
            onConfirm = { showLogoutConfirm = false; vm.logout(onLoggedOut) },
        )
    }

    if (route != ProfileRoute.NONE) {
        AnimatedContent(
            targetState = route,
            label = "profileRoute",
            transitionSpec = {
                // 进入子页右滑入，返回时左滑出，配合淡入淡出
                val forward = targetState.ordinal >= initialState.ordinal
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(280)) { full -> dir * full / 4 } + fadeIn(tween(280)))
                    .togetherWith(
                        slideOutHorizontally(tween(280)) { full -> -dir * full / 4 } + fadeOut(tween(280))
                    )
            },
        ) { r ->
            when (r) {
                ProfileRoute.PROFILE_EDIT -> ProfileEditScreen(
                    modifier = modifier, vm = vm, onBack = { route = ProfileRoute.NONE },
                )
                ProfileRoute.JW_ACCOUNTS -> JwAccountsScreen(
                    modifier = modifier, vm = vm, onBack = { route = ProfileRoute.NONE },
                )
                ProfileRoute.FEEDBACK -> FeedbackScreen(
                    modifier = modifier, onBack = { route = ProfileRoute.NONE },
                )
                ProfileRoute.SETTINGS -> AppSettingsScreen(
                    modifier = modifier,
                    mode = MemberState.effectiveMode,
                    openModesInitially = openModePicker,
                    onModePickerOpened = onModePickerOpened,
                    onSelectMode = { selected ->
                        MemberState.requestMode(ctx, selected)
                    },
                    onTheme = {
                        personalizationReturnRoute = ProfileRoute.SETTINGS
                        route = ProfileRoute.PERSONALIZATION
                    },
                    onMcpKeys = { route = ProfileRoute.MCP_KEYS },
                    onAnnouncements = { route = ProfileRoute.ANNOUNCEMENTS },
                    onPrivacy = { route = ProfileRoute.PRIVACY },
                    onChangelog = { route = ProfileRoute.CHANGELOG },
                    onAbout = { route = ProfileRoute.ABOUT },
                    onLogout = { showLogoutConfirm = true },
                    onBack = { route = ProfileRoute.NONE },
                    personalizationSummary = PersonalizationState.summaryLabel,
                )
                ProfileRoute.MCP_KEYS -> McpKeysScreen(modifier = modifier, onBack = { route = ProfileRoute.SETTINGS })
                ProfileRoute.PERSONALIZATION -> personalizationContent { route = personalizationReturnRoute }
                ProfileRoute.ANNOUNCEMENTS -> AnnouncementScreen(modifier = modifier, onBack = { route = ProfileRoute.SETTINGS })
                ProfileRoute.PRIVACY -> PrivacyScreen(
                    modifier = modifier,
                    onBack = { route = ProfileRoute.SETTINGS },
                    offline = !ConnectivityState.online,
                )
                ProfileRoute.CHANGELOG -> ChangelogScreen(modifier = modifier, onBack = { route = ProfileRoute.SETTINGS })
                ProfileRoute.ABOUT -> AboutScreen(modifier = modifier, onBack = { route = ProfileRoute.SETTINGS })
                ProfileRoute.NONE -> Unit
            }
        }
        return
    }

    if (state.loading && state.user == null) {
        Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            SapTopBar("我的")
            LoadingBox()
        }
        return
    }
    val boundCount = state.accounts.count { !it.isLocal }
    val jwSupporting = when {
        boundCount > 0 -> "已绑定 $boundCount 个学号，点击管理"
        MemberState.hasFullAppFeatures -> "未绑定，点击绑定"
        else -> "教务课表暂不可用"
    }
    ProfileOverviewContent(
        modifier = modifier,
        avatarBitmap = avatarBitmap,
        displayName = state.user?.name ?: state.user?.nickname ?: "当前账号",
        studentId = state.user?.studentId,
        identities = identityLabels(state.identities, MemberState.roleCodes),
        showJwAccounts = MemberState.isJw,
        jwSupporting = jwSupporting,
        online = ConnectivityState.online,
        onEditProfile = { route = ProfileRoute.PROFILE_EDIT },
        onJwAccounts = { route = ProfileRoute.JW_ACCOUNTS },
        onPersonalization = {
            personalizationReturnRoute = ProfileRoute.NONE
            route = ProfileRoute.PERSONALIZATION
        },
        onFeedback = { route = ProfileRoute.FEEDBACK },
        onSettings = { route = ProfileRoute.SETTINGS },
    )
}

@Composable
internal fun ProfileOverviewContent(
    displayName: String,
    studentId: String?,
    identities: List<String>,
    showJwAccounts: Boolean,
    jwSupporting: String,
    online: Boolean,
    onEditProfile: () -> Unit,
    onJwAccounts: () -> Unit,
    onFeedback: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    avatarBitmap: Bitmap? = null,
    onPersonalization: () -> Unit = onSettings,
) {
    val fontScale = LocalDensity.current.fontScale
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        SapTopBar("我的")
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val singleColumn = maxWidth < 340.dp && fontScale >= 1.5f
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                // 变体 C：居中大头像身份头，点击进入「个人信息」二级菜单
                SapSectionCard(onClick = onEditProfile) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 18.dp)
                            .semantics(mergeDescendants = true) {},
                    ) {
                        ProfileAvatar(avatarBitmap, displayName, size = 68.dp)
                        Text(
                            displayName,
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        studentId?.let {
                            Text(
                                "学号 $it",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        IdentityTags(identities, centered = true)
                    }
                }

                Spacer(Modifier.height(20.dp))
                SapSectionHeader("快捷功能")

                // 2×2 大圆角动作磁贴（极窄屏 + 超大字自动退化为单列防挤压）
                val tileItems: List<@Composable (Modifier) -> Unit> = listOf(
                    { m ->
                        SapActionTile(
                            title = "个人信息",
                            supporting = "头像与网名资料",
                            leading = { IconBadge(AppIcons.Profile, size = 36.dp) },
                            onClick = onEditProfile,
                            modifier = m,
                        )
                    },
                    if (showJwAccounts) {
                        { m ->
                            SapActionTile(
                                title = "教务账号",
                                supporting = jwSupporting,
                                leading = { IconBadge(AppIcons.Academic, size = 36.dp) },
                                onClick = onJwAccounts,
                                modifier = m,
                            )
                        }
                    } else {
                        { m ->
                            SapActionTile(
                                title = "个性化",
                                supporting = "布局、配色与课表外观",
                                leading = { IconBadge(AppIcons.Palette, size = 36.dp) },
                                onClick = onPersonalization,
                                modifier = m,
                            )
                        }
                    },
                    { m ->
                        SapActionTile(
                            title = "意见反馈",
                            supporting = if (online) "提交与跟进 Issue" else "当前离线，联网后可用",
                            leading = { IconBadge(AppIcons.Feedback, size = 36.dp) },
                            enabled = online,
                            trailingTop = if (online) null else {
                                {
                                    Text(
                                        "离线",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            onClick = onFeedback,
                            modifier = m,
                        )
                    },
                    { m ->
                        SapActionTile(
                            title = "设置",
                            supporting = "个性化、模式与关于",
                            leading = { IconBadge(AppIcons.Settings, size = 36.dp) },
                            onClick = onSettings,
                            modifier = m,
                        )
                    },
                )

                if (singleColumn) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        tileItems.forEach { renderTile -> renderTile(Modifier.fillMaxWidth()) }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        tileItems.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { renderTile ->
                                    renderTile(Modifier.weight(1f).fillMaxHeight())
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** 顶部返回栏（子页共用）。 */
@Composable
private fun SubBar(title: String, onBack: () -> Unit) {
    SapTopBar(title, onBack = onBack)
}

/** 教务账号二级菜单：绑定 / 切换 / 备注 / 解绑。 */
@Composable
private fun JwAccountsScreen(modifier: Modifier, vm: ProfileViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsState()
    var showBind by remember { mutableStateOf(false) }
    var nicknameTarget by remember { mutableStateOf<BoundAccount?>(null) }

    val bound = state.accounts.filter { !it.isLocal }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        SubBar("教务账号", onBack)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
            SapSectionCard {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("已绑定学号", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (bound.isNotEmpty() && MemberState.isMember) {
                            TextButton(onClick = { showBind = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("添加")
                            }
                        }
                    }
                    if (bound.isEmpty()) {
                        Text(
                            "绑定后即可查看课表、成绩与考试安排。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        if (MemberState.hasFullAppFeatures) {
                            SapPrimaryButton(
                                label = "绑定教务账号",
                                onClick = { showBind = true },
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            )
                        }
                    } else {
                        bound.forEach { a ->
                            AccountRow(
                                account = a,
                                active = a.account == state.activeAccount,
                                onSwitch = { vm.switchAccount(a.account) },
                                onNickname = {
                                    vm.clearNicknameError()
                                    nicknameTarget = a
                                },
                                onUnbind = { vm.unbind(a.account) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBind) {
        AcademicBindDialog(vm, onBound = { showBind = false }, onDismiss = { showBind = false })
    }
    nicknameTarget?.let { target ->
        NicknameDialog(
            account = target,
            loading = state.nicknameSaving,
            error = state.nicknameError,
            onConfirm = { nick -> vm.setNickname(target.account, nick) { nicknameTarget = null } },
            onDismiss = {
                if (!state.nicknameSaving) {
                    vm.clearNicknameError()
                    nicknameTarget = null
                }
            },
        )
    }
}

/** 个人信息二级菜单：显示软协平台资料 + 修改网名/性别/头像（复用用户端 /api/auth/profile）。 */
@Composable
fun ProfileEditScreen(modifier: Modifier, vm: ProfileViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsState()
    val avatarBitmap by vm.avatar.collectAsState()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val user = state.user

    var nickname by remember(user?.id) { mutableStateOf(user?.nickname ?: "") }
    var gender by remember(user?.id) { mutableStateOf(user?.gender ?: 0) }
    var avatar by remember(user?.id) { mutableStateOf(user?.avatar ?: "") }
    var uploading by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            uploading = true
            scope.launch {
                vm.clearProfileError()
                val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                val url = if (bytes != null) vm.uploadAvatar(bytes, "avatar.jpg") else null
                uploading = false
                if (url != null) avatar = url
            }
        }
    }
    val avatarShown = avatarUrlOf(avatar, state.avatarVersion)

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        SubBar("个人信息", onBack)
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 头像（点击更换）
            Box(
                Modifier.padding(top = 8.dp).size(96.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(enabled = !uploading, role = Role.Button, onClickLabel = "更换头像") {
                        picker.launch("image/*")
                    },
                contentAlignment = Alignment.Center,
            ) {
                ProfileAvatar(avatarBitmap, user?.name, size = 96.dp, previewUrl = avatarShown)
                if (uploading) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
            }
            Text(
                "点击更换头像",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )

            Spacer(Modifier.height(20.dp))
            SapSectionCard {
                InfoLine("姓名", user?.name ?: "—")
                SapSectionDivider()
                InfoLine("学号", user?.studentId ?: "—")
                if (!user?.grade.isNullOrBlank()) {
                    SapSectionDivider()
                    InfoLine("年级", user?.grade!!)
                }
                SapSectionDivider()
                InfoLine("身份", identityLabels(state.identities, MemberState.roleCodes).joinToString(" / "))
            }

            Spacer(Modifier.height(16.dp))
            SapTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = "网名",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            // 性别选择
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "性别",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.align(Alignment.CenterVertically).padding(end = 8.dp),
                )
                FilterChip(
                    selected = gender == 1,
                    onClick = { gender = 1 },
                    label = { Text("男") },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = gender == 2,
                    onClick = { gender = 2 },
                    label = { Text("女") },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }

            state.profileError?.let {
                SapStatusBanner(
                    message = it,
                    isError = true,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }

            SapPrimaryButton(
                label = "保存",
                onClick = { vm.saveProfile(nickname.trim().ifBlank { null }, gender, avatar.ifBlank { null }, onBack) },
                enabled = !uploading,
                loadingLabel = if (state.profileSaving) "保存中…" else null,
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AccountRow(
    account: BoundAccount,
    active: Boolean,
    onSwitch: () -> Unit,
    onNickname: () -> Unit,
    onUnbind: () -> Unit,
) {
    val bg = if (active) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.surfaceVariant
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(bg)
            .clickable(enabled = !active, role = Role.Button, onClickLabel = "切换账号", onClick = onSwitch)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(account.nickname ?: account.account, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (account.nickname != null) account.account else "学号",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
            if (active) {
                Box(
                    Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) { Text("当前", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary) }
            } else {
                Text("切换", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        Row(modifier = Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                onClick = onNickname,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text("备注", style = MaterialTheme.typography.labelLarge)
            }
            TextButton(
                onClick = onUnbind,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text("解绑", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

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
        error = state.bindError,
        captchaImage = state.captchaImage,
        mfaPhone = state.mfaPhone,
        onConfirm = vm::bind,
        onSubmitCaptcha = vm::submitCaptcha,
        onSubmitMfa = vm::submitMfa,
        onResendMfa = vm::resendMfa,
        onDismiss = {
            if (!state.bindLoading) {
                vm.consumeBindResult()
                onDismiss()
            }
        },
    )
}

@Composable
private fun BindDialog(
    loading: Boolean,
    error: String?,
    captchaImage: String?,
    mfaPhone: String?,
    onConfirm: (String, String) -> Unit,
    onSubmitCaptcha: (String) -> Unit,
    onSubmitMfa: (String) -> Unit,
    onResendMfa: () -> Unit,
    onDismiss: () -> Unit,
) {
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf("") }
    var mfaCode by remember { mutableStateOf("") }
    val needCaptcha = captchaImage != null
    val needMfa = mfaPhone != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(when { needCaptcha -> "输入验证码"; needMfa -> "短信二次验证"; else -> "绑定教务账号" }) },
        text = {
            Column {
                when {
                    needCaptcha -> {
                        Text("教务要求验证码，自动识别未通过，请照图输入：", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        CaptchaImage(captchaImage)
                        OutlinedTextField(captcha, { captcha = it }, label = { Text("验证码") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                    needMfa -> {
                        Text(
                            if (mfaPhone.isNullOrBlank()) "该账号开启了短信二次验证，验证码已发送至你的安全手机，请输入："
                            else "该账号开启了短信二次验证，验证码已发送至 $mfaPhone，请输入：",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(mfaCode, { mfaCode = it }, label = { Text("短信验证码") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                        TextButton(onClick = onResendMfa, enabled = !loading, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("没收到？重新发送", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    else -> {
                        Text("使用你的学校统一身份认证（教务）账号密码", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(account, { account = it }, label = { Text("学校账号") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
                        OutlinedTextField(password, { password = it }, label = { Text("学校密码") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (loading) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(18.dp), strokeWidth = 2.dp)
                when {
                    needCaptcha -> TextButton(onClick = { onSubmitCaptcha(captcha); captcha = "" }, enabled = !loading) { Text("确定") }
                    needMfa -> TextButton(onClick = { onSubmitMfa(mfaCode); mfaCode = "" }, enabled = !loading) { Text("确定") }
                    else -> TextButton(onClick = { onConfirm(account, password) }, enabled = !loading) { Text("绑定") }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !loading) { Text("取消") } },
    )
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
        androidx.compose.foundation.Image(
            bitmap = bitmap,
            contentDescription = "验证码",
            modifier = Modifier.padding(top = 10.dp).size(width = 150.dp, height = 56.dp),
        )
    }
}

@Composable
private fun NicknameDialog(
    account: BoundAccount,
    loading: Boolean,
    error: String?,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var nickname by remember { mutableStateOf(account.nickname ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("备注名") },
        text = {
            Column {
                Text("给学号 ${account.account} 起个好认的名字（留空则不显示）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    nickname,
                    { if (it.length <= 40) nickname = it },
                    label = { Text("备注名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (loading) {
                    CircularProgressIndicator(
                        Modifier.padding(end = 8.dp).size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
                TextButton(
                    onClick = { onConfirm(nickname.ifBlank { null }) },
                    enabled = !loading,
                ) { Text("保存") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !loading) { Text("取消") } },
    )
}
