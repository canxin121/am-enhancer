# 内容语言第二阶段：完整库存来源、持久任务、显示与歌词读取接线

## 结论与证据等级

本文件记录相对 `28f32c2` 的实际代码交付。新增内容包括云端资料库与本机下载对账、已识别 Room 内容缓存的只读库存、指定资源范围、独立类型的展示数据、完整官方语种基线对照、持久任务恢复及库存授权撤销、队列和系统媒体元数据投影、官方歌词素材缓存与动态/静态读取。它们已接入生产代码，并有离线回归；不是仅新增设置、按钮、规范或数据库结构。

**本阶段没有完成 LSPosed 真机端到端验收。** R01–R18 的实际宿主状态全部为 `NOT_EXECUTED`。本次服务器检查显示已有 ADB daemon，但 transport 列表为空；未发现 emulator/qemu 进程。本轮没有启动模拟器、没有安装模块或测试 APK，也没有可供验证的已登录真实账号与 LSPosed 宿主。类与方法检查、模拟宿主回调、磁盘测试、DEX 指令审计及构建分别只证明其检查范围。

名称响应仍使用 `SUPPORTED_RESPONSE`：确认了受支持语言请求与同一资源的官方响应，但没有可靠逐字段语言标签时 `actualLanguage` 为空。**HTTP 200、请求参数正确、响应持久化和页面刷新请求都不是目标译名已经正确显示的证据。** 歌词的可用性单独由官方解析素材与实际选择 API 判定，不把名称响应状态套用到歌词上。

公开版本固定为 **0.1.0 / 4008**，保留红色音符图标与 Apple Music 原生设置入口。构建身份继续通过实际源提交、内嵌 BuildStamp/sourceCommit、APK 签名和 SHA-256 区分。本轮集成构建与 Android 测试 APK 构建已实际成功，详见第 7 节。本文件不预填尚未确定的最终提交号和交付 APK 哈希；最终独立记录为 `docs/evidence/content-language-stage2-validation.json`，发布候选提交、内嵌身份及服务器产物路径须据最终文件补录。

本文件补充而不改写历史事实：[第一阶段实现记录](CONTENT_LANGUAGE_STAGE1.zh-CN.md)、[失败根因](CONTENT_LANGUAGE_ROOT_CAUSE.zh-CN.md)和[缓存重建验收契约](CONTENT_LANGUAGE_CACHE_REBUILD.zh-CN.md)中的已失败实现、未执行实机验收仍然成立。

## 1. 本次已接通的库存与真实读取边界

生产入口为 [ContentLanguageHostSource.java](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageHostSource.java)，范围和游标约束在 [ContentLanguageSourcePolicy.java](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageSourcePolicy.java)。普通分页每次最多 100 项，读取失败、身份异常或安全上限不会被转换为空页成功。

| 范围 | 实际来源与处理 | 完成边界 |
|---|---|---|
| 全部资料库 `library` | 本机 native 普通歌曲 → 独立 native Downloaded 查询 → 云端 library songs、albums、artists 全页 | 覆盖这些来源，不把当前可见页面或服务器第一页当全库 |
| 全部本机下载 `downloads` | 宿主原生下载筛选及分页查询 | 不以公开个人库 API 代替本机下载索引；该局部范围不据缺席撤销全库来源 |
| 云端资料库 `cloud` | 宿主既有授权 GET，逐页枚举 songs、albums、artists；先建立当前本机来源证据 | 本机未能证明来源的云端项目仍计入库存，但保留原文字段 |
| 可识别旧缓存 `cache` | 已存在 MediaApiRepository 的 Room 实例；已核验 schema-v5 的 `cached_entity` 与 `cached_recommendation` | 只包括这两张表及可识别的内嵌资源，不代表所有 HTTP、播放器或未知私有缓存 |
| 指定 catalog/library 资源 | songs、albums、artists、playlists 的精确 ID 或可解析官方链接 | 专辑、歌单继续枚举全部 tracks；不把歌单名称或第一首歌曲当成员清单 |
| 重试失败或缺失项 | 当前持久任务中的失败、缺失、未证实结果及歌词状态 | 继续该任务库存；重新扫描新增内容使用新扫描任务 |

### 1.1 原生库与下载对账

