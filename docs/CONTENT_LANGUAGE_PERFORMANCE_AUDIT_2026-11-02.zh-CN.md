# 官方中文补取性能审计

日期：2026-11-02，Asia/Singapore。审计源码：`d2350925c6acffc398bbed41176bf03907022e87`；实机 BuildStamp：`4e7d65c776fb746ec8bfd6aaff7299465a3a4c86bc437ed6a46a00f43fc0fd3d`。开始本轮审计时仓库 HEAD 为 `d6540b65e11b51bf4a399e39aa9a3fac1ac4c5b4`，相较已构建源码的 app/src 与 tests 没有变化。

本轮保持原方案：账号资源身份与播放不改，继续读取 Apple 官方本地化资料用于中文显示。本轮完成代码审查和只读日志分析，没有调整生产参数、修改生产代码、安装新 APK或运行模拟器。新的只读采样没有导航页面、播放、调音量、重启或修改设置。既有回归仅用于确认设计约束，没有把旧回归称为本轮新运行。

## 1. 结论与优先级

**当前最有证据支持的慢点是补字段开始前排队，以及单个资源的来源证明与多轮资料读取。不是所有内容共用一个线程，也没有证据支持先大幅增加所有并发数字。**

同一个新包早前的实际进程里，补字段任务开始前排队达到 **52.741 秒**；执行阶段还存在 **7.607–19.101 秒**的样本。主体 fetch 样本达到 **40.287 秒**。相比之下，采到的三次记录激活仅 **5、8、9 毫秒**，本次缓存恢复为 **18 毫秒**。

首要改进方向：

1. 减少当前界面不需要的补取，尤其姓名列表项的简介。
2. 让已完成当前所需字段的任务不再占住全部补字段执行位置。
3. 区分真实可见行与构建时预读，稳定同屏任务顺序，减少反复重排。
4. 复用首轮已取得的官方文档，减少随后再读同一个 owner 的情况。
5. 分解慢来源证明，并让后台后续文档在前台需求出现时更及时让路。
6. 根据分阶段的等待数据再调并发；暂不把毫秒级 activate 或 16ms 刷新合并当成主要秒级瓶颈。

以上是审计结论和建议，优化尚未实施，也没有声称取得前后对照加速结果。

## 2. 实机证据与适用边界

脱敏数据见 [content-language-performance-audit-20261102.json](evidence/content-language-performance-audit-20261102.json)。原始日志保留在忽略的 build/device-live 下，不进入 Git。

### 2.1 同包较早的前台样本：PID 16827

| 业务阶段 | 样本数 | 最小值 | 样本中位数 | 最大值 |
|---|---:|---:|---:|---:|
| 补字段开始前排队，observed=true | 11 | 5.078 s | 38.871 s | 52.741 s |
| 补字段执行 | 12 | 7.607 s | 11.6985 s | 19.101 s |
| 前台主体 fetch | 7 | 12.728 s | 22.956 s | 40.287 s |
| 专辑 source_verify | 2 | 12.669 s | 12.834 s | 12.999 s |
| activate | 3 | 5 ms | 8 ms | 9 ms |

另有一条 observed=false 补字段排队样本为 21.852 秒，单独保留，不混入第一行。

计时定义已经对照代码：

- `completeVisibleSupplement()` 在进入执行时计算 `started - enqueuedAtMs`，所以 supplement_queue 不含其后的执行耗时。
- promotion 不会重置原 enqueuedAt；observed/rendered 也是调度标记，构建模型时读到的项可能获得该标记。因此 52.741 秒是真实任务入队年龄，不等于证明用户从看见这一行起连续等了相同时间。
- 主体 fetch、supplement 和 source_verify 取自不同任务，不能把表内最大值相加，制造一个没有实际测到的端到端时长。
- activate 包含提交锁等待、记录写入、内存发布及刷新调度等边界；目前没有把这些毫秒进一步拆分。
- Trace 对每个 timing stage 每 5 秒最多接纳 3 条。这些是确实发生过的样本，不是完整、无偏的总体分布。

