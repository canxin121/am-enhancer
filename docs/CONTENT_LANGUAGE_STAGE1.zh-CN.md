# 内容语言第一阶段：真实本机库存、持久显示缓存与宿主读取接线

> 本文记录 `28f32c2` 阶段的实际范围。之后的代码、测试及仍未执行的实机验收见 [第二阶段实现与验证记录](CONTENT_LANGUAGE_STAGE2.zh-CN.md)。下文的阶段限制保留为历史记录。

## 结论与交付性质

本阶段包含生产代码，不只是研究规范。新增链路是：宿主已有本机资料库/下载索引 → 原始来源与资源 ID 校验 → 当前账号曲库地区的语言能力协商 → 宿主授权的只读查询 → 独立持久化显示记录 → 按本机资源身份读取显示投影。

**这不是“全库内容语言功能已验收”的版本。** 当前没有 LSPosed 真机、真实账号联网响应、实际页面重绑定或升级前下载歌曲冷启动离线显示的执行证据。静态 DEX 审计、纯 Java、模拟宿主回调测试和 APK 构建分别只能证明它们实际检查的范围。R01–R18 真机验收全部仍待执行。

本阶段的“资料库”库存明确限定为**宿主本机已经同步到 native library 的普通歌曲**。它不证明服务器尚未同步的个人资料库已被枚举，不把公开个人库 API 当作本机下载枚举接口。

起始主分支为 `6f2654f`；本次不合并远端分歧，不修改其它 worktree。公开版本仍为 **0.1.0 / 4008**，构建身份用 commit、BuildStamp 和 APK SHA-256 区分。

## 1. 实际使用的宿主入口

| 边界 | Apple Music 6.5.2 | Apple Music 6.5.3 |
|---|---|---|
| 既有媒体库单例 | `library.a.W()` | 同名 |
| 本机库存读操作 | `library.a.g(G5.g): Sf.o` | `library.a.v(H5.g): Zf.o` |
| 下载筛选 | `G5.h.c(G5.g$a)` | `H5.h.d(H5.g$a)` |
| 分页对象 | `SVQueryRange(offset, limit)`，每页最多 100 项 | 同结构 |
| 已有授权 MediaApi | 构造 hook 捕获 `s8.F` | 构造 hook 捕获 `u8.E` |
| 账号曲库地区查询 | `F.N(Continuation)` | `E.Q(Continuation)` |
| 自定义只读曲库请求 | `F.x(String, Map, Continuation)` | `E.v(String, Map, Continuation)` |
| storefront 原始 JSON lambda | `s8.p1` | `u8.o1` |
| 最终请求组装器 | `u8.k.a(...)` | `w8.k.a(...)` |

这里列的是实际原始类名/方法签名，不能跨版本复用混淆名字。已修正开发中被真实 DEX 检查发现的两个接线错误：6.5.2 的库存读入口及下载 setter 与 6.5.3 不同；raw lambda 的实际方法是 `invoke(Object)`，而非 JADX 泛型展示中的 `invoke(Continuation)`。公开 MediaApi 的 continuation 参数仍然是 `kotlin.coroutines.Continuation` 接口，不能用内部 `Ag.c/Hg.c` 抽象类替代。

自定义 API 接收 `songs/{id}` 相对后缀。网络实现负责添加 `/v1/catalog/{storefront}/`；模块的 scope 核对完整路径，但传给 API 的不是完整路径。资料库查询通过宿主 operation manager 和既有调度器运行，不借用未经生命周期保护的全局 native library 指针。

分页保存 offset、cloud revision、download revision。result 已释放、快照变化、条目数超范围、非推进游标或稳定身份异常均停止对应任务，不把失败结果或已释放后的 0 count 当作“扫描完成”。本次 result 的只读复制在其同步锁内完成；不在此锁下等待网络。

静态审计证据见 `docs/evidence/content-language-host-source-audit.json`。原始 APK、反编译实现和完整指令摘录均留在 Git 忽略的研究目录，不随提交保存。

## 2. 资源来源、导入保护与显示授权

只对以下条件同时满足的条目获取投影数据：精确普通 `music.model.Song`、content type 为 1、无手工歌词/artist-uploaded 标记、原始 native 来源明确为订阅、native 与转换模型的 persistent ID/catalog ID 一致。

原始来源读取的是 native `get32BitNumericProperty(200)`：SUBSCRIPTION=3、MATCH=2、PURCHASE=1、UNKNOWN=0。**不能只检查 Java `getPlaybackEndpointType()==3`**：两个版本的真实 converter 指令都存在 UNKNOWN 按已有 ID 回退为订阅的分支。模块只接受原始显式 3；匹配导入、购买、未知来源、未关联资源及暂不支持的古典 work/movement 内容均保留原文。