沿用并复核 6.5.2 的 `library.a.g(G5.g)` / 下载 setter `G5.h.c(...)`，以及 6.5.3 的 `library.a.v(H5.g)` / `H5.h.d(...)`。范围使用 `SVQueryRange(offset, limit)`，通过宿主 operation manager 调度。读取 result 时保持其 native 包装对象存活，并核对 count、释放状态、cloud revision 和 download revision。

本机普通歌曲要求 exact Song/type、persistent ID 与 catalog ID 一致，并读取 native 原始来源属性，而不是信任可能由 UNKNOWN 回退得来的 Java endpoint。仅明确原始订阅来源具备候选资格；导入、MATCH、上传、自定义歌词、未知来源等默认保留。完整资料库另外读取 Downloaded 索引，重复成员会合并下载保留标记，不因首次库存未标记下载而丢掉离线保护。

完成扫描也保存最终 v3 revision 凭据，不能把 cursor 清空后丢失来源代次。恢复 BUILDING、重试或执行完整库存缺席撤销前，会再次用已审计的 native `range=1` 查询核对两种 revision。凭据缺失、非完成阶段或代次变化均要求重新扫描；该复核不新增 HTTP，不能因离线就假造空库存。

### 1.2 云端分页不是原子服务器快照

云端使用宿主已有授权客户端，不读取、导出或拼接用户 Cookie/Token。只跟随同一 collection 的允许 next URL，保存页数、已读数量、total、受限 URL 历史与随机阶段 token，拒绝不前进、倒退、重复和循环分页。

第一遍每页的有序来源身份摘要持久化并封存完成页数/条目数；结束前再做第二遍完整身份清单核对。等量删除新增、少页、多页或顺序变化不能仅凭相同 total 通过。歌单合法重复歌曲按出现位置参与核对，重建资源本身仍按身份去重。

这证明的是**两次完整观察到的身份清单一致**，不是服务端提供了事务快照。恢复的是已保存库存快照；不会为了离线恢复强制重新全量联网，也不宣称恢复时云端仍是最新状态。原生版本仍需重新核对。需要当前最新云端成员时，应启动新扫描。

云端 library-songs 只有在当前完整 native 库/下载扫描证明 cloudUniversalId、catalogId、原始字段组和来源均相符时，才获得对应的显示授权。catalog 关联本身不证明导入或用户标签可以被覆盖。云端 library-album/artist 等缺少相应本机无编辑来源证据时保守保留；不能把扫描到了这些条目说成其全部本机页面已具备可覆盖授权。

### 1.3 已识别 Room 缓存的完整读取

使用宿主现有数据库及其 blocking read helper：6.5.2 `Gc.C.j`、6.5.3 `Vi.d.i`，以只读连接和只读事务读取已审计 schema。没有自行打开 Apple SQLite 文件、执行迁移、调用清理或写入方法。

两个已识别表在同一个读取事务内按固定顺序分批读取，再提交模块自己的不可变库存快照。只提取可识别资源的类型、ID、原始展示字段等必要数据，不持久复制完整缓存 JSON、认证信息或歌词内容。无法解析的行、未知资源和不明确关联保留为缺项，不纳入已覆盖完成的宣传。

特别没有把 6.5.3 DAO 的单条淘汰候选查询误用为全表接口。快照有原始行数、识别资源数、内存、递归、数组和执行时间上限；超过上限报告 `INVENTORY_LIMIT` 或读取失败，已取得显示数据保留。

## 2. 最终 GET 与上层缓存语言命名空间

实现见 [ContentLanguageRequestHooks.java](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageRequestHooks.java) 与 [ContentLanguageRequestPolicy.java](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageRequestPolicy.java)。

没有重新依赖只在 Builder 设置 `l`，也没有无条件修改共享 `s8.F.c0` / `u8.E.c0`。在两版已审计最终组装器 `u8.k` / `w8.k` 及 client Request 创建边界核对实际请求。普通名称改写限定 HTTPS、明确 Apple catalog host、GET、无 body及允许的元数据路径，包括精确资源、批量、受限 search/charts 和关系路径。任意推荐入口、未知 custom path 和非目标请求并非一律允许。

