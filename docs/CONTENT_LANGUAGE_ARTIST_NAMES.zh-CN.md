# 艺人名称与官方简介：来源修复与阶段验收

> 状态：阶段验收记录，2026-11-02。`1d2f126` 已完成完整构建、签名校验、同证书覆盖安装；热进程中，英文查询的 TOP／ARTISTS 卡片、艺人详情标题和官方中文简介均已通过实机观察。冷进程只确认配置及详情标题，简介未取得前景可见证据。后续 Top Songs 刷新修复已完成代码、构建与签名，源码为 `d2350925c6acffc398bbed41176bf03907022e87`。用户最新要求仅交付代码和构建包，由用户自行真机测试；本轮设备验收状态为 **`USER_TEST_PENDING`**，助手不继续安装或操作手机，也不启动模拟器。此前 Mac 外置项目磁盘及 USB 手机同时断开是历史执行阻塞，现已不作为本轮构建交付的阻塞条件。`1d2f126` 的实机 PASS 仅限下述历史证据，不能转用于新刷新包；中间候选 `6b4daf2` 的详情失败完整保留。

## 现象与已确认的原因

在 Apple Music 6.5.3 / 1599、统一设置为 `zh-Hans / CN`、revision 14 的定点观察中，搜索艺人卡片和艺人详情标题仍为 `Kenshi Yonezu`，歌曲副标题已经出现中文艺人名。详情页可见简介为 589 个字符、CJK 字符数为 0。这些是旧包的故障观察，不是最终补丁的验收结果。

普通目录请求仍遵循账号 storefront 的语言能力；展示地区 CN 不会把账号 storefront 改成中国区。宿主请求不能直接取得目标语言，并不等于模块的同资源官方补取没有目标素材。此次还发现了一个独立问题：在线 Artist 对象附带资料库属性和 PID 后，被当成资料库原文来源进行校验。相同艺人 ID 的目录英文原名与资料库中文原名不同，完整原文组校验正确地拒绝了替换，但选择的来源路径不正确。

实机曾记录 `identity_match=true`、`baseline_mask=6` 和 `COLLECTION_ORIGINAL_GROUP_MISMATCH`。这个组合表示资源身份一致、标题原文没有匹配；不能解释成可以跳过完整原文校验。中间包 `d6a9436` 已观察到明确 FALSE 来源的对象出现 `PROJECTED`，新详情对象仍是 unknown 来源并携带 `ArtistLibraryAttributes`，名称／简介仍有 `SOURCE_UNAUTHORIZED`。中间包结果没有覆盖最终搜索首显或详情闭环。

## 中间候选 6b4 的实际结果

源码 `6b4daf28d309b8240e41c771cec96553f35e4388` 的候选已完成签名、覆盖安装和实际注入。当前提供给本草案的 BuildStamp 前缀为 `2785fc64`，APK SHA-256 前缀为 `37e90cdf`；完整标识与安装回执需在候选历史中补齐，不能用前缀冒充完整 hash。

实际以“米津玄师”进行中文查询时，TOP 和 ARTISTS 两类卡片标题均为中文；进入详情后标题仍为英文。此观察限于这次中文查询，不替代英文查询的首显验证，也不能仅凭中文卡片推断来源 scope 已触发。该候选的简介没有在本次新增回执中单独记录，不能沿用更早包的 589 字符观察作为本候选结果。

私有设备回执 `6b4daf2-device-partial-summary.json` 已分别记录 TOP／ARTISTS 中文标题 PASS 与详情英文标题 FAIL。这是中间候选的部分验收，不会填入新候选的最终页面结果。

该 6b4 进程的 Origin 诊断为 `MERGE_CALLER_UNVERIFIED`。6b4 使用调用栈识别实际合并 caller，未知动态框架栈使该 gate 拒绝授权。它保留了拒绝不可信来源的边界，但没有完成详情页修复；已通过的合成回归不能覆盖这次真实动态调用链。

## 1d2f 的实际交付与页面结果

以下为父代理在 Mac 上执行并报告的同一候选回执；没有提供的完整私有回执路径在 JSON 中继续留空。

