# Apple Music 内容语言不生效：根因复查与重构方案

> 最新代码进展见 [第二阶段实现与验证记录](CONTENT_LANGUAGE_STAGE2.zh-CN.md)，此前交付见 [第一阶段记录](CONTENT_LANGUAGE_STAGE1.zh-CN.md)。本文件保留历史失败证据；R01–R18 真机验收仍未执行，不能把规范、静态审计或离线测试当作宿主功能已验收。

日期：2026-10-28。对象：AM Enhancer `d442eb1` 的语言实验功能。

**结论：用户反馈有效。上一版只有语言偏好、上层参数和字段存在性验证，没有证明最终 HTTP 请求、服务端结果和实际页面使用了所选语言。进一步检查发现多个足以导致不生效的确定性代码问题。不能继续把该 APK 当作已实现任意内容语言切换。**

本报告只涉及曲名、歌手名、专辑名、原歌词、译文和注音；不把更改 Android/Apple Music 界面语言作为解决方案。所有 Android 模拟器保持关闭；未访问账号、验证码、Cookie 值或 Token 值。没有执行跨区播放、订阅变更、媒体库写操作或清除用户数据。

## 1. 证据层级与检查对象

### 1.1 输入版本

| APK | 版本 | SHA-256 |
|---|---|---|
| `apks/apple-music-xiaomi.apk` | 6.5.2 | `a05a36a5678015fd49d8c73aed2087e7a2f8f3232376733a2cf2f82623895736` |
| `apks/apple-versions/apple-music-6.5.3.apk` | 6.5.3 | `94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733` |

分别检查完整 DEX，并独立反汇编 `classes2.dex` 的关键方法。6.5.3 的音频原生库是否完整不是本次 Java 请求逻辑审计的前提。**本次没有对 4.9.7/5.1.1 做同等深度的请求审计**；上一版的类接口检查不能替代这一点。

JADX 使用 `--show-bad-code` 后，部分大型 Kotlin 协程依然有反编译错误；这些方法不按伪 Java 的每一个分支顺序下结论。关键语言覆盖逻辑以真实 DEX 指令复核。反编译实现及原始指令只留在被 Git 忽略的 `build/language-deep-review/`，不提交 Apple 实现。

### 1.2 证据分类

- **已确认**：DEX 中的无条件语言覆盖、已有模块的漏匹配条件、请求 URL/查询参数的下层组装、账号/媒体库上下文、缓存键、歌词选择和显示检查。
- **静态反例**：用当前模块的 `ContentLanguagePolicy` 运行实际可出现的输入形态，确认其会跳过；另外对已反汇编的下层覆盖步骤做独立行为模型。模型不是 Apple DEX 的实际执行。
- **尚未确认**：用户手机每个页面实际走哪条路径、对应账号每个目标语言返回什么、服务器是否拒绝某种跨 storefront 的认证组合、LSPosed 在用户设备上的具体 Hook 命中率。

## 2. 最直接的错误：下层重新覆盖语言参数

### 2.1 两个版本均有同一行为

| 版本 | APK 原始类名/方法 | 方法类型 |
|---|---|---|
| 6.5.2 | `s8.F.c0` | `Map → LinkedHashMap`，public static |
| 6.5.3 | `u8.E.c0` | 同上 |

两版方法的关键指令顺序相同：复制原 Map；读取 `Locale.getDefault()`；调用 `toLanguageTag()`；当结果非空时，对键 `l` 调用 `Map.put`；返回新 Map。

这里不是“原请求没有 l 时补默认值”，也没有 `containsKey("l")` 保留既有选择。因此，即使上层已经写入所选 `l`，下层仍可覆盖掉它。比如上层偏好 `zh-Hans`，进程默认语言 `en-US`，经过这一层后会变成 `en-US`。**这一点由 DEX 指令确认，不是仅根据方法名称猜测。**

在 6.5.3 中，40 个独立协程/调用类引用该转换；语义包括 `getEntity`、`getEntities`、`getResourceTypedEntities`、`getSearchResults`、`getMultiplex`、推荐、榜单和自定义路径等。此计数是静态调用点数量，不能换算成实际用户请求占比。

