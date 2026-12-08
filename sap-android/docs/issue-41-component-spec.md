# Issue #41 · 个性化双入口、实时预览与返回组件规范

沿用 [#33 的 B 版规格](https://github.com/pllysun/sap2026/issues/33)、[#34 的原生共享组件规范](issue-34-component-spec.md)、[#37 已验收的 C 版分组展开个性化页面](issue-37-component-spec.md) 与 [#39 的我的/设置快捷磁贴规范](issue-39-component-spec.md)，本票打通「课表设置 → 个性化」与「我的 → 设置 → 个性化」（及非教务模式「我的 → 个性化」快捷磁贴）双入口接入同一原生页面、实时预览来源判定、共享状态同步及返回位置保留。

## 检索依据（UI/UX Pro Max · Jetpack Compose + UX）

- `navigation back state --stack jetpack-compose`：使用类型安全的路由枚举（`ScheduleSettingsSubRoute` / `ProfileRoute`）与 `rememberSaveable` 管理子路由与弹层，避免字符串路由或因配置变化/返回栈不同步导致状态丢失。
- `predictable back navigation state --domain ux`：顶部返回按钮与 Android 系统返回手势/键保持完全一致的逐级回退路径（弹层 → 个性化 → 打开入口 → 原课表周与原滚动位置），绝不跳过父级设置页或重置原浏览周。
- `empty state preview status --domain ux`：区分「当前浏览周有课」「已确认无课的真实空周」「缺少可预览课表时的示例课表」三种状态，以明确文字和结构呈现数据来源，避免空白屏或用示例伪装真实空周。
- `accessibility semantics state --stack jetpack-compose`：沿用 Material 3 语义色与字体角色、48 dp 最小触控尺寸、`heading()` 标题语义与 `stateDescription` 展开/选中状态播报。

## 组件样式与交互状态矩阵

| 组件 / 表面 | 视觉与排版 | 交互与数据状态 | 原生语义与返回行为 |
| --- | --- | --- | --- |
| 课表设置「个性化」入口行（标准/快速模式） | 纸白分组卡内 `ScheduleSettingsNavRow`，右侧实时显示共享状态摘要（如「七列周表 · 墨绿」+ 箭头）。 | 常态、按压、焦点；在无有效课表或快速课表未登录学生账号时依然可见并可进入。 | 点击进入 `ScheduleSettingsSubRoute.Personalization`；顶部返回与系统返回均回到「课表设置」且保留设置页滚动位置。 |
| 我的 → 设置「个性化」磁贴（`SapActionTile`） | 沿用 #39 变体 C 顶部并排半宽磁贴，右上角 20 dp 辅色圆点随共享配色/自定义辅色即时更新，副标题同步显示共享摘要。 | 常态、按压涟漪、焦点；极窄屏（< 340 dp）+ 大字（≥ 150%）自动退化单列。 | 点击进入 `ProfileRoute.PERSONALIZATION`（记录返回目标为 `SETTINGS`）；顶部返回与系统返回均回到「我的 → 设置」。 |
| 我的「个性化」快捷磁贴（非教务模式） | 沿用 #39 变体 C 2×2 快捷磁贴。 | 常态、按压涟漪、焦点。 | 记录返回目标为 `NONE`；顶部返回与系统返回直达「我的」，不误入「我的 → 设置」。 |
| 实时预览卡片（`PersonalizationWeekPreview`） | 纸白 16 dp 圆角描边卡，标题「实时预览」标记 `heading()`，副标题使用衬线数字明确标示来源与周次。 | ① 有课：`当前浏览周 · 第 N 周 · 日期范围` + 真实课程与变更标记；② 真实空周：`当前浏览周 · 第 N 周 · 日期范围` + `本周无课 / 已确认该周没有课程。`；③ 缺少可预览课表：`示例课表 · 当前缺少可预览课表`（快速课表未同步周标注 `当前周尚未同步`）+ 示例课程。 | 预览内容只读不拦截页面滚动；绝不把已确认空周回退为示例。 |
| 通用设置与条件化外观分组 | 沿用 #37 C 版 56 dp 高度下限手风琴分组：课表布局、主体配色、自定义辅色、当前课表外观、恢复默认。 | 有可编辑课表时显示全部 5 组与两项恢复；无有效课表时仍完整保留「课表布局」「主体配色」「自定义辅色」与「恢复通用个性化」，自动隐藏「当前课表外观」与「恢复当前课表外观」。 | 两条入口读写同一 `PersonalizationState` 与同一 `ScheduleViewModel` / `QuickScheduleViewModel`；保存外观设置不触发 `userPickedWeek` 重置，退出返回原课表周与原纵向滚动位置。 |