已有 URL 中普通或编码形式的 `l` 会归一为单个参数，避免重复语言值。模块主动只读查询使用 exact URL scope；跨线程关联的内部 nonce 在交给 client 前移除，method、host、path、query 必须与授权 scope 一致。返回后还必须确认 `finalObserved()`，仅设置参数或捕获到客户端对象不能接收为有效重建结果。此观察点仍不是网络抓包，也不证明后续 interceptor/redirect 或服务端实际内容。

普通 `MediaApiQueryCmd.getUrlQueryParams()` 在宿主计算已审计缓存 key 前取得冻结的语言策略，支持已识别 ID-only 资源及允许路径。能力未知时保持原策略；同一命令不会先按一种语言形成缓存键，再在晚到能力或配置变化后按另一种语言发请求。重建查询自身的 nonce/语言参数也进入上层命名空间，随后在最终请求去除内部标记。

**覆盖限于已审计 accessor 的缓存读取路径。** 直接读取 command raw fields 的 `hashCode()`、未知请求合并器或全部 Apple 私有缓存不能据此宣称已经隔离。旧缓存来源的主动扫描和独立显示缓存补充这些已识别路径，但不构成所有未知缓存已处理的证明。

账号 storefront 能力由实际 `supportedLanguageTags` / `defaultLanguageTag` 响应确认。登录、授权、购买、上传、媒体库写入、播放地址和 DRM 请求不在名称改写范围；歌词由独立 exact read scope 处理。没有修改全局 Locale、系统/界面语言、账号身份、订阅地区或 native RequestContext 的播放 storefront。

## 3. 类型化资源、展示 storefront 与官方原字段校验

### 3.1 身份和展示来源分离

独立保存 songs、albums、artists、playlists 类型，缓存 key 不允许歌曲和同数字 ID 的专辑相互覆盖。来源包括 `library:`、`cloud:`、明确 catalog 选择和已识别 catalog cache；来源别名不会仅因 catalog ID 相同便自动共享授权。

映射优先宿主原始订阅关联、唯一且类型相符的官方 catalog relationship，并拒绝冲突的 playParams.catalogId。没有名称模糊搜索后取第一条，也没有把 ISRC/UPC、多发行版、显式/纯净或现场/录音室歧义猜成已匹配。未完成可靠跨 ID equivalents 消歧的情形保留原文并报告未匹配，不替换播放资源。

当账号 storefront 不支持目标语言时，名称可在明确候选地区进行合法、宿主授权的同类型、**同 catalog ID** 只读查询。每个候选都先取得其真实支持语言；找不到同一 ID 就停止该候选，不借另一发行版名称充数。缓存分别记录账号/来源 `storefront` 与实际展示查询 `displayStorefront`，不把展示查询地区发布成当前账号地区或改动原播放身份。歌词当前仍使用账号 storefront 的该歌曲端点，不能把名称跨地区回退等同于歌词已做跨地区替代。

### 3.2 原字段组必须获得官方响应证据

默认/目标语言对照不再足以判断旧缓存是否手工修改。若两者不匹配，会读取账号 storefront 实际支持的其它语言，最多 64 种，以同资源官方响应核对完整 title/artist/album 字段组。字段不能从多种语言响应拼接；空字段也不能充当任意官方字段的通配符。

已有官方响应按账号、策略代次、storefront、资源类型/ID、语言隔离复用，内存上限 128 条及约 1 MiB，强制刷新绕过此缓存。额外基线 probe 在 90 秒后不再启动新调用，既有每调用等待上限为 45 秒；诊断明确区分这两个边界，不把 90 秒说成所有异步调用都能即时中止的硬保证。

全部有效候选响应仍不匹配时保留原文。官方响应缺失或预算耗尽为 `BASELINE_UNVERIFIED`，可重试、计入缺项，不能据此断言用户改名。即使基线已确认，新的名称响应没有可靠语言标签时仍只能记 `SUPPORTED_RESPONSE`，不能凭字形、汉字/假名脚本或字符相同与否推断字段语言和官方译名可用性。

## 4. 持久任务、取消、恢复、容量与主动清理

生产任务由 [ContentLanguageRuntime.java](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageRuntime.java) 和 [ContentLanguageCache.java](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageCache.java) 协调。入口保持为 Apple Music 原生设置中的 `AM Enhancer → 音乐内容语言 → 重建内容语言缓存`。

