> **Project:** AM Enhancer · Android package: `cn.cxits.amenhancer` · Version pinned to `0.1.0 / 4008`.
>
> 在 Apple Music 原生设置中选择「检查更新」。发现已签名的新构建后，可以从 GitHub 下载 APK，再由 Android 确认安装。结果页也提供 GitHub Releases 链接。[项目身份与更新机制](docs/AM_ENHANCER_IDENTITY_AND_UPDATES.md)
>
<p align="center"><img src="docs/assets/am-enhancer-icon.png" alt="AM Enhancer selected music icon" width="132"></p>

# AM Enhancer · 0.1.0

**Private LSPosed module for Apple Music Android.** [音乐内容语言实验（实机反馈无效，见根因复查）](docs/CONTENT_LANGUAGE_ROOT_CAUSE.zh-CN.md)。 [Apple Music 跨版本自动兼容策略](docs/APPLE_VERSION_COMPATIBILITY.md)。 界面全部在 Apple Music 自己的设置中；模块没有单独的启动器或设置页。

## 版本策略

用户明确要求版本回到并固定在 **0.1.0**。`VERSION`、`release-policy.json`、Android manifest与构建检查共同锁定。为允许覆盖已有模块而不降级安装，内部`versionCode`保持4008并同时冻结。未得到用户明确要求，不调整任一版本号；后续修订使用Git commit和APK SHA-256识别。见[AGENTS.md](AGENTS.md)。

## 同版本服务连接修复

当前0.1.0修订修复`Unknown authority cn.cxits.amenhancer.config`。真实Apple不声明模块查询权限；首次进入USB HiFi时点“USB独占播放”完成受限服务连接，返回后正常选择DAC。连接权持久保存，USB设备授权仍独立进行。没有重建单独设置页。详见[修复与复现](docs/PROVIDER_VISIBILITY_FIX.md)。

## DAC即时切换与后台播放修复

当前同版本修订无需为了日常连接DAC而重启Apple Music：授权后在已有播放器的线程内切换，暂停状态不会自动播放；停止独占后原版输出保持暂停，手动播放恢复。首次安装更新后的Hook仍需一次性重新加载宿主/重启手机。

后台输出补齐Apple原生mediaPlayback前台服务生命周期，保留有界缓冲宽限，同时尊重用户暂停和真正音频焦点丢失。详见[实现、日志依据和测试边界](docs/LIVE_ROUTE_AND_BACKGROUND.md)。

## 当前修订：核对实际加载代码

0.1.0不再只靠版本标签判断修复是否生效：执行DEX构建指纹与已安装APK核对，旧注入明确提示；诊断显示短构建指纹。配置变化即时通知现有播放器，USB播放服务在可见播放操作时提前建立。详见[实际注入核对与测试](docs/RUNTIME_IDENTITY_FIX.md)。

## 通用外部音频登记

USB独占播放现在按真实生命周期登记到Android AudioService的external-player活动列表，暂停/停止/卡流时撤销。无需识别或修改具体冻结模块；不使用静音AudioTrack或全局保活。音频仍直接输出USB。API34/37真实系统记录、原生PCM和退出清理已检查；强制忽略播放状态的root冻结不属于应用可保证阻止的范围。见[说明与验证边界](docs/EXTERNAL_PLAYBACK_ACTIVITY.md)。

## 关闭USB独占恢复系统输出

当前修订修复退出后原版sink被held阻断、无法预填缓冲导致的无声等待。Apple设置点击一次“关闭USB独占”即释放设备并恢复本地媒体音量；暂停一次避免外放，点原播放键即可走系统当前输出，无需重开Apple Music。详见[复现与修复](docs/USB_DISABLE_RECOVERY.md)。

## Android 系统 USB 默认应用（当前实现）

**不再在模块内提供“连接 DAC 时打开 Apple Music”的假开关。** 当 USB 独占需要申请控制 DAC 权限时，若Android认定本模块可处理该USB设备，系统授权弹窗可显示「连接此USB设备时始终打开AM Enhancer」勾选项。是否自动打开由Android自身保存的默认USB应用决定，模块不冒充或修改其状态。Android在接入时确实选择模块且授权USB后，模块安全核对DAC并打开 Apple Music，**不自动播放音乐**；独占开关始终独立记住用户想要自动接管的状态，拔出不会关闭。详见[Android 系统 USB 默认处理](docs/ANDROID_SYSTEM_USB_DEFAULT.md)。

## 实时输出与原生音质页面

