# #46 原生截图与受控回归

`native` 保存 Android 15 模拟器的原始截图及对应无障碍树。三类账号均为样例。常规竖屏宽 411 dp；文件名另标窄屏、放大字体及横屏。无障碍树以稳定页面的截图编号为准。

`qa/backend-fixture.py` 在宿主机监听 127.0.0.1:8081，供 Android 模拟器的 debug API `10.0.2.2:8081` 使用。`qa/inject-portal-fixture.py` 在独立的 Android 测试源码副本根目录执行，替换测试副本的门户 HTTP 传输。本机样例关停后应继续使用普通构建副本。

使用独立测试模拟器及合成账号。脚本通过 `SAP46_ADB`、`SAP46_SERIAL` 与 `SAP46_EVIDENCE` 指定 ADB、设备与输出目录。`app-smoke.py` 从登录页运行。`flows.py` 的阶段为 `quick_setup`、`relogin`、`grants`、`grants_finish` 与 `bind`。门户阶段需要注入传输的 QA APK。若新权限引导覆盖底栏，先关闭引导，再从 `grants_finish` 继续。`adapt.py adapt talkback` 使用 Debug 组件图库采集适配与读屏焦点。脚本面向本票 QA 设备和预置分辨率。

## 验收结论

2026-12-08，需求方确认单文件逻辑原型验收通过。保留原型和原生验证证据，供回查三类账号的独立流程、失败重试和返回位置。
