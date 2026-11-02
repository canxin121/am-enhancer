> **2026-11-02 后续安装追记：** 用户随后要求安装，并明确同意卸载旧 AM Enhancer 模块。已按正常 Android 流程仅卸载模块、安装 d235 新包，回拉 APK 的 SHA 与签名校验通过。Apple Music 新进程 PID 16827 有 533 条事件同时匹配完整源码提交与 BuildStamp，确认实际加载。未卸载或清除 Apple Music，也未使用模拟器。用户已在设备上操作模块启用及语言地区设置，不将这些点击归因于助手。Top Songs 的页码、滚动和重试功能仍待用户测试。下文此前“只构建、不安装”的边界已被后续明确授权更新。

私有安装与加载回执位于 `build/device-live/top-songs-reinstall-d2350925c6ac-1793603918/installation.json` 与 `activation-check.json`。源码提交仍为 `d2350925c6acffc398bbed41176bf03907022e87`，APK SHA-256 为 `5419d7445d681ee1ac8a2d08788af7746f7c1d7300e52ac7261bde7fd45a36c7`，BuildStamp 为 `4e7d65c776fb746ec8bfd6aaff7299465a3a4c86bc437ed6a46a00f43fc0fd3d`。

# 当前页名称刷新与重试：实现与验证记录

> 2026-11-02。源码已提交为 `d2350925c6acffc398bbed41176bf03907022e87`，该提交包含 11 个文件。实现、代码回归、原始 APK 静态 ABI 审计、隔离完整构建及签名校验均已完成。用户最新要求是修改代码、构建后由用户自行真机测试：本轮不启动模拟器、不操作手机、不自动安装。最终验收状态为 **USER_TEST_PENDING**，不能把代码回归写成真机页面已经通过。

构建和交付回执见 [top-songs-refresh-build-check.json](evidence/top-songs-refresh-build-check.json)。已安装的 1d2f 艺人来源修复属于上一阶段，不能代替本提交的验证。

## 问题与定位

用户报告 Top Songs 中有些译名一直不在当前页更新，退出重进才显示，并报告刷新时滚动位置发生重置。此前横向 Top Songs 的 `com.apple.android.music.e1` 模型冻结了标题及副标题，没有被已有行更新路径完整覆盖；纵向分页列表的 `F0` 同样冻结文本，原 PAGED 刷新路径会请求强制模型重建。

旧 HostRuntime 每 2 秒重读配置，同 revision 仍会进入 Runtime 维护。因此不能将原因简化为“完全没有维护重试”。当前行是否被正确观察、补取结果是否写回仍属于该行的标签，以及重试是否使用独立到期调度，都影响结果能否留在当前页面显示。

旧分支触发 forced build 已由合成回归直接观察；用户报告的实际滚动重置与本次新包的真实滚动表现仍需用户真机确认。

## 已实现的当前行更新

### 横向 Top Songs：e1

新路径使用当前 e1 模型、回调、Artist 控制器、当前父对象的 `top-songs` relationship 及其成员列表，证明当前行仍指向同一个 MediaEntity。模型、binding、root、冻结原文、回调及来源代次必须继续匹配，才能更新既有 binding 的标题／副标题变量。

普通绑定、差量绑定和延迟 binding 执行都保留相同的归属检查。新增 `H(com.airbnb.epoxy.u)` 与 `z(Object)` 解绑钩子，按 `l$a.a` 撤销旧绑定；root 的普通 `getTag()` 必须指向当前 binding，不把带 key 的另一类 tag 当作同一证明。记录使用有界弱引用，不把离屏模型保留为重放请求的授权。

### 分页歌曲：F0

新 `ContentLanguagePagedRows` 对 F0 与宽／窄两种 `Wc`／`Xc` binding 分别核对精确 ABI。当前 RecyclerView、adapter、controller、factory、adapter position、当前位置模型及 callback owner 必须保持一致；旧模型、错误位置、回调或 factory 漂移均不能继续认领标签。

只更新已归属的标题与副标题变量，保留模型、排名、封面和宿主交互。解绑与异常会撤销记录；差量绑定只能在仍满足同对象与原文约束时继承现有显示。此显示归属不替代 Runtime 的账号、语言、source alias、完整原文组或官方素材证明。

### 保留滚动与保守回退

Render 只在**当前所有可见子行都通过独立归属检查**时，跳过该次 PAGED forced build 并更新现有标签。它没有永久关闭宿主的模型重建。

| 当前证据 | 行为 |
|---|---|
| 当前分页可见行全部由有效 F0 绑定覆盖 | 原地应用已证明的名称，不为该次缓存刷新强制重建分页模型；横向 e1 由其独立绑定更新 |
| 未知行、部分覆盖、身份漂移、失效 binding 或不支持的 ABI | 保留原宿主刷新回退，不把局部成功扩大成整页授权 |
| 首次观察时已经隐藏、且模型冻结了旧语言内容的特殊路径 | 保守回退，不凭未观察到的历史推断标签归属 |