### 2.2 本轮新的被动采样：PID 28505

读取一段历史日志，并连续采集三个约 20 秒窗口。日志时间范围为北京时间／新加坡时间：

| 文件窗口 | 起止时间 | 事件记录数 |
|---|---|---:|
| 初始缓冲区 | 15:39:57.272–15:40:15.651 | 446 |
| 连续窗口 1 | 15:40:42.171–15:41:02.647 | 442 |
| 连续窗口 2 | 15:41:04.086–15:41:24.093 | 501 |
| 连续窗口 3 | 15:41:25.868–15:41:45.412 | 504 |

共 1,893 条事件、40 个累计性能快照；窗口之间有间隔，不能称为完整连续的 108 秒录制。不同文件的日志时间范围不重叠；同一文件内的相同日志事件保留，没有错误当作重复数据删除。

这个窗口主要观察到后台补库：

- visible_running、visible_queued 都为 0；visible_fetches 保持 275，visible_activations 保持 511。
- automatic library 活动 owner 为 3–8。
- 当前 shared await / HTTP active 为 2–13，HTTP queued 始终为 0。
- shared_transport_peak=32、http_peak=33 是进程累计峰值，不是本窗口持续满载。
- source read 的 59 个样本为 1–8,723 ms，中位数 4,290 ms。这里包括缓存／共享等待／许可／宿主等待，不是纯服务端 RTT。
- full fetch 的 14 个样本为 6.202–15.158 s，中位数 11.6185 s；这批主要来自后台完整 fetch，不能与前台 deferred fetch 混成同一种指标。
- 首尾累计快照跨 106.321 秒：HTTP started +279、completed +277；automatic fetch +59、activate +61；前台计数不变。
- 本次 cache_restore_ms=18，snapshot hit=1、fallback=0。
- 记录到两条明确 404 类失败；没有证据把整个窗口解释成断网。

所以，本窗口不支持“当前 32 个网络名额一直排满，导致当前搜索等待”的说法。它支持多轮补取即使在没有 dispatcher 排队时，也可能需要数秒至十余秒。更早前台窗口的补字段排队，是另一组独立证据。

## 3. 并发和队列限制全表

并发值的单位不同：有的是整个资源任务，有的是子文档 worker，有的是等待真实回调的许可，有的只是缓存／记录上限。它们不能相加成同时 HTTP 数。

| 层次 | 当前限制 | 作用及等待方式 |
|---|---|---|
| 前台主体任务 | 16 个 lane | 来源证明、预取、首结果取得、提交完成之前一直占 lane |
| 主体接纳队列 | pending + running 合计 32 | 不是 32 个并发；满时按优先级拒绝或替换未运行项 |
| 补字段任务 | 8 个 worker，运行和排队合计最多 64 | 一个 owner 的相关字段全部结束后才释放执行位置 |
| 前台 target document | 16 worker + 64 排队 | 目标文档、目标批请求等；源文档也可在上层 owner 线程发起 |
| 前台 related documents | 16 worker + 64 排队 | 源／目标艺人、专辑等；等待同一共享请求的 follower 仍占 worker |
| 前台与自动库受控 await | 共用 32 个公平许可 | 同步完成／真实 resumeWith 后释放，不是整个宿主 socket 上限 |
| 自动资料库 | 8 个 item owner | 扫描器独立；当前页在途任务全部结束后才推进页尾检查点 |
| 自动库 target document | 8 worker + 16 排队 | 与前台 executor 分开，但受控调用仍共用 32 许可 |
| 自动库 related | 16 worker + 32 排队 | 同上 |
| 其他后台 document | 4 worker + 16 排队，独立 4 许可 | 非 visible、非 maintenance 路径，不应混成上述自动库池 |
| 其他后台 related | 2 worker + 4 排队，独立 2 许可 | 非 visible、非 maintenance 路径 |
| shared read flight | 最多 256 个 key | 合并同请求，不是 256 线程或连接 |
| 同类 visible batch | 最多 8 ID，收集窗最多 16 ms | 顶层 songs/albums；目前不包含顶层 artist owner |
| related artist batch | 最多 8 ID，收集窗最多 16 ms | 同地区、语言且不含简介的关联艺人请求 |
| 单个关联读取计划 | 最多 4 项 | 缓存及去重后可能更少，不是每首歌固定多发四次 |
| HTTP client pool | 每个原 client 8 个 dispatcher 副本，最多保留 4 个原 client | 复用原连接池与认证；8 不是 HTTP 并发限制 |
| HTTP 观测记录 | 最多 512 个弱引用 call | 观测 module scope，不负责限流 |
| 显示缓存准备 | 独立单线程 | 冷恢复后一次发布 active/source index；普通 getter 不等该锁 |
| 旧 optional/bulk/歌词 worker | 单个 scheduled worker | 普通可见名称和自动库已分离；长手工 bulk 仍可能挡此 worker 的其他任务 |

