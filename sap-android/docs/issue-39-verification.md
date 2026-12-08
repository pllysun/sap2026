# Issue #39 · 我的、设置与反馈页面自检与验证记录

## 范围与实现摘要

- 目标分支：`codex/issue-39-profile-settings-feedback`（基于 `codex/schedule-ui` `b2fa153`）
- 涉及原生文件：
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/common/Controls.kt`（修复 `SapListRow` 透明容器以保留按压/焦点反馈、将 `SapTextField` 升级为持久外置顶标签与可读禁用态、新增 `SapSectionHeader` / `SapSectionCard` / `SapSectionDivider` / `SapStatusBanner`）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/profile/ProfileScreen.kt`（抽取 `ProfileOverviewContent`、按「账号与服务 / 偏好与设置」分组呈现、离线反馈语义禁用与「离线」标注、复用 `SapTopBar` / `SapConfirmDialog` / `SapTextField` / `SapPrimaryButton`、`ProfileEditScreen` 接入 `imePadding()` 与 ≥48 dp 性别单选芯片）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/profile/SettingsScreen.kt`（清晰划分「课表与外观 / 账号与授权 / 帮助与关于」、展示「个性化」入口与当前辅色圆点、整行 `Role.Switch` 语义的「显示成绩」开关、底部危险态退出按钮）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/profile/WebSettingsScreen.kt`（对齐 B 版分组卡片与「个性化」入口）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/profile/IdentityTags.kt`（改用 Material 3 `labelMedium` 与 `FlowRow` 间距）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/feedback/FeedbackScreen.kt`（抽取 `FeedbackListContent` / `FeedbackCreateContent`、字段级校验 `validateFeedbackForm` 并保留用户输入、高对比度低饱和状态与分类胶囊 `feedbackStatusTone` / `feedbackCategoryTone`、`FlowRow` 分类与附件布局、48 dp 图片移除与回复触控区、全页面接入 `imePadding()`）
  - `sap-android/app/src/debug/java/edu/csuft/sap/design/ProfileSettingsFeedbackPreview.kt` 与 `DesignGalleryActivity.kt`（调试设计图库入口）
  - `sap-android/app/src/test/java/edu/csuft/sap/ui/feedback/FeedbackFormValidationTest.kt`（字段校验边界与八套色板状态/分类胶囊 ≥ 4.5:1 对比度回归）

## Impeccable 原生 Android 自检（审查与修复）

### 平台合规结论
**通过（原生 Material 3）**。所有界面均使用 Jetpack Compose 与 Material 3 原生控件（`Surface`、`ListItem`、`OutlinedTextField`、`FilterChip`、`Switch`、`OutlinedButton`、`AlertDialog`），保留系统返回栈、边缘到边缘安全区、`sp` 字体缩放和 `imePadding()` 软键盘避让，无 Web 风格或跨平台移植控件。

### 审核健康度评分

| # | 维度 | 评分 | 关键说明 |
| --- | --- | --- | --- |
| 1 | Accessibility（无障碍与语义） | 4 / 4 | `uiautomator dump` 核查三个核心页 0 个 < 48 dp 触控目标；标题具 `heading()`；开关行整行合并 `Role.Switch`；表单错误具 `error()` 与 `LiveRegionMode.Polite`；八套色板胶囊对比度均 ≥ 4.5:1。 |
| 2 | Performance（性能） | 4 / 4 | 反馈列表与创建页使用 `LazyColumn` + 稳定 `key`；去除多余嵌套 `Box` 包装。 |
| 3 | Appearance & Theming（外观与主题） | 4 / 4 | 全量映射 Material 3 语义色、字体与圆角；系统深色模式下 B 版纸白页面与浅色系统栏图标保持一致；墨绿、雾蓝、陶橙实机截图验证通过。 |
| 4 | Platform Conformance（平台规范） | 4 / 4 | 保留既有权限条件、返回层级与原生按压涟漪；修复 `SapListRow` 内 `ListItem` 遮挡按压反馈的问题。 |
| 5 | Adaptivity（适配与安全区） | 4 / 4 | 覆盖 405 dp 常规屏、320 dp 窄屏、200% 系统字体、横屏与 Gboard 软键盘弹出安全区。 |
| **总分** | | **20 / 20** | **Excellent** |

### 首轮审查发现与修复复查

