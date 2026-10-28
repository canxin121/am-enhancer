# AM Enhancer 0.4.0-rc8：Apple Music 内音量键与后台 USB 音量

## 这版做了什么

在已经正常出声的USB传输后端上增加独立用户音量，不替换已工作的原生UAC引擎。最终输出增益 = Apple请求的归一化/音频焦点增益 × USB用户增益。Sound Check继续生效，静音仍消费PCM、推进音频时钟；不会通过改暂停状态或伪造播放进度来调音量。

Apple Music前台：接管音量加/减/静音键的按下与松开，避免Apple原有onKeyUp再次读取系统媒体音量并覆盖结果。每次加/减2个级别，长按有节流。出现约2.4秒的应用窗口内音量条：扬声器静音按钮、0–100级、可拖动滑块与USB衰减dB，使用Apple Music相近的红色及明暗配色；无系统悬浮窗权限。无USB输出时不拦截普通音量键。

后台：复用Apple已有的活动本地MediaSession，并设置绝对音量VolumeProvider，系统音量面板/按键与前台滑块使用同一个broker值。没有创建抢占播放通知的伪媒体会话。USB停止/拔出后恢复原来的本地音量路由；不自动修改STREAM_MUSIC音量，不覆盖Cast等外部远程会话，也不主动抢占通话音量。

## 音量曲线与安全

0为静音，1–100为约-60dB到0dB的曲线，100为没有额外用户衰减。百分比表示控制级别，不是线性电压、声压或实际听感百分比。使用数字衰减时样本会改变，不宣称位完美；只有用户增益与Apple增益都为1且上游未处理时，才能保留该段PCM原样。

新设备默认35级，声音会明显比旧版本低，请逐步提高，不要因为初始较轻而直接拉满。按描述符标识记住上次用户级别；重新确认连接时最多从60级恢复，保留0静音。正常播放中、同一连接内的切歌/采样率切换不会强制重置用户级别。描述符标识不是唯一硬件序列号，相同型号设备可能共用记录；安全起始上限仍适用。

模块不自动提高DAC硬件音量或解除硬件静音。首次安装/连接仍应摘下耳机，并调低已有的DAC/功放独立音量。软件故障保护不能作为任何耳机/功放的安全声压保证。

## 实现边界

跨Apple进程的音量状态由模块USB权限broker统一维护；订阅者有Binder死亡清理，命令需实际目标UID、有效USB所有者、当前连接epoch，旧连接的排队手势会被拒绝。用户音量变化不改USB配置revision，不会使正常传输误判为配置已变。

Application内登记Activity生命周期和MediaSession；前台HUD只添加在当前Apple Activity的窗口，不覆盖其他应用。其他应用或桌面使用系统音量面板。没有新增Accessibility服务、SYSTEM_ALERT_WINDOW、全局system_server Hook、联网或录音权限。主模块继续是简洁单页，不要求回到模块App调音量。

## 已实际验证的系统行为

| 测试平台 | Apple窗口内键/滑块 | Android系统桌面音量键 | 熄屏音量键 |
|---|---|---|---|
| Android14 / API34模拟器 | 通过 | 未转发给此remote volume provider | 未转发 |
| Android16 / API36模拟器 | 通过 | 通过 | 通过 |
| Android17 / API37官方镜像模拟器 | 通过 | 通过 | 通过 |

API37镜像与新版模拟器均来自Google官方仓库并核对仓库校验值；运行时getprop确认为SDK37/Android17。它比仅以API36推测API37更有依据，但仍**不是用户ROM、实体按键、真实LSPosed注入或实体DAC的完整验收**。测试通过system input keyevent实际分发音量键、真实VolumeProvider回调与可触摸SeekBar，并检查生产PCM管线的样本幅度；USB设备租约与端点为测试夹具。

API34后台限制来自系统对无关联远程路由的MediaSession音量键资格检查；本版保留这一失败记录，不启用全局抢键或擅自改系统流音量来掩盖它。API34前台仍可用，系统绝对volume controller调用也通过。其他ROM仍可能有额外限制。

后台控制的条件是Apple Music仍为系统选择的活动媒体会话。若另一个播放器、通话或真正的投屏会话接管系统媒体控制，音量键按系统优先级工作，不应期待模块抢夺它。

## 更新和使用

1. 覆盖安装模块APK，LSPosed作用域仍只勾选Apple Music；重启手机以确保新Hook加载。
2. 摘下耳机，低硬件音量，重新选择/授权DAC。升级会关闭旧USB配置。
3. 打开Apple Music播放立体声音乐，按音量键，看到“USB音量”条及数值变化；滑块可直接拖动，扬声器图标切换静音。
4. 再回桌面或熄屏测试音量键。此时由系统面板显示，通常无须打开AM Enhancer模块。
5. 若前台可以而后台不行，先检查是否由其他媒体会话接管；导出日志查USB_VOLUME_ROUTE、USB_MEDIA_VOLUME_ATTACHED、USB_USER_VOLUME及usb_volume字段。不要添加Android系统作用域或关闭SELinux。

已验证停止独占后恢复普通音量路由、Cast会话不被改写、未授权/过期连接不能调节USB、静音不冻结PCM时间轴、滑动与物理式按键不会触发双重系统衰减。

## 参考与证据

官方VolumeProvider API：https://developer.android.com/reference/android/media/VolumeProvider
官方MediaSession.setPlaybackToRemote：https://developer.android.com/reference/android/media/session/MediaSession
AOSP MediaSessionRecord.canHandleVolumeKey：https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/media/MediaSessionRecord.java

具体APK哈希、平台结果、官方镜像校验及运行日志见evidence与dist/RELEASE.json。截图是明确标注的测试Activity，不是用户Apple Music实机截图。
