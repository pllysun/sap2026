# #37 个性化页面组件规范

个性化沿用 [#33 的 B 版规格](https://github.com/pllysun/sap2026/issues/33) 和 [#34 的原生组件规范](issue-34-component-spec.md)。需求方选择原型 C 的分组展开。实时预览位于顶部，下方依次为「课表布局」「主体配色」「自定义辅色」「当前课表外观」「恢复默认」。进入时默认展开课表布局。打开另一组会收起原组，也可以再次点标题收起当前组。预览的滚动区最高 244 dp，页面可纵向滚动。宽窗口把主内容限制在 640 dp，窄屏和放大字体时色板从四列缩为两列。

| 组件 | 样式和状态 | Compose 接入 |
| --- | --- | --- |
| 顶栏与分组 | 纸白顶栏、细分隔线，分组用 16 dp 圆角和语义标题。日期数字沿用衬线，正文使用主题的无衬线字体和系统字号。 | `SapTopBar`、Material 3 字体和颜色角色 |
| 分组标题 | 56 dp 高度下限。展开时使用选中容器、主色边框和朝下的箭头。收起时使用纸白底和朝右的箭头。 | 标题行是单个原生按钮，提供标题、可聚焦操作，以及「已展开」或「已收起」状态。 |
| 实时预览 | 有课显示当前浏览周的日期和课程。已确认空周显示「本周无课」。缺少可预览课表时标为「示例课表」。长课名可以在双栏或日期轴中折行。 | `PersonalizationWeekPreview` 接收预览来源、日期、课程和变更信息，七列预览复用只读 `ScheduleGrid` |
| 课表布局 | 七列周表、双栏周卡、日期轴周程。整行可选，默认七列。已选使用单选圆点、主色边框和选中容器色。 | `selectableGroup`、`Role.RadioButton`、56 dp 行高下限和 8 dp 行间距，使用 Compose 的焦点和按压反馈 |
| 主体配色 | 墨绿、苔绿、松石、雾蓝、灰紫、烟粉、陶橙、琥珀。每项同时显示纸底色样、辅色和名称。已选项显示勾选、加重名称与强调边框。 | `SapPalette`、`selectableGroup` 和单选语义。控件最小高度 56 dp，文本换行时可增高 |
| 取色盘 | 入口显示当前色样和色值。弹窗支持直接取色、键盘输入色值和取消。格式错误在字段下展示，错误时禁用确认。 | 复用 `ColorPickerDialog`、Material 3 输入框及弹窗。色值字段也提供拖动取色的替代方式 |
| 原有课表外观 | 课程颜色、布局与显示、文字、课程卡、课表背景继续同页呈现。滑条读出名称和当前值，开关整行可操作。读取背景时，选择按钮禁用并显示进度文字。 | 复用现有保存回调、图片选择和裁剪，使用 Material 3 滑条、开关、按钮与原有参数范围 |
| 两类恢复确认 | 通用恢复的文案说明七列、墨绿和清除自定义辅色。当前课表恢复的文案说明课程卡、文字、显示尺寸和背景。弹窗有独立命名的确认按钮、取消和系统返回。 | 共用 `SapConfirmDialog`。当前课表恢复使用错误语义色，两种弹窗按系统字体排版 |

页面按 Android 48 dp 最小触控目标和 4.5:1 正文字色基线实现。这一规范使用 UI/UX Pro Max 的 `colors --stack jetpack-compose`、`text typography --stack jetpack-compose` 以及触控尺寸、正文缩放检索结果。[Compose 默认无障碍行为](https://developer.android.com/develop/ui/compose/accessibility/api-defaults) · [Android 自适应布局](https://developer.android.com/design/ui/mobile/guides/layout-and-content/adapt-layout)

#37 交付页面和组件视觉层。双入口与实际预览来源接入见 [#41](https://github.com/pllysun/sap2026/issues/41)，布局和配色持久化见 [#42](https://github.com/pllysun/sap2026/issues/42) 与 [#44](https://github.com/pllysun/sap2026/issues/44)，按范围恢复的完整交互见 [#45](https://github.com/pllysun/sap2026/issues/45)。