HTTP 副本池保留所审计宿主每个 dispatcher 的单 host 阈值 5，通过多个 dispatcher 避免所有模块请求卡在一个队列。实际主要受控请求还受 32 许可约束。不能看到 pool_size=8 就把它当作“实际只有 8 并发”。

32 与 HTTP peak=33 的口径也不同：await lease 可在 resumeWith 回调中归还，而 HTTP observer 到 dispatcher run 返回才减少 active，尾部可以短暂重叠；部分非 visible／maintenance 的 module 请求另有预算。不能由两个累计峰值判断 semaphore 被突破，也不能直接归为“32 个模块＋1 个宿主请求”。

主要依据：`ContentLanguageConcurrency`、`ContentLanguageRuntime.createVisibleLanes/createVisibleSupplementWorker/foregroundPending`、`ContentLanguageVisibleQueue.offer/poll`、`ContentLanguageHostSource.DocumentTask/MaterialRead/prepareRelatedMaterials/await`、`ContentLanguageHttpClientPool` 和 `ContentLanguageHttpConcurrency`。

## 4. 最值得先处理的阻塞与请求放大

### 4.1 补字段只占 8 个位置，而且占到整条任务结束

首标题可以先显示，补字段另行排队。现有代码也已允许艺人字段先于专辑字段发布，所以不能说“同一行一定要等专辑才能显示歌手”。

问题发生在任务生命周期：艺人已经发布后，该 owner 仍可能等剩余专辑或简介，继续占着 8 个位置之一。8 个这样的慢尾部任务就能让下一批行长时间排队。优先队列只调整还没开始的任务，抢不回正在执行的位置。

同包 5–52 秒执行前排队样本，使这一结构成为有强实证支持的首要优化对象。但目前尚不能把全部排队时间进一步拆成简介、专辑、后台竞争各占多少。

建议：当前界面需要的姓名／歌手字段优先；完成后，不再由不紧急的尾部字段一直占用首屏补字段位置。保持现有按原任务 sequence、原文、账号和代次验证的能力，不能通过重复整项重发“抢先”。

代码：`Runtime.completeVisibleSupplement()`、`publishVisibleSupplement()`、`HostSource.completeVisibleFetch()`、`prepareRelatedMaterials()`。

### 4.2 仅显示艺人姓名的列表，也会补简介

`HostSource.supplementFields()` 目前按资源类型直接设置 `biography = item.resourceType.equals("artists")`；后续源／目标文档均可能加入 `extend=artistBio`。任务没有表达“这个页面只需要姓名”的字段需求。

这不拦住该艺人首标题先发布，却会消耗补字段位置、文档 worker 和网络许可，从而影响后面的姓名或歌曲副标题。并非只有打开艺人简介页才读简介。

建议：由实际字段需求驱动补取；列表优先名字，真正出现简介绑定时再补正文。未请求简介必须保持“尚未请求”的状态，不能错误记成“官方没有”，否则详情页后来仍无法补。

