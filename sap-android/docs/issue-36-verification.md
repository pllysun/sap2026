# #36 · Impeccable 原生自检与回归

候选原生样式对应原型 A「月历与课卡」。在 Android 15 API 35 的 x86_64 模拟器安装本地 Debug APK `2.8 (188)`，应用 ID 为 `edu.csuft.sap.calendar36qa`。核对了 APK 版本号与签名。原型为独立 HTML，可用浏览器打开。通过页底切换 A、B 和 C，样例菜单可切换月历、有课、确认无课、未同步、缓存需重登。[原型文件](https://github.com/pllysun/sap2026/blob/9ffcfca3ae2b22f99ded1982140c9a7cc20cb476/sap-android/docs/issue-36-calendar.prototype.html)

## 自检与复查

| 检查 | 修复与复查结果 |
| --- | --- |
| 日期与选中语义 | 首轮日期名称与选中状态落在不同无障碍节点。合并后在同一个可操作节点中核对完整日期、今天、课程数量、选中和键盘焦点。405 dp 样例相邻日期命中边界相接，日期按钮约 55.5 × 54 dp。 |
| 320 dp 与 200% 字体 | 日期和星期在词组边界分行。重登提示与动作上下排。课卡的上课时间与节次可以整组换行，课程详情的日期、完整时间、课名、教室与教师均可读。 |
| 状态与文字对比度 | 今天带下划线，已选日期带实底，课程变更加可读文字。按八套默认主题颜色检查纸白卡面上的正文、次级正文、辅色、选中日期与错误色，最低 4.66∶1。原生画面复看墨绿、雾蓝和陶橙。 |
| 触控、按压和键盘 | 点日期打开当天安排，点课卡打开原生弹层，系统返回后恢复当天页。键盘进入日期时有清晰边框，按压有 Material 反馈。TalkBack 启用后在 Android 无障碍节点中核对日期标签和动作。 |
| 横屏 | 旋转为横屏并关闭系统动画，核对页头、焦点、滚动区域与系统栏。用系统深色模式复查 B 版纸白界面。 |

## 功能回归

- `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug`。334 个单元测试通过。Lint 0 个错误、93 条警告。
- 快速课表样例覆盖有课、确认无课、未同步、缓存需重登。使用同一日期依次打开月历、当天课表及长课名详情，核对变更提示和系统返回。
- 班级课表样例覆盖月历到当天安排、多字段详情和返回。使用原有周课表调试入口打开课程详情并返回。单元测试覆盖隐藏前序课程后，已有门户变更标记仍对应正确课程。
- 浏览器在 1024 px、320 px 和 200% 大字样例下跑通 A、B、C 的切换、选日期、查看详情与 Esc 关闭。
- 原生验证使用受控样例和模拟器。实体手机、TalkBack 语音输出及真实校园账号还有待核验。

## 原生截图

[截图目录](https://github.com/pllysun/sap2026/tree/9ffcfca3ae2b22f99ded1982140c9a7cc20cb476/sap-android/docs/issue-36-evidence)

| 配置 | 截图 |
| --- | --- |
| 405 dp、标准字体、墨绿 | `01-month-405dp.png`、`02-day-405dp.png`、`03-detail-405dp.png`、`04-class-detail-405dp.png` |
| 405 dp、标准字体、墨绿／雾蓝／陶橙 | `agenda-empty-405dp.png`、`agenda-unsynced-405dp.png`、`agenda-cache-405dp.png` |
| 320 dp、200% 字体、陶橙，修复前 | `00-cache-before-320dp-font200.png` |
| 320 dp、200% 字体、雾蓝和陶橙 | `05-month-320dp-font200.png`、`06-cache-320dp-font200.png`、`13-course-320dp-font200.png`、`07-detail-320dp-font200.png` |
| 横屏、标准字体、关闭动画、雾蓝 | `09-landscape-focus.png` |
| 405 dp、标准字体、墨绿 | `10-date-pressed.png`、`11-talkback.png`、`12-date-focus.png` |

## 验收结论

需求方于 2026-12-08 明确确认验收通过，采用 A「月历与课卡」。对应原生实现进入 `codex/schedule-ui`。上述 APK 和回归结果对应已验收的应用源码。[原型归档及验收结论](https://github.com/pllysun/sap2026/blob/bfca5e46bde432ab0532698fc99ad7cf2b1a6efe/sap-android/docs/issue-36-acceptance.md) · [工单 #36](https://github.com/pllysun/sap2026/issues/36)
