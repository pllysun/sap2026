# Issue #39 · 我的、设置与反馈页面自检与验证记录

## 范围与验收结论

- **验收结论**：需求方明确验收通过三变体 UI 原型，并选定 **变体 C（快捷磁贴 + 2×2 表单）** 落盘至原生代码。
- 目标合入分支：`codex/schedule-ui`（开发分支 `codex/issue-39-profile-settings-feedback`，原型与证据归档分支 `codex/issue-39-profile-settings-feedback-prototype`）
- 涉及原生文件：
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/common/Controls.kt`（修复 `SapListRow` 透明容器以保留按压/焦点反馈、将 `SapTextField` 升级为持久外置顶标签与可读禁用态、新增 `SapSectionHeader` / `SapSectionCard` / `SapSectionDivider` / `SapActionTile` / `SapStatusBanner`）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/profile/ProfileScreen.kt`（变体 C 居中大头像身份卡 + 2×2 快捷磁贴网格、极窄大字自动退化单列、离线反馈「离线」标注与禁用、复用 `SapTopBar` / `SapConfirmDialog` / `SapTextField` / `SapPrimaryButton`、`ProfileEditScreen` 接入 `imePadding()` 与 ≥ 48 dp 性别芯片）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/profile/SettingsScreen.kt`（变体 C 顶部并排「课表模式 + 个性化」双核心磁贴含辅色圆点、「界面开关」整行 `Role.Switch`、「授权与信息」分组卡、柔和底色 `errorContainer` 退出按钮）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/profile/WebSettingsScreen.kt`（对齐 B 版分组卡片、「个性化」入口与退出按钮）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/profile/IdentityTags.kt`（改用 Material 3 `labelMedium` 与居中折行支持）
  - `sap-android/app/src/main/java/edu/csuft/sap/ui/feedback/FeedbackScreen.kt`（变体 C「第一步 · 选择问题类型」2×2 带副标题单选格 +「第二步 · 填写说明与附件」统一卡片、字段级校验 `validateFeedbackForm` 并保留用户输入、高对比度状态与分类胶囊、48 dp 图片移除与回复触控区、全页 `imePadding()`）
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
| P1 | 变体 C 的双列磁贴与 2×2 分类格在 320 dp + 200% 超大字体下容易产生窄列单字折行。 | 基于 `BoxWithConstraints` 与 `LocalDensity.current.fontScale`，当 `maxWidth < 340.dp && fontScale >= 1.5f` 时自动退化为全宽单列卡片。 | `10-profile-long-320dp-font200-forest.png`、`11-settings-long-320dp-font200-clay.png`、`12-feedback-error-320dp-font200-clay.png` |
| P2 | 反馈表单「提交中…」在 405 dp 首屏按钮偏低，且禁用输入文字偏淡。 | 整合「第二步 · 填写说明与附件」为单卡并将描述 `minLines` 调为 4；将禁用态文字对比度调至 `0.72f` 便于核对已提交内容。 | `05-feedback-submitting-405dp-forest.png` |
| P2 | 离线状态下「意见反馈」仅靠弱化透明度区分不够直观。 | 离线态磁贴右上角显示明确「离线」语义标签并保留可读说明文字对比度。 | `02-profile-offline-405dp-mist.png` |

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
