# Apple Music 音质方案：原采样率 PCM，而不是伪装 DSD

研究核对日期：2026-10-27。下文区分官方规格、工程推导和本模块实际实现。

## 1. Apple Music 是否有 DSD

Apple的MusicKit文档明确把Lossless描述为ALAC最高24-bit/48kHz、Hi-Res Lossless描述为ALAC最高24-bit/192kHz；官方Music页面也区分48kHz以内无损与最高192kHz高解析度无损。[2][7] Apple开放的ALAC实现是对原始整数音频的无损编解码，而不是一种只有发送压缩包到DAC才“无损”的格式。[3]

截至本次核对，没有从Apple公开支持说明或实际6.5.3输出接口发现可选的原生DSD曲库路径。**这不是证明任何Apple内部代码从未包含DSD，而是说明本产品不能合理承诺获取Apple Music原生DSD。** 实际接管点得到16/24/32位整数PCM，ALAC无损解码后发送PCM本身不是降质。

## 2. DoP和PCM转DSD不是同一回事

DoP标准将已有DSD位流封装到PCM形式的传输帧中，标记位用于让DAC识别DSD负载；它不是从PCM恢复原生DSD的算法。[4] 将Apple Music的解码PCM送入sigma-delta调制器，是另一次信号转换，不会增加原始录音中不存在的信息。

某些专业播放器确实提供PCM到DSD转换，但这只是支持的处理路径，不是“所有DAC都更好听”的证明。滤波、噪声整形、CPU负载、DAC内部处理及模拟端表现都会影响结果。Roon文档也说明DSD处理与数字音量、音量平衡常牵涉PCM转换，并允许DSP后重新输出DSD。[5][6] 因此不能把DoP传输、原生DSD、PCM转DSD和无损音源混为一谈。

本模块不添加没有源支持/没有硬件测量依据的DSD开关，不显示虚假的DSD512、MQA或“母带升级”。若未来单独支持合法本地DSF/DFF，应建立独立文件解码与真实DSD端点能力验证，而非假称来自Apple Music。

## 3. 本次真正实现的改进

**保持原采样率。** 44.1kHz仍按44.1kHz协商，96kHz仍按96kHz；拒绝为了出声而静默重采样。输出必须支持源通道数和不低于源精度。

**数字音量采用更宽整数输出。** 原先16位源优先打开16位DAC格式；衰减后再量化到16位会丢掉部分分数精度。新策略在相同采样率下优先尝试32位有效整数格式，再尝试24位（4字节或3字节容器），最后回退到源本身。DAC必须真实声明并成功协商支持。32位容器只有24位有效位时不能误记成32位源。

这是减少音量处理舍入的工程措施，不是增加源的信息量，也不承诺可听差异。单位增益的可逆移位/补零仍保留原始整数样本；用现有原生样本测试覆盖边界值、小幅度值、16/24/32位及容器转换。

**不牺牲可用音量。** Apple/Sound Check增益与USB用户增益相乘；音量零输出静音但继续消费样本，真正pause才停止。不能为了“位完美”忽略音量保护或突然解除硬件静音。增益小于1时明确标示处理，不声称位完美。

**显示真实状态。** Apple设置中分别展示解码PCM采样率/位深和DAC协商采样率/有效位/槽宽，日志保存完成帧及增益。时钟只跟随实际完成帧；这些计数仍不是DAC模拟输出的独立测量。

## 4. 合理的最佳路径

用户在Apple原生“音频质量”选择高解析度无损；具体歌曲是否有该规格取决于目录。已下载的有损副本不能靠切换输出模式变为无损，Apple说明需要删除对应副本并重新下载；模块不擅自清除用户下载。[1]

对于普通立体声音乐，当前最可靠方案是：

`Apple官方无损解码 → 原采样率整数PCM → 必要且可见的音量处理 → 正常授权的USB独占 → DAC`

保留Sound Check是便利选择，不等同样本原样；追求样本保持时需由用户明确关闭归一化、EQ/空间处理并保证安全的独立硬件音量。Hi-Res标记、DAC屏幕或代码测试都不能单独证明物理位完美，更不能证明主观“最佳”。终验仍需针对用户DAC做数字回环/样本比较、切率、断连、长播和噪声/失真检查。

## 来源（主要来源）

[1] Apple Support, About lossless audio in Apple Music: https://support.apple.com/en-mide/118295 （当前Android设置与已下载内容需重新下载的说明；新版页面内容可能调整）
[2] Apple MusicKit, AudioVariant.lossless / highResolutionLossless: https://developer.apple.com/documentation/musickit/audiovariant/lossless ; https://developer.apple.com/documentation/musickit/audiovariant/highresolutionlossless
[3] Apple Lossless reference implementation: https://github.com/macosforge/alac （历史参考实现，不作为新依赖或维护状态推荐）
[4] DoP Open Standard v1.1: https://dsd-guide.com/dop-open-standard
[5] Roon official support, Conversion to PCM: https://help.roonlabs.com/portal/en/kb/articles/conversion-to-pcm
[6] Roon official support, DSD to PCM Settings: https://help.roonlabs.com/portal/en/kb/articles/dsd-to-pcm-settings

[7] Apple Music official page: https://www.apple.com/apple-music/ （Lossless与Hi-Res Lossless采样率范围）

以上外部事实与模块工程选择分别记录；没有从引用推导所有DAC都一定更好听。
