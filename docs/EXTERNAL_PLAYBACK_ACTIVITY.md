# 0.1.0：USB独占的通用系统播放登记

用户确认，第三方冻结工具放行Apple Music后后台播放恢复。本次修复针对**框架外音频没有登记到Android播放活动列表**，不检测或修改任何特定冻结模块。

## 实现

Android本身定义`PLAYER_TYPE_EXTERNAL_PROXY=15`，表示实际音频不经过Android音频框架的播放器。本模块向同一个AudioService登记真实USB播放器，UID/PID由系统从Binder调用身份取得，不伪装成AudioTrack，也不提供自选UID。

- 仅创建/授权设备：记录为idle，不宣称正在播放。
- 原生USB实际启动：发布started。
- 完成帧持续增长：保持活跃；超过3秒没有完成帧后撤销活跃，新的真实进度可恢复。
- 暂停、flush、故障、停止：发布暂停或释放；不为保活忽略系统暂停。
- 正常关闭：releasePlayer；进程意外死亡由系统的IPlayer Binder死亡监控清理，避免幽灵活跃记录。
- 系统音量、duck/unduck及静音控制乘到现有USB增益，限制0–1；不抬高音量、不自动续播。有限衰减曲线使用有界时间/点数/句柄，不运行无穷定时保活。无法安全执行的控制按暂停处理。

实际音频依旧是原来的原采样率PCM→原生USB，不新增系统混音器、静音AudioTrack、重复歌曲输出或PCM网络传输。普通单位增益输出不改变样本。原有mediaPlayback前台服务、音频焦点及有界WakeLock继续保留，它们不替代AudioService播放登记。

## 内部API兼容边界

这是Android的内部音频契约，并非保证永不变化的公开SDK。通过固定校验的Apache-2.0 `AndroidHiddenApiBypass6.1`按单个成员访问限定音频类；不调用setHiddenApiExemptions，不修改系统hidden_api_policy，不扩大LSPosed作用域到system_server。API不兼容时在日志报告`PLATFORM_PLAYER_UNAVAILABLE`，不创建假音轨、不修改冻结策略，也不让已工作的USB输出因此失败。

没有NoActive/Thanox/厂商冻结器包名、私有Hook、名单写入、cgroup或SIGCONT操作。只有遵循Android播放活动状态的后台管理才能利用这份真实记录；有root权限的工具若无条件冻结活跃播放器，应用侧不能保证阻止它。该边界不是要求永久白名单，也不是假称已在每个冻结工具上验收。

## 可检查的结果

日志新增`PLATFORM_PLAYER_REGISTERED`、`PLATFORM_PLAYER_STATE`、`PLATFORM_PLAYER_CONTROL`和`PLATFORM_PLAYER_RELEASED`。导出状态的`runtime.hosts[].platformAudio`包含系统player-id、宿主UID/PID、实际观察到的活跃状态、完成帧停滞年龄和系统增益。`observedActive`来自系统列表，不只是模块自己填一个“正在播放”。

## 测试

Android14/API34、Android17/API37：真实AudioService登记7项，各45项实际宿主UID/系统回调/生产原生PCM/静音与duck/暂停/停滞/诊断检查，实际进程死亡后的记录清理分别通过。无全局隐藏API放宽，无安装冻结模块。

API37还检查了约66秒后台/熄屏期间实际前台服务和外部播放登记同时存在，缓冲与真正焦点丢失仍被尊重。USB硬件端点和宿主页面为测试夹具，不能据此宣称用户手机上的NoActive、厂商ROM或实体DAC已端到端验证。

## 更新

版本固定0.1.0、安装号4008；当前开发政策允许使用不同于历史原证书的签名。已有模块的覆盖安装仍须符合 Android 的签名一致性要求，不可因证书变更而擅自卸载或清除数据。正常安装新构建后按 LSPosed 的正常流程重新加载代码；日常连接 DAC 不需要关闭重开 Apple Music。没有修改任何用户现有白名单。用诊断中的构建 ID 和 `platformAudio` 确认新实现。

## 主要依据

- AOSP AudioPlaybackConfiguration外部播放器定义：https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/media/java/android/media/AudioPlaybackConfiguration.java
- AOSP PlayerBase注册/状态契约：https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/media/java/android/media/PlayerBase.java
- AOSP PlaybackActivityMonitor UID/PID归属与监听分发：https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/audio/PlaybackActivityMonitor.java
- LSPosed兼容库：https://github.com/LSPosed/AndroidHiddenApiBypass；具体6.1构件及源码哈希见third_party/AndroidHiddenApiBypass/ORIGIN.json。
