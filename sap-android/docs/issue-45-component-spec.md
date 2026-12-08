# #45 恢复默认值的 Compose 组件规范

沿用 #33 的 B 版与已验收的个性化页面。恢复项位于原有「恢复默认」分组。按 UI/UX Pro Max 的 Jetpack Compose Semantics、UX Confirmation Dialogs 和 Confirmation Messages 指南，采用原生 Material 3 按钮、对话框和 Snackbar。

| 组件 | 适用的状态 |
| --- | --- |
| 恢复分组与动作 | 折叠/展开通过已有分组语义呈现。「恢复通用个性化」常驻。只有可编辑课表显示「恢复当前课表外观」。按钮有可读文字、至少 48 dp 触控高度和 8 dp 间隔，使用 Material 的焦点与按压反馈。当前课表动作使用主题的错误语义色，并由文字标明范围。 |
| 确认对话框 | 复用 SapConfirmDialog、Material 标题与正文角色、原生 scrim。标题和确认按钮各自明确范围。取消、点按遮罩、系统返回都只关闭对话框。当前课表失效或切换时，旧确认随即失效。 |
| 确认后的反馈 | 恢复即时应用并走现有本机保存路径。实时预览停留在浏览中的周。Snackbar 用文字确认恢复范围；目标已切换时提示用户重新选择。 |
| 存储范围 | 通用恢复保存七列周表与墨绿，并移除辅色覆盖。标准课表原有共享外观继续供其他课表使用。当前课表恢复后的独立外观存入该课表记录。快速课表使用当前学生已有的外观保存路径。背景只清除相应配置中的引用，其他课表可以继续使用既有图片。 |

[Compose 无障碍默认行为](https://developer.android.com/develop/ui/compose/accessibility/api-defaults) · [Material 对话框](https://developer.android.com/develop/ui/compose/components/dialog)