证据定位：

- 6.5.2 JADX：`apple652/sources/p343s8/F.java:749–756`；原始描述符 `Ls8/F;`。
- 6.5.3 JADX：`apple653/sources/p384u8/E.java:748–755`；原始描述符 `Lu8/E;`。
- 独立反汇编：`652-s8F-c0-bytecode.txt`、`653-u8E-c0-bytecode.txt`。
- 可重复审计工具：`tools/audit_content_language_apk.py`。

### 2.2 名称容易误导的另一个方法

两版 `ConfigurationStore.storeFrontLanguageOrDefault()` 的实际实现也是直接返回 `Locale.getDefault().toLanguageTag()`。不能因为名字包含 `storeFront`，就假设它是账号地区到显示语言的最终控制点；也不能假设替换它可以覆盖所有请求。

因此，“感觉完全跟着订阅地区”与“客户端在某些请求发送系统语言”并不矛盾：客户端提交的语言可能不在该 storefront 的支持范围，服务器仍可能用商店默认内容；本地媒体库/缓存也可能继续展示既有名称。**具体回退仍须看真实响应，不能只凭界面推断是哪一种。**

## 3. 第二个错误：上层 Hook 的匹配条件漏掉大量真实输入

`d442eb1` 只在 `MediaApiQueryCmd.Builder.build()` 之前修改 Map，并同时要求：

1. `mediaEntity` 非空且其确切类型为 `Song / Album / Artist`；
2. 实体 href 或 builder url 满足很窄的 `/v1/catalog/{sf}/songs|albums|artists[/id]` 路径。

真实实现中：

- `Song(String id)`、`Album(String id)`、`Artist(String id)` 只设置 ID 与类型，不保证有 href 或公共 URL。
- `forEntity()` 把实体的**分享 URL**放入 builder.url；分享 URL 并不等于曲库 API 地址。
- `withPath()` 明确把 builder.url 设为 null；自定义路径请求未必有媒体实体。
- 搜索、专辑曲目关系、歌单内嵌歌曲、批量请求、推荐页面并不都匹配三种单体路径。
- `MediaApiRepositoryImpl.queryFromCatalog()` 后续按 type、id、path 分派给网络层，这时才产生真正 API 请求，所以上层没有地区 URL 是正常情况。

当前模块的离线反例已经确认：ID-only Song、无实体的自定义路径、搜索、专辑 tracks、歌单、个人媒体库会被现有选择器跳过。它们不是“用户没有保存设置”，而是代码根本没有进入修改分支。

## 4. 地区在哪里：不只 URL 参数这一处

### 4.1 Java 曲库：账号配置 → ISO storefront → 最终 URL

6.5.3 `MediaApiImpl` 的 storefront 解析逻辑读取 Bag 的 `currentStorefrontCountryCodeISO2A`；存在相应后备请求 `/v1/me/storefront`，解析结果后缓存 storefront。最终目录客户端才拼接 `/v1/catalog/{storefront}/...`。

例如原生歌词网络客户端实际拼接的路径是 `/v1/catalog/{storefront}/songs/{id}/syllable-lyrics`。看到 `getEntity(type,id,params)` 等上层方法没有 country，不代表请求最终没有地区。

`/v1/me/...` 的含义则是当前用户资源；Apple 官方 API 也明确 `/v1/me/storefront` 返回当前用户商店，需要 Music User Token。随意追加 `country=cn` 不能被当成服务端支持的地区切换协议。

### 4.2 原生媒体库：单独的账号/地区上下文

两版 `com.apple.android.medialibrary.library.a` 构造 `RequestContextKotlin` 时设置 preferred account DSID、设备上下文与 storefront identifier；`setStoreFrontIdentifier` 是原生绑定。这里的 storefront 来源于活动账号，必要时回退到设备存储/Bag。

它不是每次都经过我们拦截的 `MediaApiQueryCmd.Builder`。改变一个 Java 查询 Map，不会自动改原生云媒体库同步的数据或已经建立的请求上下文。

### 4.3 网络身份不能假设只靠 path