所有 album 的 editorial 字段也值得按实际显示需求检查，但不能把解析字段都当作独立新增 HTTP；具体是否额外读文档要看缓存与 URL 复用。

### 4.3 一份资源可能在两个阶段重复读取

冷态、未命中 visible batch 的部分路径：

- 首轮 typed custom 请求仅留下 title、artist、album 三个名称。
- 后面的完整字段补取又需要 raw owner 文档，才能获得关联资源与正文。
- 同账号区的源文档因此可能再次读取；目标同样走 typed 路径时也可能重复。

不是全部路径都会重复：成功的 songs/albums batch 已同时种入 names 与 fields；跨区 raw target 如 URL 和权限范围完全相同，也已有正文移交复用。

建议：首轮文档同时保留经验证的不可变名称、关系和所需字段，尽量一次响应服务后续阶段。使用已核实的 DTO／原始文档接口，继续核对同一 ID、类型与完整原文组。不能只按名称相似复用。

重复 owner fields 主要发生在 supplement 阶段，不能直接把它拿来解释前台主 fetch 的 40 秒；它也可能通过共享资源竞争间接影响其他主体。

### 4.4 专辑来源证明在真正取中文之前就可能很慢

两条 albums source_verify 样本分别为 12.669 和 12.999 秒。对明确的在线 catalog 来源，代码有直接快路径；不能把整库扫描说成所有搜索的必要前提。

较复杂的是资料库／云端专辑：

1. 冷态建立本地歌曲及下载索引的 source trust；同一 seed 的跟随者同步等待。
2. 建立该类型的 collection index。
3. 找 library→catalog 关联；内存／持久证明未命中时可能再走官方关联请求。
4. 读取、校验精确专辑成员，并重验当前修订及原文。

这条 source_verify 计时包含原生查询、索引、关联网络和成员校验，不是纯“中文接口慢”。目前只有总阶段样本，尚未量出各子步骤占比。

建议：优先定位同一慢专辑的 seed/index/association/member 等待，复用当前修订和原文仍匹配的持久证明。保留自定义／导入内容保护，不通过删除来源验证提速。

另有代表歌曲专辑特殊路径：`drainRepresentative()` 顺序对 collection 和 song 执行完整 `fetch()`，包括相关字段，同一主体 lane 被两条完整链占用。它与普通 deferred 首标题路径不同，可在各自 guard 成立时考虑并行或分流；不能归因到所有普通搜索歌曲。

### 4.5 “可见优先”目前混入了构建预读，而且反复重排

`rendered` 来自显示作用域，搜索 buildModels 内的 getter 也可能满足它；不保证 View 已经在屏幕上。整节模型构建的预读项因此可能先占满主体 lane，真正首屏绑定晚一点发生时无法抢回已运行项。

对仍 pending/current 的任务，每次 rendered 观察都会给新的 priority；补字段还会 remove 后重新提交。优先队列选择最新 priority。于是相同顺序的全局刷新可以反复让后观察的行跑到先观察行前面。

这是明确的代码机制，但没有逐行调度证据证明某个首行在这次测试中被它饿死。有限任务集且各项最终完成时，不应声称无限饥饿；持续新需求、反复刷新和重试时，长尾风险更明显。

建议：把真正 attached/visible、构建预取、后台分开；同一屏保持稳定优先顺序，并考虑已等待时间，不要把每次读 getter 都当成新用户需求。权限／原文验证与调度优先级是两回事，不能同时放宽。

### 4.6 自动库会让路，但已经开始的后台链不会立即让路

`foregroundPending()` 确实包含有效的补字段任务，不能误报为“后台完全看不到 supplement”。

自动库在扫描新页、接纳下一项、进入 reader、真正开始 fetch 前检查前台需求。但一项后台 fetch 已经开始后，其后续源文档、目标文档、关联字段不会仅因新前台出现而暂停。独立 executor 解决了线程队列互堵，却没有给前台保留专属的传输名额。

