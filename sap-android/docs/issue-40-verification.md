# Issue #40 · 原生视觉自检与回归

本次在 Pixel 6 模拟器（Android 15 API 35，1080 × 2400，density 420 ≈ 411 dp）安装本地 Debug APK，使用组件图库的样例状态核对三类账号入口：App 登录与注册、找回密码、校园门户登录、教务授权。窄屏用 `wm density 540`（≈ 320 dp），大字体用系统字体 200%。所有截图来自设备屏幕。

## 自检与修复

| 检查 | 观察与验证 |
| --- | --- |
| 版式统一 | 三类入口统一使用 `AuthPage`、`AuthHeader`、`AuthFormCard`、`AuthStatus`、`AuthAction`、`AuthDialog`。页头 40 dp 图标、标题 22 sp、副标题 14 sp；表单卡 16 dp 圆角、1 dp 描边、16 dp 内边距；状态条用选中色或错误容器色；主动作 48 dp 高、12 dp 圆角。26 个样例截图逐一比对，无回退到旧版式。 |
| 输入字段与状态 | 字段改为常驻标签（标签在框上方，框内不再浮动），最小高度 48 dp。错误态、提交中、禁用、成功、重新登录六种状态在登录、门户、教务三类页面都有样例。错误文案仍就近显示在字段下方并在表单顶部汇总。 |
| 窄屏与常规屏 | 411 dp 与 320 dp 两种宽度逐页截图。320 dp 下门户弹窗与教务授权弹窗内容完整可滚动，无横向溢出，无文字截断。 |
| 字体缩放 | 系统字体 200% 时登录、注册、门户短信、教务授权四页均无截断与重叠，长文案自动折行，主动作仍可滚动到达。 |
| 读屏名称 | 9 个页面导出无障碍树，按合并子树计算有效名称：全部可交互节点均有名称，顺序与视觉顺序一致。修复见下。 |
| 触控尺寸 | 9 个页面全部可交互节点在两个方向上均不小于 48 dp（字段 56 dp，按钮与图标按钮 48 dp，性别单选行 48 dp）。 |
| 软键盘可达 | 点击密码框弹出输入法后，页面按 `imePadding` 上移；上滑后登录按钮与页脚提示完整露出，可提交。 |
| 文案保留 | 16 处原有提示文案（学号、密码、忘记密码、注册账号、隐私协议、QQ 提示、验证码提示、门户切换、教务授权等）逐条比对源码，全部保留。 |

### 读屏名称的修复

初轮无障碍树显示密码框与验证码框的可聚焦节点没有名称，名称落在同尺寸的子节点上；密码可见性按钮的名称也落在子节点上。修复后：

- `SapTextField` 新增 `trailingIconLabel` 与 `onTrailingIconClick`。传入时，字段内的尾随图标语义清空，改为在字段外层叠加一个 48 dp 的可聚焦节点承载名称与点击动作。修复后按钮节点为 `48 × 48 dp`、名称直接在可点击节点上，切换后名称在「显示密码」与「隐藏密码」之间正确变化，物理点击仍然有效。
- 修复后重新导出 9 个页面的无障碍树并复查，交互节点全部有名称。

残留：密码框与验证码框（使用 `PasswordVisualTransformation`）的名称仍位于与字段同尺寸的子节点上，未落到字段根节点。普通字段（学号、手机号、学校账号）的名称直接落在字段根节点上。该差异来自 Compose 对密码语义字段的节点合并行为，本次未能在不改变视觉与输入安全性的前提下消除，已记录为后续事项。

## 构建和测试

- `:app:assembleDebug` 通过。
- `:app:testDebugUnitTest` 通过，329 个用例。
- `:app:lintDebug` 通过，0 个错误、117 条警告；本次改动的 12 个文件在 lint 报告中为 0 条问题。
- TalkBack 服务在模拟器启用后确认绑定并有语音输出，但 logcat 未暴露播报文本，因此读屏结论以无障碍树为证据；实测朗读、真机与真实校园账号仍待覆盖。检查结束后已关闭 TalkBack 并恢复模拟器设置。

## 原生截图索引

| 截图 | 配置 |
| --- | --- |
| `native/auth.png`、`native/login.png`、`native/login-error.png`、`native/login-credentials.png`、`native/login-loading.png`、`native/login-offline.png`、`native/login-registered.png`、`native/login-recovered.png` | 411 dp、标准字体，App 登录各状态 |
| `native/register.png`、`native/recovery.png`、`native/recovery-expired.png` | 411 dp、标准字体，注册与找回密码 |
| `native/portal-password.png`、`native/portal-sms.png`、`native/portal-identity.png`、`native/portal-mfa.png`、`native/portal-mfa-code.png`、`native/portal-error.png`、`native/portal-login-loading.png`、`native/portal-loading.png`、`native/portal-unbound.png`、`native/portal-expired.png` | 411 dp、标准字体，校园门户登录各分支 |
| `native/academic-privacy.png`、`native/academic-privacy-error.png`、`native/academic-mfa.png`、`native/academic-error.png`、`native/academic-loading.png` | 411 dp、标准字体，教务授权各状态 |
| `font200/login.png`、`font200/register.png`、`font200/portal-sms.png`、`font200/academic-privacy.png` | 411 dp、系统字体 200% |
| `w320/login.png`、`w320/register.png`、`w320/portal-sms.png`、`w320/academic-privacy.png` | 320 dp、标准字体 |
| `native/ime-login.png`、`native/ime-scroll.png` | 411 dp，软键盘弹出与上滑后主动作可达 |
| `native/login-toggle2.png` | 411 dp，密码可见性切换后的状态 |

## 原型与验收

原型为单文件 HTML，位于独立分支 `codex/issue-40-auth-prototype` 的 `sap-android/docs/issue-40-auth.prototype.html`，包含 11 个变体、6 种状态、405/320 dp 宽度、100%/200% 字体与 8 套色板，可通过底部浮动条或 URL 参数切换，并自动列出当前状态的读屏顺序与触控尺寸。验收结论待需求方确认后记录。