曲库请求还带认证头/用户上下文，且客户端 CookieJar 读取账号关联的 CookieStore。报告只检查代码结构，**没有读取任何真实凭证**。服务器是否允许某个内部 API 在账号身份与路径地区不一致时返回其它地区数据，本次没有在线实测，不能把“改 path 一定有用”或“永远不能跨区”任何一方当成已经证明。

**结论：要把“播放/授权地区”与“只读展示元数据来源”拆开。不要为了显示中文或日文名称，全局伪装账号 storefront、Cookie、DSID 或原生媒体库上下文。**

## 5. 即使请求参数正确，页面也可能继续读旧数据

已看到三种不同缓存/模型：

- `MediaApiRepositoryImpl` 会先取本地 cache；其查询使用 `urlQueryParams.hashCode()` 加 path 或 id/type。只在最终网络层改 `l`，却不处理上游语言命名空间，会出现缓存命中后根本不发请求，或不同语言混用缓存的风险。
- `LibraryMediaItem.getTitle()/getArtistName()` 从 `playbackItem` 取值；`StoreMediaItem` 从内存字段取值。这些不是每次显示就访问曲库服务器。
- 歌词有 `offlineLyricsFilePath()` 路径；已有离线 TTML 不会凭新的目标语言自动多出译文。

额外发现：底层 URL 组装器将 query Map 的项追加到 URL builder；既有 URL 已带 `l` 时，仅再添加 Map 项有形成重复参数的风险，必须在最终 URL 边界确认，不得凭一个中间 Map 认定最终参数唯一。

这也是为什么“退出页面再打开”并非可靠修复。更不应该通过清空 Apple Music 所有数据强迫刷新，那会破坏登录态、下载内容或用户设置。

## 6. 歌词不能复用曲库名称的语言协议

### 6.1 真实网络参数并非只有 l

两个版本的 `getSyllableLyrics` 网络协程均构造：

- `l[lyrics]`：来自歌词目标语言数组；
- `extend=ttmlLocalizations`：在相应脚本数组非空时请求额外素材；
- `l[script]`：来自脚本/注音相关数组。

这是当前私有 Android 客户端观察到的协议，不是对所有未来版本公开稳定接口的承诺。

`loadLyrics()` 中第一组来自 `currentSystemLyricsLanguage`，第二组仍由 `Locale.getDefault().getLanguage()` 与 `LocaleUtil.getSystemLyricsScripts()` 组合。上一版只改一个字段，未同步处理全部语种/脚本选择；也不能把注音与翻译目标当成完全相同的需求。

### 6.2 译文是否存在与是否选中，是额外两步

`SongInfoNative` 暴露 `getTranslationLanguages()`、`hasTranslation()`、`setTranslation()`，同时另有 script、pronunciation 的可用语言与选择 API。必须依据**当前 TTML 真正提供的列表**做匹配，并检查 `setTranslation` 的实际返回值；不能把这些可用性方法强行改成 true。

更关键的是，两个版本的歌词页面在更新译文时仍有“系统语言等于歌词原语言就不启用翻译”的分支。即使你把自定义目标语言写进 ViewModel，只要这一分支成立，仍可能不调用实际译文选择。不能用全局修改 `Locale.getDefault()` 规避，因为那正会影响用户明确不想更改的界面/资源语言。

当前存在 `translationSelectedLiveResult`，也就是说“素材存在”和“用户开启显示翻译”不是一个状态。原文、译文、注音、可用语言、当前选中项和展示开关要分开处理。

### 6.3 语言代码不能盲猜

曲库 `supportedLanguageTags`、歌词 translation 列表和 pronunciation/script 列表必须各自协商。`zh-Hans` 等 BCP 47 标记不能不经验证就当成所有端点通用的唯一拼法；但也不能反过来宣称它必然错误。本次额外核查宿主 ICU 73/74 的名称及缩写，得到 Hans/Hant，**没有支持“长脚本名一定导致失败”这一假设**。

## 7. 为什么前一轮的测试没发现这些问题

此前 170 项主要检查类、字段、方法存在与音频接口兼容；14 项检查模块偏好保存、恢复与 USB 状态隔离。它们没有验证以下闭环：

