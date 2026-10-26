# Apple Music 6.5.3 连续失败/跳歌修复 — 0.3.2-rc4

## 已确认的事实

取得并校验了实际的 com.apple.android.music 6.5.3 / 1599 基础 APK，60,495,930 字节，SHA-256 `94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733`。签名完整性验证通过；检查原包用于适配，不意味着模块重新启用了证书白名单。

实际 DEX 定义显示：21 个 AudioSink 方法、renderer关键字段与此前基线一致；Android运行时检查验证了音频常量、具体桥接、player字段和暂停方法。6.5.3已加入版本注册，无需因该版本打开未知版本试验开关。

旧模块将设备打开/权限/格式等输出错误包装成ConfigurationException或WriteException反复抛给Apple播放器；reset后又可重新尝试。该错误处理会让外设问题进入曲目错误处理通道，是可以修复的连续失败路径。**没有用户真机日志，本次不能断定首次失败究竟是USB权限、DAC时钟、音频设置还是其他设备问题。**

## 修复行为

首次模块输出故障建立进程级失败锁，记录第一次原因，不被后续切歌、seek、flush或renderer reset清掉。失败后不继续消费PCM、不虚报成功、不报告EOS、不再次取得失败设备，也不反复向播放器抛曲目异常。对Apple真正使用的ExoPlayerImpl及SimpleExoPlayer分别登记其拥有的Looper，在该线程请求暂停，并向同进程媒体会话请求暂停；失败锁有效时拦截自动重新启播。

排查中确认ExoSimplePlayer是另一个包装类，不是音乐player的继承关系；音乐路径必须覆盖ExoPlayerImpl。对其包私有实现的反射方法显式设置可访问性，并测试主线程和非主线程播放器的暂停。

首个错误在USB服务中同步落盘后才返回，避免进程退出立即丢失。设置页显示“输出故障 · 已请求暂停”“已阻止重试”，保留阶段、底层错误和有限调用栈。诊断不记录歌曲PCM、账号或授权密钥；消息中URL和邮箱被清洗。

阶段示例：native_load、usb_permission_lease、dac_open、dac_format_clock、pcm_buffer_config、pcm_prepare、usb_transport，以及configure/handleBuffer等输出接口步骤。原有独立硬件音量、正常USB授权、调用UID和实际音频接口检查保持。固定Apple签名限制没有恢复。

## 验证边界

在Android14和16中使用真实6.5.3类型，注入设备打开、源设置、未授权broker和重启恢复四类故障；每类200次重试，含renderer重建、flush、reset、结束调用，验证没有再抛曲目异常、没有消费输入、没有伪造EOS、没有重复打开失败输出；主线程与非主线程暂停及媒体会话回调均测试。错误界面和清除/重连流程另有UI场景。

这仍不是在用户手机上完成LSPosed注入、播放订阅音乐、真实DAC传输或位完美测量。接口检查和失败保护通过，不应宣传成所有DAC必定能出声。若底层条件不满足，本版会暂停并显示首次失败，而不是用重采样或扬声器回退掩盖错误。

## 安装与恢复

覆盖安装新模块，确认LSPosed只勾选Apple Music；结束并重新打开Apple Music以卸载旧注入代码，框架仍缓存旧模块时重启手机。新版本升级会关闭旧输出配置。先降低DAC独立硬件音量，再重新选择设备、授权和打开Apple Music。

关闭Sound Check/音量平衡、Atmos、Sing、人声削弱、交叉淡化和变速，使用立体声无损曲目。若出现暂停提示，到模块设置→连接诊断→复制诊断信息，提供fault_stage和首次错误段；不需要反复跳歌。恢复原版播放则先停止USB并释放设备，再结束并重开Apple Music。