已接通的动作包括开始/重新扫描新增内容、暂停、继续持久任务、重试失败或缺失项、取消、当前语言强制刷新及恢复跟随官方显示。只选择歌词而保持名称跟随官方时使用独立内部 `lyrics-only` 任务，不把未请求名称计为名称失败。当前歌名/艺人/专辑名称共用一个名称语言偏好，不宣称已有三套独立名称语言设置。

按资源字段组使用 staging、文件 fsync、原子替换及可用时的目录同步；不先清空旧显示结果。每个异步边界检查任务、账号、语言策略代次、身份和取消资格。新的任务控制代次与显示代次分开，暂停/继续本身不会让已经有效的同语言投影失去显示来源。任务与显示数据均在宿主私有 files 下模块独立目录保存，不写 Apple 权威媒体库。

检查点记录最低已提交条目数；恢复核对实际行数、schema、资源 key、状态以及完成状态与逐行处理计数的一致性。缺失、损坏或合法旧行回退成 pending 不能展示为完成，显式新扫描可替换坏任务而保留独立 active 显示数据。重启后未终止任务恢复为暂停，继续时先执行完成库存代次复核。

完整 `library` 扫描才按缺席撤销其已覆盖类型的旧 library/cloud 显示别名，并通知歌词来源撤销；下载、指定资源或旧缓存等局部范围不据缺席作全库删除推断。来源变为手工编辑、关联变化或完整字段组变化时，在接收新结果前收回旧授权。保留其它仍有效的来源别名，不通过把歌曲移出再加入资料库来更新。

取消先使旧任务失去工作资格，界面显示 `CANCELLING`；取消检查点持久化成功才显示 `CANCELLED`。新任务 pointer 发布前保留旧检查点，发布后历史回收失败作为独立 warning，不把已发布的新任务误归成旧任务失败。终止历史和已被新任务取代的库存证据有精确回收范围；继续任务不清理其库存 token。未知节点、符号链接和非模块文件不作为回收目标。

| 存储部分 | 当前边界 | 空间不足行为 |
|---|---|---|
| 名称/任务数据 | 64 MiB 常规配额；控制检查点单条最多 16 KiB，另有总计 64 KiB 控制 reserve | reserve 不允许写显示记录；无法提交结果时报告不足，保留旧有效版本 |
| 歌词数据 | 独立 64 MiB；原始 TTML/localizations 按同身份组校验并提交 | 不用普通 LRU 淘汰已下载素材，不为新负结果覆盖仍有效离线组 |
| 库存证据/快照 | 独立 32 MiB及扫描安全上限 | 未完成/空间不足有明确状态；只在新任务已持久发布后回收旧库存证据 |

这些是独立配额，不能把总存储描述为只有 64 MiB；原子 staging 和文件系统空间还需额外余量。下载标记跨重复库存、缓存重用及重新提交保留。没有以普通淘汰腾出容量后仍声称旧目标语言离线可用。

原生面板还新增了**需用户再次确认的“清除本模块当前语言缓存”**：只清当前账号、当前名称语言 namespace，以及当前歌词素材选择 namespace。先停止对应工作、撤销当前投影，再清理已知模块记录；部分删除或无法确认剩余数量显示 `CACHE_CLEAR_PARTIAL`。其它账号/语言版本、Apple 标签、音频下载、授权和原文歌词不属于这个清理动作。

恢复跟随官方只关闭对应投影，不要求清除缓存；强制刷新也不会先删旧版本。**此次开发和测试未对用户设备执行上述清理，没有执行 `pm clear`、删除音频/DRM、移出重加资料库或重新下载音频。** 清理测试只使用模块测试目录。

## 5. 显示模型、播放队列、通知和锁屏元数据

显示代码见 [ContentLanguageDisplayHooks.java](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageDisplayHooks.java)、[ContentLanguageMediaMetadataHooks.java](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageMediaMetadataHooks.java) 和 [ContentLanguageMetadataProvenance.java](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageMetadataProvenance.java)。

已接线 Song、LibraryMediaItem、StoreMediaItem，以及独立 Album/Artist/Playlist collection/MediaEntity 的有身份读取边界。普通后台 getter 和存储转换保持原值；主线程投影只查已发布内存记录。带来源的读取核对完整原 title/artist/album 字段组，任一手工修改、身份或代次变化使整个组回退原文。对象复用在原始 getter 前后和投影后重查身份，防止上一个资源名称串到下一个资源。

