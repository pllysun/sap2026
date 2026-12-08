# Issue #39 · 我的、设置与反馈页面组件规范

以 [#33](https://github.com/pllysun/sap2026/issues/33) 选定的 B 版视觉语言与 [#34](https://github.com/pllysun/sap2026/issues/34) 建立的 Compose 共享层为基础，本票统一「我的」「设置」与「意见反馈」三个表面的信息扫描层级、组件样式、交互状态与无障碍语义。导航归属、持久化保存、权限控制与业务提交链路保持既有行为，交由后续交互票承接。

## 检索依据（UI/UX Pro Max · Jetpack Compose）

- `material3 accessible --stack jetpack-compose`：全量使用 `MaterialTheme.colorScheme`、`MaterialTheme.typography` 与 `MaterialTheme.shapes` 语义 token，去除裸色值与硬编码字号；为所有可交互元素与非装饰图标提供清晰的 `contentDescription` 与语义角色。
- `lazy list modifier --stack jetpack-compose`：长列表与表单使用 `LazyColumn` 及稳定 `key`；避免用多余的 `Box` 仅做外边距包装，直接通过 `Modifier.padding()` 与 `Arrangement.spacedBy()` 控制间距。
- `error summary validation form feedback --domain ux`：提交反馈时完整保留用户输入，提供「提交中 → 成功 / 失败」明确状态流，字段校验错误紧贴对应输入项并在表单级提供可聚焦/可播报的状态摘要。
- `focus not obscured touch target --domain ux`：所有主要触控目标不小于 Android 48×48 dp（含图片移除按钮、回复入口与分组行），滚动容器与表单正确接入 `imePadding()`，确保焦点与提交按钮不被软键盘或顶底栏遮挡。
- 注：`text field input --stack jetpack-compose` 在本地数据库未命中条目，文本输入状态沿用 UX 表单校验指南、Material 3 `OutlinedTextField` 与 [#34](https://github.com/pllysun/sap2026/issues/34) 的 `SapTextField` 规范。

## 视觉与版式基准（已验收 · 变体 C）

- **已验收方案**：需求方从 A / B / C 三套原型变体中明确选定 **变体 C（快捷磁贴 + 2×2 表单）** 作为「我的」「设置」与「反馈表单」的唯一原生版式，已全量落盘至 Compose 代码。
- **纸白层级**：页面底使用 `background`（默认墨绿 `#FAF8F3`），磁贴与分组容器使用 `surface`（纸白 `#FFFEFA`）配 `1.dp` `outlineVariant` 细描边与 `MaterialTheme.shapes.large`（`16.dp`）圆角，不叠加阴影。
- **字体与缩放**：全部文本映射 Material 3 字体角色（`titleLarge` / `titleMedium` / `titleSmall` / `bodyLarge` / `bodyMedium` / `bodySmall` / `labelLarge` / `labelMedium`），使用 `sp` 随系统字体缩放。
- **扫描分组与自适应列数**：分组标题采用 `labelLarge` + `onSurfaceVariant` 并标记 `semantics { heading() }`。常规屏与 100% 字体下，「我的」快捷功能、「设置」顶部核心入口与「反馈」分类均采用等高双列（`IntrinsicSize.Max`）布局；当窗口宽度 `< 340.dp` 且系统字体倍率 `>= 1.5f` 时自动退化为单列全宽排列，避免长标签挤压或换行破碎。
- **窄屏与大字容错**：在 320 dp 窄屏及 200% 系统字体下，身份标签、反馈列表筛选与附件操作行使用 `FlowRow` 自然折行；`SapTextField` 采用持久外置顶标签，避免浮动标签折行裁切。

## 组件与交互状态矩阵

| 页面 / 组件 | 视觉与排版 | 交互状态 | 原生语义与无障碍 |
| --- | --- | --- | --- |
| 顶栏 (`SapTopBar`) | 纸白底、`56.dp` 最小高、`outlineVariant` 底线，标题折行不裁切。 | 返回按钮与动作按钮支持常态、按压、焦点、禁用。 | 标题标记 `heading()`；图标按钮具明确操作名；子页统一复用 `SapTopBar`。 |
| 个人页居中身份卡 | 68 dp 居中头像、姓名 (`titleLarge`)、学号 (`bodySmall`)、居中 `IdentityTags` 身份胶囊。 | 常态、按压涟漪、焦点框。 | 整卡合并语义；长姓名与多身份标签居中折行无裁切。 |
| 个人页 2×2 快捷磁贴 (`SapActionTile`) | 2×2 大圆角动作磁贴（个人信息、教务账号或非教务模式下的个性化、意见反馈、设置），最小高度 `104.dp`。 | 常态、按压涟漪、焦点、离线禁用态（意见反馈右上角显示「离线」并弱化文字）。 | 整卡合并语义，远大于 48 dp 触控基线；极窄大字自动退化为单列。 |
| 设置顶部双核心磁贴 | 顶部并排「课表模式」与「个性化」双半宽核心磁贴；「个性化」磁贴右上角显示当前辅色圆点（带 `1.dp` 描边）。 | 常态、按压涟漪、焦点。 | 保留既有课表模式弹层与个性化导航回调；极窄大字自动单列展示长副标题。 |
| 设置开关行（「显示成绩」） | 独立「界面开关」分组卡，主标题 + 说明 + 原生 Material 3 `Switch`。 | 开启 / 关闭、按压、焦点。 | 整行绑定 `Modifier.toggleable(role = Role.Switch)`，内置 `Switch` 设 `onCheckedChange = null` 防重复聚焦，整行高 ≥ 56 dp。 |
| 设置「授权与信息」分组与退出按钮 | 纸白描边分组卡（MCP 密钥管理、课表公告、隐私协议、更新日志、关于含版本号）+ 底部柔和 `errorContainer` 描边退出按钮（含 `AppIcons.Logout`）。 | 常态、按压、焦点；退出弹窗使用 `SapConfirmDialog(destructive = true)` 并遵循系统返回。 | 分组行透明 `ListItem` 保留按压反馈；退出按钮高 ≥ 52 dp，文字与底色对比度 > 8:1。 |
| 反馈列表筛选与条目卡片 | `SapTextField` 搜索框、`FlowRow` 筛选芯片、纸白 `16.dp` 描边 Issue 卡；状态与分类胶囊使用高对比度低饱和语义配色（对比度 ≥ 4.5:1，字号 ≥ `labelMedium`）。 | 筛选选中 / 未选、加载、空态、失败重试、卡片按压。 | 状态与分类文字直接表达含义，不单靠颜色；元信息行 `FlowRow` 折行不挤碎。 |
| 反馈创建表单 (`FeedbackCreateContent`) | 「第一步 · 选择问题类型」2×2 带副标题单选格（选中态辅色描边 + 容器底色 + 勾选图标）；「第二步 · 填写说明与附件」单卡内整合持久外置顶标签 `SapTextField` 与图片附件区；底部全宽 `SapPrimaryButton`。 | 常态、聚焦、按压、字段校验错误（紧贴字段并保留输入）、提交中（按钮进度条+「提交中…」禁用防重）、提交成功（`LiveRegionMode.Polite` 成功卡）、提交失败（保留输入 + `errorContainer` 错误横幅）。 | 分类区使用 `selectableGroup()` 与 `Role.RadioButton`；输入字段暴露 `error(...)` 语义；附件移除按钮具 48×48 dp 触控区；整页接入 `imePadding()` 保证键盘弹出时标签与输入区不被遮挡。 |
| 反馈详情与回复区 | 原文卡、关闭提示条、讨论时间线、底部固定回复区（带持久可见标签的 `SapTextField` + `SapPrimaryButton` + `imePadding()`）。 | 回复对象提示与取消、提交中、关闭确认（`SapConfirmDialog`）、图片大图预览。 | 取消与回复操作触控区 ≥ 48 dp；关闭弹窗遵循系统返回。 |