`LSPosed 真正安装 Hook → 当前页面命中 → 下层未覆盖 → 最终请求参数 → 服务端响应 → 缓存选择 → 当前显示字段`。

一个没有 LSPosed 的模拟器能够运行反射测试，却不能证明真实 Hook 回调执行。本次没有重新启动它们，也不把离线研究检查称为实机验收。

## 8. 更合理的改造架构

> **新增强制要求：已有资料库、旧缓存、已下载歌曲均须支持主动重建、持久化与离线显示；不能只影响未来网络请求。** 完整库存、任务恢复、下载保护及 18 项待执行真机验收见 [音乐内容语言缓存重建规范](CONTENT_LANGUAGE_CACHE_REBUILD.zh-CN.md)。此规范尚未代表当前 APK 已实现。

### 8.1 对当前商店支持的语言：在最终内容请求边界应用

保留上层语言命名空间用于缓存，但把最终参数确认放在更靠近实际请求构造的位置。6.5.3 存在经核查的 HTTP 组装器 `w8.k`；6.5.2 对应 `u8.k`，具体签名和字段必须按版本/结构验证，而非跨版本照抄混淆名。

按最终 host、path、method 和资源类型限定只读音乐元数据请求，修改/替换唯一的语言查询参数；不修改认证、播放、账号、购买、上传、媒体库写接口。单纯全局 Hook `c0` 虽然可以绕过覆盖，却会波及社交/推荐等其它调用，不应无条件启用。

先通过官方 storefront 能力查询取得 `supportedLanguageTags` 和默认语言，再选择最合适的标签；同商店不支持的语种明确显示“该商店未提供”，不能只显示“已生效”。

### 8.2 需要不受订阅地区名称影响：独立的展示元数据层

当当前地区没有所需官方名称时，建议用受支持、合法授权的**只读曲库查询**查找可用展示元数据，而非修改账号的播放地区。数据路径应是：

1. 保留当前播放资源及账号/授权；取得稳定 catalog ID、关系 ID、必要时 ISRC/UPC。
2. 在允许查询的目标元数据 storefront 找到对应发行版本；优先精确 ID/官方 equivalents，必要时 ISRC/UPC 加版本、艺人、时长、显式/纯净等约束。
3. 仅合并显示字段，例如歌曲名、艺人名、专辑名；不替换 playback ID、媒体 URL、DRM、下载源、播放队列身份或媒体库主键。
4. 用 `资源类型 + 原catalogID + 元数据storefront + 语言 + 版本匹配信息` 独立缓存；有界异步请求、负缓存、去重、可取消；不在 UI 或音频线程同步查网。
5. 在已验证的展示模型/绑定处刷新名称，并按真实活动视图生命周期更新；没有匹配或不可用时保留原名称。

官方 API 支持跨 storefront equivalents；**同一首录音在不同地区可能有不同 catalog ID，ISRC 也可能返回多条资源**。直接把 `/jp/` 换成 `/cn/` 并保留所有 ID/元数据不是可靠方案。独立曲库查询所需的开发者授权应走官方机制；不导出用户的 Apple Token/Cookie 给助手，也不把主账号上下文混入不需要它的公共元数据请求。

这一架构也更适合真正做到“歌名、歌手、专辑分别选择语言”：它们在同一 Song 响应中可能是内嵌字段，仅给三个请求改不同 l 并不能保证最终三个显示字段独立。

### 8.3 歌词专用策略

保留原作品和原时间轴；分开协商原文字体脚本、译文目标、注音脚本。将目标传递到已验证的歌词请求边界，解析官方返回的可用语种，用真实 native 选择结果决定显示。对“是否需要翻译”的判定使用局部内容偏好而非更改全局系统语言，并让缓存按语种区分或明确重新获取本条歌词。

无对应官方译文时，正确状态是“官方未提供目标语言”。未来如增加机器翻译，应作为用户单独开启、清晰标记为非官方的功能，明确本地/远程处理和隐私范围；不伪装官方歌词，也不静默上传完整歌词。