| 标识／操作 | 已记录值／结果 |
|---|---|
| 源码提交 | `1d2f126371baf5c9d3ef8f866cfd3bf7572b4ebd` |
| BuildStamp | `16df091781191800eb27eb75a849bd54e4083086c96e81bb2da0766ee7a508c1` |
| 签名 APK SHA-256 | `e13442b7fe1618ab3198602908156de64a917325da560d1adbdfb8691b12b4e3` |
| 完整构建、候选校验、同证书覆盖安装 | PASS |
| Origin 定点回归 | 161 项功能断言＋30 项 ABI 拒绝断言通过 |
| 热进程 | PID `29828`；session `af282001d12df161` |
| 实际设置 | revision `14`；语言 `zh-Hans`；展示地区 `CN` |
| 本次目标资源诊断引用 | HMAC `1ccb9c2298181594e2c960dd`，仅用于当前证据关联 |

在英文查询 `Kenshi Yonezu` 下，`scope-top-results` 和 `scope-artists` 两次观察中的 TOP 与 ARTISTS 卡片均显示“米津玄师”；`scope-profile` 的详情标题同样显示“米津玄师”。当前热进程日志重复出现 `RETAINED_CATALOG_ARTIST`，对应简介出现 `PROJECTED`、`baseline_mask=7`、`changed_mask=1`。这些记录共同支持此次名称和简介的来源授权与实际展示；没有采到 `source=repository_overlay` 的 retained 捕获事件，因此不声称直接观察了这一特定 hook 分支的执行。

`scope-about` 可见官方中文简介为 **834 个字符，其中 CJK 字符 576 个**。展开后的 `scope-bio-expanded` 文本与展开前一致，渲染文本 SHA-256 均为 `59227966cbfbbc47907a3e2d27b2b2601a02583a0b0deb3fa34db6e2b627b53f`；文本 bounds 从 `[32,332][688,565]` 扩大到 `[32,332][688,1360]`。这是渲染文本证据，不是原始 HTML 的 hash；不在文档中保存完整官方简介。

冷进程 PID `5761` 已确认配置及艺人标题通过。该次取证时用户操作使全屏歌词位于前景，UI XML 中残留的后台艺人节点不能当成可见简介，所以冷启动简介状态仍为 **未验证**。

用户随后提出的 Top Songs 当前页刷新问题单独记录在 [刷新实现与验证记录](CONTENT_LANGUAGE_REFRESH_PROGRESS.zh-CN.md)。本节的 PASS 限于上述候选、进程和实际页面，不扩展到该后续问题、所有艺人或离线场景。

## 三种受约束的目录来源

### 1. 宿主明确标记的目录 Artist

仅对精确的非 Library Artist 类、`type=artists`、有效自身目录 ID，且宿主来源标记明确为 `Boolean.FALSE` 的对象使用目录来源。`null` 不等于 FALSE：真实 `Artist(ArtistCollectionItem)` 转换也可能使用普通 Artist 类、目录形状的 ID 和空来源标记。

目录路径使用显式 `catalog:artists:<id>` source，后续仍必须通过当前账号、语言命名空间、完整原文组及 source 授权。携带 PID、类名、属性子类或相同名称本身都不会授予目录来源。

### 2. 搜索构建与当前行绑定

搜索首次构建从当前控制器的聚合响应验证对象引用；分页时不能只看本次传入的新页。实际行绑定则从当前模型的回调取得控制器和艺人对象：

| 行模型 | 当前回调 | 受审计分支 |
|---|---|---|
| `y9.g`，原文对象在 `y9.f.x` | `S` → `C5.t` | `a=1`；捕获同一个 owner 和 SearchResults 控制器 |
| `y9.m`，原文对象在 `y9.l.x` | `Q` → `collection.mediaapi.fragment.p` | 构造时固定 `a=1`；不扩大到其他 default 分支 |

两类实际 `I(c)` 都现场读取当前对象标题，因此现有可见行 REBIND 可以消费新缓存，无需重放 `setData`。证明只存在于同步构建／绑定 scope 中，每次查询复验当前回调实例、捕获对象、行对象、控制器、响应、数据列表、原始 Attributes／ID／完整原文组和代次。没有全局按名称或 ID 猜测的 owner 映射，没有额外刷新循环，也不改写宿主的来源标记。