建议：在后台的下一份文档／下一次许可申请处重新做优先级判断，或设计受控的前台保留预算。已发出的真实 HTTP 仍应等真实完成再归还许可。

本轮 PID28505 被动窗口主队列为空、网络活跃 2–13，不能据此证明后台当时正在抢某一条前台结果。这里的结构风险需要前后台重叠窗口或细分许可等待才能量化。

### 4.7 共享请求减少 HTTP，但等待者仍占线程

single-flight owner 在当前线程执行读取，follower 等其结果。related artist 合批也有类似跟随者。

follower 不多取一个 transport lease，但它仍占 document/related worker 或上层 resource lane。多个线程都在等同一请求时，看起来线程池满了，网络却没有相同数量的独立请求。

建议：逐步改为共享结果完成后通知各 owner，避免等待者占执行线程；这是比简单调数字更大的调度改动，应与减少无需求工作分开验证。

## 5. 已有并行不能误报为串行

下列优化已经存在，不能拿它们作为“尚未实现”的建议：

- 主 fetch 先提交 target DocumentTask，再由当前 owner 读取 source default names；源／目标通常并行，随后汇合。
- 补字段中的 source／target owner 文档也可并行。
- related artist/album 由 completion queue 按完成顺序处理，已完成的字段对可先发布。
- songs/albums visible batch 最多 8 ID，源与目标批文档可并行，同时缓存 names 与 fields。
- 同资源官方读取共享 flight/memo；多个 related artist 也有 8-ID 合批。
- related completion 的 100 ms poll、权限复查的 100/250 ms 是最大检查间隔；完成信号能立即唤醒，不会固定给每个结果叠加这些延迟。
- 手工 bulk 与可见歌词仍可能共用旧单 worker，但普通可见名称与自动库已经独立，不能说全部名称被那个单线程限制。

真正的顺序依赖包括：来源证明后授权当前资源；冷 capability 后确定合法目标；fallback 候选依次确认；owner 文档到达后确定精确 related ID；额外 baseline 逐语言比较；任务提交与执行位置的等待。

## 6. 时间预算和重试限制

| 等待或退避 | 当前机制 |
|---|---|
| 可见元数据暂时失败 | 本次失败结束后等待 1/2/3/5 秒，随后持续 5 秒；无总尝试次数上限 |
| 同项在途 | 不因到期再次并发重发整个同项 |
| 容量延期 | 30 秒保护；精确当前 rendered 观察且有容量可提前恢复 |
| 离线／网络状态读取异常 | 普通 timer 30 秒 floor |
| HostNotReady | 前 8 次采用 100/200/400/750…ms，之后 30 秒；新 ready 信号可唤醒 |
| 完整成功的 recent admission | 10 分钟；暖缓存通常在进入队列前即命中，不是每次显示必须等 10 分钟 |
| 取 transport 许可 | 独立最多 45 秒等待与权限复验 |
| 宿主协程返回 SUSPENDED 后 | 又有独立 45 秒 completion 等待 |
| DocumentTask | 从构造时开始的 45 秒预算，含任务队列；由等待方检查，不是全部 fetch 的统一截止 |
| shared-flight follower | 最多 45 秒，等待时保留 worker |
| related material batch | 独立 45 秒批次预算 |
| 扩展 baseline 语言探测 | 按已声明语言逐项，至多 64 个 tag；90 秒预算在下一 probe 前检查，不是整个任务硬总限 |
| 默认／歌词队列 | 独立 30/60/120/240/300 秒退避，本轮快速元数据策略没有同时改变它 |
| 可选 capability/editorial warm | 相同选择等状态的尝试最多每 5 分钟；与当前名称普通重试不同 |

所以“重试改到 1 秒”不能让仍在排队、等待许可或读取材料的任务 1 秒完成。多个 45 秒预算也不能当成“整项最多 45 秒”。

