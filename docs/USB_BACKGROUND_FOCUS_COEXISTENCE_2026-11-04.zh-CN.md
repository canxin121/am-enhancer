# AM Enhancer：USB 独占时与其他媒体 App 共存，以及恢复无声保护

## 问题与适用范围

用户报告：Apple Music 使用真实 USB DAC 独占播放时，切换到短视频等普通媒体应用会导致 Apple Music 停止；此后即使回到 Apple Music 再按播放，也可能持续无声，直到重新切换「USB 独占」。

这是两条相互关联但不同的路径：宿主 `LocalMediaPlayerController.onAudioFocusChange` 因 Android 音频焦点丢失而暂停；Android 12+ 的 AudioService 还可能向登记的 `PLAYER_TYPE_EXTERNAL_PROXY` 播放器下发系统淡出曲线，令原生 PCM 的 `platformGain` 变成 0 并残留。**目前没有本次故障时的真机 Logcat，不能断言某一个事件一定在用户设备上发生过。**

## 修复边界

1. 仅 Apple Music 进程、USB 模式已授权、真实物理 USB owner 已存在、仍有用户播放意图且原生 USB PCM 已实际开始运行、无输出故障且 `AudioManager.getMode()==MODE_NORMAL` 时，忽略 Apple Music **自身**对于常规 `AUDIOFOCUS_LOSS` 或 `AUDIOFOCUS_LOSS_TRANSIENT` 的暂停回调；不给其他 App 伪造焦点、不中断其他 App 的 AudioService，也不请求或反复夺回焦点。
2. Android 的系统焦点淡出 `VolumeShaper` ID 2 是单独识别、单独处理的；合法 USB 并行播放只旁路这一自动淡出。**其他 VolumeShaper、系统直接 `setVolume`（包括来电静音）、`IPlayer.pause/stop`、MediaSession 暂停、硬件音量、用户暂停、USB 拔出及真实故障仍按原行为处理。** Android 仍可把视频应用的音频路由到其系统输出，模块不扩大 Xposed 作用域或实施全局静音。
3. 重新收到宿主真实 `play` 或原生 PCM 开始事件时，只清理由本进程记录的系统焦点淡出，不重置其他 duck/shaper、用户音量或通话静音，避免旧的 0 倍增益导致同一 USB 会话恢复后仍然无声。没有重新请求播放、跳歌、改系统音量、自动续播或强制重开 USB 租约。
4. 缺少真实物理所有权、用户主动暂停、系统音频模式非普通模式、关闭 USB、发生故障或未知音频模式时，全都 fail closed，遵从 Android 和 Apple 原有焦点处理。

## 可观测日志

- `HOST_AUDIO_FOCUS`: `usbCoexist=true` 表示符合条件且跳过这次宿主的媒体焦点暂停。
- `USB_FOCUS_FADE_BYPASSED`: 已实际拦截 Android 系统焦点淡出，不表示物理 DAC 模拟端已验证发声。
- `USB_FOCUS_FADE_RECOVERED`: 宿主显式播放时清除了此前残留的系统焦点淡出。
- `PLATFORM_PLAYER_CONTROL`: 仍记录系统直接音量或暂停控制。音频无声时还应看 `platformAudio.systemGain`、`completed_delta`、`native_running`、`host_gain`、`faultBlocking`。

## 验证和限制

已加入纯 Java 策略/增益恢复测试，覆盖所有作用域与播放意图组合、来电音频模式、焦点 loss/gain、非焦点 VolumeShaper、系统直接静音及残留淡出恢复。更新 Android 实际 AudioService 测试夹具，额外覆盖没有物理 owner 时不绕过系统淡出、直接静音继续生效、普通 Android 焦点竞争仍保留；这些新增 Android 测试代码可以离线编译，**未连接设备时不能宣称已经运行通过**。

Android 12+ 官方行为：当另一个 App 取得 `AUDIOFOCUS_GAIN`，系统可对上一个音乐 App 淡出，并在其停播之前一直保持静音；底层 Android AudioService 使用专用焦点淡出 ID 2。厂商 ROM、第三方防冻结器和真实 DAC 仍可能有另外的焦点或服务限制，最终需用户在物理设备运行同一个 BuildStamp 做端到端验证。

- https://developer.android.com/media/optimize/audio-focus
- https://android.googlesource.com/platform/frameworks/base/+/main/services/core/java/com/android/server/audio/PlaybackActivityMonitor.java

版本 `0.1.0 / 4008` 保持固定。未修改 USB 授权、物理租约、DAC 采样率或 PCM 转换。