正常可见 e1／F0 行的原地更新是本轮代码实现与合成回归的目标；不同真实页面、首次隐藏路径及实际滚动效果尚未由本提交的设备测试证明。

## 当前对象重新观察与重试

`ContentLanguageRenderHooks.reobserveAttached()` 合并主线程通知，只重新读取当前仍附着且身份有效的对象。它包含受约束的搜索行及分页行观察，不通过增加刷新 serial、请求整页模型重建或全局 Compose invalidation 来推进重试。已经离屏的旧任务不会直接重放。

| 情况 | 调度与处理 |
|---|---|
| 当前可见元数据的普通暂时失败 | 本次失败完成后等待 1、2、3、5 秒；之后持续每 5 秒，没有次数上限 |
| 同一项请求或 supplement 仍在执行 | 去重，不因到期通知并发重发同一项 |
| 补充字段失败 | 保留已成功的主标题；按原始任务 sequence，从补充操作实际结束时间重新计算等待 |
| 成功或终态来源拒绝 | 不进入普通自动重试；完整成功保留原 10 分钟 admission 冷却 |
| supplement 容量拒绝／淘汰 | 独立 30 秒 getter 冷却；晚淘汰至少保护到实际 deferral 后 30 秒。精确真实可见对象在容量可用时仍可立即恢复 |
| 无网络或网络状态读取异常 | 计时器检查保留 30 秒间隔，避免到期记录导致秒级空转 |
| 后台资料库维护及默认／歌词队列 | 保留独立节奏，未被当前可见元数据的快节奏一起缩短 |
| 宿主尚未就绪 | 保留既有短准备重试；超过原有 8 次快速准备预算后仍为 30 秒回退，未改成普通内容失败节奏 |

单个最早到期计时器按当前在线对象的真实期限调度；一个已隐藏对象到期后，不得把另一个剩余 500 毫秒的对象拖延 30 秒。已释放的记录保留尝试历史，但不会重复唤醒隐藏对象。旧 supplement 或旧容量 deferral 不能结算或推迟更新任务的 sequence。

本轮没有改变 HTTP 超时。上述秒数是一次请求失败完成后的等待，不表示超时中的请求会在 1 秒后被替换。当前来源路径没有可核验的 `Retry-After` 传递接口，本轮没有新增该响应头支持。

## 已执行的代码回归

以下均为主代理实际在 Mac 执行并确认的结果。JVM fixture 编译真实生产类，以合成 Android／宿主边界验证控制流；它们没有启动 Android 模拟器，也不等同于 LSPosed 注入或真机视觉验收。不同入口可能包含重叠用例，不把各行数字相加为独立测试总数。

| 验证组 | 实际结果 |
|---|---|
| Runtime／磁盘完整套件 | 701 项通过；失败隔离另 31 项通过，exit 0 |
| 自动资料库维护 | 首进程 14 项、重新启动的独立进程 35 项通过 |
| Runtime 高并发 | 两模式分别 39／41 项通过 |
| 快速重试与容量定点 | 89 项通过，覆盖 1／2／3／5／5／5 秒连续失败后成功、补字段结束时间、旧 sequence 隔离和容量边界 |
| e1 Top Songs | 65 项通过；原有可见行套件 59 项通过；版本／构建拒绝门禁各 2 项通过 |
| F0 分页行 | 普通与 attach 两种入口各 78 项通过；版本／构建拒绝门禁各 3 项；broken ABI 另 3 项通过 |
| Render | 224 项主断言通过；另五组门禁为 10／10／10／13／11 项通过 |
| Library Display | 96 项通过；两组门禁各 7 项通过 |
| 原始 6.5.3 APK 静态 ABI | 63 项全部通过，exit 0；`runtimeProven=false` |

完整回归发现并处理了两处不同性质的问题：

- **容量实质回归。** 64 项 supplement 场景中，早期 primary 的 1 秒期限已过，旧淘汰路径沿用过期期限，离屏 getter 因此多发一次请求。修复增加独立容量冷却，原 `expected=96 actual=97` 断言完整保留。新增测试明确先跨过 1 秒再淘汰，不能靠冻结整个容量场景掩盖问题。
- **旧测试错误归因。** 主机就绪测试把所有重新观察计数都视为 HostNotReady 通知，而普通 1 秒计时器现在也合法使用同一入口。保留 IOException 场景，改查真实 `visibleHostWaits`、`readinessWakes` 和 `readinessTimer`，同时验证普通期限的 999／1000 毫秒边界；没有为这一断言修改生产错误分类。

## 已执行红测与版本边界