当前已识别的搜索上下文具有三态：unknown、positive、negative。资料库搜索、非成员、错误回调及调用中的来源漂移产生 negative，优先否决旧的明确 FALSE 或 retained origin。普通 owned-render 包装只屏蔽外层搜索证明，保留该对象自身独立成立的来源；它不是资料库来源的判据。

### 3. 目录对象附加资料库属性时保留原点

详情页可能先获得目录 Artist，随后把资料库属性附加到同一个对象，因而出现 PID，而来源标记仍为 null。Origin helper 需要在已审计的同步装饰边界证明该对象在装饰前已经属于目录来源，并核对装饰后仍为同一 owner、Attributes、ID、类型和完整原文组。

已审计两处时机：

- `ArtistViewModel.mergeFavoriteAttributes`：为当前数据对象附加资料库属性。
- 更早的 `A8.C.q → d`：`q` 把目录 owner 作为第一参数、native 对象作为第二参数交给 `d`；`d` 在同一 owner 上设置 native decorator，保持 Attributes 对象并返回同一 owner。Artist 的 contentType 6 不进入后续 native 名称覆盖分支。

后一处说明 favorite hook 可能已经太晚。6b4 的 setter＋调用栈 gate 作为失败的中间候选保留在历史中；当前替代方案直接 hook 已审计的 `A8.C.d`，为每次实际同步调用建立 scope，不再根据动态栈中的桥层名称猜测 caller。

每个 scope 核对 target、native 输入和预期 decorator 的对象引用。setter 只接受当前 scope 中同一个 target 和精确的 decorator，并继续检查原始 Attributes、ID、类型、完整原文组与 `sourceGeneration`。进入合并方法本身不等于已授予目录来源；原有装饰器、PID、未知原文或过期 epoch 仍不能绕过证明。

协程恢复仅接受原 DEX 已确认的形状：精确 `A8.m`，其中 `a` / `b` 为恢复的 target／native 输入，`k` 为 label；恢复高位必须置位，低位 label 为 1–5，且 `d` 的前四个普通参数均为 null。其他 continuation、label 或参数组合不得借用此恢复路径。新增 8 项原 DEX 检查已通过，仍属于静态 ABI 证据。

每次调用返回时，包括返回 `SUSPENDED`，立即释放本次同步 scope；后续恢复调用重新读取、建立并验证自己的 scope。ThreadLocal 不跨挂起保留，也不会把来源转移给相同 ID 的另一个对象。实现提交为 `1d2f126371baf5c9d3ef8f866cfd3bf7572b4ebd`，161 项功能断言和 6 组各 5 项 ABI 拒绝检查已在 Mac 通过；`isolated-1d2f126371ba` 已完成构建、校验与同证书安装。热进程已观察到 retained origin 被展示路径采用以及中文详情结果，但没有特定 `repository_overlay` 捕获事件，二者的证据范围仍分别记录。

Origin 记录以弱对象引用及 `sourceGeneration` 约束生命周期。普通显示缓存发布不应抹去来源；账号／策略代次、对象、属性、原文、来源标记或 decorator 变化则必须撤销。不能把已有装饰器、PID 或空标记单独当作目录原点。

## 缓存、简介与保留的边界

`visibleCached` 不能因为请求 source 恰好是规范目录 ID，就绕过 `allowsSource` 提前报告缓存就绪。同原文组的资料库条目需要经过已有证明与激活路径，将验证过的目录 alias 加入该组；不同原文组不能合并旧字段或旧简介。

简介替换同时要求当前资源、账号、阅读语言、授权 source、完整名称原文组，以及官方原始简介的精确基线。原始 `getArtistBio()` 可能包含 HTML；UI 上的 589 字符是宿主渲染后的文本，不能直接用它的 hash 去验证原始 HTML 基线。可见 CJK 字符增加也不能单独证明简介属于正确资源。

