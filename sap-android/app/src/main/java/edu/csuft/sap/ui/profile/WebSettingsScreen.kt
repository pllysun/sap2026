package edu.csuft.sap.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.ui.common.LoadingBox
import edu.csuft.sap.ui.common.ModeOptionRow
import edu.csuft.sap.ui.common.SapConfirmDialog
import edu.csuft.sap.ui.common.SapListRow
import edu.csuft.sap.ui.common.SapSectionCard
import edu.csuft.sap.ui.common.SapSectionDivider
import edu.csuft.sap.ui.common.SapSectionHeader
import edu.csuft.sap.ui.common.ScreenHeader
import edu.csuft.sap.ui.feedback.FeedbackScreen
import edu.csuft.sap.ui.icons.AppIcons
import edu.csuft.sap.ui.icons.ChevronIcon
import edu.csuft.sap.ui.icons.IconBadge

private enum class WebRoute { HOME, PROFILE_EDIT, FEEDBACK, THEME, ANNOUNCEMENTS, PRIVACY, CHANGELOG }

/**
 * Web 模式底栏「设置」页：个人信息(登录账号) + 修改主题色 + 隐私协议 + 退出登录。
 * 完整 App 能力下还可在此切回教务模式。复用 ProfileViewModel / ThemeScreen / PrivacyScreen。
 */