| 级别 | 发现的问题 | 修复措施 | 复查证据 |
| --- | --- | --- | --- |
| P1 | 320 dp + 200% 系统字体下，`SapTextField` 长标签（3 行）在 Material 3 浮动标签模式下顶部被卡片边缘裁切，且在浅灰底输入框上方出现白色补丁框。 | 将 `SapTextField` 改为在 `OutlinedTextField` 上方渲染持久可见 `labelLarge` 顶标签，天然支持任意行数折行且消除浮动切口。 | `13-feedback-long-320dp-font200-forest.png`、`07-feedback-field-error-405dp-forest.png`、`16-login-regression-405dp.png` |
| P1 | 320 dp + 200% 字体下长用户名换行至 4 行时，居中对齐的头像悬在中间。 | 个人页身份卡头像改为顶部对齐（`Alignment.Top` + `2.dp` 顶距），与姓名首行锚定。 | `10-profile-long-320dp-font200-forest.png` |
| P2 | 反馈表单「提交中…」在 405 dp 首屏仅露出底部按钮顶边，且禁用输入文字偏淡。 | 收紧表单卡内边距并将描述 `minLines` 调为 4；将禁用态文字对比度调至 `0.72f` 便于核对已提交内容。 | `05-feedback-submitting-405dp-forest.png` |
| P2 | 离线状态下「意见反馈」行仅靠弱化透明度区分，右侧仍显示可进入箭头。 | 离线态保留可读说明文字对比度，右侧箭头替换为明确「离线」语义标签。 | `02-profile-offline-405dp-mist.png` |

## 构建、单元测试与 Lint 结果

- 测试环境：Windows 11，Android SDK (`D:\codex-sap-android-toolchain\sdk`)，Gradle 8.9，Android 15（API 35）模拟器 `emulator-5582`
- 命令：`gradle :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --no-daemon`
- 结果：
  - `:app:assembleDebug`：**通过**（Debug APK `app-debug.apk` 安装并运行于 Android 15 模拟器）
  - `:app:testDebugUnitTest`：**333 个单元测试全部通过**（0 失败，0 错误；含新增 `FeedbackFormValidationTest` 4 项校验与八套色板对比度测试）
  - `:app:lintDebug`：**通过**（0 错误，116 警告，无本票引入的新增错误）
  - `impeccable detect`（HTML 原型静态检测）：调整静音文字对比度后 **0 条告警**

## 原生 APK 截图索引（归档于 `codex/issue-39-profile-settings-feedback-prototype`）

| 截图文件 | 视口 / 字体 / 配色 / 场景 |
| --- | --- |
| `01-profile-405dp-forest.png` | 405 dp · 100% · 墨绿 · 「我的」在线会员态（身份卡 + 账号与服务 + 偏好与设置 + 底栏） |
| `02-profile-offline-405dp-mist.png` | 405 dp · 100% · 雾蓝 · 「我的」离线禁用态（意见反馈清晰标示「离线」） |
| `03-settings-405dp-forest.png` | 405 dp · 100% · 墨绿 · 「设置」完整分组（含「个性化」入口、色点与「显示成绩」开关） |
| `04-feedback-list-405dp-forest.png` | 405 dp · 100% · 墨绿 · 「意见反馈」列表（高对比度状态/分类胶囊 + 搜索与筛选芯片） |
| `05-feedback-submitting-405dp-forest.png` | 405 dp · 100% · 墨绿 · 「提交反馈」提交中态（保留可读内容 + 禁用防重进度按钮） |
| `06-feedback-success-405dp-mist.png` | 405 dp · 100% · 雾蓝 · 「提交反馈」提交成功态（顶部 `SapStatusBanner` 成功反馈） |
| `07-feedback-field-error-405dp-forest.png` | 405 dp · 100% · 墨绿 · 「提交反馈」字段校验失败态（紧贴字段错误 + 保留输入） |
| `08-settings-system-dark-405dp.png` | 405 dp · 100% · 墨绿 · 系统深色模式下纸白外观与状态栏图标核对 |
| `09-settings-landscape-forest.png` | 横屏 · 100% · 墨绿 · 「设置」横屏滚动与无裁切核对 |
| `10-profile-long-320dp-font200-forest.png` | 320 dp · 200% · 墨绿 · 「我的」超长姓名与多身份标签折行 |
| `11-settings-long-320dp-font200-clay.png` | 320 dp · 200% · 陶橙 · 「设置」长个性化副标题与放大字体折行 |
| `12-feedback-error-320dp-font200-clay.png` | 320 dp · 200% · 陶橙 · 「提交反馈」网络失败横幅 + 窄屏大字 |
| `13-feedback-long-320dp-font200-forest.png` | 320 dp · 200% · 墨绿 · 「提交反馈」超长字段标签 3 行自然折行无裁切 |
| `14-feedback-ime-320dp-forest.png` | 320 dp · 100% · 墨绿 · Gboard 软键盘弹出，`imePadding()` 避让后标签与输入区完整可见 |
| `15-settings-logout-dialog-405dp.png` | 405 dp · 100% · 墨绿 · 退出登录 `SapConfirmDialog(destructive = true)` |
| `16-login-regression-405dp.png` | 405 dp · 100% · 墨绿 · 共享 `SapTextField` 改动在登录页错误态的视觉回归 |

## 覆盖缺口说明

- 本次视觉与交互自检在 Android 15 模拟器完成，采用本地样例数据驱动真实生产 Composable；真机 TalkBack 语音朗读节奏、真实校园网提交反馈的后端回执及「个性化」目标页全链路联调将由真机回归与后续交互票（#41 / #47）补齐。
