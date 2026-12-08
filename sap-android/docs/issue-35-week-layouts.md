# Issue #35 · 三种原生周课表版式

依据 [#33](https://github.com/pllysun/sap2026/issues/33) 和 [#35](https://github.com/pllysun/sap2026/issues/35)，三种版式接收相同的显示日、按周筛选过的课程、作息表和变更标记。班级、快速课表及现有外观预览都通过同一 Compose 渲染入口，默认使用七列周表。布局选项和保存由 [#42](https://github.com/pllysun/sap2026/issues/42) 接入，跨布局翻周和日期导航由 [#43](https://github.com/pllysun/sap2026/issues/43) 接入。

## 组件与状态

| 组件 | 视觉层级与适用状态 |
| --- | --- |
| 周次、日期 | A 沿用紧凑的标题、日期范围和右侧周次。B 把衬线教学周和日期范围置于双栏之前。C 在浅色周次区内放日期范围和七天日期。今日使用辅色、加粗及完整日期语义。 |
| 七列周表 | 日期与课程列共享尺寸，左侧节次轴、午休与晚间分隔沿用原生网格。大字体时提高节次行的最小高度，课程名按可用空间截断，课程节点和已有详情提供完整信息。 |
| 双栏周卡 | 一天一张纸白卡，按显示日顺序排成两列。当天卡片用浅色容器和「今天」文字。课程行顺序与作息一致，在窄屏或大字体时把时间移到课程名称上方。 |
| 日期轴周程 | 左侧衬线日期，右侧列表使用时间和课程信息分栏。空间不足时时间移到课程名称上方。今日组使用浅色底与文字，课程的识别色用小圆点。 |
| 原生课程交互 | 课程行保留 Compose 的按压、焦点和按钮语义。列表型课程行至少 48 dp；七列格内以不同行列区分高密度命中，课程读名包含完整名称、可见字段和节次。 |
| 调课、空周 | 七列课格用错误色描边并把「课程有变更」放进可访问名称。两种列表直接显示「有变更」，共享详情显示完整说明。样例明确标识「本周无课」，单天空日由两种按天版式显示「无课」。 |

组件沿用 B 版 Material 3 语义色、圆角及 Material 正文字体，日期与周次使用共享衬线。时间、日期标题和正文使用 sp 跟随 Android 系统字体比例。UI/UX Pro Max 检索使用 Jetpack Compose 的自适应及语义指南，窄列检索使用 Essential Text Truncation 规则。Android 自检依据 [Compose 默认无障碍行为](https://developer.android.com/develop/ui/compose/accessibility/api-defaults) 和 [Android 自适应布局](https://developer.android.com/design/ui/mobile/guides/layout-and-content/adapt-layout)。

## 自检与修正

初轮原生检查发现七列在 320 dp、200% 字体下会截断节次轴上的时刻，调课详情原先也只有颜色提示。窄列现在保留完整节次编号并提供起止时间的无障碍名称。分隔行随系统字体增高。课名和教室在七列极窄处仍会截断，点课程可读全。详情补上「课程有变更」文字，单节课显示为「第 3 节」。

浏览器验证了 A、B、C 共用 14 门日常样例课程和 20 门密课样例课程，三种空周均显示「本周无课」。还验证了调课标签、长课名详情、键盘左右键、变体地址、320 px 大字和横向溢出。

使用 Android 15 API 35 的 Pixel 6 模拟器安装 Debug APK 2.8。双栏周卡和日期轴周程在 versionCode 170 自检，七列周表的边缘触控在 versionCode 171 修复后复查。两个 APK 的调试签名通过校验。执行 `:app:assembleDebug`、`:app:testDebugUnitTest` 和 `:app:lintDebug`。329 个单元测试通过，Lint 0 个错误、92 条警告。

## 原生验证与截图

| 模拟器场景 | 结果与截图 |
| --- | --- |
| 405 dp、标准字体、墨绿 | 三个版式的日期、课程与地点可读，底栏选中态可在无障碍层级确认。对应 `Grid-405dp.png`、`DayCards-405dp.png`、`Timeline-405dp.png`。 |
| 320 dp、200% 系统字体、雾蓝 | 三种版式均可点开长课名并返回课表。双栏与日期轴的课程行达到 48 dp。对应三个 `*-320dp-font200.png`，另有 `Grid-large-course-detail.png`。 |
| 窄屏七列触控 | 初测相邻课格的边缘存在扩展命中，可能打开邻列课程。把触控区域限制在所属日期与节次。复查三个并排课格的边界，点相邻两侧分别打开正确课程。 |
| 调课与确认空周 | 三种版式的调课课程节点均有变更语义，详情有文字提示。陶橙空周无课程卡，对应三个 `*-empty-320dp.png`，调课详情另见 `Grid-changed-detail.png`。 |
| 既有班级课表 | 用班级缓存样例进入真实课表页，切学期后点开该周课程，系统返回后仍显示该周。见 `Existing-class-grid.png`。 |
| 横屏与减少动效 | 关闭系统动画后，横屏日期轴仍能显示和浏览课程，见 `Timeline-landscape.png`。 |

模拟器启用了 TalkBack，检查课程与日期的可访问名称及底栏选中态。验证范围为模拟器触控和 Android 无障碍层级，真机与逐项朗读尚待验证。

### 七列周表的今日与休息提示

根据验收反馈，A 版今日日期和今日列继续使用主题辅色。两条休息分隔带使用实底暖灰及上下细线，在日期列交叉处独立显示。午休和晚间标签移至左侧节次轴，跨分隔带的课程块无需遮住标签。极窄栏放大字体时允许简写，Android 无障碍名称仍为「午休」「晚间」。

用 Impeccable 捕获 720 px 与 375 px 浏览器视口的修正版，确认两条横带和今日列使用不同底色。Android Debug versionCode 186 在 405 dp 墨绿下复查两条分隔带，在 320 dp、200% 字体与雾蓝下逐条滚动复查。截图为 `Grid-405dp.png`、`Grid-lunch-320dp-font200.png`、`Grid-evening-320dp-font200.png`。


## 验收结论

2026-12-08，需求方明确确认修正版通过。A 版今日列使用主题辅色，午休与晚间时段使用暖灰横向分隔和独立标签。B 版保留双栏按天阅读，C 版保留日期轴排序。三版沿用同一份课程数据和变更语义。

[已验收 HTML 原型](https://github.com/pllysun/sap2026/blob/ce53585ad39fc88f5583218ca7bab67ac4132531/sap-android/docs/issue-35-week-layouts.prototype.html) · [模拟器和浏览器截图](https://github.com/pllysun/sap2026/tree/ce53585ad39fc88f5583218ca7bab67ac4132531/sap-android/docs/issue-35-evidence)

## 合入回归

以开发分支提交 `2f46494` 为合入基线，复用开发分支已有的日历课程详情与变更文字。Android 15 模拟器安装合入后的 Debug APK 2.8，versionCode 190。复查了七列周表的休息分隔、变更详情与返回、双栏周卡的单节长课名、320 dp 与 200% 系统字体下的日期轴，以及原有日历样例通往同一课程详情的路径。

合入回归执行 `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug`，334 个单元测试通过，Lint 0 个错误、91 条警告。