@Composable
fun WebSettingsScreen(
    modifier: Modifier = Modifier,
    onLoggedOut: () -> Unit,
    vm: ProfileViewModel = viewModel(),
) {
    val state by vm.state.collectAsState()
    val avatarBitmap by vm.avatar.collectAsState()
    LaunchedEffect(vm) { vm.refresh() }
    val ctx = LocalContext.current
    var route by remember { mutableStateOf(WebRoute.HOME) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showModeInfo by remember { mutableStateOf(false) }

    // 拦截系统返回键：子页回退到设置首页，避免退到桌面
    BackHandler(enabled = route != WebRoute.HOME) { route = WebRoute.HOME }

    if (showLogoutConfirm) {
        SapConfirmDialog(
            title = "退出登录",
            message = "退出后需重新登录。确定退出？",
            confirmLabel = "退出登录",
            destructive = true,
            onDismiss = { showLogoutConfirm = false },
            onConfirm = { showLogoutConfirm = false; vm.logout(onLoggedOut) },
        )
    }

    AnimatedContent(
        targetState = route,
        label = "webSettingsRoute",
        transitionSpec = {
            val forward = targetState.ordinal >= initialState.ordinal
            val dir = if (forward) 1 else -1
            (slideInHorizontally(tween(280)) { full -> dir * full / 4 } + fadeIn(tween(280)))
                .togetherWith(slideOutHorizontally(tween(280)) { full -> -dir * full / 4 } + fadeOut(tween(280)))
        },
    ) { r ->
        when (r) {
            WebRoute.HOME -> Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                ScreenHeader("设置")
                if (state.loading && state.user == null) {
                    LoadingBox()
                } else {
                    // 让退出入口与内容处于同一滚动容器：内容不足一屏时由最小高度推到页面底部，
                    // 内容超出一屏时随设置内容自然滚动，不会固定遮挡或脱离上下文。
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = maxHeight)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                        ) {
                            // 个人信息：在线时可编辑；离线兜底时显示「离线模式」且不可点。
                            SapSectionCard(onClick = if (ConnectivityState.online) ({ route = WebRoute.PROFILE_EDIT }) else null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp)
                                        .semantics(mergeDescendants = true) {},
                                ) {
                                    if (!ConnectivityState.online) {
                                        Box(
                                            Modifier.size(48.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("离", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                        }
                                        Column(Modifier.padding(start = 14.dp)) {
                                            Text("离线模式", style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                "服务器暂时连不上，仅本地课表可用，联网后自动恢复",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(top = 2.dp),
                                            )
                                        }
                                    } else {
                                        ProfileAvatar(avatarBitmap, state.user?.name ?: state.user?.nickname, size = 52.dp)
                                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                            Text(state.user?.name ?: state.user?.nickname ?: "当前账号", style = MaterialTheme.typography.titleMedium)
                                            state.user?.studentId?.let {
                                                Text(
                                                    "学号 $it",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(top = 2.dp),
                                                )
                                            }
                                            IdentityTags(identityLabels(state.identities, MemberState.roleCodes))
                                        }
                                        ChevronIcon()
                                    }
                                }
                            }

                            Spacer(Modifier.height(20.dp))
                            SapSectionHeader("课表与外观")
                            SapSectionCard {
                                SapListRow(
                                    title = "个性化",
                                    supporting = "布局、主体配色与课表外观",
                                    leading = { IconBadge(AppIcons.Palette, size = 36.dp) },
                                    onClick = { route = WebRoute.THEME },
                                    trailing = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Box(
                                                Modifier
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary)
                                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                            )
                                            ChevronIcon()
                                        }
                                    },
                                )
                                if (MemberState.availableModes.size > 1) {
                                    SapSectionDivider()
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("课表模式", style = MaterialTheme.typography.bodyLarge)
                                                Text(
                                                    "切换个人、网页或班级课表",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(top = 2.dp),
                                                )
                                            }
                                            TextButton(onClick = { showModeInfo = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                                Text("模式说明")
                                            }
                                        }
                                        Column(Modifier.fillMaxWidth().padding(top = 6.dp).selectableGroup()) {
                                            MemberState.availableModes.forEach { item ->
                                                ModeOptionRow(item, MemberState.effectiveMode == item, false, horizontalPadding = 0.dp) {
                                                    MemberState.requestMode(ctx, item)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(20.dp))
                            SapSectionHeader("帮助与反馈")
                            SapSectionCard {
                                SapListRow(
                                    title = "意见反馈",
                                    supporting = if (ConnectivityState.online) "提交建议并查看维护者处理进度"
                                    else "当前离线，联网后可提交和查看反馈",
                                    leading = { IconBadge(AppIcons.Feedback, size = 36.dp) },
                                    enabled = ConnectivityState.online,
                                    onClick = { route = WebRoute.FEEDBACK },
                                    trailing = { ChevronIcon() },
                                )
                                SapSectionDivider()
                                SapListRow(
                                    title = "课表公告",
                                    leading = { IconBadge(AppIcons.Bell, size = 36.dp) },
                                    onClick = { route = WebRoute.ANNOUNCEMENTS },
                                    trailing = { ChevronIcon() },
                                )
                                SapSectionDivider()
                                SapListRow(
                                    title = "隐私协议",
                                    leading = { IconBadge(AppIcons.Shield, size = 36.dp) },
                                    onClick = { route = WebRoute.PRIVACY },
                                    trailing = { ChevronIcon() },
                                )
                                SapSectionDivider()
                                SapListRow(
                                    title = "更新日志",
                                    leading = { IconBadge(AppIcons.Update, size = 36.dp) },
                                    onClick = { route = WebRoute.CHANGELOG },
                                    trailing = { ChevronIcon() },
                                )
                            }

                            if (ConnectivityState.online) {
                                Spacer(Modifier.height(24.dp))
                                Spacer(Modifier.weight(1f))
                                OutlinedButton(
                                    onClick = { showLogoutConfirm = true },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                    shape = MaterialTheme.shapes.medium,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    ),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            AppIcons.Logout,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text("退出登录", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }
            }
            WebRoute.PROFILE_EDIT -> ProfileEditScreen(modifier = modifier, vm = vm, onBack = { route = WebRoute.HOME })
            WebRoute.FEEDBACK -> FeedbackScreen(modifier = modifier, onBack = { route = WebRoute.HOME })
            WebRoute.THEME -> ThemeScreen(modifier = modifier, onBack = { route = WebRoute.HOME })
            WebRoute.ANNOUNCEMENTS -> AnnouncementScreen(modifier = modifier, onBack = { route = WebRoute.HOME })
            WebRoute.PRIVACY -> PrivacyScreen(modifier = modifier, onBack = { route = WebRoute.HOME }, offline = !ConnectivityState.online)
            WebRoute.CHANGELOG -> ChangelogScreen(modifier = modifier, onBack = { route = WebRoute.HOME })
        }
    }
    if (showModeInfo) {
        AlertDialog(
            onDismissRequest = { showModeInfo = false },
            title = { Text("课表模式说明") },
            text = {
                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    Text("教务课表\n自动采集个人各学期课表、成绩和考试安排；需要绑定教务账号。")
                    Text("Web课表\n在学校网页中自行登录并导入个人课表；账号密码不经过服务器，但不会自动获取成绩。")
                    Text("班级课表\n无需账号密码，按学期、学院、专业和班级选择公共课表；与个人课表可能因重修、选课而略有差异。")
                }
            },
            confirmButton = { TextButton(onClick = { showModeInfo = false }) { Text("知道了") } },
        )
    }
}
