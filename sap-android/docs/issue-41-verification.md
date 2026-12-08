# Issue #41 · 个性化双入口、实时预览与返回验证记录

## 独立可操作逻辑原型（prototype · LOGIC 分支）

- 原型文件：[issue-41-personalization-entry.prototype.html](issue-41-personalization-entry.prototype.html)（归档于 `codex/issue-41-personalization-entry-prototype` 分支，双击即可在浏览器打开，零依赖）。
- 架构：纯状态机逻辑模块 `<script id="personalization-entry-logic">` 与视图壳严格分离，覆盖 6 个引导验收场景与完整自由操作：
  1. 课表入口进入、修改布局/配色/当前课表外观后，顶部返回与系统返回逐级退回，完整保留原课表周（第 6 周）与纵向滚动位置。
  2. 双入口（「课表设置 → 个性化」与「我的 → 设置 → 个性化」）共用同一套个性化状态与摘要。
  3. 已确认空周（第 19 周）严格保留真实空周（本周无课），绝不退回示例课表。
  4. 无可预览课表（尚无已选班级 / 快速课表未登录学生）时明确标注「示例课表」，通用设置全部可用，自动隐藏「当前课表外观」与「恢复当前课表外观」。
  5. 快速课表未同步周（示例回退）与同步后 0 节课（真实空周）对比。
  6. 个性化内弹层拦截系统返回（仅关闭弹窗不退出页面）以及非教务模式「我的 → 个性化」快捷磁贴直达返回「我的」。
- 自动化校验：通过 Node 直接执行纯逻辑模块断言与视图壳语法检查，全部通过。

## 功能测试结果（独立于视觉自检）

### 1. Gradle 单元测试、构建与 Lint

- **运行环境**：Windows 11，JDK 21 (`D:\.jdks\jdk-21.0.2`)，Gradle 8.9，Android SDK 34 (`D:\codex-sap-android-toolchain\sdk`)
- **测试命令**：`gradle :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon`
- **结果**：
  - `:app:assembleDebug`：通过（`app-debug.apk` 构建成功）
  - `:app:testDebugUnitTest`：**343/343 全部通过（0 失败）**，含新增 `PersonalizationEntryTest` 10 项测试，覆盖：
    - 标准模式有课周 → `Schedule` + 可编辑外观
    - 标准模式已确认无课周 → `Empty`（不回退 `Example`）
    - 标准模式无课表（`activeProfileId == null`）→ `Example` + 禁用当前课表外观
    - 快速课表有课周（含变更高亮）→ `Schedule`
    - 快速课表已同步空周（`snapshot != null`）→ `Empty`
    - 快速课表未同步周（`snapshot == null`）→ `Example`（保留学生外观编辑）
    - 快速课表未登录学生（`identity == null`）→ `Example` + 禁用当前课表外观
    - 双入口共享 `PersonalizationState` 状态同步、切换配色清除自定义辅色与通用恢复
    - `resolveScheduleSettingsBack` 逐级返回（个性化/时间设置/切换课表 → 课表设置 → 课表）
    - `shouldResetPickedWeekOnSettingsSave` 仅在开学日期变更时重置选周，修改外观不重置当前浏览周
  - `:app:lintDebug`：**0 个错误**（116 条历史警告）

### 2. Android 15 模拟器端到端真实入口功能验证

- **运行环境**：Pixel 6 模拟器 `emulator-5590`（Android 15 / API 35，405 dp 宽度，320 dpi，100% 字体）
- **验证路径（均走真实 `HomeScreen` / `ScheduleScreen` / `ScheduleSettingsScreen` / `ProfileScreen` / `AppSettingsScreen` / `SchedulePersonalizationScreen`）**：
  1. **课表设置 → 个性化 + 返回原周与原滚动位置**：在课表选第 6 周并向下滚动至底部「数据库系统实践」→ 进「课表设置」（见「七列周表 · 墨绿」）→ 进「个性化」（预览为「当前浏览周 · 第 6 周 · 10月12日 — 10月16日」）→ 选「双栏周卡」+「雾蓝」+ 开启「隐藏上课地点」→ 点顶部返回回到「课表设置」（摘要同步为「双栏周卡 · 雾蓝」）→ 再进个性化按系统返回同样回到「课表设置」→ 再按系统返回回到课表主页，断言仍停留在**第 6 周**且**「数据库系统实践」仍在可视区内**（滚动位置保留）。
  2. **我的 → 设置 → 个性化 + 状态共用与返回**：切到「我的 → 设置」，断言顶部「个性化」磁贴已同步显示「双栏周卡 · 雾蓝」与雾蓝辅色圆点 → 进入同一原生个性化页，预览显示第 6 周 → 切换为「陶橙」→ 系统返回回到「我的 → 设置」（同步为「双栏周卡 · 陶橙」与暖色主题）→ 返回「我的」并测试非教务快捷磁贴「个性化」→ 顶部返回直达「我的」（不误入设置）。
  3. **已确认空周保留真实空周**：在课表切至第 19 周（课程为 1–16 周）→ 进入「课表设置 → 个性化」→ 断言显示「当前浏览周 · 第 19 周 · 1月11日 — 1月15日」、「本周无课」、「已确认该周没有课程。」，且不存在「示例课表」→ 连续系统返回回到第 19 周。
  4. **无可预览课表显示示例且通用设置可用**：在无已选班级的 `HomeScreen` 分别从「我的 → 设置 → 个性化」与「课表设置 → 个性化」进入 → 断言显示「示例课表 · 当前缺少可预览课表」，通用设置（「课表布局」「主体配色」「自定义辅色」「恢复默认」）全部可操作且双方实时同步（「日期轴周程 · 松石」），同时「当前课表外观」与「恢复当前课表外观」已隐藏。

