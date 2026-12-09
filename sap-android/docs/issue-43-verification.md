# Issue #43 · 功能验证与原生视觉自检

## 功能测试

- Windows，JDK 21，Gradle 8.9，Android SDK 34。执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`，345 项 JVM 测试通过，Lint 为 0 错误、92 警告和 11 条提示。
- Android 15 API 35 模拟器 `emulator-5590` 上安装独立调试包 `edu.csuft.sap.weeknavqa`（2.8 / 219、222、225）。用 `aapt` 核对版本与包名，`apksigner verify` 通过。受控数据包含班级课表、快速课表缓存、空周、未同步周、课程变更、无校历和失效门户会话。实际操作经过原生 `HomeScreen`、两种课表和各自的日历组件。
- 三种布局均滑到第 9 周并通过选择器回到第 8 周。点开晚课，系统返回后复核课卡的屏幕坐标。从周五日期进入当天，再开详情，连续两次返回后复核原周和原坐标。七列日期条、双栏卡片日期和日期轴日期均实测。
- 班级课表用选择器直接定位第 7 周，核对新日期和「操作系统」，从所点日期打开详情并返回。用两个方向滑动核对第 7、8 周，最后用「回到本周」定位。七列聚合的两组同名同节次课程分别显示原始老师与教室。移除校历后，确认普通课表仍能手动选周，星期只读。
- 快速课表逐周核对第 9 周已确认无课、第 10 周未同步、后续非教学周及未同步；双栏周卡保留未同步周的日期入口，不将它标为「无课」。进入当天也分别显示「当日无课」和「未同步」。离线缓存可读取，地点变更显示更新后的教室，周表、当天和详情都有变更提示。
- 快速课表缺校历时，从下周仍可按日期进入当天，并用「回到本周」恢复当前自然周。门户会话失效时，周表和当天继续显示缓存并提示重新登录。
- 从底栏打开独立日历，切到月历，点 12 月 7 日核对当日课程与变更提示，再回到课表。

## Impeccable 原生自检

| 检查项 | 结果 |
| --- | --- |
| 无障碍和命中 | 用 Android 无障碍层级核对日期和课程的按钮、课程变更文字及返回标签。窄屏下分别点击相邻两日，核对日期和课表状态。日期及课程的主要文字使用主题语义色，墨绿、雾蓝、陶橙的正文与页面底色对比度约为 11.29、10.79、10.75 比 1。 |
| 平台交互 | 周切换使用原生 Pager，日期入口使用 Compose 点击语义。系统返回和顶栏返回回到原周，底栏日历可独立操作。横屏测到全屏弹层因窗口可用宽度露出周表，改由首页呈现当天路由，在同一横屏窗口复查覆盖范围和安全区。 |
| 性能 | 周切换保留现有缓存与请求规则，滚动和课程渲染复用现有布局。按代码核对日期路由沿用现有日历的缓存和按需获取逻辑。 |
| 样式和修复 | 七列红色外框增加可见「变更」文字。320 dp 与 200% 字体下文字在窄列被裁切，改用现有信息图标并保留完整无障碍说明。门户会话失效且有缓存时，周表与当天都标示缓存来源。 |
| 适配 | 常规 405 dp，窄屏 320 dp 与 200% 字体，横屏及系统深色设置，实拍并复查日期、课名、按钮和安全区。 |

功能测试使用模拟器及受控数据。开启模拟器 TalkBack 后进入当天，焦点落在日历标题，并核对日期和课程。真机逐项朗读、线上校园门户登录和真实校园网络未覆盖。

## 原生 APK 截图

截图来自 Android 15 API 35 模拟器，密度 320 dpi。常规场景为宽 405 dp、100% 字体、墨绿配色。标注条件的场景使用对应的屏幕、字体或主题设置。

| 场景 | 截图 |
| --- | --- |
| 第 8 周与日期、详情 | [七列周表](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/grid-week.png) · [双栏周卡](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/day_cards-week.png) · [日期轴周程](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/timeline-week.png) · [同名分组详情](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/class-grouped-detail.png) · [双栏点日期](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/day_cards-day.png) · [日期轴课程详情](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/timeline-detail.png) |
| 选周、月历和异常数据 | [周次选择](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/week-picker.png) · [独立月历](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/independent-month.png) · [已确认空周](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/confirmed-empty.png) · [双栏未同步](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/day-cards-unsynced.png) · [非教学周且未同步](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/non-teaching-unsynced.png) · [无校历](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/missing-calendar.png) |
| 课程变更、失效登录和缓存 | [变更课程当天](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/grid-day-changed.png) · [变更详情](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/grid-detail-changed.png) · [会话失效的周表](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/expired-cached-week.png) · [会话失效的当天](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/expired-cached-day.png) |
| 窄屏和大字 | [320 dp／200% 七列周表](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/grid-320dp-font200.png) · [TalkBack 焦点](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/talkback-day.png) · [320 dp／200% 当天](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/cards-320dp-font200-day.png) |
| 横屏、深色系统设置和配色 | [870 × 405 dp 日期轴](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/timeline-landscape-dark.png) · [870 × 405 dp 当天](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/landscape-day.png) · [雾蓝当天](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/day-mist.png) · [陶橙当天](https://github.com/pllysun/sap2026/blob/515abb9efee82f10072dec6c198e04d4d5e658b5/sap-android/docs/issue-43-evidence/day-clay.png) |

## 原型和验收

四组逻辑引导和自由操作在 Edge 中通过，包含 320 px 视口及键盘切换场景。下载 HTML 后双击打开。2026-12-08，需求方明确回复「通过」，确认三种周课表的翻周、日期和课程浏览交互通过验收。 [#43 逻辑原型](https://github.com/pllysun/sap2026/blob/727ee0f1f810a6e116823abd1967368a49444623/sap-android/docs/issue-43-week-navigation.prototype.html)