没有全局 hook 任意 `TextView.setText`，也没有无身份全局 hook `Attributes.getName()`。直接 raw attributes 字段读取、未经过这些 getter 的 binding，以及所有不可变 MediaEntity 页面的即时重绑定尚未证明全覆盖。观察到模型后发 `notifyChange`、请求 adapter 刷新和获得 projection hit 都不等于实际页面已经呈现目标语言。

### 5.1 带身份的 Media3 元数据投影

6.5.2 `player.O.f/b`、6.5.3 `player.P.f/b` 的已审计边界处理队列/播放模型与 Media3 元数据。只复制 title、recording artist、album 展示字段，保留媒体 ID、URI、DRM、封面、时长、albumArtist 和播放状态。无可靠来源的 PID=0 旧队列对象保留原文，不借另一条 library alias 获得显示授权。

模块自有 extras 放入有大小上限的 HMAC provenance，绑定队列、catalog、PID/来源、原始与投影字段组。32 字节随机密钥在模块工作线程生成并持久于私有目录，不记录或导出；密钥不可用时不发送无法恢复原值的投影。云端别名使用不透明关联值。逆向解码先验证完整性和资源身份并恢复 raw 字段，再登记当前显示来源，避免译名被永久当作下一轮原始标签。跨 Binder 复制与独立冷 JVM 的恢复有离线测试，但仍不是 Android Binder/真实通知的实机验收。

### 5.2 队列与刷新生命周期

已审计队列列表读取在主线程复制 row/media metadata；原 row 与播放对象不修改。刷新仅针对弱引用观察到的模型、队列 adapter 和既有 manager Handler，通过宿主 `onMetadataUpdated` 路径请求更新，不调用播放、切歌、seek 或队列变更 API。

模块发起的元数据刷新协程从创建、恢复到发布及通知传播保持关联 token，校验显示代次、controller、当前对象、queue/catalog/PID，并验证下游通知对应同一发布对象。迟到模块刷新不能覆盖新曲目。待处理数有界，不能为了腾槽丢掉尚在运行的保护记录；Apple 自然产生的元数据/通知事件不被这些模块专用 guard 抑制。

资料库、下载列表、播放页、迷你播放器、专辑/艺人/歌单页、队列、通知与锁屏仍必须逐面实际验证。**本地搜索、排序和分组继续使用 Apple 原数据库索引，尚未改为目标显示语言索引。** 一个 getter 或一个页面命中不能替代其它页面的验收。

## 6. 官方歌词素材、持久 TTML 与显示选择

生产实现见 `ContentLanguageLyricsPolicy`、`ContentLanguageLyricsNative`、`ContentLanguageLyricsCache`、`ContentLanguageLyricsHooks` 和 `ContentLanguageLyricsStaticHooks`。设置分别保存原文脚本、译文目标、注音语言/脚本，以及译文和注音的 host/on/off 显示选择。显示开关不改变素材身份；只切显示开关不要求重新取得相同 TTML。

### 6.1 请求、身份及素材可用性

通过同一个 HostSource 的既有授权客户端读取该歌曲 `/v1/catalog/{storefront}/songs/{catalogId}/syllable-lyrics`，参数独立使用 `l[lyrics]`、实际 language-script 组合的 `l[script]` 和 `extend=ttmlLocalizations`。需要原文语言才能组成脚本标签时，先解析原始官方素材，再请求所需脚本。没有修改全局 Locale 或把普通名称 `l` 当作歌词语言。

响应核对唯一 resource type/ID，native parser 的已嵌入 AdamId 也不能冲突。歌词 native API 的 ID 必须可表示为正 signed long；元数据可接受的更长语法 ID 不自动等于歌词 native ABI 可表示。超界只对歌词报告未匹配，不伪造可用歌词。

在 parser 实际报告的 translation/script/pronunciation 列表中选择，调用对应 `has...`、`set...` 并检查结果。没有强改 `hasTranslation=true`，不凭 UI 开关推断素材存在。未提供、选择被拒绝、未请求/跟随宿主和实际可用分别记录。原文字体脚本、译文和注音独立处理；名称基线未证实时也不会据此为旧歌词来源增加授权。

