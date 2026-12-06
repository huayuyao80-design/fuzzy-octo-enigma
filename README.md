# VideoLingo Live 0.2 — 手机独立离线翻译开发预览

面向 ARM64 安卓 10–16（目标 SDK 35），支持手动选择英语、日语、韩语转中文。通过 Android MediaProjection + AudioPlaybackCapture 获取允许采集的媒体声音，Vosk 本机语音识别，ML Kit 本机文本翻译，以悬浮双语字幕显示。首次需要模型下载；模型就绪后设计为不依赖电脑、API 密钥或网络连接。未实测离线推理。没有 APK 随包提供。

## 生成 APK：电脑 Android Studio
安装 JDK 17、Android Studio、SDK Platform 35、Build Tools 35.0.0、Gradle 8.11.1。打开本目录（settings.gradle.kts），同步依赖。执行 `gradle :app:assembleDebug` 或 Android Studio 的 Build APK(s)。输出 `app/build/outputs/apk/debug/app-debug.apk`。工程没有 Gradle wrapper 二进制，需要安装指定 Gradle。若构建失败，需依据实际日志修复。仅供开发测试，调试签名非正式发布签名。

## 无电脑构建：GitHub Actions
1. 使用手机浏览器注册/登录 GitHub，在自己的账号创建私有空仓库，默认分支 main。解压 ZIP，把本目录里的工程文件及隐藏的 `.github/workflows/build.yml` 按原路径提交到仓库根目录（不要额外嵌套一层目录）。手机网页上传若无法保留目录结构，可以使用 Git 客户端或逐个创建文件。
2. 确认 Actions 已启用，进入 Actions > Android debug APK，运行 Run workflow；push main 也会触发构建。
3. 构建成功且签名校验通过后，从该次运行 Artifacts 下载 VideoLingoLive-arm64-debug，解压其中的 app-debug.apk。若失败则查看失败步骤日志。此工作流未实际运行，账号/额度/网络可能限制构建。不要公开敏感文件。
4. 在三星手机允许可信文件管理器安装来自该来源的应用，安装自己构建的调试 APK。不同签名的旧版可能需先卸载（会删除旧应用数据）。

## 安装后的使用
1. 选择原视频语言；点击官方模型下载按钮。英语约 40 MB，日语约 48 MB，韩语约 82 MB（压缩包）。从官方站点下载相应模型 ZIP，保留原 ZIP。
2. 点“导入下载的模型 ZIP”选择文件。语音模型保存在应用私有目录。导入仅检查目录及必要文件，不校验官方签名/哈希；只使用可信来源。模型下载地址：
   - https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip
   - https://alphacephei.com/vosk/models/vosk-model-small-ja-0.22.zip
   - https://alphacephei.com/vosk/models/vosk-model-small-ko-0.22.zip
3. 授权悬浮字幕，点“准备翻译模型并开始”。首次按提示允许录音/通知权限，连接 Wi-Fi 下载 Google ML Kit 翻译模型。地区网络可达性不保证。模型通常为数十 MB 每种语言；建议预留 1 GB 存储用于模型、解压与缓存。
4. 允许系统采集整个屏幕（若系统提供选项），切换到视频 APP 播放。应用不采集屏幕图像、不录麦克风。通过通知栏或主界面停止翻译。语音识别分句或每 8 秒强制结段；不是逐词同步。翻译跟不上时会丢弃旧字幕，可能漏句。语言需手动选择。
5. 初次联网运行成功后，开启飞行模式并播放本地测试视频（或可离线播放的 APP 视频），重新启动翻译，验证本机独立工作。不要将离线播放不了的视频误判为翻译故障。

## 已执行验证与未完成事项
- JVM Kotlin 编译并运行 ModelsTest：8 个场景（空状态、5 个非法/不完整 ZIP、有效模型结构安装、重复安装）通过。使用合成 ZIP，非真实语音模型。
- 本机没有 Android SDK、Gradle；访问 dl.google.com DNS 失败。Android 项目未编译、APK 未生成、CI 未执行、未进行真机测试、未进行真实模型识别及翻译测试。可能仍需解决依赖、Android API 或运行时兼容问题。
- 真实模型首次下载及导入、Android 16 音频授权、后台运行、模型速度、内存、耗电、字幕质量、离线运行均待验证。旋转/进程重建等生命周期边界尚未充分处理。
- 视频来源可以禁止采集，系统可能限制悬浮窗，无法覆盖所有 APP；不提供绕过。音频采集可能混合符合条件的多个媒体源。模型推理端没有音频上传路径；模型下载需联网，第三方 SDK 自身的遥测行为未审计。
- 未实现中文配音、OCR、自动语言检测、逐词低延迟翻译、正式发行签名。

## 参考
https://developer.android.com/media/platform/av-capture
https://github.com/alphacep/vosk-android-demo
https://alphacephei.com/vosk/models
https://developers.google.com/ml-kit/language/translation/android
