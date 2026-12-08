# Issue #40 · 原生视觉自检与回归

本次在 Pixel 6 模拟器（Android 15 API 35，1080 × 2400，density 420 ≈ 411 dp）安装本地 Debug APK，使用组件图库的样例状态核对三类账号入口：App 登录与注册、找回密码、校园门户登录、教务授权。窄屏用 `wm density 540`（≈ 320 dp），大字体用系统字体 200%。所有截图来自设备屏幕。

首轮交付后按需求方要求改为适配 [#39](https://github.com/pllysun/sap2026/issues/39) 的共享组件：合并 `codex/schedule-ui`，`SapTextField` 采用 #39 的结构，本票的读屏语义叠加其上。下文记录的是适配后的最终状态。

## 适配 #39 共享组件

| 改动 | 说明 |
| --- | --- |
| `SapTextField` 结构 | 采用 #39 版本：标签常驻在框上方，字段最小高度 48 dp，未聚焦用 `surfaceVariant` 卡面底色，聚焦用 `surface`。本票原先的 `persistentLabel` 参数随结构统一而移除，五个调用点同步更新。 |
| 读屏语义叠加 | 在 #39 结构上保留 `contentDescription`、`error()`、polite live region 与密码可见性叠加节点，字段内的尾随图标语义清空。 |
| 新增 `fieldModifier` | #39 的字段修饰符链为 `fillMaxWidth().heightIn(min = 48.dp)`，与调用方需要落到字段本身的修饰符冲突。新增 `fieldModifier` 供调用方追加，注册页的 `focusRequester` 与 `onPreviewKeyEvent` 由它承载。 |
| 焦点流验证 | 注册页点选学号、输入、按下回车后，焦点移到密码框并继续接收输入，无障碍树中 `focused` 由学号转到密码。 |

## 返回登录的位置

需求方验收原型时指出「返回登录」不应夹在页头与表单卡之间。调整后：

- 找回密码页的「返回登录」移到主按钮下方，位于表单卡内；重置成功态的主按钮「使用新密码登录」本身即回到登录，不再重复放置。
- 注册页移除顶部的「返回登录」，由底部已有的「已有账号？去登录」承担同一动作。
- 改动后重新抓取三页并导出无障碍树，交互节点 8、5、9 个，问题数 0；读屏顺序随 DOM 顺序变为「主按钮 → 返回登录」。

## 自检与修复

| 检查 | 观察与验证 |
| --- | --- |
| 版式统一 | 三类入口统一使用 `AuthPage`、`AuthHeader`、`AuthFormCard`、`AuthStatus`、`AuthAction`、`AuthDialog`。页头 40 dp 图标、标题 22 sp、副标题 14 sp；表单卡 16 dp 圆角、1 dp 描边、16 dp 内边距；状态条用选中色或错误容器色；主动作 48 dp 高、12 dp 圆角。25 个样例截图逐一比对，无回退到旧版式。 |
| 输入字段与状态 | 字段标签常驻在框上方，最小高度 48 dp。错误态、提交中、禁用、成功、重新登录六种状态在登录、门户、教务三类页面都有样例。错误文案就近显示在字段下方，错误时标签与描边转错误色，已输入内容保留。 |
| 窄屏与常规屏 | 411 dp 与 320 dp 两种宽度逐页截图。320 dp 下门户弹窗与教务授权弹窗内容完整可滚动，无横向溢出，无文字截断。 |
| 字体缩放 | 系统字体 200% 时登录、注册、门户短信、教务授权四页均无截断与重叠，长文案自动折行，主动作仍可滚动到达。 |
| 读屏名称 | 25 个页面导出无障碍树，按合并子树计算有效名称：全部可交互节点均有名称，顺序与视觉顺序一致。修复见下。 |
| 触控尺寸 | 25 个页面全部可交互节点在两个方向上均不小于 48 dp。320 dp 加 200% 字体时，静态审计有 2 个节点因滚动容器边缘裁剪而显示高度不足；上滑后实测为 53.3 dp 与 48.0 dp，均达标。 |
| 软键盘可达 | 点击密码框弹出输入法后，页面按 `imePadding` 上移；上滑后登录按钮、次要动作与页脚提示完整露出，可提交。 |
| 文案保留 | 16 处原有提示文案（学号、密码、忘记密码、注册账号、隐私协议、QQ 提示、验证码提示、门户切换、教务授权等）逐条比对源码，全部保留。 |

### 读屏名称的修复

初轮无障碍树显示密码框与验证码框的可聚焦节点没有名称，名称落在同尺寸的子节点上；密码可见性按钮的名称也落在子节点上。修复后：

- `SapTextField` 新增 `trailingIconLabel` 与 `onTrailingIconClick`。传入时，字段内的尾随图标语义清空，改为在字段外层叠加一个 48 dp 的可聚焦节点承载名称与点击动作。修复后按钮节点为 `48 × 48 dp`、名称直接在可点击节点上，切换后名称在「显示密码」与「隐藏密码」之间正确变化，物理点击仍然有效（注册页实测：点按后密码由遮蔽变为明文，名称同步切换）。
- 修复后重新导出 25 个页面的无障碍树并复查，交互节点全部有名称。

残留：密码框与验证码框（使用 `PasswordVisualTransformation`）的名称仍位于与字段同尺寸的子节点上，未落到字段根节点。普通字段（学号、手机号、学校账号）的名称直接落在字段根节点上。该差异来自 Compose 对密码语义字段的节点合并行为，本次未能在不改变视觉与输入安全性的前提下消除，已记录为后续事项。

## 构建和测试

- `:app:assembleDebug` 通过。
- `:app:testDebugUnitTest` 通过，333 个用例。
- `:app:lintDebug` 通过，0 个错误、117 条警告。
- TalkBack 语音播报文本未能从 logcat 取得，读屏结论以无障碍树为证据；实测朗读、真机与真实校园账号仍待覆盖。检查结束后已关闭 TalkBack 并恢复模拟器设置。

## 原生截图索引

适配 #39 后的截图归档在原型分支 `codex/issue-40-auth-prototype` 的 `sap-android/docs/issue-40-evidence/v3/`。

| 截图 | 配置 |
| --- | --- |
| `v3/login.png`、`login-error.png`、`login-credentials.png`、`login-loading.png`、`login-offline.png`、`login-registered.png`、`login-recovered.png` | 411 dp、标准字体，App 登录各状态 |
| `v3/register.png`、`recovery.png`、`recovery-expired.png` | 411 dp、标准字体，注册与找回密码 |
| `v3/portal-password.png`、`portal-sms.png`、`portal-identity.png`、`portal-mfa.png`、`portal-mfa-code.png`、`portal-error.png`、`portal-login-loading.png`、`portal-loading.png`、`portal-unbound.png`、`portal-expired.png` | 411 dp、标准字体，校园门户登录各分支 |
| `v3/academic-privacy.png`、`academic-privacy-error.png`、`academic-mfa.png`、`academic-error.png`、`academic-loading.png` | 411 dp、标准字体，教务授权各状态 |
| `v3-font200/*.png` | 411 dp、系统字体 200% |
| `v3-w320/*.png`、`v3-w320/*-scrolled.png` | 320 dp、系统字体 200%，含上滑后的触控尺寸实测 |
| `v3/ime-login.png`、`v3/ime-scroll.png` | 411 dp，软键盘弹出与上滑后主动作可达 |
| `v4/register.png`、`recovery.png`、`recovery-expired.png` | 411 dp、标准字体，返回登录下移后的注册与找回密码 |

## 原型与验收

原型为单文件 HTML，位于独立分支 `codex/issue-40-auth-prototype` 的 `sap-android/docs/issue-40-auth.prototype.html`，包含 11 个变体、6 种状态、405/320 dp 宽度、100%/200% 字体与 8 套色板，可通过底部浮动条或 URL 参数切换，并自动列出当前状态的读屏顺序与触控尺寸。需求方已确认原型验收通过。