音频信息右上角“设置”直接走 Apple Music 原生设置导航，不再打开另一个USB小窗。输出规格的位深可以单选，保存后当前独占播放会话会按新参数重新建立DAC物理输出，队列及播放状态保留；具体硬件切换可能产生短暂间隔。没有USB独占时音质标签恢复原版 Apple Music 自带弹窗。见[实现与验证](docs/LIVE_OUTPUT_AND_NATIVE_QUALITY.md)。

## 自动USB与稳定切歌

开关改为独立的自动接管偏好：连接DAC自动切换，拔出暂停并恢复原输出，偏好不会随断开清除。下一轨预读不再抢占第二个DAC句柄。音频信息增加“设置”，音量HUD改为紧凑矢量图标单行。输出规格可选择采样率/位深/缓冲，默认仍原采样率；手动目标以硬件实际支持为准。详见[实现与验证边界](docs/AUTOMATIC_USB_AND_OUTPUT.md)。

## 当前音频信息窗口

点击播放页音质标签或设置中的音频信息，显示随内容收缩的居中小窗口：设备状态、音源PCM格式、DAC输出格式。已移除处理区、音量百分比和底部按钮栏。开关、日志与音量控制仍保留原来的入口和行为。详见[紧凑音频信息](docs/COMPACT_AUDIO_INFO.md)。

## 上一版界面说明

点击播放页原有音质标签，查看简洁的“音源 → 处理 → 输出”面板。Apple设置中的USB独占改为与音量平衡相同的原生开关；音频信息使用同一面板。日志可筛选、搜索、展开详情和直接导出。播放/USB退出/后台逻辑未修改。详见[UI改版](docs/NATIVE_UI_REDESIGN.md)。

## 控制入口

Apple Music → 设置 → **USB HiFi**，使用宿主自己的PreferenceCategory、Preference、主题、布局和字体资源，不打包Apple UI实现。四项入口：USB独占开关、输出设备、音频信息、日志。

首次服务可见性由一个仅接受系统确认Apple调用身份的显式握手Activity完成；它无启动器、不展示设置。USB授权与文件保存仍由非导出的一次性系统交接Activity完成；它没有设置页，不在启动器出现。日志仍支持ZIP、首个错误、详细记录15分钟和清理。固件/ROM正常USB权限弹窗保留。

## 安装与使用

从本私有仓库Release下载模块APK后覆盖安装，LSPosed作用域仅选`com.apple.android.music`，重启手机以清掉旧注入类。新的设置架构首次迁移会关闭旧USB会话，需要在Apple设置内重新选择设备并确认安全音量。

先摘下耳机、调低已有硬件音量，再授权DAC。开始播放后在Apple Music内按音量键；后台/熄屏路由仍使用Apple已有的MediaSession。无需打开模块App。

版本6.5.3/1599的真实设置类、资源和生命周期已做API37测试。旧版音频接口检查覆盖4.9.7、5.1.1、6.5.2；它们的新设置入口没有同等的完整UI验证，结构不匹配时只放弃设置注入并记录原因，不能声称所有版本通用。

## 音质策略

Apple公开无损流为ALAC，解码输出PCM；未发现Apple Music原生DSD选项。保持源采样率、不降位深、不强制升频、不加入PCM转DSD。支持的DAC优先选择更宽整数输出（32/24位），给数字音量保留更多舍入精度；缺少该格式则回退到不低于源精度的原生格式，不改采样率。

Sound Check保留，实际增益是Apple增益乘USB用户增益。数字衰减不标为位完美。设备格式与源PCM格式分开记录；DAC显示更大位数不代表音源信息增加。详见[音质分析](docs/AUDIO_QUALITY.md)。

## 验证边界

真实6.5.3偏好控件及资源在测试宿主中渲染；验证了实际SettingsFragment字段发现、设置回调、跨UID操作和实际系统ZIP保存。还完成API37的四版本音频接口、Sound Check/整数PCM、日志持久化、无启动器下后台/熄屏音量键回归。见[测试记录](docs/VERIFICATION.md)。

这些不等于在用户手机上做了真实LSPosed注入、USB DAC声音或物理位完美验收。API34后台音量路由仍有此前记录的框架限制；不通过系统全局Hook抢夺音量键。

## 构建

参见 [BUILD.md](docs/BUILD.md)。AM Enhancer 自有代码采用 [MIT 许可](LICENSE)。第三方依赖的许可和来源见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。仓库不含Apple APK/反编译实现、签名私钥、账号令牌、工具链/模拟器磁盘或字体文件。
