package edu.csuft.sap.design

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import edu.csuft.sap.data.account.AppMode
import edu.csuft.sap.data.remote.dto.FeedbackIssueDto
import edu.csuft.sap.ui.common.SapConfirmDialog
import edu.csuft.sap.ui.common.SapDestination
import edu.csuft.sap.ui.common.SapNavigationBar
import edu.csuft.sap.ui.feedback.FeedbackCreateContent
import edu.csuft.sap.ui.feedback.FeedbackListContent
import edu.csuft.sap.ui.feedback.FeedbackViewModel
import edu.csuft.sap.ui.feedback.validateFeedbackForm
import edu.csuft.sap.ui.profile.AppSettingsScreen
import edu.csuft.sap.ui.profile.ProfileOverviewContent

/** Issue #39 native preview gallery backed by real production composables and sample state. */
@Composable
internal fun ProfileSettingsFeedbackPreview(screen: String) {
    var mode by rememberSaveable { mutableStateOf(AppMode.QUICK) }
    var showGrade by rememberSaveable { mutableStateOf(true) }
    var showLogoutConfirm by rememberSaveable { mutableStateOf(false) }

    when (screen) {
        "profile-39", "profile-39-offline", "profile-39-long" -> {
            val offline = screen == "profile-39-offline"
            val longLabels = screen == "profile-39-long"
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { SapNavigationBar(SapDestination.entries, SapDestination.Profile) {} },
            ) { insets ->
                Column(
                    Modifier
                        .padding(insets)
                        .consumeWindowInsets(insets)
                        .fillMaxSize(),
                ) {
                    ProfileOverviewContent(
                        displayName = if (longLabels) "林知远（计算机与数学学院软件工程方向）" else "林知远",
                        studentId = "20241832",
                        identities = if (longLabels) {
                            listOf("2025届软件协会技术研发部负责人", "快速课表与教务课表共建成员")
                        } else {
                            listOf("2025届宣传部部长")
                        },
                        showJwAccounts = !offline,
                        jwSupporting = if (longLabels) "已绑定 2 个学号（含本学期主修与辅修账号），点击进入切换、备注与解绑" else "已绑定 1 个学号，点击管理",
                        online = !offline,
                        onEditProfile = {},
                        onJwAccounts = {},
                        onFeedback = {},
                        onSettings = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        "settings-39", "settings-39-long" -> {
            val longLabels = screen == "settings-39-long"
            AppSettingsScreen(
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
                mode = mode,
                onSelectMode = { mode = it },
                onTheme = {},
                onMcpKeys = {},
                onAnnouncements = {},
                onPrivacy = {},
                onChangelog = {},
                onAbout = {},
                onLogout = { showLogoutConfirm = true },
                onBack = {},
                showGradeOption = true,
                showGrade = showGrade,
                onShowGradeChange = { showGrade = it },
                personalizationSummary = if (longLabels) {
                    "七列周表 / 双栏周卡 / 日期轴周程、八套主体配色、自定义辅色与课程卡外观"
                } else {
                    "布局、主体配色与课表外观"
                },
            )
            if (showLogoutConfirm) {
                SapConfirmDialog(
                    title = "退出登录",
                    message = "退出后需重新输入平台账号密码登录。确定退出？",
                    confirmLabel = "退出登录",
                    destructive = true,
                    onDismiss = { showLogoutConfirm = false },
                    onConfirm = { showLogoutConfirm = false },
                )
            }
        }

        "feedback-39-list" -> {
            var status by rememberSaveable { mutableStateOf("OPEN") }
            var category by rememberSaveable { mutableStateOf("ALL") }
            var mine by rememberSaveable { mutableStateOf(false) }
            val filtered = sampleFeedbackIssues.filter { issue ->
                (status == "ALL" || issue.status == status) &&
                    (category == "ALL" || issue.category == category) &&
                    (!mine || issue.mine)
            }
            FeedbackListContent(
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
                state = FeedbackViewModel.UiState(
                    issues = filtered,
                    total = filtered.size.toLong(),
                    status = status,
                    category = category,
                    mine = mine,
                ),
                onBack = {},
                onCreate = {},
                onOpen = {},
                onRefresh = {},
                onStatus = { status = it },
                onCategory = { category = it },
                onMine = { mine = it },
                onSearch = {},
            )
        }

        else -> {
            val initialState = screen.removePrefix("feedback-39-form").removePrefix("-")
            val longLabels = initialState == "long"
            var category by rememberSaveable { mutableStateOf("BUG") }
            var title by rememberSaveable {
                mutableStateOf(
                    when (initialState) {
                        "field-error" -> "太短"
                        "submitting", "success", "error" -> "双栏周卡在 320 dp 窄屏下长课程名显示正常"
                        "long" -> "在放大字体与窄屏环境下提交课表显示异常与个性化入口联动反馈"
                        else -> ""
                    },
                )
            }
            var content by rememberSaveable {
                mutableStateOf(
                    when (initialState) {
                        "field-error" -> "不足十字"
                        "submitting", "success", "error" -> "复现步骤：进入「我的 -> 设置 -> 个性化」切换配色后返回课表，确认长课名与教室信息保持可读。"
                        "long" -> "开启系统 200% 字体缩放并在 320 dp 宽度下填写长标题与详细描述，确认输入标签、计数器、附件说明与提交按钮均保持清晰且不被软键盘遮挡。"
                        else -> ""
                    },
                )
            }
            var titleError by rememberSaveable {
                mutableStateOf(if (initialState == "field-error") "标题须为 4～120 个字符" else null)
            }
            var contentError by rememberSaveable {
                mutableStateOf(if (initialState == "field-error") "请用 10～5000 个字符描述问题或建议" else null)
            }
            var submitting by rememberSaveable { mutableStateOf(initialState == "submitting") }
            var submitError by rememberSaveable {
                mutableStateOf(
                    if (initialState == "error") "网络连接超时，已为你保留当前填写的标题与描述，可检查网络后重新提交。"
                    else null,
                )
            }
            var submitSuccess by rememberSaveable {
                mutableStateOf(
                    if (initialState == "success") "Issue #128 已创建并同步至反馈列表，可在「意见反馈」查看维护者回复。"
                    else null,
                )
            }

            FeedbackCreateContent(
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
                category = category,
                onCategoryChange = { category = it },
                title = title,
                onTitleChange = {
                    if (it.length <= 120) {
                        title = it
                        titleError = null
                        submitError = null
                    }
                },
                titleError = titleError,
                content = content,
                onContentChange = {
                    if (it.length <= 5000) {
                        content = it
                        contentError = null
                        submitError = null
                    }
                },
                contentError = contentError,
                selectedImageUris = emptyList(),
                readingImages = false,
                imageError = null,
                submitting = submitting,
                submitError = submitError,
                submitSuccessMessage = submitSuccess,
                onBack = {},
                onPickImages = {},
                onRemoveImage = {},
                onSubmit = {
                    val errors = validateFeedbackForm(title, content)
                    if (errors.hasErrors) {
                        titleError = errors.titleError
                        contentError = errors.contentError
                    } else {
                        titleError = null
                        contentError = null
                        submitError = null
                        submitting = false
                        submitSuccess = "Issue #129 已创建并同步至反馈列表。"
                    }
                },
                titleLabel = if (longLabels) "反馈标题（建议包含页面名称与现象关键词）" else "标题",
                contentLabel = if (longLabels) "详细问题描述与复现操作步骤说明" else "详细描述",
            )
        }
    }
}

private val sampleFeedbackIssues = listOf(
    FeedbackIssueDto(
        id = 128,
        title = "双栏周卡下长课程名称与教室信息希望保持两行完整展示",
        content = "在 320 dp 窄屏查看《习近平新时代中国特色社会主义思想概论》时，希望能清晰读到教学楼与教室号。",
        category = "EXPERIENCE",
        categoryText = "体验优化",
        status = "OPEN",
        reporterName = "林知远",
        mine = true,
        commentCount = 3,
        createdAt = "2026-12-07T14:20:00",
        updatedAt = "2026-12-07T18:45:00",
    ),
    FeedbackIssueDto(
        id = 124,
        title = "离线状态下查看门户课表缓存的提示信息已更清晰",
        content = "校园网断开时能够一眼区分已确认无课与需要重新登录，不再误以为课表丢失。",
        category = "FEATURE",
        categoryText = "功能建议",
        status = "CLOSED",
        reporterName = "陈同学",
        mine = false,
        commentCount = 2,
        createdAt = "2026-12-05T09:10:00",
        updatedAt = "2026-12-06T20:15:00",
    ),
    FeedbackIssueDto(
        id = 121,
        title = "反馈表单放大字体后上传图片按钮文字换行异常",
        content = "在系统字体 200% 时按钮被挤压成竖排单字，建议改为自适应折行布局。",
        category = "BUG",
        categoryText = "问题反馈",
        status = "OPEN",
        reporterName = "王同学",
        mine = false,
        commentCount = 1,
        createdAt = "2026-12-04T16:30:00",
        updatedAt = "2026-12-07T11:00:00",
    ),
)