本次保持统一的“语言＋地区”产品设置；没有新增艺人专用语言选项、机器翻译、资料库标签写入或播放资源重定向。官方缺少目标名称或简介时保留宿主原文；不能承诺所有艺人或所有地区都有中文介绍。

## 已记录的验证及证据范围

下表保留已记录的 Mac 执行结果，不累计重复 case 的断言数。6b4 的结果与同步 scope 更新后的 1d2f 回执分别记录。

| 验证 | 已记录结果 | 证据范围 |
|---|---|---|
| 新 Display scope 用例指向 d6 旧生产 | 预期的行为断言失败 | 真实新回归，未改期望制造失败 |
| 新 Search source 用例指向 d6 旧生产 | 预期的未点击首显断言失败 | 合成宿主控制流 |
| Display 默认完整套件 | 357 项＋3 项 ABI 通过 | 生产回调与合成宿主 |
| Render 默认完整套件 | 175 项及原版本／延迟门禁通过 | 生产 scope、来源漂移与刷新生命周期 |
| Runtime 目录 alias 定点回归 | 29 项通过，旧生产对应回归失败 | 同原文 alias 授权与不同原文隔离 |
| 搜索反射 ABI | 原始 APK 对应 DEX 的 25 项契约通过 | 静态契约，不是 runtime／视觉证明 |
| 更早合并路径 ABI | 8 项通过，`runtimeProven=false` | 合并静态报告中的 `artist-merge-abi-audit.json` |
| 合并恢复形状 ABI | 新增 8 项通过，静态报告仍为 `runtimeProven=false` | 精确 `A8.m.a/b/k`、恢复高位、label 1–5 与四个 null 参数；不能由页面 PASS 推断每个恢复分支被执行 |
| 6b4 Origin helper 回归 | 115 项＋4 组各 5 项 ABI 拒绝检查通过 | 中间候选的 repository/favorite 装饰、调用栈 gate、异常撤销与弱引用寿命 |
| 新同步 scope Origin helper 回归 | 161 项＋6 组各 5 项 ABI 拒绝检查通过 | `1d2f126`；独立于 6b4 的 115 项结果 |
| 6b4 构建与交付 | 已构建、签名、安装、注入；详情未修复 | 候选历史，不能记为最终页面 PASS |
| 1d2f 构建与交付 | 完整构建、校验、同证书覆盖安装 PASS | 精确源码、BuildStamp、APK SHA 和热进程信息见本节前表；未提供的私有文件路径不猜写 |
| 1d2f 热进程页面 | 英文查询两类卡片、详情标题、中文简介及展开 PASS | PID `29828`、session `af282001d12df161`；同目标资源 |
| 1d2f 冷进程页面 | 配置、标题 PASS；简介未验证 | PID `5761`；全屏歌词处于前景，后台 XML 节点不计可见验收 |
| 早期当前页重试定点回归 | 旧 Runtime 精确红测；当时新 Runtime 42 项通过 | 父代理在 Mac 执行的历史阶段结果；后续最终回归及 d235 刷新包构建、签名已完成，设备验收为 `USER_TEST_PENDING`，详见刷新实现与验证记录 |

三组原始 APK 静态契约共 **41 项（25＋8＋8）**，结果已汇入 [content-language-artist-abi-audit.json](evidence/content-language-artist-abi-audit.json)。该报告固定宿主 APK SHA-256，三组均为通过，`runtimeProven=false`；它不替代新候选的实际注入与页面验收，也不与合成 fixture 的 30 项 ABI 拒绝检查混算。

完整构建曾发现旧 Library Display fixture 覆盖 `y9.f/l` 时遗漏 `x` 字段。兼容修复只补了测试桩的 typed `MediaEntity x`，保留新 `g/m` fixture，生产代码没有因此改变；该套件已单独通过 96 项及两组各 7 项版本门禁。这份定点执行结果予以保留，1d2f 完整构建另有已通过回执。

对应代码与用例：

