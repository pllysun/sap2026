# #37 个性化页面验证记录

## 原型

[打开独立 HTML 原型](issue-37-personalization.prototype.html)。在浏览器直接打开文件，使用底部箭头切换页面排法，或使用 `?variant=A`、`?variant=B`、`?variant=C`。A 为连续滚动，B 将预览固定在上方，C 用逐节展开整理设置。需求方选择 C，Compose 已按该排法实现。三种排法都保留七列周表、双栏周卡和日期轴周程的布局选择。

程序通过 Chrome 验证了三种页面排法、URL 切换、三种课表布局、八套配色、有课样本、已确认空周、示例课表、色值错误提示、关闭弹窗后的焦点和两种模拟恢复。320、405 和 820 CSS px 宽度下，页面可完整滚动且无横向溢出。

## C 版 Impeccable 原生复查

在 Pixel 6 Android 15 模拟器安装 Debug APK 2.8（209）。C 版默认打开「课表布局」。每次只展开一组，重复点标题可收起。组标题行采用 56 dp 高度下限、展开状态语义和方向箭头。常规屏核对焦点可达和触控尺寸，窄屏核对放大字体后的日期、色板与恢复弹窗。TalkBack 的语音朗读仍待真机验证。

| 场景 | 原生结果 | 截图 |
| --- | --- | --- |
| 405 dp、100% 字体 | 默认展开、切换分组、全部收起通过。切到双栏或日期轴仍显示长课名和课程变更。 | [默认布局](issue-37-evidence/c/01-c-default-405dp.png) · [全部收起](issue-37-evidence/c/02-c-all-collapsed-405dp.png) · [双栏](issue-37-evidence/c/03-c-cards-405dp.png) · [日期轴](issue-37-evidence/c/04-c-timeline-405dp.png) |
| 配色、取色盘和现有外观 | 八套色板可见，选雾蓝后主题随之更新。展开取色盘入口会收起配色组。打开当前课表外观后可以滚到背景设置。 | [主体配色](issue-37-evidence/c/05-c-palette-405dp.png) · [背景设置](issue-37-evidence/c/06-c-appearance-background-405dp.png) |
| 确认与返回 | 两种恢复仍能打开，系统返回关闭弹窗并保留「恢复默认」分组的展开状态。 | [通用恢复](issue-37-evidence/c/07-c-general-reset-405dp.png) · [当前课表恢复](issue-37-evidence/c/08-c-appearance-reset-405dp.png) |
| 空周和示例 | 保留已确认空周和明确标注的示例状态。 | [空周](issue-37-evidence/c/09-c-empty-405dp.png) · [示例](issue-37-evidence/c/10-c-example-405dp.png) |
| 320 dp、200% 字体、减少动效及横屏 | 双位日期完整，色板随可用宽度重排为两列，恢复弹窗的取消与确认可达。横屏可滚动至分组入口。 | [窄屏日期](issue-37-evidence/c/11-c-grid-320dp-font200.png) · [大字色板](issue-37-evidence/c/12-c-palette-320dp-font200.png) · [恢复弹窗](issue-37-evidence/c/13-c-reset-320dp-font200.png) · [横屏](issue-37-evidence/c/14-c-landscape.png) |

## C 版 Android 功能回归

- `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug` 均通过。333 项单元测试通过，Lint 0 个错误、92 条警告。
- 从已有班级课表打开「课表设置 → 个性化」，预览显示当前周的课程。点顶栏返回设置，再用系统返回，仍显示原课表周。[已有入口](issue-37-evidence/c/15-c-existing-schedule-entry.png)

## 合入 #35 后的复查