超时或 Future.cancel(false) 不证明底层宿主 HTTP 已结束。当前许可保持到真实返回／resumeWith，避免假释放后突破真实在途预算；代价是慢或挂起请求可能在上层退出后继续占名额。不能通过提前 release 或制造更多并行重试掩盖这个问题。

## 7. 缓存与 UI：确定存在的成本，以及当前不支持的归因

### 缓存提交

所有主体、补字段和自动库激活使用同一个 Store monitor。编码、stage 文件同步、原子替换、目录同步发生在内存 active 发布之前；部分字段和 alias 合并可能重复提交。这个串行点确实存在。

但本次同包 activate 三个样本仅 5/8/9ms，冷恢复 18ms。它目前应排在补字段排队、来源证明、多轮读取之后。没有证据把几十秒主要归因于缓存写入。

也不能用 activation 次数直接推算 fsync：某些完整记录命中可以跳过 Store 写入却仍增加 activation 计数。snapshotBuilds 是派生 gzip 重建次数，source_archive_writes 是来源证明存储，两者都不是名称记录 fsync 次数。

### 显示更新

暖缓存 getter 读已发布内存，不同步 HTTP、不读磁盘，也不等待 Store writer。现有回归覆盖了 16 个 fetch 加 Store writer 受阻时暖缓存仍可读的情形。

正常 Render 合并投递为 16ms。750ms 属于后台派生快照静默重建，不是文字刷新固定等待。宿主正在 build/diff 时最多三次 180ms 恢复检查，再等 RecyclerView ready pre-draw；这是独立条件，不是每次更新都要等 540ms。

目前成功发布会触发全局刷新，不带 changed-ID，只是受有界 controllers/bindings 集合限制。相隔较远的结果会让没变化的行反复核对 owner、原文和代次；搜索艺人还可能反复扫描当前响应成员。这是 CPU 放大候选，缺少主线程时长／帧数据，暂不能当秒级主因。

属性已设置、adapter 已通知或 DISPLAY_APPLIED 不等于屏幕已经绘制。logcat 时间戳又是异步 trace sink 的输出时刻，不能靠两条日志时间差当作精确 ready-to-paint 延迟。

## 8. 请求次数、缓存与日志口径

- source_requests 只在特定调用点计数，DocumentTask 的部分 raw 读并不递增它，不能作为所有真实 HTTP 总数。
- capabilityResponses 是文档验证成功的消费者次数，多个消费者可共享一个 flight；54 不等于 54 次网络请求。
- 前台与 maintenance 的 in-flight key 不同，可避免前台加入一个阻塞的后台 flight；并发冷读同一 URL 时也可能出现两条在途读取。完成后的 memo 仍可复用。
- names/fields memo 与已发布持久中文缓存不同。前者有约 10 分钟 TTL、局部 128 项/1MiB、共享 256 项/2MiB等边界和代次失效；不能因为以前显示过一个中文名，就假定所有后续文档一定还在这个小 memo。
- raw body handoff 每次 fetch 有最多 16 份、约 1MiB 的限制，且要求 URL／权限范围一致。
- 当前 metadata 不会为补字段递归遍历所有 relationship.next。source_pages 累计包含原生/authorized inventory，不能解释成同一行中文翻了几百页网络结果。
- projectionHits 统计可返回改写值的查询次数；同一行多次读取会重复计数，不是实际 TextView 更新数。
- 累计计数和限流 trace 用于定位问题；不是精确的单项成本账单，也不是无损的性能分布。

## 9. 建议实施顺序及验证标准