### 6.2 同身份组持久化与离线读取

模块分别保存官方 `ttml` 与 `ttmlLocalizations` 文档；响应只有 localizations 时保留服务器实际文档，不凭空创造缺失原文。文档限长、校验和及同资源组提交用于发现截断、损坏或身份变化。原文与 localizations 都可用时核对 native duration、timing、段/行/词身份及 begin/end 时间，拒绝不同时间轴。没有修改时间轴、重排时间或拿另一发行版歌词充当本曲译文。

不覆盖 Apple 唯一的原文 TTML 或 `offlineLyricsFilePath`。选定素材存在时，独立缓存可在 worker 冷读、重新解析并送到已核验的歌词 ViewModel 结果边界；重新确认当前 Song/source/PID/catalog/queue、完整原始字段组、账号与素材代次后才发布。迟到值、无效 pointer、对象复用或读取失败回到受控的宿主原路径，不把旧歌词发布给新曲目。

已下载资源保留下载标记，强制刷新缺少先前已可用素材时保留旧离线组并报告官方素材回退。完整库存中已消失的 library/cloud 来源撤销活动关联，可将其已取得官方字节保留为 inactive retained 记录；这不等于仍允许对已失效来源显示。用户标签/身份不再可信时撤销旧来源，不覆盖手工歌词。明确清缓存操作同时处理所选 namespace 的 active、retained 和 staging，并报告删除及剩余数量。

### 6.3 动态、静态和 untimed 页面

动态歌词在已核验 SongInfoNative 的真实可用素材上选择目标，并对“系统语言等于原文则不翻译”的显示判断作当前 VM/pointer 范围内处理。不会修改 Apple 全局偏好或伪报资源可用性。

静态歌词 fragment 的更新、菜单和 adapter binding 使用同步、实例限定的读取上下文；对应 VM 的目标读取与 host/on/off 显示决策仅在此范围内生效。untimed 分支只对已确认当前歌曲的已知 adapter，使用宿主 native legacy line vectors 生成显示文本；原文与译文 vector 数量不同就保留原文，不伪造行对齐或同步时间轴。fragment 销毁清理弱关联，宿主自然开关变更触发已观察静态实例的重读。

这些接线有 synthetic 回调/解析契约及 DEX 审计证据；真实 native parser 对账号返回 TTML 的接受、具体歌曲官方素材、实际动态/静态/untimed 页面及冷启动断网显示均未执行实机验收。

## 7. 本轮离线验证结果与独立证据

以下是本轮已经执行的离线结果计数；不与接口存在检查混称功能验收，也不把多项断言相加成为实机通过率。

| 测试组 | 已通过计数 | 实际检查内容 |
|---|---:|---|
| `ContentLanguageCacheTests` | 81 | 生产持久 Store/Runner、配额、恢复、授权别名、损坏与任务控制 |
| `ContentLanguagePipelineTests` | 68 | 名称/独立工作闭环、等待/重试、完整库存撤销与恢复保护 |
| `ContentLanguageSourcePolicyTests` | 110 | 严格来源、类型/URL、分页、语种协商、完整 native cursor |
| `ContentLanguageSelectionTests` | 13 | 指定 ID/官方链接解析及拒绝不支持输入 |
| `ContentLanguageMetadataProvenanceTests` | 35 | 有界 HMAC、损坏/伪造拒绝、持久密钥与独立冷 JVM |
| 请求策略 + 生产 callback fixtures | 86 + 110 | 下层覆盖、ID-only、关系/批量/search、重复 l、namespace 与 exact read scope |
| 显示 callback fixtures | 70 | typed 身份、字段组、复用、raw 保留和刷新请求 |
| 媒体元数据 callback fixtures | 98 | 队列复制、HMAC 恢复、主/后台读、迟到刷新和通知发布保护 |
| 库存生产适配器 fixtures | 63 | 分页与双遍清单、真实测试磁盘、Room 事务契约、旧语种基线、范围及 native 冷恢复 |
| 歌词 fixtures | 211 | 素材独立选择、身份/时间轴、磁盘组、失效撤销、动态/静态/untimed 和清理 |
| Runtime fixtures | 66 | 生产调度 + 实际测试磁盘配合可控来源，取消/恢复/隔离/清缓存 |

