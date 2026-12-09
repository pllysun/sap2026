# #45 验证记录

需求方于 2026-12-08 确认验收通过。两种恢复的作用范围、取消和重启后的结果以此原型归档。原型按 Prototype 的 LOGIC 分支归档，验收问题是两类恢复分别改动哪些设置，以及取消和进程重启后的状态。[单文件逻辑原型](issue-45-reset.prototype.html)

## 功能测试

- 实现基于 `codex/schedule-ui` 的 #42 布局偏好，并合入独立分支已验收的 #44 配色实现。标准课表首次执行当前外观恢复时启用该课表的独立外观记录，保留其他课表使用的设备级显示配置。快速课表继续按学生身份保存。
- 使用 OpenJDK 21、Gradle 8.9 及 Android 15 API 35 Pixel 6 模拟器。受控数据经 Debug 夹具写入原有存储，通过真实首页和个性化界面操作。模拟重启使用 `am force-stop` 和重新启动 Activity，并校验进程变更。受控夹具复现参见 [操作脚本](issue-45-fixture/README.md)。
- `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过。351 项单测全部通过，其中 3 项覆盖标准课表范围及重载、缺少目标和快速课表默认值。Lint 0 错误。
- 测试 APK 版本为 2.8（453），包名 `edu.csuft.sap.issue45qa`，已核对 APK 内版本及 Debug 签名。SHA-256 为 `45cf6553200d750dac308c32fdfd464bab8fe70e3e22150618bb1ab4d7420102`。
- 独立 HTML 通过浏览器交互走查。覆盖四组引导、自定义操作顺序、取消、Esc、焦点归还和 375 px 视口。

| 场景 | 原生结果 |
| --- | --- |
| 两个确认的取消路径 | 点「取消」和系统返回均关闭对应确认，已保存的通用和当前课表设置保持原样。 |
| 恢复通用个性化 | 七列周表和墨绿恢复，已保存的自定义辅色键被移除。班级课表的卡片配置、背景、课程与其他课表保持原样。重新启动后读取到同一保存结果。 |
| 标准课表外观 | 从「我的 → 设置」确认恢复，再由「课表设置」进入复核。当前课表的卡片字号、高度、圆角和背景恢复，保留开学日期、周数、课程数据、其他课表及其共享背景文件。 |
| 无当前课表 | 只显示通用恢复入口。确认通用恢复后强停重启，仍显示墨绿并只提供通用恢复。 |
| 快速课表外观 | 恢复学生 A 并重启后，课程卡字号从 16 sp 恢复为默认 11 sp，缓存课程仍可读。切换到学生 B，其字号仍为 16 sp。布局、预设和辅色保留。 |

## Impeccable 原生视觉自检

检查范围为个性化的恢复区和确认对话框。沿用 B 版和 Material 3 的原生对话框及系统返回，文本区可滚动，标题为无障碍标题，两个动作采用带文本的原生按钮。

- 常规竖屏 405 × 870 dp，字体 100%。使用雾蓝与自定义辅色检查两个动作，使用墨绿复查背景和确认按钮。实测墨绿对话框标题对比度 11.88:1，确认按钮白字 6.92:1。雾蓝自定义辅色确认白字 6.63:1。红色恢复动作在墨绿纸面为 6.70:1。
- 320 × 650 dp、字体 200% 下发现原 Material 对话框在紧凑窗口贴边。增加双侧 8 dp 外边距，缩短范围说明并允许正文滚动。[贴边截图](issue-45-evidence/before-compact-dialog-edge.png)
- 在系统减少动效开启时复查 320 dp 窄屏、横屏 820 × 375 dp 和标准 405 dp。B 版应用配色在系统夜间模式下仍使用对应的纸面色。确认和取消的触控区域在这些场景均达到 48 dp。

| 维度 | 检查依据 |
| --- | --- |
| 无障碍 | Compose 原生标题与按钮语义，确认和取消区均至少 48 dp。键盘可聚焦取消。TalkBack 在模拟器上聚焦到标题，取消后焦点回到个性化页的返回按钮。完整顺序朗读与声音待真机实测。 |
| 性能 | 延续 LazyColumn 和已有本机保存方式。恢复复用各范围的现有保存路径。正文滚动只在空间受限时起作用。 |
| 外观与主题 | 使用现有语义色、排版、形状和遮罩。视觉对比和操作层级在多个 B 版配色下核对。 |
| Android 平台一致性 | 点取消与系统返回有效。焦点与按压使用原生 Material 行为。 |
| 自适应 | 正文可滚动，按钮在字体放大时换行。复查窄屏和横屏可触达性。 |

## 原生截图

| 视口与配色 | 证据 |
| --- | --- |
| 405 × 870 dp，100%，雾蓝与自定义辅色 | [通用确认](issue-45-evidence/01-general-confirm-405dp.png) · [当前课表确认](issue-45-evidence/02-appearance-confirm-405dp.png) · [无当前课表](issue-45-evidence/04-no-current-schedule-405dp.png) |
| 405 × 870 dp，100%，重启后 | [标准课表](issue-45-evidence/03-class-after-restart-405dp.png) · [快速课表](issue-45-evidence/06-quick-after-restart-405dp.png) |
| 320 × 650 dp，200%，墨绿，系统夜间模式 | [通用确认](issue-45-evidence/07-general-320dp-font200.png) · [当前课表确认](issue-45-evidence/08-appearance-320dp-font200.png) |
| 820 × 375 dp 横屏，130%，墨绿 | [通用确认](issue-45-evidence/10-general-landscape-820dp.png) · [当前课表确认](issue-45-evidence/09-appearance-landscape-820dp.png) |
| 405 × 870 dp，100%，陶橙 | [确认与主题](issue-45-evidence/14-appearance-clay-405dp.png) · [键盘焦点](issue-45-evidence/11-keyboard-focus.png) · [TalkBack 标题](issue-45-evidence/12-talkback-dialog-title.png) · [退出确认后的焦点](issue-45-evidence/13-talkback-after-dismiss.png) |

[Compose Material 对话框](https://developer.android.com/develop/ui/compose/components/dialog) · [Compose 无障碍默认行为](https://developer.android.com/develop/ui/compose/accessibility/api-defaults)
