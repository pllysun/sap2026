# #44 配色验收记录

## 可操作原型

双击打开 [配色逻辑原型](issue-44-palettes.prototype.html)。三个引导场景覆盖「换预设清除覆盖」「重启恢复」「旧版升级与无效输入」，另有八套预设、色值、取色盘、布局与模拟重启的自由操作。Chromium 已打开本地 HTML，走完三个场景并检查 320、405 和 920 CSS px 宽度。

## Android 功能验证

- Gradle 8.9、JDK 21、Android SDK 34。运行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`。346 项测试通过，Lint 0 错误、92 条警告。Debug APK 版本 2.8（246），APK 签名验证通过。配色切换、重启和迁移验证使用 244，横屏、键盘、课程识别色和变更复查使用 246。交付 APK 的 SHA-256 为 `BD699B01F28D79CE019BD9348C7DC59F8AC22102511C167C516A180CF60FD5F0`。
- 全新安装默认显示墨绿。通过「课表设置 → 个性化」逐一操作八套色板，读取 App 的本地偏好确认全部可写入。切换配色时，当前双栏周卡继续显示同一周和课程。
- 雾蓝下输入非法色值时，取色盘显示字段级错误并禁用确认。系统返回后仍使用雾蓝。应用 `#B6F367` 后，设置页的按钮和选中态同步切换，纸底仍为雾蓝。再次点雾蓝时，已保存的浅绿覆盖仍在。
- 强制结束 App 进程，重新打开「我的 → 设置 → 个性化」，确认恢复雾蓝和 `#B6F367`。改选陶橙时删除辅色覆盖，再次强制结束并打开后读取陶橙及其预设辅色 `#865338`。
- 从旧 Debug APK 2.8（209）写入只有 `accent` 键的 `#256455` 偏好，再用现有 APK 覆盖安装。确认主体为墨绿，旧键仍在。JVM 测试额外覆盖色值与默认相同的覆盖、未知配色标识回退和另一预设清除覆盖。
- 原生验证使用班级课表本地样本走两条真实导航路径。布局跨进程保存由 [#42](https://github.com/pllysun/sap2026/issues/42) 负责。原生实现分支以 #41 验收提交 `6cf7122` 为基线。

## Impeccable 原生视觉与无障碍自检

Pixel 6 模拟器，Android 15 / API 35，320 dpi。常规屏 405 dp、100% 字体；窄屏 320 dp、200% 字体；横屏 820 × 375 dp。关闭系统动画进行复查。系统设为深色时仍按 B 版使用纸面主题。

| 检查 | 原生证据 |
| --- | --- |
| 默认态、冷暖色及原布局 | [墨绿色板](issue-44-evidence/02-default-forest-swatches-405dp.png) · [雾蓝色板与双栏周卡](issue-44-evidence/03-mist-swatches-405dp.png) · [陶橙色板](issue-44-evidence/08-clay-swatches-405dp.png) |
| 取色盘、持久可见的标签和错误 | [打开取色盘](issue-44-evidence/04-picker-fields-405dp.png) · [字段错误与禁用确认](issue-44-evidence/05-picker-invalid-405dp.png) |
| 自定义辅色影响范围 | [雾蓝纸面与浅绿覆盖](issue-44-evidence/06-mist-custom-405dp.png) · [设置页浅绿强调与红色退出动作](issue-44-evidence/07-settings-mist-custom-405dp.png) · [设置页陶橙主题](issue-44-evidence/09-settings-clay-405dp.png) |
| 升级后保留明确设置的旧辅色 | [覆盖安装后的辅色](issue-44-evidence/01-legacy-explicit-forest-405dp.png) |
| 课程卡的识别色与变更状态 | [雾蓝下的变更课](issue-44-evidence/15-change-marker-mist.png) · [陶橙下的变更课](issue-44-evidence/15-change-marker-clay.png) |
| 大字、深色系统和减少动效 | [320 dp、200% 字体色板](issue-44-evidence/10-swatches-320dp-font200.png) · [同视口下的取色盘](issue-44-evidence/11-picker-320dp-font200-dark-system.png) |
| 横屏取色盘复查 | [修改前的横屏首屏](issue-44-evidence/12-picker-landscape-820dp.png) · [修改后的首屏](issue-44-evidence/13-picker-landscape-after-820dp.png) · [软键盘与输入框](issue-44-evidence/14-picker-landscape-keyboard.png) |

Android UI 层级已核对色板有名称、焦点和已选语义，八项在常规屏均达到 48 dp。浅辅色以本身的色值显示，按钮及文本强调色按较深的输入区或选中容器校正。对比度回归覆盖八套主题、白色、浅绿和浅粉三种覆盖，正文及交互文字基线为 4.5:1。真机及 TalkBack 语音朗读待补测。

- 横屏首轮检查时，色值输入框位于首屏下方。矮窗口现在优先布置输入框，宽度充足的横屏将色值和完整取色区并排。复查使用同一宽高，在系统键盘输入色值、按返回收起键盘，再确认保存。
- 窄屏的色板在 200% 字体时重排为两列，可以继续滚动查看其余配色。七列缩略预览里的长课名仍会省略。常规屏双栏预览中的同一长课名正常折行。

## 验收状态

需求方于 2026-12-08 明确确认验收通过。原型确认了三个交互决策：自定义辅色沿用当前主体配色，换到另一预设后清除覆盖，重启和旧版升级恢复明确保存的辅色。独立 HTML 与原生截图归档于 `codex/issue-44-palettes-prototype`，Android 实现保存在 `codex/issue-44-palettes`。