对原始 6.5.2 / 6.5.3 APK 的 DEX 审计：来源适配器两版均为 **100/100**，显示/媒体边界两版报告 **124/124**，歌词边界两版报告 **94/94**。它们证明指定 APK 的方法签名、字段、调用和关键指令事实，不证明 Hook 在设备中已经安装或命中。6.5.3 文件可供 DEX 审计，不因此宣称其单文件包含全部原生库或可独立作为完整通用安装包运行。

fixture 使用本模块生产类配合 synthetic host、JSON、native/回调契约；它不加载真实 Apple native 库、不使用用户认证、不发送真实账号 HTTP，也不代表 Android 生命周期完整模拟。存储、原子替换和冷 JVM 测试使用测试目录，不能替代实际 Apple 离线页面。

构建入口仍为：

```sh
bash build.sh
bash tests/android/build-test.sh
```

本轮 `integration2` 完整模块构建退出码为 0，上表预期离线计数已核对。图标检查实际输出 `AM_ENHANCER_ICON_RESOURCES_PASSED=17`；保留的红色图标资源 SHA-256 为 `62702ae06b60887c168481c2d4307e69636ee9c76a317c536a4a46648b781ea9`。模块与 Android 测试 APK 均通过 `apksigner` 验证，实际签名输出为 v3；16 KiB zipalign 检查通过。不能仅根据构建命令包含某个签名选项就宣称另一签名方案也实际存在。

Android 测试 APK 首次完整构建退出码为 0，包含 `arm64-v8a`、`armeabi-v7a`、`x86_64` 三种 native probe，构建前清理旧 classes/dex，避免已移除的 fixture 类继续进入产物。新增 `assets/test-build-info.json` 记录实际 `sourceCommit`、payload 摘要及 `runtimeExecuted=false`。内容语言 Android instrumentation 已去除旧 FakeVM/反射成功作为有效性判据，明确限定 `MODULE_SETTINGS_ONLY` / `HOST_LOCALIZATION_VALIDATED=false`；若后续执行，将在 finally 中恢复完整原始设置 Bundle 并保持 revision 单调，恢复失败会使测试失败。

**上述 Android 测试 APK 只完成构建、签名和对齐检查，没有安装或执行。** ADB 复查仍为零 transport、零 emulator。最终提交、最终 APK SHA-256、内嵌 sourceCommit 与服务器交付路径须和 `docs/evidence/content-language-stage2-validation.json` 及最终文件一致；本文不预填未确认产物值。本轮未执行 push、发布或上传源码/APK。

## 8. R01–R18：离线证据与待执行实机验收

场景定义来自[原缓存重建契约第 11 节](CONTENT_LANGUAGE_CACHE_REBUILD.zh-CN.md)。本表记录代码与离线证据所达范围；最后一列所有场景均为 `NOT_EXECUTED`，不是降级成离线通过后免除设备验收。