## Impeccable 原生 Android 视觉自检与修复

### 自检维度评分（修复后）

- **Accessibility（无障碍）**：4/4 — `uiautomator dump` 核查「课表设置」「我的 → 设置」「个性化」常规屏与 320 dp + 200% 大字屏，完整可点击控件均 ≥ 48 dp；标题具备 `heading()` 语义，展开/单选状态暴露语义描述。
- **Performance（性能）**：4/4 — 预览与选项区使用 `LazyColumn` 稳定 key 与 `remember` 缓存，无主线程阻塞。
- **Appearance & Theming（视觉与主题）**：4/4 — 全量采用 Material 3 语义色与 B 版纸白层级，在墨绿、雾蓝（冷色）、陶橙（暖色）、松石下均保持高对比度。
- **Platform Conformance（平台规范）**：4/4 — 顶部返回与 Android 系统返回行为一致；全屏设置/个性化弹窗清除了状态栏暗遮罩并保持深色状态栏图标与底部手势安全区。
- **Adaptivity（自适应）**：4/4 — 320 dp + 200% 字体下磁贴退化单列、预览周次自然折行；820 × 375 dp 横屏旋转后停留在个性化页且内容限宽 640 dp。

### 发现的问题、修复与复查记录

1. **[P1 · 平台规范 / 状态栏遮罩与图标对比度]** 首轮检查发现从「课表设置 → 个性化」打开的全屏 `Dialog` 顶部状态栏存在系统暗色遮罩，移除遮罩后在 Android 15 上又因默认 `FLAG_DIM_BEHIND` 导致系统状态栏图标强制反白、在纸白底上几乎不可见。
   - **修复**：新增共享 `FullScreenDialogSurface`，配置 `decorFitsSystemWindows = false`、`clearFlags(FLAG_DIM_BEHIND)`、`statusBarsPadding()`、`navigationBarsPadding()` 与 `WindowCompat.getInsetsController(window, window.decorView)` 浅色系统栏外观。
   - **复查**：复拍 `02`、`03`、`15`，状态栏呈纸白底与清晰深色图标，与「我的 → 设置 → 个性化」视觉完全一致。
2. **[P2 · 视觉与数据一致性]** 首轮检查发现 `showWeekend = false` 时主课表日期范围为周一至周五（`10月12日 — 16日`），而预览副标题仍显示整周七天（`10月12日 — 10月18日`）；同时「课表设置」顶栏随内容滚动且缺少 `SapTopBar` 细底线与 `heading()` 语义。
   - **修复**：`PersonalizationWeekPreview` 按 `settings.displayDays()` 过滤可见日期范围；`ScheduleSettingsPage` 统一改用固定顶部的 `SapTopBar`。
   - **复查**：`02`、`03`、`08`、`10` 中预览日期与主课表完全一致，顶栏固定且与全应用统一。
3. **[P1 · 自适应 / 配置变更状态丢失]** 首轮横屏切屏检查（`15-personalization-landscape.png`）发现旋转屏幕时 `ProfileScreen` / `ScheduleScreen` 路由使用 `remember` 且 `HomeScreen` 的 `LaunchedEffect(mode, owner)` 重置了当前底栏，导致旋转后跳回课表主页。
   - **修复**：将 `ProfileRoute`、`personalizationReturnRoute`、`showSettings`、`settingsSubRoute` 与快速课表设置状态全部改为 `rememberSaveable`，并在 `HomeScreen` 仅当 `mode` 或 `owner` 真实变化时才重置底栏。
   - **复查**：横屏切换后停留在个性化第 6 周预览页（`15-personalization-landscape.png`）。

