# #36 · 原型验收结论

需求方于 2026-12-08 在验收对话中确认「验收通过，采用 A」。

原型提供三种查课方式，验收重点是从月历辨认今天与已选日期，进入当天后看到课名、上课时间和教室，并在详情读全教师和变更信息。选定 A「月历与课卡」。A 使用七列月历和纵向当天课卡，窄屏或大字时月历按周重排。课程详情保留完整字段，门户登录失效时，重登提示与当天缓存课程同时显示。

三种方案归档在同一个可交互文件。打开 HTML 后可通过页底箭头切换，也可用 `?variant=A` 直接打开已验收方案。[验收时的原型文件](https://github.com/pllysun/sap2026/blob/9ffcfca3ae2b22f99ded1982140c9a7cc20cb476/sap-android/docs/issue-36-calendar.prototype.html) · [原生截图](https://github.com/pllysun/sap2026/tree/9ffcfca3ae2b22f99ded1982140c9a7cc20cb476/sap-android/docs/issue-36-evidence)

原生候选的测试包为 Debug APK `2.8 (188)`。测试记录对应验收时的 Compose 源码。[原生组件规范](https://github.com/pllysun/sap2026/blob/b360f6c4ebbb94109cb5f872c4a9cb9c6746df1f/sap-android/docs/issue-36-component-spec.md) · [回归记录](https://github.com/pllysun/sap2026/blob/b360f6c4ebbb94109cb5f872c4a9cb9c6746df1f/sap-android/docs/issue-36-verification.md) · [工单 #36](https://github.com/pllysun/sap2026/issues/36)
