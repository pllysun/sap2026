# Issue #34 · B 版原生外壳与共享组件

以 [#33](https://github.com/pllysun/sap2026/issues/33) 选定的 B 版为视觉依据，在 [#34](https://github.com/pllysun/sap2026/issues/34) 建立 Compose 共享层。课表、日历、成绩、我的、设置、登录及反馈沿用现有界面入口和数据条件。样例面板在调试版设计图库中运行。

## 课表首页

以需求方指认的 `schedule-layouts.prototype.html` 作版式基线。默认七列周表由品牌与设置顶栏、左侧「课表」标题和日期范围、右侧周次、对齐网格的日期行、左侧节次轴及底栏组成。标题与日期紧邻，右侧周次的触控高度至少 48 dp。日期行使用衬线日数字，当天数字用墨绿圆底。既有分享入口保留在顶栏，使用 App 官方图标。原型沿用原稿的 A 七列周表、B 双栏周卡、C 日期轴周程。原生本票改动落在共享外壳和现有网格样式，另外两种布局的原生接入由 #35 承接。

## 样式

- Material 3 的 `background` 使用对应近白纸底，`surface` 使用纸白卡面，`onSurface` 使用深色正文，`outlineVariant` 绘制细分隔线。默认墨绿页面为 `#FAF8F3`，卡面为 `#FFFEFA`，辅色为 `#256455`。
- 八套主体色作为 `SapPalette` 的主题输入。本票接入默认墨绿和现有辅色偏好。主体配色的选择入口和持久化由个性化工单接入。旧安装已明确选择的辅色仍读取原值。过亮的辅色在按钮和文字色角色中增加对比度，保存值与色板展示保留原色。
- 正文、表单、导航使用 Material 3 无衬线字体。教学周标题中的数字、周次选择数字、周表和月历日期数字使用系统衬线。标题、正文和标签分别用 Material 3 角色计算，遵循系统字体比例。
- 间距按 4、8、16、24 dp 递进。表单与按钮用 12 dp 圆角，状态面板用 16 dp，确认弹窗用 24 dp。现有图标体系保留装饰图标与动作标签的区分。
- 周表日期栏展示日数字，窄屏放大字体时星期用简称，仍与对应课程列对齐。无障碍节点提供完整日期、星期与「今天」状态。周次选择按可用宽度减少列数，图例自动折行。

## 组件与状态

| 组件 | 表现与适用状态 | 原生语义与接入 |
| --- | --- | --- |
| 顶栏 | 纸白底和细分隔线，标题可折行。图标动作提供常态、按压、焦点和禁用。 | `SapTopBar`、`SapScheduleTopBar` 使用 Material `IconButton`。标题有 heading 语义，返回、分享、选择教学周、回到本周和设置有动作名称。 |
| 底栏 | 日历、课表、成绩、我的按既有规则显示。当前项有选择底色、实心图标和加重标签。 | `SapNavigationBar` 使用 `NavigationBarItem` 的选中、焦点和触控语义。保留原有权限条件及各项回调。 |
| 日期与选周 | 当天用容器色和字重提示。已选周用主色底，当前周用浅色容器，未来周描边。 | 周表日期有完整读名。周次在 `selectableGroup` 内使用单选角色，每格至少 48 dp，周状态有文字语义。 |
| 表单 | 常态有可见标签和明确的边界，聚焦用辅色描边，禁用用弱化状态，错误贴近字段并保留输入。 | `SapTextField` 使用原生 Material 输入控件及 IME 操作，暴露错误语义。在登录和反馈表单复用。 |
| 按钮 | 主操作用实填，重试用描边，取消用文字按钮。加载显示进度和动词，停止重复提交。 | `SapPrimaryButton` 保留 Material 按压和焦点，加载时使用禁用语义，主要动作高至少 48 dp。 |
| 列表行 | 同一行内主标题、补充文字和操作图标分层。 | `SapListRow` 绑定整行点击，继承 Material 状态反馈。装饰图标无重复描述。 |
| 确认弹窗 | 标题、影响说明、取消及确认。危险确认使用错误语义色。 | `SapConfirmDialog` 复用 Material `AlertDialog`，保留系统返回和焦点行为，接入已有课程删除确认。 |
| 内容反馈 | 加载显示进度，空状态使用短标题，失败显示错误文字及可用时的重试。现有成功通知继续通过 live region 播报。 | `SapStateContent` 与现有 `LoadingBox`、`ErrorRetry`、`EmptyHint` 对齐，复用于日历和反馈。 |

规范参考 [Compose 无障碍 API 默认行为](https://developer.android.com/develop/ui/compose/accessibility/api-defaults) 与 [Android 自适应布局](https://developer.android.com/design/ui/mobile/guides/layout-and-content/adapt-layout)。组件检索使用 UI/UX Pro Max 的 `material 3 accessibility --stack jetpack-compose` 和触控目标规则，视觉自检沿用 Impeccable 原生 Android 的版式、触控、系统字体和语义检查。
