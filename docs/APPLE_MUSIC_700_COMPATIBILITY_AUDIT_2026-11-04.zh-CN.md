# Apple Music 7.0.0 / 1614 兼容性审计

**状态：实机 APK 静态 ABI 审计完成，7.0.0 的全部功能适配和实机注入验证尚未完成。不得宣称“已全部兼容”。**

## 审计材料

- 目标设备：RMX3125（Android API 30），ADB 只读提取 Apple Music 7.0.0 / 1614 的 base、ARM64 split APK。
- Base APK SHA-256：0b063d70fc55b8a7a1f304ef8a1e8a60b59aa22cd18ab911034d8852a2278bbc
- ARM64 split SHA-256：53c88cbaf5cb58f116d4fe5417c99cd435f6d76fd5883e2bbcaf46f03a5ab150
- 对照版本：6.5.3 / 1599，base SHA-256 94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733
- 已对比 7.0 的 41,756 类与 6.5.3 的 37,519 类的字段及方法签名，结果位于忽略目录 build/device-live/apple700-abi-audit/compatibility-report-20261104.json。苹果 APK、DEX、反编译文件及歌词未加入 Git。
- 目标设备的 ADB Shell Root 命令返回 Permission denied，未检测到 LSPosed 注入进程，所以目前**不能完成实际 Hook、DAC 音频与显示 UI 的验收**。

## 功能差分

| 模块 | DEX 证据 | 状态 |
|---|---|---|
| 音频/USB DAC | 7.0 的 AudioSink 接口 21 个方法签名与旧版完全一致；SVAudioRendererV2.audioSink 类型相同。Renderer 构造器和 DefaultAudioSink 内部发生变化 | 可保留原有结构探测，但尚无 DAC 输出实测 |
| 原生歌词引擎 | songInfoFromTTML、SongInfoNative.hasTranslation / setTranslation 仍在 | 核心 Native ABI 存在，但未验证 7.0 UI 接受翻译轨 |
| 歌词菜单和翻译/注音 | 原 R2(ptr) 被 F2(ptr) 替代；真正的 7.0 菜单创建者是 a0.onClick(View)，旧 d0.onClick(View) 不再是菜单；指针 a1→f1、ViewModel h1→m1、PopupWindow g1→l1 | 新增独立 7.0 Hook 和 15 项合成验收断言；仍**未经过设备 LSPosed/native JNI/屏幕显示验收** |
| 歌词偏好 | com.apple.android.music.utils.AppSharedPreferences 不再存在 | 旧 Preference Hook 不兼容 |
| 元数据翻译和资料库补取 | 旧 u8/E API 改为候选 w9/Q，查询类型 H5/g 改为 N6/g，网络授权和库存查询调用结构已变 | 需要重审权限、账户、缓存、分页后才能启用 |
| Apple Music 设置入口 | 设置页迁移到 settings2/fragment/SettingsFragment 的 Compose PageContent | 原 PreferenceScreen 注入不兼容，必须重写 UI 适配 |
| 资料库行渲染 | library2/j.onModelBound(...) 被更改为新的 g(..., View, int) 签名 | 需重审列表项复用和数据绑定 |
| Apple 账户 | AccountStore 的 26 个公开方法签名一致，StoreProxy 获取方式已变 | 基础 ABI 可用，仍需账户实际生命周期验证 |

## 本阶段源码变更

- AppleMusic700Abi 是只读、精确 7.0.0/1614 宿主结构检查器；在 Application.attach 后输出分功能状态，不修改宿主偏好、网络、账户、USB 或 AudioTrack。
- 内容语言 Hook 发现独特的 7.0 Fragment 字段/方法组合时，提前跳过 6.5.x 不兼容的旧 Hook，防止留下无法卸载的半套 Xposed 监听；不影响独立、失败时保留原路径的音频接口探测。
- 6.5.x 歌词 Hook 在注册任何钩子之前预检所有必需 Fragment、Parser 和 LiveData 方法，避免在旧版之外的宿主上先拦截后失败。
- 新增 ContentLanguageLyrics700Hooks：只在精确 7.0.0/1614、通过字段及 native parser 前置 ABI 校验时独立安装。仅根据 Apple 自己观察到的已登录账户和当前 catalog song 启动外部歌词查询，使用匿名第三方候选但不将 Apple 认证信息发送给平台。原生 TTML 附加轨道与 Apple 原文通过歌词行比对，并在 JNI 解析后**再次读取实际 native 歌词的完整时间轴与原文对比**；无法确认则恢复原文。缓存按哈希 Apple 账户独立保存，退出账户、切歌、原生指针变更后旧选择失效。
- 7.0 歌词原生菜单独立连接 a0.onClick(View)、F2(ptr)、f1/m1/l1 和绑定对象；已缓存的中文轨仅在当前 native 指针确实返回 hasTranslation("zh-Hans") 时，可临时参与翻译可用状态与原生菜单语言选择。对于 7.0 在设备系统语言与原文相同而压制翻译的特殊分支，只有原生 hasTranslation/setTranslation 真实成功时才恢复当前翻译可用 LiveData。保留 Apple 原生按钮和时间轴。
- 外部来源选择组件支持 6.5.x 和 7.0 的不同 owner-refresh 回调，不会因为新版菜单误调用旧版 VM。新增合成 7.0 JVM 测试在隔离的 JNI/Xposed/账号/Fragment 假宿主中验证：自动查询、原文 TTML 注入、F2 和 a0 菜单翻译启用、同语言压制纠正以及账户撤销后不继续应用旧译文。所有断言均**不是**真实设备验收。
- tools/audit_apple_music_700.py 读取本地 DEX ABI 清单，并对指定 base APK 的 SHA-256 进行固定版本校验；静态审计结果不作为操作性兼容证明。

## 尚需完成的 7.0 适配与设备门禁

1. 先在 RMX3125 上授权 Root/LSPosed 并确认注入 BuildStamp 与 APK 匹配；不能以 ADB 安装成功取代运行验证。
2. 已建立独立歌词原生菜单与 F2/Pointer/ViewModel 绑定源码和合成回归；**仍必须**在真实 LSPosed 设备上对 One Last Kiss 验证选择、翻译按钮、Native TTML 和逐字时间轴，确认所有回退正常后才可启用为正式支持。
3. 重审 7.0 MediaApi 的已授权服务实例和原生库存查询，覆盖曲库、推荐、专辑/艺术家、缓存与账号切换。避免对未知授权上下文猜测访问。
4. 实际测试 USB 播放、各种采样率/位深、暂停/拔插/切歌、后台播放/焦点、音量/音质 UI、自动 USB、内容语言来源和更新器，任何不兼容时必须回退 Apple 原始行为。

**本文件不是全功能已适配声明。**
