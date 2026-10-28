# 0.1.0：关闭USB独占立即恢复系统输出

## 已复现的问题

旧APK `AM-Enhancer-0.1.0-847985f8.apk` 在关闭USB后把AudioSink设为held，并把普通sink的configure/handleBuffer/hasPendingData/position请求一起拦住。原版播放器通常先向暂停的AudioTrack预填缓冲，再变为READY并调用play；旧逻辑却等待play才解除held，构成循环等待。旧测试直接调用play再检查PCM，没覆盖真实顺序。

本次在API37加载实际Apple6.5.3的DefaultAudioSink，旧APK确实无法在play前预填缓冲。修复版使用同一实际类和真实Android AudioTrack通过了预填、READY所需pending状态、单次play后的真实帧消费及后续音轨重建。并非仅把UI按钮改成“已关闭”。

## 修复

- 退出USB只阻止自动播放，不再阻断原版sink的预填充、格式配置、位置与缓冲查询。
- 关闭时同步撤销USB租约、原生会话和自有音量控制；在已观察到的renderer Looper上恢复原输出，即使当前没有新PCM回调也会处理。
- AudioTrack阻断只在USB占有或USB故障保护范围内有效。用户显式关闭后，旧strict标记不得拦截普通/蓝牙音轨。
- 媒体会话恢复本地STREAM_MUSIC控制；USB音量为0不会写入系统媒体流音量。恢复失败保留待恢复标记，后续可重试，而非误报已恢复。
- 关闭会撤销仍在等待的USB授权nonce，迟到的授权结果不能再把输出打开；授权提交与关闭串行化。
- 配置revision单调处理；迟到的旧armed状态、旧音量ready、旧故障和旧暂停命令不得重新接管系统输出。新授权必须有新的租约ready才重新启用USB音量键。
- 原生Apple设置在启用时直接显示“关闭USB独占”，点击一次即关闭，不再经过菜单→确认→重启提示。即使DAC已拔出、armed/leased已经清除，只要模式仍是USB，关闭入口也保留，不会把残留的独占状态藏起来。

## 用户行为

点击关闭后立即释放USB并恢复系统输出。为避免突然从扬声器发声，播放会暂停一次；直接点Apple原播放键即可，跟随系统当前选中的蓝牙/耳机/扬声器，不需关闭重开Apple Music。模块不强制指定蓝牙或扬声器，也不替用户改系统音量。

**覆盖安装新的模块二进制后仍需一次性重启手机，让LSPosed加载新代码。这与日常开关USB独占不同。** 版本名0.1.0、安装号4008及签名保持不变。

## 检查与边界

API34/API37验证实际Apple DefaultAudioSink与系统AudioTrack：原进程、正确预填门槛、原声路由恢复、无自动播放、重建音轨、旧配置不回生。另用真实ContentProvider和MediaSession检查整条stop事务、USB静音后系统音量不变、立即恢复本地音量、旧命令拒绝及重新授权。

宿主原生偏好设置检查实际单击关闭，不要求第二层确认。原PCM、后台播放登记、音频接口和日志做回归。

模拟器没有实体蓝牙耳机或USB DAC。上述证明正常输出通道已恢复，不等于用户设备的蓝牙无线链路、厂商路由和真实LSPosed注入已端到端测量。当前系统默认输出如果不是蓝牙，仍需在系统输出选择器选择蓝牙。

依据：Android AudioTrack官方文档明确允许在play之前预填MODE_STREAM缓冲；MediaSession.setPlaybackToLocal恢复系统音量处理。这些行为由实际测试覆盖，而非仅依赖文档推断。

- https://developer.android.com/reference/android/media/AudioTrack
- https://developer.android.com/reference/android/media/session/MediaSession#setPlaybackToLocal(android.media.AudioAttributes)