| 场景 | 本轮已实现与离线覆盖 | 实机状态与仍需观察 |
|---|---|---|
| R01 升级前已加入、未下载、未在新进程打开 | native + 云端全页来源不依赖可见页；持久行及类型/来源检查有 fixtures | `NOT_EXECUTED`：实际旧资料库资源是否全部枚举、目标字段是否正确显示 |
| R02 旧语言曲库缓存 | 最终参数/上层 accessor namespace；两张已识别 Room 表完整读取与模块冷恢复 | `NOT_EXECUTED`：真实旧缓存命中链路；未知缓存/raw field 路径不能算覆盖 |
| R03 升级前下载→重建→冷启动→飞行模式 | 下载独立对账、pin 合并、名称/歌词持久冷读、元数据原值恢复 | `NOT_EXECUTED`：硬性下载列表和播放页断网显示，音频与授权实际保持 |
| R04 从未取得目标语且离线 | 允许网络检查、pending 等待与原文回退；不空页完成、不删除音频 | `NOT_EXECUTED`：真实断网/恢复网络与页面状态 |
| R05 仅有原文离线歌词 | 独立 TTML/localizations 组、identity/timeline 检查、缓存 load/fallback | `NOT_EXECUTED`：真实旧 offlineLyricsFilePath、官方素材补齐和冷启动读取 |
| R06 官方无译名或无译文 | 不支持/缺响应/BASELINE_UNVERIFIED 区分；歌词三种素材独立可用性 | `NOT_EXECUTED`：真实官方可用性；名称逐字段目标语未知仍为 SUPPORTED_RESPONSE，未宣称全字段语种识别已完成 |
| R07 多页且下载不在当前视图 | 全来源分页、双遍清单、duplicate/loop/缺页拒绝，Room 超过两页恢复 | `NOT_EXECUTED`：真实大库与本机下载索引完整性 |
| R08 中文请求晚于切换日文返回 | 账号/策略/job guard、晚到名称/歌词/metadata callback 反例 | `NOT_EXECUTED`：真实 LSPosed 多线程时序和页面结果 |
| R09 暂停→进程终止→重启继续 | 持久 cursor、最低行数、损坏拒绝、完成状态一致性、native range1 复核 | `NOT_EXECUTED`：Android 进程终止、磁盘与宿主 native 生命周期 |
| R10 取消/恢复原始显示 | CANCELLING→持久 CANCELLED；关闭投影、HMAC raw 恢复、旧结果保留 | `NOT_EXECUTED`：全部页面立即恢复，播放/成员/下载实际不变 |
| R11 账号或库实例变化 | 哈希 namespace、reset intent/incarnation、旧异步结果与旧 alias 撤销 | `NOT_EXECUTED`：真实登录切换、reset 与重启窗口；未导出认证值 |
| R12 发行版、显式/纯净、现场或 ISRC 歧义 | exact type/ID、冲突 catalog 拒绝、歌词 ID/timeline 拒绝 | `NOT_EXECUTED`：真实歧义样本；未证明 equivalents/ISRC 匹配不猜配、不冒充已覆盖 |
| R13 导入/手工标签/无可靠关联 | 原始订阅来源筛选、完整字段组、全官方基线对照及手工歌词保护 | `NOT_EXECUTED`：真实导入与编辑路径；未知来源保留、计缺项 |
| R14 同步或重建播放对象 | 持久 active 投影、模型身份重查、Binder raw 往返、后续元数据重发 | `NOT_EXECUTED`：实际同步后各页面和不可变模型是否都重新绑定 |
| R15 空间不足/淘汰 | 独立配额、控制 reserve、无普通 LRU、原子失败保留旧数据、明确部分清理 | `NOT_EXECUTED`：设备真实低空间、文件系统与离线可用性 |
| R16 新加入/新下载、多个列表 | 新任务扫描、已有结果复用、来源去重与 pin 合并、有限实例刷新 | `NOT_EXECUTED`：新增内容与所有列表刷新；未声称实时追踪全部增量变更 |
| R17 语言变化时持续 USB 播放 | 内容 revision 独立；代码未接入 route/output revision、播放或 DAC 重连 | `NOT_EXECUTED`：真实 DAC、播放位置、所有权、Sound Check/音量/后台连续性；离线测试不证明硬件音频 |
| R18 搜索/分组、通知/锁屏、页面复用 | identity/whole-group、队列/Media3/HMAC及模块刷新时序 fixtures | `NOT_EXECUTED`：通知/锁屏和所有页面；本地搜索/排序/分组仍用 Apple 原索引，raw Attributes 直接字段未全覆盖 |

## 9. 交付边界

本轮可交付的是生产代码与可重复离线证据，核心来源、持久缓存和宿主读取路径已接线；完整用户效果仍需要带 LSPosed 的受支持真实 Apple Music 进程、真实授权响应和页面观察来确认。后续验收必须连续核对实际注入 BuildStamp → Hook 命中 → final request → 官方响应/素材 → namespace 与持久化 → 身份 → 重绑定 → 重启/离线，不能跳过中间环节。

不能将未知缓存、未知来源、未完成发行版消歧、未适配本地索引或尚无设备证据的所有页面计入已完成。没有独立启动器设置 Activity、全局 Locale 更改、订阅地区/播放授权替换、强制杀宿主、自动播放、重连 DAC、删除下载或修改未经验证的 Apple 私有数据库。本轮源码保持私有，未执行 push；签名密钥、认证值、Apple APK、反编译实现、SDK/NDK、字体和用户运行日志不随源码提交。
