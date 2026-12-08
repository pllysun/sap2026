# Issue #42 · 功能验证与原生视觉自检

## 功能验证

- Android Debug APK 2.8，versionCode 217，使用 `edu.csuft.sap.layoutqa` 包名和调试签名。用 `aapt dump badging` 读取 APK 版本和包名，`apksigner verify` 通过。
- Windows、JDK 21、Gradle 8.9、Android SDK 34。在短路径构建目录执行 `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`。345 项 JVM 测试通过，Lint 0 错误、115 条警告。仅读取布局文件的缺失值、无法识别的值与三个稳定标识都有断言。
- Android 15 API 35 Pixel 模拟器 `emulator-5590`。在独立调试包内使用班级缓存与两个合成学生账号，从真实 `HomeScreen` 进入课表、设置及课程详情。调试入口预置缓存与已授权课表模式，校园门户登录使用本地样例数据。
- 无布局偏好时显示七列周表。滑到第 7 周，在个性化切换双栏和日期轴，再返回课表，核对同一周的三门课程、长课名详情与周次选择器。
- 在日期轴周程状态执行 `adb shell am force-stop`，以不同的进程 ID 重启，核对本机布局文件、原生日期轴及个性化单选项。冷启动按既有行为显示本周。
- 从班级切换到预置快速课表时沿用日期轴。在原生「课表设置 → 当前学生账号」切换两位学生，双方沿用最新布局，并各自显示自己的课程和地点显隐。检查快速课表真实空周的主页面与实时预览。通过「我的 → 设置 → 切换课表模式」切回班级，双栏周卡和班级课表内容同时恢复。
- 从「我的 → 设置 → 个性化」核对同一个布局选中项。切换雾蓝、陶橙后，日期轴选择与原班级课程保持一致。

## Impeccable 原生视觉自检

| 检查项 | 结果 |
| --- | --- |
| 无障碍 | Android 无障碍层级暴露布局的可选与已选状态、课名及地点。窄屏 200% 系统字体下，三个单选项完整可见，保留可读用途说明。课程详情可以打开并返回。 |
| 性能 | 使用既有周分页和预览可滚动容器。布局变动复用现有周数据并切换渲染，不触发课表请求。 |
| 样式和主题 | 核对墨绿、雾蓝、陶橙。B 版语义色、选中圆标、边框、日期衬线与正文层级一致。系统深色模式下复查 App 当前采用的固定纸白主题。 |
| 平台交互 | 原生单选反馈、系统返回和周次弹窗正常。快速课表原刷新入口在受课表节次轴宽限制的区域，默认轴宽 42 dp。将刷新移到 Material 顶栏按钮并复查，三个布局共用同一位置。 |
| 适配 | 405 dp 常规屏、320 dp + 200% 字体、870 × 405 dp 横屏。日期轴的时间与文字能自然换行，横屏下课程可继续纵向浏览，旋转后仍在当前个性化预览。关闭系统动画缩放后复查窄屏布局选择。 |

截图来自安装后的调试 APK，截图参数均为 320 dpi 模拟器设置。覆盖范围限于模拟器无障碍节点与触控，本轮未覆盖真机 TalkBack 逐项朗读。班级与快速课表使用本地受控缓存，校园门户和线上账号登录未联调。

| 场景 | 参数与截图 |
| --- | --- |
| 班级三种布局与预览 | 405 dp，100%，墨绿。[七列](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/01-class-grid-405dp.png) · [实时预览](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/02-class-live-preview-cards-405dp.png) · [双栏](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/03-class-day-cards-405dp.png) · [日期轴](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/04-class-timeline-405dp.png) |
| 快速课表学生隔离与空周 | 405 dp，100%，墨绿。[学生甲](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/05-quick-student-a-timeline-405dp.png) · [学生乙](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/06-quick-student-b-timeline-405dp.png) · [学生乙切双栏](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/07-quick-student-b-cards-405dp.png) · [确认空周](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/08-quick-confirmed-empty-405dp.png) |
| 窄屏与放大字体 | 320 dp，200%，墨绿。[双栏](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/09-class-cards-320dp-font200.png) · [单选项](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/10-layout-options-320dp-font200.png) · [日期轴](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/11-class-timeline-320dp-font200.png) |
| 横屏与系统外观 | 870 × 405 dp，100%，墨绿。[日期轴](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/12-class-timeline-landscape.png) · [横屏个性化](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/13-layout-preview-landscape.png)。[系统深色设置下的日期轴](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/14-system-dark-class-timeline.png)为 405 dp、100%、陶橙。 |
| 冷暖色与第二入口 | 405 dp，100%。[雾蓝](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/15-profile-personalization-mist.png) · [陶橙选中态](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/16-profile-personalization-clay.png) · [陶橙日期轴](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-evidence/17-class-timeline-clay.png) |

## 可操作原型与验收

独立 HTML 使用内存中的示例课表与模拟本机偏好。三组引导演示同周切换、模拟重启与切模式、切账号与显示隔离。Edge 中验证三组引导、320 px 视口和键盘切换场景。下载 HTML 后双击即可操作。2026-12-08，需求方明确回复「通过」。验收确认三种布局可即时应用于当前周，重启及切换模式和学生账号后沿用本机偏好，学生各自的课程和地点显示设置仍按原范围保存。[#42 原型](https://github.com/pllysun/sap2026/blob/b2a9f87bf2b3f3a46b9704a7b132b24ecf281877/sap-android/docs/issue-42-layout-preference.prototype.html)