### 原生 APK 自检截图清单（`emulator-5590`，Android 15 API 35）

| 场景 | 设备 / 视口 / 字体 / 配色 | 截图 |
| --- | --- | --- |
| 课表第 6 周（进入前，已滚至底部） | 405 dp · 100% · 墨绿 | [01-schedule-week6-before.png](issue-41-evidence/01-schedule-week6-before.png) |
| 课表设置入口（固定顶栏 + 共享摘要） | 405 dp · 100% · 墨绿 | [02-schedule-settings-entry.png](issue-41-evidence/02-schedule-settings-entry.png) |
| 课表设置 → 个性化（第 6 周实时预览） | 405 dp · 100% · 墨绿 | [03-personalization-from-schedule-week6.png](issue-41-evidence/03-personalization-from-schedule-week6.png) |
| 切换双栏周卡 + 雾蓝（冷色主题） | 405 dp · 100% · 雾蓝 | [04-personalization-cards-mist.png](issue-41-evidence/04-personalization-cards-mist.png) |
| 顶部返回回课表设置（摘要同步） | 405 dp · 100% · 雾蓝 | [05-schedule-settings-after-top-back.png](issue-41-evidence/05-schedule-settings-after-top-back.png) |
| 系统返回回课表第 6 周（原周与原滚动位置保留） | 405 dp · 100% · 雾蓝 | [06-schedule-week6-after-return.png](issue-41-evidence/06-schedule-week6-after-return.png) |
| 我的 → 设置（同步显示双栏周卡 · 雾蓝） | 405 dp · 100% · 雾蓝 | [07-profile-settings-shared-state.png](issue-41-evidence/07-profile-settings-shared-state.png) |
| 我的 → 设置 → 个性化（同一原生页 + 第 6 周） | 405 dp · 100% · 雾蓝 | [08-personalization-from-profile-settings.png](issue-41-evidence/08-personalization-from-profile-settings.png) |
| 切陶橙后系统返回回我的 → 设置（暖色主题） | 405 dp · 100% · 陶橙 | [09-profile-settings-after-clay-back.png](issue-41-evidence/09-profile-settings-after-clay-back.png) |
| 已确认无课周（第 19 周保留真实空周） | 405 dp · 100% · 陶橙 | [10-personalization-confirmed-empty-week19.png](issue-41-evidence/10-personalization-confirmed-empty-week19.png) |
| 无可预览课表（我的设置入口 · 示例课表） | 405 dp · 100% · 墨绿 | [11-personalization-no-schedule-example-profile.png](issue-41-evidence/11-personalization-no-schedule-example-profile.png) |
| 无可预览课表（课表设置入口 · 同步日期轴 + 松石） | 405 dp · 100% · 松石 | [12-personalization-no-schedule-example-schedule.png](issue-41-evidence/12-personalization-no-schedule-example-schedule.png) |
| 窄屏放大字体（我的 → 设置单列退化） | 320 dp · 200% · 墨绿 | [13-settings-320dp-font200.png](issue-41-evidence/13-settings-320dp-font200.png) |
| 窄屏放大字体（个性化实时预览） | 320 dp · 200% · 墨绿 | [14-personalization-320dp-font200.png](issue-41-evidence/14-personalization-320dp-font200.png) |
| 横屏旋转后路由与预览保持 | 820×375 dp · 100% · 墨绿 | [15-personalization-landscape.png](issue-41-evidence/15-personalization-landscape.png) |

## 覆盖缺口

- 本次真机 TalkBack 语音朗读手势未覆盖（已通过模拟器 `uiautomator` 节点与语义检查）；快速课表线上校园门户真实登录态由 JVM 单元测试覆盖 `Schedule / Empty / Example / NoIdentity` 四分支，真实门户联调留待真机回归。
- 跨重启持久化与主课表三布局切换分别由后续工单 [#42](https://github.com/pllysun/sap2026/issues/42)、[#44](https://github.com/pllysun/sap2026/issues/44) 与 [#45](https://github.com/pllysun/sap2026/issues/45) 承接。

## 验收状态

需求方已明确验收通过逻辑原型（`issue-41-personalization-entry.prototype.html`）与原生实现。逻辑原型与 15 张原生 APK 验证截图归档于 `codex/issue-41-personalization-entry-prototype`，原生代码与单元测试提交于 `codex/issue-41-personalization-entry`（基于 `#37` 已验收 C 版提交）。[Issue #41](https://github.com/pllysun/sap2026/issues/41)