| 红测 | 实际失败事实 | 适用边界 |
|---|---|---|
| `fast-red` | 旧 Runtime 的首个 30 秒期限比期望 1 秒晚 29 秒 | 使用容量修正前的 fixture；不能声称最终 fixture 原样直接比较了旧 Runtime |
| `horizontal-red` | 旧 VisibleRows 收到迟到译名后仍显示原文 | 较早的横向行 fixture；最终版本后来增加解绑与其他负例 |
| `paged-red` | 不安装分页 hook 时，首次绑定没有产生所需的 owner 观察 | 证明当前行观察依赖真实生产 hook |
| `render-page-red` | 旧 Render 仍调用 forced build，`actual=1`、`expected=0` | 当前可见行已全部归属的合成场景 |
| `render-reobserve-red` | 旧重新观察入口没有包含已归属分页行 | 对照新入口所要求的观察覆盖 |

这些是已经执行的行为失败，不是因缺类、签名不兼容或编译失败凑出的红测。较早红测与最终完整绿色套件分别保留，不混称同一份最终 fixture 的一次统一对照。

## 静态 ABI 证据

[audit_content_language_top_songs_abi.py](../tools/audit_content_language_top_songs_abi.py) 使用 Python 标准库直接读取 DEX 表，核对 e1／F0 相关类继承、字段和方法的完整 descriptor、声明类及修饰符。原 APK SHA-256 固定为：

`94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733`

主代理实际执行所得 63 项均通过。私有回执位置为 `build/device-live/artist-refresh-20261102/top-songs-abi-audit.json`。工具只输出脱敏 ABI 事实和 hash，不提取或保存 Apple 实现。

该审计不证明运行期 binding、当前 owner、译文正确性或滚动位置。设备框架提供的 `ViewGroup.getChildCount/getChildAt` 定义、变量 ID 420／402 的行为含义也不由这些 DEX 表检查单独证明。报告的 `runtimeProven=false` 与 `USER_TEST_PENDING` 保持不变。

## 构建与用户测试状态

| 阶段 | 当前记录 |
|---|---|
| 源码 | `d2350925c6acffc398bbed41176bf03907022e87`，11 文件提交 |
| 代码回归与原 APK ABI | 上述实际结果通过 |
| 隔离完整构建 | COMPLETE_UNSIGNED，exit 0，479 秒；测试 APK 仅组装、未执行 |
| BuildStamp | `4e7d65c776fb746ec8bfd6aaff7299465a3a4c86bc437ed6a46a00f43fc0fd3d` |
| 已签名 APK | `build/releases/AM-Enhancer-0.1.0-d2350925c6ac-signed.apk`，5,229,067 字节 |
| APK SHA-256 | `5419d7445d681ee1ac8a2d08788af7746f7c1d7300e52ac7261bde7fd45a36c7` |
| 签名与候选校验 | v2／v3 密码学校验、16KiB ZIP／ELF、源码与 BuildStamp、32 条目／30 受保护载荷／17 图标全部通过 |
| 自动覆盖安装、模拟器、助手操作设备 | 本轮不执行；不是等待连接后自动继续的动作 |
| 新包真机验收 | **USER_TEST_PENDING**，由用户自行测试 |

构建回执：`build/device-live/isolated-d2350925c6ac/receipt.json`。签名独立核验回执：`build/releases/AM-Enhancer-0.1.0-d2350925c6ac-verification.json`。签名证书 SHA-256 为 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`，与此前 1d2f 使用的现有开发证书一致；本轮没有为此重新读取手机。主模块完整构建及测试 APK 组装完成，交付胶囊保留已归档基础包的 native／bridge／资源字节，仅替换 DEX 与构建信息。

外置项目磁盘曾短暂断开，之后恢复并核对了工作区，已不再是当前构建的阻塞。手机是否连接不影响本轮“构建后交给用户测试”的交付边界。

尚待用户验证的是：横向 Top Songs 与分页歌曲中的迟到译名是否在当前页显示、更新时是否保持滚动位置、短暂失败后的恢复，以及未知／部分覆盖页面是否正确保留宿主回退。这里列出的是待测范围，没有任何本提交的设备 PASS 记录。

## 证据管理与上一阶段

仓库仅保留实现、合成回归、脱敏验证事实和已核实的构建标识。原始日志、UI 树、完整官方正文、Apple 反编译实现、APK 与签名材料继续留在私有／忽略目录。

上一阶段已安装的艺人来源修复见 [艺人名称与官方简介](CONTENT_LANGUAGE_ARTIST_NAMES.zh-CN.md) 及 [艺人设备记录](evidence/artist-language-device-check.json)。其 1d2f 历史测试事实保持原样，交付状态补记为用户测试新包；1d2f 热进程结果不转移给 d235092 的 Top Songs 刷新改动。
