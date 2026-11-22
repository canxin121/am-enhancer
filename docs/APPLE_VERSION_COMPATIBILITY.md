# Apple Music Android 版本适配

维护范围是 **6.5.3** 和 **7.0.0 起的正式版本**。6.5.3 是 7.0.0 发布前的最后一个 6.x。按数值版本比较，7.1、8.x、10.x 等后续系列均在范围内。AM Enhancer 自身版本固定为 **0.1.0（4008）**。[Uptodown 发布历史](https://apple-music.en.uptodown.com/android/versions) · [APKPure 发布历史](https://apkpure.net/apple-music-app/com.apple.android.music/versions)

## 启用规则

- 在 `Application.attach` 读取宿主自己安装的版本。4.x、5.x、其他 6.x 及无法识别的版本停在版本判定，日志记录 `HOST_VERSION_SKIPPED` 或 `HOST_VERSION_UNAVAILABLE`。
- 6.5.3 走 AndroidX 原生设置与旧版内容、歌词接口。7.0.0 起走 Compose 与对应的目录及歌词适配。依赖混淆名的适配使用版本名和构建号选择，再核对实际成员、类型或资源。
- 范围内的新构建在确认功能接口前仍会进行共用的音频结构检查。日志 `HOST_FEATURE_PROFILE_UNAVAILABLE` 表示该构建的现代设置、目录及歌词映射待补。目录与歌词的各个适配分别初始化。
- 音频接管要求完整 `AudioSink` 接口、类型吻合的实例字段、Sound Check 等保护字段和已构造的 `DefaultAudioSink`。本地模式保留 Apple 输出。选用 USB 后遇到不匹配的接口时暂停并报告故障，避免意外外放。
- USB 权限请求和租约也检查维护范围。Android USB 授权、调用方 UID 校验、模块签名和更新验证仍由对应流程执行。

## 验证

每个新版本用真实 Apple 签名 APK 核对接口，并在测试设备上逐项检查。测试记录包括 Apple 版本名和构建号、Android 版本、模块 APK 的 SHA-256 和注入的 BuildStamp。逐步操作、预期和本轮逐版结果见[功能检查清单](APPLE_MUSIC_FUNCTION_CHECKLIST.zh-CN.md)。

4.x、5.x 及其他 6.x 的过往测试矩阵保留在本文件的 Git 历史中。