catalog 关联只使用宿主原始订阅关联与 exact ID。本阶段不做名称搜索、ISRC 猜测或跨地区 equivalents 匹配，不替换播放资源或发行版。取得响应后再检查 resource type、catalog ID 和官方名称组。原始标题/艺人/专辑不等于同地区官方默认语或目标语响应时，保守保留，不能仅因 catalog ID 存在覆盖用户标签。

显示缓存保存已核验的 `library:{persistentId}` 关联。资料库模型读取必须同时匹配 catalog ID、本地关联和原始字段基线。相同 catalog 和相同原文不构成另一条导入歌曲的显示授权；对象复用每次重取身份。后续扫描发现来源不再符合条件时撤销本语言的旧显示关联，保留元数据文本和音频。撤销首先保守收回当前内存显示授权，再尝试持久化；真实磁盘写失败时报告失败，不能声称冷启动后旧关联也已撤销。

## 3. 最终请求与语言真实性

没有无条件 hook `s8.F.c0` / `u8.E.c0`，也没有修改全局 Locale。模块把经过协商的语言带到已审阅的最终组装边界，并在 client 创建 Request 的同步区间复核。

允许边界限定为 HTTPS、两个明确 Apple catalog host、GET、无 body、限定歌曲/专辑/艺人/歌单/关系/搜索等元数据路径。账户、登录、购买、上传、媒体库写入、播放、DRM、歌词请求不在该改写范围。已有 URL 中的普通或编码 `l` 被替换为唯一参数；内部关联 marker 在进入 Request 前移除，取消/过期/路径不符的 scope 拒绝发送。

重建查询使用当前账号地区的官方 `supportedLanguageTags` 与 `defaultLanguageTag`。例如 `ja-JP` 可以在能力响应声明 `ja` 时协商为 `ja`；不全局替换标签，不混用 Hans/Hant，不更换账号 storefront。普通宿主 Cmd 只有匹配地区的已知能力可用时才从第一次缓存参数读取开始选取协商后的策略；未知能力保留原请求，不能先产生目标语 cache key 再在最后回退为原请求。账号/库变化清掉能力快照，迟到能力结果不能重新启用旧账号策略。

普通命令的策略在该命令生命周期内冻结，包括宿主初始化尚未就绪时的原始策略，防止同一命令先用旧语言算缓存 key、稍后却按新语言取响应。**只覆盖已审阅的 `getUrlQueryParams()` 缓存 key 读取路径**；直接读取 raw fields 的 `hashCode()`、其它请求合并路径和全部 Apple 旧缓存索引尚未覆盖。catalog-relative 普通 custom path 也可能保守跳过。

`CONTENT_CLIENT_REQUEST_OBSERVED` 仅证明模块观察到交给 client 的 Request，不能当作抓包、服务端执行或字段语言正确。后续 interceptor/redirect 与真实服务端响应必须在实机继续核验。

官方响应缺少可靠逐字段语言标签时，缓存状态为 `SUPPORTED_RESPONSE`，`actualLanguage` 留空，界面显示“官方响应语言待核实”。不按字符脚本猜语言，不把 HTTP 200、参数写入、类存在或反射成功计入 VERIFIED。官方不支持、资源不匹配、保留原文、网络等待和授权不可用分开记录。

## 4. 持久任务、取消与离线读取

数据保存在宿主私有 files 下独立的 `am-enhancer-content-language-v1` 目录。它是模块自己的显示数据，不是 Apple 私有数据库或音频缓存。目录包含持久任务、分页检查点、逐条状态、安装 salt、库实例代次和按账号/语言隔离的显示记录。

按资源字段组使用 staging、文件 fsync、原子替换和尽可能的目录同步。强制刷新不先删除旧值。单写者锁和主进程 gate 避免宿主次级进程抢占写入。每段异步结果检查 job、账号、策略代次、资源身份和取消状态；显示 getter 只查内存，不在 UI/音频线程等待网络或遍历磁盘。

已实现开始、分页扫描、暂停、继续、取消、失败/缺失重试、重新扫描新增内容、强制刷新和恢复官方原始显示。继续任务采用界面当前选择的网络策略并持久保存。进程重启后任务恢复为暂停，用户可从检查点继续；恢复原始显示不依赖账号联网成功。

资料库 reset 只观察、不发起。先撤销当前投影，再持久化小型 reset intent；下次准备阶段先更新库实例 UUID，再消费 intent，覆盖正常 reset 后立即进程退出的窗口。如果 context 不可用或存储完全不可写，当前进程停用投影并报告 `RESET_PERSIST_FAILED`；无法把未能写入的失败状态承诺为跨进程持久保证，也不阻断 Apple 自己的账号/库操作。

