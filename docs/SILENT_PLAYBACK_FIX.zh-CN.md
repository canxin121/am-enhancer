# AM Enhancer 0.3.3-rc5：无声、进度前进与歌词时钟停滞修复

## 实际发现并复现的错误

1. 旧 SinkEngine 将 `volume != 1.0` 转成 `focusMuted=true`。因此正常的 0.8、0.5、0.2 衰减都被当成暂停式静音。原生 fill 与 USB feedback gate 在 focusMuted 时不消费 PCM，完成音频帧保持零。基线复现显示480帧已入队但完成帧为0，源音频时钟不动。
2. `nativeFlushPlayerPcm` 明确停止USB传输并清空完成计数，但Java仍保留started=true。因此seek或flush后的新数据不一定重新启动原生流。
3. 旧看门狗将muted或队列快照为零视为无需检查，即使已经接受的PCM仍未完成，也可能长期掩盖停滞。

这些是可通过代码与测试确认的缺陷；没有用户手机和DAC现场日志，不能断言所有硬件无声原因均由它们造成。

## 新实现

- 正常输出音量被保留为线性增益。1.0采用精确字节旁路；0到1之间采用有界64位整数定点衰减，界面明确显示非位完美的主机衰减；0发送零样本，但仍消费帧并推进音频时钟。不会以强制1.0来忽略音量保护。
- 不再将音量映射到暂停/音频焦点门控。真正pause仍停止消费，resume再继续。
- 使用生产StreamState映射native生命周期：flush清除started和旧计数，同时保留用户的播放意图；第一批新数据触发重启，不要求Apple多发一次play。
- 时钟仅按实际完成帧映射媒体时间，不用已入队字节或系统墙钟伪造播放进度。
- 已接受而未完成的PCM持续5秒无进展时会进入已有首次故障锁，与音量或队列快照是否为空无关。
- 诊断报告host_gain、accepted_frames、completed_frames、completed_delta、queued_frames、native_running、focus_muted和输出载荷峰值；不会保存或上传歌曲PCM。
- 只读查询DAC可公开的硬件静音与音量状态，不自动解除静音、不提高DAC硬件音量。硬件显示静音时，先降低独立音量，再自行检查DAC静音开关。

## 测试方法与边界

本次不只验证错误是否被吞掉：新增独立测试JNI库，使用**与发布版相同的原生PCM实现**。经真实Apple Music 6.5.3接口、实际SinkEngine、FrameTimeline和StreamState，送入测试生成的16/24/32位样本，检查实际输出样本和由消费帧导出的媒体时钟。USB端点与调度是模拟的，没有DAC模拟输出测量。该测试库只存在于测试APK，不打进发布模块。

Android14和16分别测试60组组合：3种位深、4种采样率、5种增益（0、0.2、0.5、0.8、1）。每个平台31,861条样本/时钟/seek/暂停断言通过。新增原生整数衰减288,681项检查通过，并经ASan/UBSan运行；原始单位增益精度286,720字节比较保持通过。

真实四版本接口测试各98项通过；播放核心12,468断言、80项增益/时钟/flush断言、原生USB31项sanitizer和既有失败重试保护保持通过。详细数字和精确APK哈希见evidence/VERIFICATION.json。

**仍未验证**：用户手机上的真实LSPosed注入、实际USB等时端点、DAC发声、真实歌词界面同步或物理位完美。软件路径已经修复并覆盖测试，不能把模拟器结果表述为实机验收。

## 使用

覆盖安装模块后重启手机，以排除旧注入仍驻留。只勾选Apple Music作用域，降低DAC独立硬件音量，重新选择并授权DAC，再播放普通立体声无损曲目。保留关闭Atmos、Sound Check/音量平衡、Sing、人声削弱、交叉淡化/AutoMix和变速的测试条件。

不必把Apple音轨音量强行设为1.0以绕过旧错误；新版会正常遵守衰减。界面区分“等待数据”“PCM传输正在推进”“音量为零”和“DAC报告硬件静音”。“PCM传输正在推进”仍不是DAC模拟端已发声的独立证明。

若仍无声，复制模块设置→连接诊断中的host_gain、completed_frames、completed_delta、queued_frames、native_running、focus_muted和hardware_state；这些字段可以区分上游无PCM、原生未启动、端点停滞与硬件静音。不要只依据系统进度条反复切歌。
