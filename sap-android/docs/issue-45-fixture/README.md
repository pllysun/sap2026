# #45 原生验收夹具

这些文件用于在独立模拟器上重跑验收。夹具通过真实首页、课表设置与我的设置打开原生个性化。数据由纯本地缓存提供。示例包括两张班级课表、两个快速课表学生身份和没有课表的账号。

1. 将实现提交检出到临时目录。把 [Issue45Preview.kt](Issue45Preview.kt) 放入该副本的 `sap-android/app/src/debug/java/edu/csuft/sap/design/`。
2. 在同目录的 `DesignGalleryActivity.kt` 中，在读取 `screen` 后加入下列调用。

   ```kotlin
   if (screen.startsWith("issue45-")) prepareIssue45(this, screen, intent.getBooleanExtra("seed", false))
   ```

   在 `when` 中让 `issue45-` 前缀走现有的 `HomeScreen` 路由。
3. 预留一个新的测试 `versionCode`，并将 Debug 的 `applicationIdSuffix` 配为 `.issue45qa`。构建 Debug APK，安装到专用 Android 15 模拟器。夹具检查该后缀。
4. 设置 `ANDROID_SERIAL` 为专用模拟器的序列号。默认从 PATH 调用 `adb`，也可用 `ADB` 指定路径。按下列顺序运行脚本。

   ```text
   python native.py none
   python native.py quick
   python native.py class
   python visual.py
   ```

   脚本将截图放在 `issue-45-evidence`，也可通过 `ISSUE45_EVIDENCE` 指定路径。视觉脚本会调整该模拟器的字体、旋转、动效和 TalkBack 设置。首次打开 TalkBack 的模拟器需要先处理 Android Accessibility Suite 的通知弹窗。