容量上限为 64 MiB，没有普通 LRU 或为新结果腾空间而静默淘汰已下载元数据。空间不足报告部分完成，旧有效记录保留。旧任务历史也占容量；本阶段尚未提供只清除模块缓存的独立管理入口。所有保留版本均可从 files 冷读，但这只构成存储能力，**不构成 Apple 下载列表/播放页真机离线验收已经通过**。

## 5. 已接线的显示边界与尚未接通的范围

已安装的投影边界是普通 Song/BasePlaybackItem、LibraryMediaItem 和 StoreMediaItem 的标题/艺人/专辑相关 getter，并在从 playback item 转换为存储模型时保留原值读取。只在主线程的受支持 getter 应用投影；不修改原模型字段、playback ID、媒体 URL、下载源、媒体库主键、音频或 DRM。

对已观察到的普通 Song 对象发送有界、合并且带尾随的属性变更通知。它证明模块发出了重读请求，不证明页面已经重绑。歌词、系统通知/锁屏、后台读取、所有播放队列/迷你播放器特殊路径、专辑/艺人独立资源和全部 Recycler/binding 路径尚未形成覆盖验收。不会全局 hook `TextView.setText`。

未完成的主要要求：

- 云端未同步资料库的完整枚举与本机索引对账。
- 全部可识别旧缓存索引、指定歌曲/专辑/歌单成员扫描。
- 跨地区可靠 equivalents 与发行版消歧；独立艺人/专辑资源的完整投影。
- 官方歌词原文脚本、译文、注音分离选择及离线 TTML 缓存重建。保留的旧 ViewModel 偏好仍明确标为实验，不计入本阶段闭环。
- 所有页面、播放队列、通知/锁屏的读取与重绑定；本地搜索、排序和分组。
- 逐字段可用性/来源回退的完整 UI；当前没有可靠证据时只报告语言未核实。
- R01–R18 的 LSPosed 真机、真实账号联网、USB 持续播放和冷启动断网验证。

## 6. 可重复验证及证据分级

| 验证入口 | 实际证明范围 | 不证明什么 |
|---|---|---|
| `tools/audit_content_language_apk.py` | 原始 DEX 下层覆盖 `l` 的既有失败原因 | 修复在 LSPosed 已执行 |
| `tools/audit_content_language_host_source.py` | 两个已知 APK 的真实 ABI、调用/来源分支指令事实 | native 库/授权请求实际可用 |
| `ContentLanguageSourcePolicyTests` | 协商、原始来源筛选、身份与分页决策 | 真实资料库库存完整 |
| `ContentLanguageCacheTests` | 生产 Store/Runner 的磁盘持久化、恢复、竞态、容量和关联保护 | Android 宿主离线显示 |
| `test_content_request_fixtures.py` | 实际模块 callback 在模拟 host 中的 namespace/assembler/client 行为 | 实机 Hook、线上 wire/服务端目标语 |
| `test_content_display_fixtures.py` | 实际投影 callback 的身份、原值保护与刷新请求 | 所有实际页面已重新绑定 |
| `test_content_runtime_fixtures.py` | 生产 Runtime + 实际磁盘配合可控 source 的竞态与恢复 | Android 生命周期或真实账号执行 |
| `bash build.sh` | 现有回归、新回归、完整模块构建、图标与 APK 检查 | USB 硬件或语言端到端验收 |
| `bash tests/android/build-test.sh` | Android 测试 APK 可构建 | 测试已在设备执行 |

具体本轮结果记录在 `docs/evidence/content-language-stage-validation.json`。可重复命令：

```sh
python3 tools/audit_content_language_apk.py \
  /home/canxin/Git/android_research/apks/apple-music-xiaomi.apk \
  /home/canxin/Git/android_research/apks/apple-versions/apple-music-6.5.3.apk \
  --output build/content-language-stage/host-overwrite-audit.json
python3 tools/audit_content_language_host_source.py \
  /home/canxin/Git/android_research/apks/apple-music-xiaomi.apk \
  /home/canxin/Git/android_research/apks/apple-versions/apple-music-6.5.3.apk \
  --output build/content-language-stage/host-source-audit.json
bash build.sh
bash tests/android/build-test.sh
```

不启动模拟器，不安装 APK、不请求账号密码/验证码/Token、不读取或外传真实认证值。诊断只包含计数、标签、路径模板和状态，不导出资料库名称或歌词。未修改 USB route/output revision、播放所有权、音量路由、Sound Check 或前后台保活逻辑。