| 顺序 | 改动目标 | 应看到的改善 | 必须保留的约束 |
|---|---|---|---|
| 1 | 按实际字段需求分层；姓名列表不主动补完整简介 | 无需求正文请求减少，supplement 入执行前排队下降 | 后续详情需求仍能补，未请求不得记成官方缺失 |
| 2 | 缩短补字段 owner 的尾部占用；优先当前姓名／歌手 | 慢专辑或简介不再挡下一批当前字段 | 同一原文、任务 sequence、账号和epoch隔离 |
| 3 | 真正可见优先＋稳定同屏顺序／等待年龄 | 快速切页和反复刷新下，早先待完成项不被不断推后 | 不把优先级当来源授权 |
| 4 | 首轮复用已验证完整 owner 材料 | 同 ID/source/target 的重复正文读取减少 | 保留 ID/type/完整原文与关系验证 |
| 5 | 慢 source proof 拆分，复用精确持久证明；代表资源分流 | library album 来源验证和特殊双资源串行下降 | 自定义／导入内容不能被误覆盖 |
| 6 | 后台下一文档提交时及时让路 | 前台出现后的许可等待下降 | 在途请求真实完成后才释放预算 |
| 7 | 跟随者异步完成通知、补齐 artist owner batch 覆盖 | worker 等同一 flight 的占用下降，独立请求更有效 | 权限、范围与缓存键不混用 |
| 8 | 有数据后再调池容量、等值提交和局部刷新 | 继续减少剩余等待或 CPU/I/O | 不能靠累计峰值冒充体验改善 |

建议补足而非泛滥增加的轻量指标：

- 主体、document、related、supplement 各自 submit→start 和 active/queued。
- shared flight owner/follower 等待。
- transport acquire 等待与真正 host completion 分开。
- 当前界面字段需求与实际发生的 bio/editorial 读取。
- 每项 owner 的来源证明子阶段、真实 raw 复用与重复读。
- 保留目前业务 duration_ms、原地位置保持与晚结果拒绝验证。

改动后使用相同账号/语言、相同页面和可比较的冷／暖缓存条件，分别比较首个中文标题、歌手名、补字段排队、HTTP 请求量及后台竞争。不能用“线程从16改成32”或“峰值更高”代替端到端效果。

## 10. 证据和源码定位

完整源码根目录：`/Volumes/Rc20/Projects/am_enhance_project/app/src/main/java/cn/cxits/amenhancer/`。

| 文件 | 关键入口 |
|---|---|
| ContentLanguageRuntime.java | drainVisibleOne、completeVisibleSupplement、promoteVisibleSupplement、foregroundPending、awaitAutomaticAdmission、drainRepresentative |
| ContentLanguageVisibleQueue.java | offer、poll、finish、settleSupplement、deferForCapacity |
| ContentLanguageConcurrency.java | worker、queue和shared预算常量 |
| ContentLanguageHostSource.java | verifiedVisibleItem、verifiedCollectionVisible、ensureNativeTrust、ensureCollectionIndex、fetchInternal、selectTargetNames、supplementFields、prepareRelatedMaterials、sharedFieldDocument、joinRead、MaterialRead.start、await |
| ContentLanguageFieldResolver.java | relatedReads、linkedName、resolveAvailable |
| ContentLanguageCache.java | Store.activate、publish、load、scheduleSnapshot |
| ContentLanguageDisplayHooks.java | project、projectRenderedAttribute、captureVisibleSnapshot |
| ContentLanguageRenderHooks.java | requestRefresh、refreshAttached、SearchSource.current、reobserveAttached |
| ContentLanguageHttpClientPool.java | pool、route、独立dispatcher副本选择 |
| ContentLanguageHttpConcurrency.java | 已标记module scope的HTTP执行计数 |
| ContentLanguageTrace.java | timing stage采样、异步sink、performanceSummary |

原始取证位置：

- 较早同包前台：`build/device-live/top-songs-reinstall-d2350925c6ac-1793603918/post-enablement-module-log.txt`。
- 本轮只读窗口：`build/device-live/translation-performance-20261102-1793605213/`。
- 完整原始统计：该目录 `combined-summary.json`、`prior-foreground-summary.json`。
- 可入库脱敏摘要：`docs/evidence/content-language-performance-audit-20261102.json`。

原始日志、用户页面、资源引用、设备标识和 APK 不随本审计文档提交。当前结论不宣称已修复全部性能问题，也不把同包不同PID的样本拼成一次端到端测试。
