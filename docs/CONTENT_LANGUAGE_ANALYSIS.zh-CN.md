# AM Enhancer · Apple Music 音乐内容语言专项分析与第一阶段实现

> 最新代码进展见 [第二阶段实现与验证记录](CONTENT_LANGUAGE_STAGE2.zh-CN.md)，此前交付见 [第一阶段记录](CONTENT_LANGUAGE_STAGE1.zh-CN.md)。本文件保留历史失败证据；R01–R18 真机验收仍未执行，不能把规范、静态审计或离线测试当作宿主功能已验收。


> **2026-10-28 实机反馈更正：本实验版本未实现预期语言切换。已在 6.5.2/6.5.3 字节码确认下层覆盖 l、上层漏匹配及歌词展示遗漏。此前接口/持久化检查不代表显示语言成功；见 [根因复查与重构方案](CONTENT_LANGUAGE_ROOT_CAUSE.zh-CN.md)。**
> 范围：只处理歌曲/歌手/专辑的**内容元数据语言**和歌词的**官方译文目标语言**。
> 不改变 Apple Music 按钮、菜单、资源字符串、Android 系统 `Locale`、账号地区、订阅权限、音频数据或歌词时间轴。

## 1. 为什么界面语言与音乐内容语言不是同一项

Apple 的[曲库本地化说明](https://developer.apple.com/documentation/applemusicapi/storefronts_and_localization)明确区分了**商店地区（storefront）**、商店支持的语言标签和每首作品/唱片由版权方提交的本地化元数据。一个地区可以有一个默认语言和多个支持语言。歌曲/专辑/艺人名称并不一定拥有某种语言的官方译名；请求了目标语言也不代表 Apple 有对应文本。

Apple Music API 为歌曲、艺人和专辑曲库请求提供 `l` 查询参数（如 `/v1/catalog/us/albums/{id}?l=es-MX`）。此参数不能替代 storefront，不能改变订阅地区的许可内容，也不能强制服务器生成缺失的语言版本。不同地区支持的标签来自 `supportedLanguageTags`，不应硬编码一个“全地区、全语言、全歌曲可用”的承诺。

歌词是**独立的内容数据系统**。原文是一首作品的歌词素材，不是 UI 的语言文件；官方译文/发音是可选附加素材。Android 5.0 开始逐步提供官方歌词翻译和发音；并非每首歌、每个语言组合都有译文。翻译文本和时间轴不能通过对 `Locale.getDefault()` 的全局替换来可靠获取。

## 2. 对真实 Android APK 的针对性检查（仅本地审阅，不纳入仓库）

已检查现有 Android APK 测试素材 `4.9.7 / 5.1.1 / 6.5.2 / 6.5.3` 的 DEX 类名，确认均包含：

- `com.apple.android.music.mediaapi.repository.cmd.MediaApiQueryCmd$Builder`
- `com.apple.android.music.player.viewmodel.PlayerLyricsViewModel`
- `com.apple.android.music.playback.util.LocaleUtil`

对 6.5.3 的定向方法/字段检查发现：

- `MediaApiQueryCmd.Builder` 拥有 `mediaEntity`、`url`、`urlQueryParams` 字段和 `build()` 方法，为曲库媒体实体的请求参数提供明确边界。
- `com.apple.android.music.mediaapi.models.Song` 内有曲名、歌手名、专辑名的模型映射。歌手名与专辑名也可能由歌曲响应直接内嵌，所以**同一个曲库内容偏好**比伪造三项互不影响的名称语言更诚实。
- `PlayerLyricsViewModel` 保存 `currentSystemLyricsLanguage`，其歌词加载流程会使用这一字符串请求候选歌词脚本/译文，后续由 Apple 原有 TTML/歌词显示逻辑处理。原版值由 `LocaleUtil.getSystemLyricsLanguage()` 推导自设备 `Locale`。
- 原有 `LyricsSettingsFragment` 负责歌词文字显示相关偏好，不提供任意自定义翻译语种的现成设置。

以上是**接口证据**而不是所有歌曲可被翻译的证明；各版本方法字段仍需在运行时逐一探测。只在确切类/方法/字段匹配的版本安装相应 Hook，不扫描不相关包，不在 Android 系统进程打 Hook。

## 3. 第一阶段已实现的两项独立语言选择

### 3.1 曲库内容语言（歌名/歌手名/专辑名）

Apple Music 原生设置 → AM Enhancer → **音乐内容语言** → **歌曲 / 歌手 / 专辑 · 官方元数据语言**。

默认：`跟随 Apple Music 官方`（完全不改请求）。用户选择其他语言后，仅在同时满足以下条件时尝试添加/替换 `l`：

- 请求对象属于确切的 `Song`、`Album`、`Artist` 三种 Apple 媒体实体；
- URL 是 `/v1/catalog/<两位地区>/songs|albums|artists` 及其单条实体路径；
- 使用 Apple 的 HTTPS 曲库域名或同等相对目录 URL；
- `urlQueryParams` 的真实反射 ABI 已验证、内容类型合格；
- 选择的是预定义的规范语言标签，不接受无效标签、URL 或控制字符。

用新 Map 替代原 Map，不原地修改 Apple 提供的查询参数。不会改认证请求、歌曲播放地址、歌词资源、商店地区、个人资料、媒体库权限或 UI 字符串。苹果客户端已有结果的缓存可能持续显示旧语言，且有些媒体列表并非通过上述单条实体查询获取；这部分保持原样，不应误报为“全部页面已翻译”。

**明确限制：** 当前没有从 Apple 服务器动态获得对应 storefront 的 `supportedLanguageTags`，因此**不保证任意地区都支持下拉框里的任意语言**。如果某个选择在服务器不受支持，可能返回默认语言，甚至出现该请求失败。为避免默认行为受影响，两个语言选项出厂均为“自动”，并提供一键恢复。

### 3.2 歌词官方译文偏好

原生设置同一窗口下的 **歌词 · 官方译文目标语言**，和曲库内容语言独立保存。

在已匹配的 Apple `PlayerLyricsViewModel` **构造、`loadLyrics`、官方 setter** 的局部边界，按用户偏好更新 `currentSystemLyricsLanguage`。原来的歌词获取、TTML 解析、按拍时间轴、选中高亮、分享与展示仍归 Apple 自身控制。**不修改** `Locale.getDefault()`，也不 hook 全局 `TextView` 或任意网络请求。

Apple 未提供该语言的译文时不能创造官方译文；App 的“显示翻译”功能仍需由用户启用。切换偏好后通常需要重新进入歌词页或切换曲目才能触发新的歌词请求。原始歌词始终保留原文，**目前未承诺将歌词原文改成其他原唱语言**：那需要官方提供另一份独立歌词素材，不能把翻译当作原文。

## 4. 设置持久化、作用范围与安全性

- 使用模块私有 `SharedPreferences`，`contentCatalogLanguage` / `contentLyricTranslationLanguage` / `contentLanguageRevision` 独立存储；不会写入 Apple 用户设置或修改其订阅账号。
- 修改语言不会增加 USB 主路由 `revision`，不会触发 USB DAC 重新连接、重启音乐进程或自动播放。
- 仅在 Apple Music 实际已安装的宿主进程和现有宿主 UID 允许的设置 IPC 内工作；新语言设置不会附加权限。
- 只记录语言标签、媒体实体类型及接口探测成败；不会记录歌曲名、歌手名、歌词全文、用户令牌或授权头。
- 保留出厂关闭、不匹配跳过及“恢复跟随官方”三重回退能力。

## 5. 下一阶段所需的验证与完善

**用户补充的强制范围：** 重建此前已经加入资料库、缓存或下载的内容语言数据，重启/断网后仍使用已取得的目标语言；保留音频下载与授权。见 [完整缓存重建规范](CONTENT_LANGUAGE_CACHE_REBUILD.zh-CN.md)。当前实验 APK 尚无该能力。

1. 在真实 Android 设备、真实 Apple Music 账号上对不同账号地区（至少 US/JP/CN/HK）和多种曲目比对官方曲库响应，验证 `l` 的实际支持范围与语言回退。不要将美国商店可用的语言误认为日本或中国商店也必然可用。
2. 对播放页/歌单/搜索/离线音乐分别做命中统计，找出使用其它 API 返回内嵌元数据的路径，并针对已验证接口逐项适配。不能对任意 `TextView.setText` 全局插入翻译。
3. 在音乐歌词页验证译文语言切换的实际网络响应和可用性，并查看既有歌词展示按钮是否自动显示；翻译不可用时给出“官方无对应译文”，不伪造译文或同步结果。
4. 若要让曲名、歌手、专辑三项各选不同语言，必须为同一曲目追加**分字段、按 ID 精确对应**的官方译名资源并安全合并，不能只简单地分别改三个请求，因为歌曲对象的内嵌艺术家/专辑字段会跟随歌曲请求语言。
5. 如未来提供机器翻译，必须让用户单独明确开启、标记为非官方、选择本地/远程引擎并说明隐私和版权；不能在后台静默上传完整歌词。

## 6. 交付边界

第一阶段是**可选择且有边界的官方语言请求实验功能**，不是所有版本/歌曲全语言可用保证。本次 Android 14 模拟器以真实 Apple Music 4.9.7、5.1.1、6.5.2、6.5.3 APK 的类加载器通过 **170 项接口检查**；另有 **14 项语言持久化/恢复**、**24 项 USB 退出保护**、**25 项纯 Java 内容语言边界检查**，原生 host CTest 2 项通过。尚未用真实 Apple Music 账号连接在线曲库或验证实际歌词译文切换，也未用物理 DAC 检查。结构探测、单元测试及 APK 签名不等于实机歌词翻译或 DAC 已验证。用户优先测试时建议选 `en-US` 或 `ja-JP`，对无对应语种的账号/曲目使用“跟随官方”恢复。