## 9. 下一版先补的观测与验收

需要在有 LSPosed 的真实宿主进程验证；不能再只加语言选项或反射测试。最小诊断记录仅包含：模块实际注入 BuildStamp、Hook 安装/命中数、资源类型与脱敏路径模板、上层 l、最终 l、账号 storefront/目标元数据 storefront、缓存来源、响应状态、歌词可用语言及选择结果、显示层是否完成重绑定。

**不记录**：Apple ID、DSID 数值、Cookie、Authorization、Music User Token、购买凭证、歌词全文、完整播放 URL；普通诊断也不记录具体歌名，可用临时哈希做同条资源关联。

一次测试必须分别证明：

- 已知存在多种官方名称的同一资源：最终选择与预期一致；
- 未支持语言：明确回退，不误报成功、不影响播放；
- 搜索、专辑 tracks、歌单、播放页、库内歌曲分别覆盖，不能以一页替代全应用；
- 下载/离线、缓存命中、切换语种、恢复默认行为正确；
- 源歌词等于系统语言但目标不同、译文不存在、译文未勾选三种情况有不同正确结果；
- UI 菜单/按钮语言、订阅地区、音频/USB/音量/后台行为保持不变。

## 10. 本轮交付及未完成边界

本轮没有修改功能 Hook、没有新发一个“已解决”的 APK。提交的是研究报告、原始 APK 指令审计工具、旧选择器的离线反例，以及不含 Apple 实现的证据摘要。建议把上一版标记为“实验实现，实机反馈无效，待重构”，不要继续宣传已经支持任意名称语言。

新增：

- `docs/CONTENT_LANGUAGE_ROOT_CAUSE.zh-CN.md`：本报告。
- `docs/evidence/content-language-static-audit.json`：输入 SHA、原始方法名、关键指令证据。
- `tools/audit_content_language_apk.py`：只读 APK 审计，无网络/账号/模拟器。
- `tests/research/ContentLanguageFailureCases.java`：9 项离线研究检查（含阳性对照与行为模型），不是 9 项实机功能成功。

运行：

```bash
python3 tools/audit_content_language_apk.py /home/canxin/Git/android_research/apks/apple-music-xiaomi.apk /home/canxin/Git/android_research/apks/apple-versions/apple-music-6.5.3.apk --output build/content-language-research/host-overwrite-audit.json
mkdir -p build/content-language-research
git show d442eb1:app/src/main/java/cn/cxits/amenhancer/ContentLanguagePolicy.java > build/content-language-research/ContentLanguagePolicy.java
javac --release 8 -d build/content-language-research build/content-language-research/ContentLanguagePolicy.java tests/research/ContentLanguageFailureCases.java
java -cp build/content-language-research cn.cxits.amenhancer.ContentLanguageFailureCases
```

## 官方资料（与私有 Android 实现证据分开）

- Storefronts and Localization：<https://developer.apple.com/documentation/applemusicapi/storefronts-and-localization>
- Get a User's Storefront：<https://developer.apple.com/documentation/applemusicapi/get-a-user%27s-storefront>
- Get a Storefront：<https://developer.apple.com/documentation/applemusicapi/get-a-storefront>
- Get the best supported language for a storefront：<https://developer.apple.com/documentation/applemusicapi/get-the-best-supported-language-based-on-the-acceptlanguage>
- Get Equivalent Catalog Songs by ID：<https://developer.apple.com/documentation/applemusicapi/get-equivalent-ids-for-the-albums-3ce20>
- Get Multiple Catalog Songs by ISRC：<https://developer.apple.com/documentation/applemusicapi/get-multiple-catalog-songs-by-isrc>
- Get a Library Song's Relationship Directly by Name：<https://developer.apple.com/documentation/applemusicapi/fetch-a-relationship-on-this-resource-by-name-9xvg6>
- Submit lyrics（包含官方译文/发音的可用性说明）：<https://itunespartner.apple.com/music/support/5218-submit-lyrics>

官方资料说明协议与可用性约束；私有 APK 的具体代码行为由本地审计支撑。二者都不能代替用户设备真实联网的端到端验收。
