# #38 验收与自检记录

[可操作 HTML 原型](https://github.com/pllysun/sap2026/blob/9cc58b47d5d18508d9504eb1e71e05052776f364/sap-android/docs/issue-38-academic.prototype.html) · [组件规范](issue-38-component-spec.md) · [工单](https://github.com/pllysun/sap2026/issues/38)

## 原型验收

请下载 HTML 后在浏览器打开。使用页头的「成绩」「考试」「评教」查看三页，用底部左右箭头或键盘方向键切换排版。样例可切换尚未同步、加载、无数据、授权、同步失败、有缓存的失败、评教表单和提交结果。原型的 `?variant=A|B|C` 和 `?page=grade|exam|eval` 可以直接定位。

| 排版 | 检查点 |
| --- | --- |
| A 原生分区 | 上方提供查询范围和同步，成绩按学期逐项展开，考试字段完整可扫读，评教区分批量和逐门填写。 |
| B 任务优先 | 成绩先读记录，考试按时间阅读，评教把逐门填写放在待评价任务前部。 |
| C 展开式清单 | 成绩折叠学期，考试展开单项详情，评教折叠已完成项。 |

2026-12-08，需求方在聊天中选中 A「原生分区」并确认验收通过。Compose 实现采用 A 的分区布局。聊天中验收的版本与可独立运行的 HTML 均归档在原型分支 `codex/issue-38-prototype`。[聊天版原型源文件](https://github.com/pllysun/sap2026/blob/dd6d1b1bcf4ccfd3cc4df98bb6b6b86cf99f16ca/sap-android/docs/issue-38-academic.inline.html)

## 功能验证

Windows 主机，Gradle 8.9，Android 15 / API 35 的 Google APIs x86_64 模拟器。安装本地 Debug APK `2.8 (183)`，SHA-256 为 `D55E381A1C532F0BC649258C8153D1D12AF1B46E8F5E528C318AA87C3B4B125B`。设计图库向实际 Compose 页面传入可重放状态和样例回调。

- `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug` 通过。333 个 JVM 测试通过，Lint 0 个错误、115 条警告。
- Chrome 校验三个排版、成绩分析、考试学期、同步失败重试、评教确认和结果。320 px、200% 字体检查页面和表单无横向溢出。
- Android UI 层验证成绩列表和分析、考试字段和学期切换、评教页手动填写、必填错误、输入与单选、确认、评价结果及返回。成功、授权、加载、空数据、失败重试、带缓存失败和评教提交反馈用独立样例验证。
- 现有授权、真实同步、教务提交和后台数据持久化路径在本票没有调整。本次使用本地样例验证，实际校园账号、真机和 TalkBack 实际朗读未覆盖。

## Impeccable 原生自检

| 场景 | 修正与复查 |
| --- | --- |
| 常规屏，405 dp，100% 字体，墨绿 | 跨页标题和操作保留一致的阅读顺序。考试卡将座位与准考证并列。评教将长课名放入可滚动内容，固定区保留简短标题和操作。 |
| 窄屏，320 dp，200% 字体，关闭系统动画 | 成绩概览的标签改用纵向排列。分数段用文字清单呈现。考试在雾蓝下将编号改为纵向，滚动可读准考证全文。琥珀配色的评教可打开表单，触发字段错误并通过系统返回。 |
| 横屏，720 dp，130% 字体，墨绿 | 在 1440 × 810 px 实际窗口复查，考试滚动可看到准考证，评教可提交并显示字段级错误。 |
| 语义、触控与对比度 | UIAutomator 检查页面选择、标签和关键动作边界，代表性切换与操作达到 48 dp。表单用原生输入、单选和复选语义。启用 TalkBack 观察了评教页标题的系统焦点框。现有主题对比度单元测试覆盖八套配色。 |

截图在 [原型与原生证据分支](https://github.com/pllysun/sap2026/tree/72b16490569890d1a305412d1040258b3580ed27/sap-android/docs/issue-38-evidence)。文件名包含窗口宽度和字体比例。405 dp 与横屏为墨绿，320 dp 成绩为墨绿、考试为雾蓝、评教为琥珀。带 `before` 的截图来自修正前的同一窄屏环境。

Debug 设计图库可复查相同画面，例如 "adb shell am start -n edu.csuft.sap/.design.DesignGalleryActivity --es screen academic-eval-form --es palette Amber"。

## 合入回归

合入日历 #36 后，在 Debug APK 2.8 (190) 复跑 Android 构建、334 个 JVM 测试与 Lint，全部通过。Lint 0 个错误、115 条警告。模拟器复查成绩、考试、评教切换、准考证字段、评教必填错误、系统返回、同步重试与已有日历入口。