- [DisplayHooks](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageDisplayHooks.java)、[RenderHooks](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageRenderHooks.java)、[ArtistOriginHooks](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageArtistOriginHooks.java)、[Runtime](../app/src/main/java/cn/cxits/amenhancer/ContentLanguageRuntime.java)。
- [Display fixture](../tests/test_content_display_fixtures.py)、[Render fixture](../tests/test_content_render_fixtures.py)、[Origin fixture](../tests/test_content_artist_origin_fixtures.py)、[Runtime fixture](../tests/test_content_runtime_fixtures.py)、[Library Display fixture](../tests/test_content_library_display_fixtures.py)。

## 历史实机证据口径与本轮交付状态

已将上述 1d2f 结果填入 [artist-language-device-check.json](evidence/artist-language-device-check.json)，保留 6b4 候选历史。历史未执行项保留 `NOT_RUN`／未验证状态；没有提供的具体路径、原始 markup hash 或回拉 APK hash 保留 null。后续刷新补丁已完成独立构建与签名，但尚无新版实机验收，不能继承 1d2f 的 PASS。

| 本轮刷新包 | 已记录值／状态 |
|---|---|
| 源码提交 | `d2350925c6acffc398bbed41176bf03907022e87` |
| BuildStamp | `4e7d65c776fb746ec8bfd6aaff7299465a3a4c86bc437ed6a46a00f43fc0fd3d` |
| 签名 APK SHA-256 | `5419d7445d681ee1ac8a2d08788af7746f7c1d7300e52ac7261bde7fd45a36c7` |
| 签名 APK 路径 | `/Volumes/Rc20/Projects/am_enhance_project/build/releases/AM-Enhancer-0.1.0-d2350925c6ac-signed.apk` |
| 构建、签名 | 已完成；详细回执由 [本轮构建检查记录](evidence/top-songs-refresh-build-check.json) 单独记录 |
| 新版实机验收 | `USER_TEST_PENDING`，由用户自行测试；助手未安装本轮候选 |

以下是历史实机证据的判读口径，供之后核对用户提供的新版结果；它们不构成助手继续安装、ADB 取证或操作手机的任务清单。

1. 每份实机证据绑定其源码提交、BuildStamp、APK SHA 与实际进程。历史安装、回拉校验及注入记录只证明对应候选；相同版本号或新包已签名不能证明新版已经运行。
2. 配置证据区分语言、展示地区、revision 和账号 storefront，避免把 CN 展示地区当成账号身份。
3. 搜索首显证据区分实际搜索结果类型、进入卡片前的可见标题及对应来源事件；未访问的另一种结果类型不继承通过。
4. 同一艺人的详情标题与简介分别验收。新的详情 owner 需要其自身来源证明；搜索对象的通过不能自动授权新对象。`RETAINED_CATALOG_ARTIST` 关联限于对应进程和资源。
5. 简介证据区分可见长度、CJK 数、脱敏 hash 与素材状态，并保留原始 HTML 和渲染文本的区别。缺目标素材、原文基线拒绝、source 未授权和绑定未刷新分别记录，不统一写成“没有中文”。

用户最新要求代码与构建交付，真机测试由用户自行完成；此前允许助手安装的授权不再作为本轮后续操作依据。手机重新连接也不触发助手安装或设备操作。早前磁盘／手机断连及当时仅部分源码已同步的情况仍作为历史阶段事实保留，不能描述成当前构建阻塞。原始设备日志、UI 树、完整官方简介、Apple 反编译实现、凭证、APK 和签名材料留在私有／忽略目录，不写入此脱敏证据。

## 对现有文档的建议增补位置

- `CONTENT_LANGUAGE_UNIFIED_SETTINGS.zh-CN.md`：产品行为中补充“名称与官方介绍分别按当前对象来源和官方素材证明显示”；新增一个艺人来源修复小节并链接本文。现有“最终真机交付”明确属于 `7760ca2` 歌词包，不能把它改写成本次艺人包的结果。
- `AM_ENHANCER_NEXT_AI_HANDOFF_2026-10-30.zh-CN.md`：交付段记录本轮源码、BuildStamp、签名 APK 与构建回执，并标明 `USER_TEST_PENDING`；以下 1d2f／6b4 内容作为历史保留。新版未由助手安装、未有新版注入或视觉验收，不得将构建交付写成实机 PASS。
