# Issue #39 · 我的、设置与反馈页面组件规范

以 [#33](https://github.com/pllysun/sap2026/issues/33) 选定的 B 版视觉语言与 [#34](https://github.com/pllysun/sap2026/issues/34) 建立的 Compose 共享层为基础，本票统一「我的」「设置」与「意见反馈」三个表面的信息扫描层级、组件样式、交互状态与无障碍语义。导航归属、持久化保存、权限控制与业务提交链路保持既有行为，交由后续交互票承接。

## 检索依据（UI/UX Pro Max · Jetpack Compose）

- `material3 accessible --stack jetpack-compose`：全量使用 `MaterialTheme.colorScheme`、`MaterialTheme.typography` 与 `MaterialTheme.shapes` 语义 token，去除裸色值与硬编码字号；为所有可交互元素与非装饰图标提供清晰的 `contentDescription` 与语义角色。
- `lazy list modifier --stack jetpack-compose`：长列表与表单使用 `LazyColumn` 及稳定 `key`；避免用多余的 `Box` 仅做外边距包装，直接通过 `Modifier.padding()` 与 `Arrangement.spacedBy()` 控制间距。
- `error summary validation form feedback --domain ux`：提交反馈时完整保留用户输入，提供「提交中 → 成功 / 失败」明确状态流，字段校验错误紧贴对应输入项并在表单级提供可聚焦/可播报的状态摘要。
- `focus not obscured touch target --domain ux`：所有主要触控目标不小于 Android 48×48 dp（含图片移除按钮、回复入口与分组行），滚动容器与表单正确接入 `imePadding()`，确保焦点与提交按钮不被软键盘或顶底栏遮挡。
- 注：`text field input --stack jetpack-compose` 在本地数据库未命中条目，文本输入状态沿用 UX 表单校验指南、Material 3 `OutlinedTextField` 与 [#34](https://github.com/pllysun/sap2026/issues/34) 的 `SapTextField` 规范。

## 视觉与版式基准

- **纸白层级**：页面底使用 `background`（默认墨绿 `#FAF8F3`），分组容器使用 `surface`（纸白 `#FFFEFA`）配 `1.dp` `outlineVariant` 细描边与 `MaterialTheme.shapes.large`（`16.dp`）圆角，不叠加阴影。
- **字体与缩放**：全部文本映射 Material 3 字体角色（`titleLarge` / `titleMedium` / `bodyLarge` / `bodyMedium` / `bodySmall` / `labelLarge` / `labelMedium`），使用 `sp` 随系统字体缩放。学号、版本号与反馈编号保持清晰数字对齐。
- **扫描分组与留白**：分组标题采用 `labelLarge` + `onSurfaceVariant` 并标记 `semantics { heading() }`，组上方留白 `20.dp`、标题到卡片 `8.dp`、组内行间用 `1.dp` `outlineVariant` 细分隔线。
- **窄屏与大字容错**：在 320 dp 窄屏及 200% 系统字体下，身份标签、反馈分类芯片、列表元信息与附件操作行使用 `FlowRow` 自然折行；「我的」页将「设置」纳入同一滚动容器（配合 `heightIn(min = viewportHeight)` 沉底），避免横屏或大字时底栏挤压内容区。

## 组件与交互状态矩阵

| 页面 / 组件 | 视觉与排版 | 交互状态 | 原生语义与无障碍 |
| --- | --- | --- | --- |
| 顶栏 (`SapTopBar`) | 纸白底、`56.dp` 最小高、`outlineVariant` 底线，标题折行不裁切。 | 返回按钮与动作按钮支持常态、按压、焦点、禁用。 | 标题标记 `heading()`；图标按钮具明确操作名；子页统一复用 `SapTopBar`。 |
| 个人页身份卡 (`SapSectionCard`) | 52 dp 头像、姓名 (`titleMedium`)、学号 (`bodySmall`)、`IdentityTags` 身份胶囊与进入箭头。 | 常态、按压涟漪、焦点框、离线态禁用。 | 整卡合并语义并标记 `Role.Button`；头像为装饰或附名称说明；长姓名与身份标签自然折行。 |
| 个人页与设置分组行 (`SapListRow`) | 左图标徽标、主标题 (`bodyLarge`)、可选副标题 (`bodyMedium`/`bodySmall`)、右侧状态点或箭头。 | 常态、按压（透明 `ListItem` 容器不遮挡涟漪）、焦点、禁用（离线反馈入口弱化不可点）。 | 最小触控高度 ≥ 56 dp；装饰图标 `contentDescription = null`；整行点击区域无重叠。 |
| 设置「个性化」入口 | 归入「课表与外观」分组，紧邻「课表模式」；主标题「个性化」，副标题「布局、主体配色与课表外观」，右侧显示当前辅色圆点（带 `1.dp` 描边）与箭头。 | 常态、按压、焦点。 | `Role.Button`，摘要与标签可被 TalkBack 一次读出；保留既有导航回调。 |
| 设置开关行（「显示成绩」） | 与「课表与外观」同组，主标题 + 说明 + 原生 Material 3 `Switch`。 | 开启 / 关闭、按压、焦点。 | 整行绑定 `Modifier.toggleable(role = Role.Switch)`，内置 `Switch` 设 `onCheckedChange = null` 防重复聚焦，整行高 ≥ 56 dp。 |
| 退出登录与确认弹窗 | 底部全宽描边按钮（`heightIn(min = 48.dp)`，`AppIcons.Logout` + `error` 语义色），点击触发 `SapConfirmDialog(destructive = true)`。 | 常态、按压、焦点；弹窗支持系统返回与焦点回归。 | 确认弹窗标题带 `heading()`，危险操作文字使用 `error` 语义色，按钮高度 ≥ 48 dp。 |
| 反馈列表筛选与条目卡片 | `SapTextField` 搜索框、`FlowRow` / 横向筛选芯片、纸白 `16.dp` 描边 Issue 卡；状态与分类胶囊改用高对比度低饱和语义配色（对比度 ≥ 4.5:1，字号 ≥ `labelMedium`）。 | 筛选选中 / 未选、加载、空态、失败重试、卡片按压。 | 状态与分类文字直接表达含义，不单靠颜色；元信息行 `FlowRow` 折行不挤碎。 |
| 反馈创建表单 (`FeedbackCreateContent`) | `FlowRow` 分类单选芯片组、`SapTextField`（持久可见标签「标题」「详细描述」）、附件说明与图片预览、状态反馈条、`SapPrimaryButton`。 | 常态、聚焦、按压、字段校验错误（紧贴字段并保留输入）、提交中（按钮进度条+「提交中…」禁用防重）、提交成功（`LiveRegionMode.Polite` 成功卡/提示）、提交失败（保留输入 + `errorContainer` 错误横幅）。 | 分类区使用 `selectableGroup()`；输入字段暴露 `error(...)` 语义；附件移除按钮具 48×48 dp 触控区；整页接入 `imePadding()` 保证键盘弹出时标签与按钮可达。 |
| 反馈详情与回复区 | 原文卡、关闭提示条、讨论时间线、底部固定回复区（改用带可见标签的 `SapTextField` + `SapPrimaryButton` + `imePadding()`）。 | 回复对象提示与取消、提交中、关闭确认（`SapConfirmDialog`）、图片大图预览。 | 取消与回复操作触控区 ≥ 48 dp；关闭弹窗遵循系统返回。 |