基于 [周表合入提交](https://github.com/pllysun/sap2026/commit/66e08c3216b5328b8dcbdde4ab5000326bf2d1d4) 合并 C 版，保留 #35 的正式课表课格命中范围、调课读名与日期轴样式。个性化预览共用七列网格，预览课程是只读内容。三种布局的选择共用 `WeekLayout`。

- Android 15 模拟器安装 Debug APK 2.8（215）。复查 C 版分组、色板、两种恢复确认、320 dp / 200% 字体和横屏。已有班级课表入口返回后仍停在原周。
- 复查正式课表的课程详情和返回、单节长课名、320 dp / 200% 下的日期轴，以及日历至共用课程详情。
- `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug` 均通过。334 项单元测试通过，Lint 0 个错误、91 条警告。

[合入提交](https://github.com/pllysun/sap2026/commit/84dc73ef5d97ac4ece810e1697c92662d560d33c) · [原生 C 版 405 dp](issue-37-evidence/integration/personalization-405dp.png) · [原生 C 版 320 dp 200%](issue-37-evidence/integration/personalization-320dp-font200.png) · [正式课表调课详情](issue-37-evidence/integration/course-detail.png)

## A 阶段 Impeccable 原生自检

Pixel 6 模拟器，Android 15 / API 35。安装 Debug APK 2.8，初轮构建 206，复查构建 208。证据中的有课样本、空周和示例来自本地调试图库。主题检查覆盖默认墨绿、雾蓝和陶橙，系统深色设置下 App 继续使用现有的纸面主题。

| 场景 | 检查结果 | 原生截图 |
| --- | --- | --- |
| 405 dp、100% 字体 | 三种布局均可切换。双栏和日期轴显示长课名，变更课程在读序中有「课程变更」文字。 | [七列周表](issue-37-evidence/01-grid-405dp.png) · [双栏周卡](issue-37-evidence/02-day-cards-405dp.png) · [日期轴周程](issue-37-evidence/03-timeline-405dp.png) |
| 配色与取色盘 | 八套色板有名称和选中勾。切换冷暖色时，页面底色、边框和选中容器同步更新。取色盘有可见色值标签、取消与确认。 | [雾蓝](issue-37-evidence/04-mist-palettes-405dp.png) · [陶橙](issue-37-evidence/05-clay-palettes-405dp.png) · [取色盘](issue-37-evidence/06-picker-405dp.png) |
| 空周与示例 | 已确认空周显示空状态文案。缺少课表时单独标出「示例课表」。 | [已确认空周](issue-37-evidence/09-empty-405dp.png) · [示例课表](issue-37-evidence/10-example-405dp.png) |
| 320 dp、200% 字体和减少动效 | 初检发现双位日数字被截断、节次轴的时刻文字被裁剪。按日期列宽限制衬线数字字号，放大字体时七列缩略预览的左轴只显示节号。复查可读 7–13 日，色板变为两列，滚动可到恢复区。 | [修正前](issue-37-evidence/11-grid-320dp-font200-before.png) · [修正后](issue-37-evidence/11-grid-320dp-font200.png) · [色板与取色盘入口](issue-37-evidence/12-accent-320dp-font200.png) |
| 确认与系统返回 | 两个弹窗均显示影响范围。系统返回关闭弹窗，底层操作区保持可达。320 dp、200% 下标题和说明可折行，取消与确认可见。 | [通用恢复](issue-37-evidence/07-general-reset-405dp.png) · [当前课表恢复](issue-37-evidence/08-appearance-reset-405dp.png) · [200% 字体弹窗](issue-37-evidence/13-reset-320dp-font200.png) |
| 宽窗口和安全区 | 在 820 × 375 dp 横屏和 600 dp 宽窗口核对顶部安全区与内容宽度。 | [横屏](issue-37-evidence/14-landscape.png) · [600 dp](issue-37-evidence/17-tablet-600dp.png) |

初检还发现正文继承了宿主默认黑色。修正后正文使用当前主题的 `onSurface`，取色盘在浅色或暖色候选下保持原生 Material 3 样式。Android UI 层级确认日期节点有完整读名，布局行暴露可聚焦、可勾选和已勾选状态，三行均满足 48 dp 最小触控尺寸。语音朗读和真机手势留待设备验收。

## A 阶段 Android 功能回归

- `:app:assembleDebug`、`:app:testDebugUnitTest` 和 `:app:lintDebug` 通过。329 项测试通过，Lint 0 个错误、92 条警告。内含八套主体配色和亮辅色的对比度测试。
- 在模拟器走已有班级课表入口。打开「课表设置 → 个性化」，预览出现所选周的课程。用顶栏返回课表设置，再用系统返回，仍显示原课表周。[已有入口的预览](issue-37-evidence/16-existing-schedule-entry.png)
- 工单的后续交互场景包括双入口和实际预览来源、跨模式与重启保存，以及恢复的完整写入路径。[#41](https://github.com/pllysun/sap2026/issues/41) · [#42](https://github.com/pllysun/sap2026/issues/42) · [#44](https://github.com/pllysun/sap2026/issues/44) · [#45](https://github.com/pllysun/sap2026/issues/45)

## 验收状态

需求方于 2026-12-08 明确回复「通过」，验收方案为 C（分组展开）。归档分支为 `codex/issue-37-personalization-prototype`。[Issue #37](https://github.com/pllysun/sap2026/issues/37)
