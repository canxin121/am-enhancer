> **2026-11-02 后续安装追记：** 用户随后要求安装，并明确同意卸载旧 AM Enhancer 模块。已按正常 Android 流程仅卸载模块、安装 d235 新包，回拉 APK 的 SHA 与签名校验通过。Apple Music 新进程 PID 16827 有 533 条事件同时匹配完整源码提交与 BuildStamp，确认实际加载。未卸载或清除 Apple Music，也未使用模拟器。用户已在设备上操作模块启用及语言地区设置，不将这些点击归因于助手。Top Songs 的页码、滚动和重试功能仍待用户测试。下文此前“只构建、不安装”的边界已被后续明确授权更新。

私有安装与加载回执位于 `build/device-live/top-songs-reinstall-d2350925c6ac-1793603918/installation.json` 与 `activation-check.json`。源码提交仍为 `d2350925c6acffc398bbed41176bf03907022e87`，APK SHA-256 为 `5419d7445d681ee1ac8a2d08788af7746f7c1d7300e52ac7261bde7fd45a36c7`，BuildStamp 为 `4e7d65c776fb746ec8bfd6aaff7299465a3a4c86bc437ed6a46a00f43fc0fd3d`。

# 2026-11-02 Top Songs 更新与快速重试：新包已构建签名，待用户真机测试

**当前执行边界：用户要求“不要用虚拟机，你只改代码，构建啥的，最后我来实机测试”。本轮已完成代码与构建交付；不要自动安装、操作手机或启动 Android 模拟器。此最新要求优先于下方历史安装授权，设备连接状态不构成继续安装的授权。**

- 新 APK 源码：`d2350925c6acffc398bbed41176bf03907022e87`（11 个文件）；固定版本 `0.1.0 / 4008`。后续文档提交不改变该包的源码标识。
- 已签名 APK：`/Volumes/Rc20/Projects/am_enhance_project/build/releases/AM-Enhancer-0.1.0-d2350925c6ac-signed.apk`，5,229,067 字节；SHA-256 `5419d7445d681ee1ac8a2d08788af7746f7c1d7300e52ac7261bde7fd45a36c7`。
- BuildStamp：`4e7d65c776fb746ec8bfd6aaff7299465a3a4c86bc437ed6a46a00f43fc0fd3d`。隔离完整构建 `COMPLETE_UNSIGNED`、exit 0、479 秒；测试 APK 只组装，没有执行设备测试。
- 独立校验：v2／v3 密码学校验、16KiB ZIP／ELF、32 条目／30 受保护载荷／17 红色图标、native／bridge／更新信任资产及源码／BuildStamp 均通过。证书 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999` 与此前 1d2f 相同；本轮不重新检查手机。签名流水线 exit 0，`deviceExecution=false`。
- 已实现：横向 e1 与分页 F0 的受约束原地标签更新、绑定／差量绑定／解绑生命周期保护及当前对象重新观察。只有当前所有可见分页行均通过归属检查，才跳过该次 PAGED forced build；未知或部分覆盖保留宿主回退。首次隐藏且冻结旧语言的特殊模型保守回退。
- 当前可见元数据普通暂时失败：失败完成后等待 1／2／3／5 秒，之后持续 5 秒，没有次数上限；同项去重，尚未完成的请求不并发重发。容量、离线检查、后台维护和宿主准备回退各自保留 30 秒保护；原快速宿主准备预算不变。HTTP 超时未改，没有新增 Retry-After header 支持。
- 代码回归：Runtime／磁盘 701，失败隔离 31；自动维护首进程／独立进程 14／35；高并发 39／41；快速重试与容量 89；e1 65＋原可见行 59；F0 两入口各 78；Render 224；Library Display 96，相关版本／构建／ABI 负例均通过。计数存在重叠，不累加为唯一测试数。
- 原始 Apple Music 6.5.3／1599 APK SHA `94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733` 的 63 项静态 ABI 全 PASS；`runtimeProven=false`。红测对照及 fixture 版本边界完整保留在专项说明中。
- 最终状态：**USER_TEST_PENDING**。新包没有助手执行的设备验收记录；不得继承此前 1d2f 艺人名称／简介的热进程 PASS。用户待测横向页码／纵向滚动保持、当前页迟到译名和短暂失败恢复。

详细实现与范围：`docs/CONTENT_LANGUAGE_REFRESH_PROGRESS.zh-CN.md`。脱敏回执：`docs/evidence/top-songs-refresh-build-check.json`；静态 ABI：`docs/evidence/content-language-top-songs-abi-audit.json`。

私有构建回执：`build/device-live/isolated-d2350925c6ac/receipt.json`；签名校验：`build/releases/AM-Enhancer-0.1.0-d2350925c6ac-verification.json`；校验和文件与 APK 同目录。已通过连接器提供 Mac 本地文件引用，没有公共下载 URL。没有推送或发布 Release。

上一阶段 1d2f 艺人来源修复的真实证据见 `docs/CONTENT_LANGUAGE_ARTIST_NAMES.zh-CN.md` 与 `docs/evidence/artist-language-device-check.json`；保留热进程 PASS 与冷进程简介未完成前台确认的边界。

## 以下为历史记录，当前交付与设备操作边界以上文为准

> **2026-11-02 UTC+8 最终追加：统一语言/地区和歌词小菜单修复已覆盖安装、实际注入，并完成原生发音开关闭环。**
>
> **用户最新授权：安装无需等待用户手动暂停。** 用户明确说“你管我暂不暂停干啥？你装你的就行了呀。”本次已按该授权直接标准覆盖安装并为新代码生效重载宿主，播放状态仅记录，不再将它当成本次安装/重载阻断条件。其余静音、不主动播放/切歌/改路由、不清数据和正常签名更新约束保留。
>
> 最终APK源码 `7760ca2a05c9e4d5c2070f73dba05c1fd88d8f33`，BuildStamp `e12a4c72c71eb7ce3a05a4258f7875d0adaaabcd69f4c37ddec5f6b0886c9df4`，SHA-256 `e6bece2ffa7d3b5dc7513519cf523a1fd6e6ecdd109e7d43b061e6543a99fc8c`。候选路径 `build/device-live/unified-language-20261102/AM-Enhancer-0.1.0-7760ca2-signed.apk`。固定0.1.0/4008，v2/v3、16KiB ZIP/ELF、32条目/30受保护载荷/17红色图标独立核验通过，native/bridge/更新信任资产不变。
>
> 当前安装证书与候选均重新读回为 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`。正常 `adb install -r` 成功，回拉APK SHA与签名产物一致，PID14062→29266；安装前状态3，重载后状态2，speaker音量始终0。通过原生设置入口恢复模块连接；实际新PID的选材及 `CONTENT_LYRIC_MENU` 事件均携带上述源码提交和BuildStamp，不能只看固定版本号。
>
> **设置真机PASS：** 原生“语言与地区”实际仅两个Spinner，仍为简体中文/中国大陆，revision14。首包f8b4f10已完成旧独立设置迁移，最终包保留该结果。注音由歌曲原文语言派生，译文跟随统一阅读语言，原生显示开关继续由用户控制。
>
> **原生歌词小菜单真机闭环PASS：** 安装时当前曲目为《Never Let Go (Remastered 2014)》，没有主动切换曲目。原文ja、ja-Latn素材可用；小菜单“显示发音”enabled=true，“显示翻译”enabled=false。实际点击显示→隐藏→重新打开→显示，非空Latin注音文字节点25→0→25，隐藏后“显示发音”仍可点击；最后已恢复显示。新PID对应三次菜单共六条投影事件，发音AVAILABLE、目标译文UNAVAILABLE。字词节点数不是歌词行数。以UI标题确定曲目，旧辅助脚本中的firstLove布尔会匹配专辑名，不作为歌曲身份依据。
>
> 《One Last Kiss》原始灰色故障在f8包已实读：有ja-Latn但小菜单两项enabled=false。最终补丁修复同一6.5.3/1599菜单路径，仅在同步、可信VM/指针/账号/epoch/catalog/queue范围投影实际选材；缺项或setter拒绝不假启用，borrowed vector不释放，原生回调/偏好不变。**本次最终包实际菜单闭环使用Never Let Go，未主动切回One Last Kiss或First Love，不将其他曲目结果冒称为两首指定歌曲的最终包逐曲重验。** 中文译文缺项仅限实际账号/请求/发行版，未引入机器翻译。
>
> 旧生产运行相同新增菜单用例准确失败；新生产78项菜单回归通过，原有14/151/32/306/11项歌词与刷新重叠回归同时通过。原APK SHA固定的38项DEX契约通过。完整隔离构建392秒，主模块、测试APK及规范封装完成；测试APK仅构建未执行，合成回归不替代上面的实际菜单点击证据。
>
> 状态已写入 `docs/evidence/content-language-unified-settings.json` 和本地 `build/device-live/unified-language-20261102/menu-delivery-state.json`，为 `INSTALLED_INJECTED_NATIVE_MENU_VERIFIED`。安装回执 `install-7760ca2-authorized.json`，独立签名回执 `menu-signed-verification.json`，菜单UI/诊断为同目录menu-*文件。原始设备日志、UI树、Apple实现、APK及签名材料均不入Git。未扩展离线、USB实际播放或全曲库验收，本轮未推送或发布。
>
> **以下均为历史记录；不再沿用之前“等待暂停安装”的状态。**

> **2026-11-01 16:34 UTC 追加：First Love 罗马音已恢复；暂态重试修复已构建签名，手机播放中，尚未覆盖安装。**
>
> 用户指定《First Love (Remastered 2014)》。此前 revision11 注音为 zh-Hans/Hans，跟随宿主显示；已保存 revision14：译文 zh-Hans/on、注音 ja-JP/Latn/on。暂停实机成功补取及缓存重解析后，注音 ja-Latn/count1/AVAILABLE，目标页面27个非空Latin注音文字节点；译文count0/OFFICIAL_UNAVAILABLE。仅限当前账号/请求/发行版，不承诺全曲库或机器翻译。
>
> 生产修复 `38524cbbf304ff7890f18702e16c4fa4d1cfbfe6` 补上在线30秒退避后的当前歌词owner重新观察，保留原有来源/代次校验。旧生产新回归失败，新生产45项通过；完整Runtime/disk 575项通过。隔离构建COMPLETE_UNSIGNED，391秒，测试APK仅构建。
>
> 已签名包 `build/device-live/lyrics-first-love-20261101/AM-Enhancer-0.1.0-38524cb-signed.apk`；SHA-256 `7f04c0f72bcae85c8f38babb8b5c6ee97e5a29975891f838991c8abdbf57b59b`；BuildStamp `aaac6a5190d87bc5706030ec57341583f45955cfde42f21251457e3ab80f9e28`。0.1.0/4008、v2/v3、16KiB ZIP/ELF、32条目/30受保护载荷/17图标独立核验通过。
>
> **安装脚本第一道门禁读到正在播放另一首歌（状态3、speaker音量0），在任何安装或重载操作前停止。** 当前安装源码仍为 `cd58314a27fb599e27934fe1e8665cac9c213ad7`。暂停后运行既有安装helper，再核对真实注入BuildStamp、revision14和同曲页面；不得将旧包UI或合成回归当成新包真机验收。
>
> 详见 `docs/CONTENT_LANGUAGE_LYRICS_RECOVERY.zh-CN.md` 及 `docs/evidence/content-language-lyrics-first-love-availability.json`；本地回执位于 `build/device-live/lyrics-first-love-20261101/`。本轮代码尚未推送或发布Release，未扩展离线、USB播放或全矩阵验收。
>
> **以下为历史记录；歌词修复包安装状态以上述说明为准。**

> **2026-11-01 23:33 UTC+8 追加：资料库冷启动持久缓存修复已完成最终构建、签名、同证书覆盖安装和三次新进程定点读回。**
>
> 用户范围继续为联网、用户负责广泛页面验收。本轮只围绕最近添加、资料库名称持久化和并发独立性；所有设备操作前后媒体音量0、speaker、状态2（暂停）。未播放、切歌、切路由、断网、清数据或卸载。
>
> 持久化与自动补齐基础提交 `25c8a0eaf70b525234e14380a8a43ec00a03a6ef`；最终APK源码提交 `cd58314a27fb599e27934fe1e8665cac9c213ad7`。名称、原生资料库到官方目录关联、代表歌曲型专辑卡片的当前行候选与补齐检查点保存在宿主 files/am-enhancer-content-language-v1，按账号/profile/语言及原文隔离。已有名称先发布；8条自动维护lane覆盖songs/albums/artists，完整项重用，完成检查点跨进程恢复。候选在新进程仍经过真实native修订和精确当前行验证，不恢复旧权限对象。
>
> 最终增量修复三个实机慢因：带代表hint的专辑先尝试持久恢复，再进入普通验证，避免该命中路径先整库seed；自动维护不再挤旧2worker/4queue，使用独立related16/queue32、document8/queue16，并与前台共用32个真实完成后释放的传输许可；只有明确HTTP404变为终止缺失，畸形/不完整响应和临时网络错误保留重试，同完整原文组已有中文及正文证明在404时保留。缓存getter不进入这些队列等待。
>
> 已签名APK：`build/device-live/persistent-library-cold-20261101/AM-Enhancer-0.1.0-cd58314-signed.apk`；SHA-256 `8c3521c143a630e1c99d04ab61ce28193f8b4d6efc105f5798afed55d0e2f5e9`。BuildStamp `0efa82e0c83ef968a786d7f0134c3cc29a2d9cf31404298e5b94756ef1111cc7`；证书 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`。固定包名、0.1.0/4008、v2/v3、16KiB ZIP/ELF、32条目、30项受保护载荷、17项红色图标均独立核验通过，native/bridge及更新信任资产保持不变。正常adb install -r成功，回拉APK SHA一致；安装后PID16719→9624，简体中文/中国大陆/revision11保留。
>
> **最终包持久冷读定点PASS：** 不进入设置、不重新授权、不清缓存，PID9624→15677→20157；两次均从盘恢复3450条名称，耗时497/477ms，快照命中1、回退0、快照重建0。两进程持久代表关系命中均5，持久关联命中24/23，归档miss/read failure/write failure均0。auto_library_complete=true、running=false、scanned=0，说明恢复了已有完成检查点，没有在最终进程重新跑全库补齐；不能据此宣称新全库场景已重测。source_verify保留样本1–59ms。
>
> **最终包缓存与未完成请求并行定点PASS：** 第三次暂停冷启动PID20157→25039，盘恢复3450条/487ms。读取中文最近添加卡片前后HTTP active=23→11，projection_hits=96→519；实际页面含资料库、最近添加、李荣浩（两张卡片）及Apple Music，其他私人条目仅记录字符统计/哈希。该进程最终loaded_records=3462（包含本次新增记录），source_requests=42，HTTP started/completed=67/67、active=0，HTTP峰值和shared_transport_peak均23；配置32不冒充实测32。归档代表命中5、关联命中8，归档错误0，visible_failures=0、runtime_error=false。旧foreground_transport字段现为共享预算兼容别名，使用新增shared_transport三字段解读。
>
> **实际剩余及时间边界：** 两次主冷启动仍有visible_host_waits=64/35、auto_host_waits=50/31；最后进程visible_host_waits=39。这是宿主未就绪等待，不是网络失败，也不等于缓存恢复耗时。其他来源仍出现native_index limit100的全库读取样本，不能宣称整个宿主已无扫描。主冷启动保留的其他fetch样本仍有7.760–10.702秒，且有明确HTTP404；缓存投影不以这些请求全部结束为前提，但未缓存/缺失内容仍不能保证中文或瞬时完成。
>
> **UI证据限制：** 两次主冷启动的同一最近添加文字在两次读回中保持一致；am start TotalTime1394/1386ms是宿主启动，不是中文完成时间。首次卡片读回10046/10281ms、第二次12534/12786ms包含先取树、主动滚动露出卡片和UIAutomator开销，不是文字一直等10秒的证据，也不是严格首字/整屏绘制指标。第三窗口取树同时有真实未完成请求；不将有限读回写成全页面零闪烁、队列/历史稳定验收。
>
> **回归与证据：** 最终隔离receipt=COMPLETE_UNSIGNED，主模块、测试APK和规范封装成功；FieldIntegration62、HttpFailure59、MaterialConcurrency178、VisibleReader695及既有Runtime/磁盘/并发门禁通过。旧生产在恢复调用顺序、32关联任务仅接纳6个、404无休止补充重试的定点行为反例明确失败；新生产通过。均不替代新包实机页面验证。最终rootless采集180/90/45秒均COMPLETE、读失败/超时0。
>
> **R01–R18本轮逐项NOT_RUN**，逐项原因写入delivery-state.json；专项冷持久化、完成检查点恢复、缓存并行显示另列PASS，未继承旧包全矩阵PASS。离线按用户要求NOT_RUN。精确首项/整屏绘制、32满载实机并发和全页面验收未完成，交由用户广泛测试。
>
> 本地证据：`build/device-live/persistent-library-cold-20261101/` 下 `final-signed-verification.json`、`delivery-state.json`、`final-process-summaries.json`、`final-cold-one-ui.json`、`final-cold-two-ui.json`、`final-cached-network-overlap.json` 和三个final采集目录；安装回执 `build/device-live/session-20261030-autonomous/install-cd58314a27fb.json`；构建回执 `build/device-live/isolated-cd58314a27fb/receipt.json`。代码和本说明推送原私有分支；APK、设备日志、Apple实现和签名秘密不入Git、不发布Release。
>
> **以下均为历史记录，最终包与最后PID25039的证据以上述新段为准。**

> **2026-11-01 21:40 UTC+8 追加：第三轮慢路径检查已完成修复、签名、正常覆盖安装及实际注入核验。**
> 用户范围继续为联网、用户负责广泛页面验收；本轮只做资料库定点性能读回。全部设备操作前后读回媒体音量 0、speaker、状态 2（暂停）；未播放、切歌、切路由、断网、清数据或卸载。
>
> 生产修复提交 `23b2717c854af469901725a09f94b7f1889c002b`，最终 APK 源码提交 `ab699e6416d001da62b8f9c82abe96f47c571c86`。补充任务从 FIFO 改为实际可见观察顺序优先，8 个执行通道和原子 64 项总上限；仅替换未运行的旧低优先级任务，运行中的 HTTP 继续持有真实许可。容量延期与真实网络失败分开，只有精确匹配的新可见观察且存在容量时提前恢复；getter 不绕过普通失败退避。
> 原生修订仅合并同 scope 正在执行的查询，不缓存已完成的新鲜度结论；同一失败 flight 只推进一次证据代际。资料库 albums/artists 来源关联增加官方多 ID 批量（最多 8 项、16 ms），保留逐项 native/member/catalog/原文完整组校验及完整 envelope 拒绝规则。可见歌曲补充按完成事件发布独立可靠字段，已完成艺人对不再等慢专辑对；PENDING 与 FAILED 保留既有可靠字段，完整缓存优先。网络仍为 16 条可见主体通道、32 个共享前台许可，不能把配置值写成实测峰值。
> 缓存 getter 日志采用准入后 lazy 构造、预编译校验和锁外格式化；从原 160 条普通预算内保留 48 条阶段样本，独立失败预算 16 不变。宿主模型 pending 的有限重试耗尽后，现有自然可见帧可补发同 serial 刷新；ready 事件将旧 180 ms 兜底替换为单个约 16 ms 合并回调，并处理出队竞态。成功补全不再重复刷新。完整缓存热读不进入新增补充队列锁。
>
> 已签名 APK：`build/device-live/latency-audit-20261101/AM-Enhancer-0.1.0-ab699e6-signed.apk`；SHA-256 `d4f5e337ac036dad88dd53e951ee611d2c82f02404cc994d79cf008fd52535f0`。
> BuildStamp `a51178f34f67a43304405c224a4c71e532e98d8ff8cb944e59d418f4cb467db5`；证书仍为 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`。固定包名、0.1.0/4008、v2/v3、16 KiB ZIP/ELF、32 条目、30 受保护条目、17 红色图标独立核验通过；native/bridge/更新信任资产保持不变。
> 正常同证书 `adb install -r` 成功，回拉 APK SHA 与签名产物相同。暂停读回后正常冷启动，PID 22064→**7360**；原生设置恢复正常连接后实际日志确认上述 sourceCommit/BuildStamp，既有简体中文/中国大陆、revision=11 保留。宿主冷启动 TotalTime=2032 ms，不能视为整屏中文完成时间。
>
> **新包定点缓存 PASS（不代表全矩阵）：** 新进程恢复 **3351** 条缓存，snapshot_hits=1、fallbacks=0、cache_restore_ms=**448**。同一已见最近添加窗口再次进入，projection_hits 增加 **25** 次，visible_fetches/source_requests/HTTP started/completed 均增加 **0**；实际页面读到“资料库”“最近添加”“李荣浩”。此前一次滚动窗口有 +78 次投影和 +2 次来源/HTTP 请求。投影次数不是专辑条目数。
> **实机批量与并发：** 已捕获 native_association albums 的 **3 项、5 项**批量及完整成功返回（各 gaps=0），8 项来源关联使用 2 个请求，耗时分别 2400/3059 ms。最终 source_requests=12、HTTP started/completed=16/16、active/queued/created_pending=0，HTTP 与前台许可峰值均为 **5**。该样本未触及 32 许可上限，不宣称实机满载并发已验收。visible_fetches=2、activations=2、failures=0、runtime_error=false；另有 **2 次 ContentMissingException** 官方内容缺失记录，不能写成所有官方字段均成功。
> **阶段实测：** 主队列 7 样本 0–3 ms、中位 1 ms；source_verify 1–1310 ms；prefetch 43/3139 ms；主名称 fetch **3800/4873 ms**；activate 29 ms；supplement_queue 1 ms；supplement **3563 ms**。未缓存官方文档仍存在数秒等待，阶段不等于 UI 文字完成时间，也不能随意相加。部分字段先到先显示及拥挤队列抢占由既有回归证明，本轮未取得相应实机完整对照。
> **界面采样限制：** 两段滚动窗口各 120 个有效帧，FrameCompleted−IntendedVsync 中位 10.374/10.402 ms、P95 15.113/15.324 ms、最大 69.537/22.278 ms，仅为有界宿主混合渲染窗口；不是严格前后性能基准。ADB 读回 4087/4298/4221 ms 包含 swipe、shell 和 UIAutomator，不是首项中文或整屏完成耗时；这两项精确 UI 指标仍未测。
>
> **回归和构建：** 最终隔离 receipt=COMPLETE_UNSIGNED，完整模块、测试 APK 和规范封装成功。Mac Runtime/disk **551**、高并发 39/41、VisibleReader 605、NativeCollections 230、MaterialConcurrency 93、VisibleLibraryBatch 381、Trace 160、Render 130 及版本门控通过。旧生产在优先补充、在途原生查询、来源批量和字段独立完成定点回归明确失败，新生产通过。首次 23b2717 完整构建因旧测试只识别 FutureTask.get 堆栈而失败；ab699e6 仅将原测试改为真实 4 任务排队/释放后 4 请求检查，未放松生产守卫；失败证据保留，不将首次失败记成功。
> **采集与剩余范围：** 无 Root logcat 180 秒 COMPLETE（1017 条，其中新 PID 954）；正常连接后的 provider 60 秒 COMPLETE（554 条），均 0 读失败/超时。两项官方内容缺失、未缓存官方读取数秒、精确首项/全屏耗时、满载实机并发仍需区分。**R01–R18 本轮逐项 NOT_RUN**，原因逐项写入 delivery-state；离线按用户要求 NOT_RUN。主页/广播全部入口、艺人全表、整张专辑、队列/历史、歌词和 USB 实际播放等未扩展验收，不继承旧包 PASS。
> 本地证据：`build/device-live/isolated-ab699e6416d0/receipt.json`；`build/device-live/latency-audit-20261101/` 下的 `signed-verification.json`、`delivery-state.json`、`warm-revisit.json`、`new-cached-frame-window.json`、`focused-code-evidence.json`、`new-host-logcat/`、`new-host-provider/`；安装回执 `build/device-live/session-20261030-autonomous/install-ab699e6416d0.json`。源码和本说明推送原私有分支；设备日志、Apple 实现、签名秘密及 APK 不提交，不发布 Release。
>
> **以下为历史记录，以本段新包及新 PID 的证据为准。**

> **2026-11-01 17:08 UTC+8 追加：第二轮速度优化已签名安装并确认实际注入。**
> 用户范围保持：联网；用户负责广泛页面验收；本轮仅修缓存/调度性能并做定点实机读回。所有设备操作前后媒体音量为 0、状态 2（暂停），未播放、切歌、切路由、断网、清数据或卸载。
>
> 最终 APK 源码提交 `e01d5159d7f2256966a81d5a4541cced52e196ee`。生产改动由 `8018845`、`775f25a`、`e01d515` 组成：名称可见任务取消固定 32 ms 派发等待；宿主未就绪采用 100/200/400/750 ms 有界退避并保留就绪事件唤醒；可见歌曲/专辑批量在最多 16 ms 窗口内继续收集后来到达的有效冷项；相同来源的完整原生集合证明在新鲜修订校验后复用。
> 可靠主名称先保存/激活，慢艺人/专辑补充使用独立 reader 与生命周期，释放原 16 条主体通道。最终补充通道为 **8**（4 条候选未作为最终包交付）；16 个相关资料 worker、32 个共享前台传输许可不变。相关艺人支持官方多 ID 请求，每批最多 8 项；原始官方文档按原有有界缓存跨阶段复用。完整旧缓存不被 PENDING 降级；同账号、语言、原始字段、原生修订和权限失效检查保留。共享许可不是硬分区，不能宣称始终为主体保留 16 个许可。
> HTTP 新增 created/enqueued/queued/created_pending 统计；峰值语义为调度器工作执行及回调生命周期重叠，不是 socket/HTTP2 流数。补充仍为有界 FIFO，`supplement` 计时不含其排队时间，主体队列为 0 不表示所有补充结束。
>
> 已签名 APK：`build/device-live/speed-followup-20261101/AM-Enhancer-0.1.0-e01d515-signed.apk`；SHA-256 `8001b7f070bdf21fc8f9525b9fdd7a11b86a884c7a55a5e8231a5a54e69261f7`。
> BuildStamp `ef3f227a858bfb65fc4f0b1d949690bb51cfb3fe873dd563d865ce9548f5b6eb`；证书 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`。固定包名与 0.1.0/4008、v2/v3、16 KiB ZIP/ELF、32 条目、30 项保护载荷、17 项红色图标均独立通过；native/bridge/更新信任资产逐字节保持不变。
> 正常同证书 `adb install -r` 成功，手机回拉 SHA 相同。原生“音乐内容语言”恢复既有简体中文/中国大陆、revision=11。安装后 PID 15171 与再次暂停冷启动后的最终 PID **22064** 均实际注入上述提交与 BuildStamp；最终页面为“资料库”“最近添加”，卡片艺人文字实际为“李荣浩”。
>
> **已缓存定点 PASS：** PID 15171 最近添加返回窗口，projection_hits 1061→1151、visible_fetches 21→21、source_requests 43→43、HTTP 56→56；返回后 3970 ms 的 ADB 采样读到中文，该值包含 UIAutomator 开销，不是精确首字渲染时间。后续滚动中 projection_hits 1241→1274，同时真实 source_requests 43→47、http_active=3，缓存投影与来源验证同时推进。
> **并发/缓存实测：** PID 15171 记录 HTTP/前台许可峰值 **24**、初次授权恢复 cache_restore_ms=406。最终 PID 22064 冷启动恢复 **3348** 条，snapshot_hits=1、fallbacks=0、cache_restore_ms=**672**；宿主 am start TotalTime=1518 ms（不代表全屏中文完成）。最终该 PID projection_hits=263、source_requests=16、HTTP created/enqueued/started/completed=19、active/queued/created_pending=0、峰值 **9**；不能把前一进程的 24 当成最终进程峰值。
> **阶段实测：** 最终 PID 保留 7 个 queue_wait 样本，0–3 ms、中位 1 ms；source_verify 两项为 235/1928 ms。未取得完整主名称 fetch、补充耗时、精确首项/整屏文字耗时或 count>=2 的真实批量记录，均不写 PASS。安装后的第一次 provider 采集在原生连接恢复前返回 PROVIDER_PROTOCOL_UNAVAILABLE，0 条；恢复后单次/75 秒 provider 和 60 秒无 Root logcat 均 COMPLETE、0 读失败/超时。最早取数细节已被有界诊断输出覆盖，不能用计数或合成回归补写实机时延。
> **剩余启动问题：** 最终 visible_failures=25；保留的 16 条具体失败均为 HostNotReadyException/WAITING_HOST，其余 9 条因诊断限流未逐条归因，不擅自等同于 HTTP 失败或全部已归因。最终 visible_running/queued=0、runtime_error=false，已有缓存中文保持。官方响应速度、未缓存的艺人字段及全页稳定性仍由用户继续观察。
>
> **构建/回归：** 最终隔离 receipt 为 COMPLETE_UNSIGNED，模块、测试 APK 构建和规范封装完成；完整 Mac Runtime/disk 493 条、原高并发 39/41 条及相关艺人批量 35 条门禁通过。8 补充定点原 4 条版本明确失败、新版 15 条通过，同时验证第 17 个主体先完成、完整缓存不降级和旧语言续作失效。这些合成证据不替代页面验收。中间 775/a5 构建失败分别为批量计数假设和 100 ms 截止顺序假设，均保留失败证据并修复原测试；cd5 被新 8 条版本替代后显式停止，不计作完整成功。
> **R01–R18 本轮逐项 NOT_RUN**，逐项原因见 delivery-state；离线按用户要求 NOT_RUN。未做全页/全分页/歌词/队列/历史/USB 播放复验，不继承历史包的页面 PASS。源码和本说明推送原私有分支，不发布 Release。
> 本地证据：`build/device-live/isolated-e01d5159d7f2/receipt.json`；`build/device-live/speed-followup-20261101/` 中的 `signed-e01d515-independent-verification.json`、`e01d515-delivery-state.json`、`e01d515-recently-added-scroll-return.json`、`e01d515-recently-added-next-items.json`、`e01d515-connected-cold-start.json`、`e01d515-cold-performance-summary.json`、`e01d515-final-device-readback.json` 及各脱敏采集目录。安装回执在 `build/device-live/session-20261030-autonomous/install-e01d5159d7f2.json`。设备日志、Apple 实现及签名秘密不提交。
>
> **以下均为历史记录，不继承其通过状态为本包完整验收。**

> **2026-11-01 追加：缓存隔离、事件刷新与专辑批量实现已签名安装；冷热缓存定点检查已完成。**
> 用户最新范围：只保持联网，广泛页面由用户验收；本轮限于资料库缓存与请求性能，不扩展全矩阵。所有设备操作前后媒体音量读回 0、状态 2（暂停），未播放、切歌、切路由、清数据或卸载。
>
> APK 源码提交 `018ba01cc175243de0415c5bb2d7026d22cc2fc8`，原私有分支 `fix/content-language-device-validation` 已独立读回匹配。生产改动在 `137017c` 与 `427b941`；`7c3eccd`、`018ba01` 更新原有回归的诊断契约和独立来源证明断言。
> 已缓存展示只读取已验证内存结果；本地快照准备与可选网络工作分离，同账号/同曲库语言的无关配置更新保留有效展示。持久缓存新增完整、可校验的派生快照；写入先使旧快照失效，完整性与来源冲突检查闭合后才发布。解压后缓冲、单次文件属性读取和预编译校验正则降低冷恢复成本。
> 正常更新由结果/宿主就绪事件触发，UI 以 16 ms 调度合并，宿主控件忙碌时保留有界 180 ms 重试。16 条资源通道、32 个前台传输许可保留。真正的 albums 多 ID 入口每批最多 8 项：命中缓存先排除，每行独立完成身份校验，冷项聚合预算最多 16 ms，原语言/目标语言文档并行，批次与单项请求共享在途所有权。16 ms 是调度/聚合预算，不是实测 UI 完成时间。
>
> 已签名 APK：`build/device-live/cache-first-20261101/AM-Enhancer-0.1.0-018ba01-signed.apk`；SHA-256 `325001405bcccdf0e8d8bf65c6c21a7acc21c3239740fbf7c923e24b37c73aa2`。
> BuildStamp `48cb1954ba1ca503e9f7475176d26c8b591228ee690751f3ba8335e6ddb21a88`；证书 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`。独立 v2/v3、16 KiB ZIP/ELF、32 条目、30 项保护载荷和 17 项红色图标核验通过，包名及 0.1.0/4008 固定，native/bridge/更新信任资产未改。
> 正常同证书 `adb install -r` 成功，手机回拉 SHA 与签名包相同。通过 Apple Music 原生“音乐内容语言”入口恢复已有授权，仍为简体中文/中国大陆、revision=11。最终 PID 25969 的实际 `HOOK_LOADED` 与 performance 帧均匹配上述提交和 BuildStamp，已返回资料库且保持暂停。
>
> **冷恢复实测：** 同样 3314 条记录，中间包 `7c3eccd` 冷启动为 2217 ms；本包正常冷启动 `cache_restore_ms=512`，整个 prepare 516 ms，snapshot_hits=1、fallbacks=0。首次恢复原生授权后的读回为 368 ms。均为实测单次样本，不能冒充精确首屏文字耗时。
> **热缓存实测：** 返回相同最近添加卡片，projection_hits 239→263，visible_fetches 2→2、source_requests 17→17、HTTP 22→22；实际卡片艺人文字为“李荣浩”。ADB 返回后 3582 ms 采样读到中文，包含 UIAutomator 开销，只是观察上界。精确首项中文/整屏完成时间未测得。
> **一个新缺失项：** 同一专辑列表滚动时，3314→3315 条、visible_fetches 2→3，自动取得并激活；采到 source_verify=1126 ms、prefetch=53 ms、fetch=664 ms、activate=16 ms。最终进程 source_requests=21、HTTP=27/27、active=0、projection_hits=431、running/queued=0；HTTP/前台许可实测峰值 11，上限仍为 16/32，不能把中间包的峰值当成本包峰值。
> **真实多 ID 批量：NOT_RUN / 未观察到。** 三个 rootless provider 窗口均 COMPLETE、无读失败或超时；可见页主要为已有缓存，只遇到一个新增缺失项，未取得 `CONTENT_VISIBLE_BATCH prepared count>=2` 的实机证据。原有 albums 批量/独立证明/去重回归通过，不替代真实批量页面验收。
> 最终 visible_failures=11，对应冷启动记录中 11 次 HostNotReadyException/WAITING_HOST；最终队列为空、runtime_error=false。另外两次官方专辑材料读取报告 ContentMissingException，不能算作目标材料成功，也未据此强行替换名称。
>
> **R01–R18 本轮逐项 NOT_RUN**（逐项原因见本地 delivery-state JSON），本轮定点冷热缓存 PASS 单列。离线按用户要求 NOT_RUN。主页推荐、广播所有入口、陈奕迅整张专辑、资料库艺人全列表、队列/历史稳定性、歌词、USB 播放等完整场景由用户验收；宇多田光目标 Music API name 尚未独立重采，不能写成全部完成。
> 完整隔离构建最终 receipt 为 COMPLETE_UNSIGNED；初次未跟踪构建进程退出而无退出码、随后复用合成歌词缓存导致回归失败，均保留原证据。最终使用正式后台任务、空合成 fixture 目录重跑全部门禁得到退出码 0，源码工作树始终保持同一提交；手机缓存未参与这些合成测试。
> 本地证据：`build/device-live/isolated-018ba01cc175/receipt.json`，本目录中的 `018ba01-delivery-state.json`、`signed-018ba01-independent-verification.json`、`018ba01-snapshot-cold-start.json`、`018ba01-hot-return.json`、`018ba01-albums-scroll.json`、`018ba01-final-device-readback.json` 和三个 provider 采集目录（均在 `build/device-live/cache-first-20261101/`）。初次 provider 启动因 interval=0.7 不符合参数范围而未采集；冷启动证据来自限定标签的无 Root logcat，之后 provider 使用 interval=1 正常完成。设备日志、Apple DEX、签名材料均仅留本地，不提交。
>
> **以下为先前交付历史，不继承其页面 PASS 为本包 PASS。**

> **2026-11-01 最新：最终包已签名、安装并确认实际注入；资料库张国荣合辑定点验收通过。**
> 用户最新范围：保持联网，不执行断网；用户负责广泛页面验收。本轮仅继续当前合辑问题与正常连接/重启的定点核验，不新增批量页面扫描。媒体音量操作前后读回 0，宿主均为暂停；不播放、切歌、改输出路由，不清数据或卸载。
>
> 生产提交 `c8c5244a2543ae25704f2c45ae951f3edb51725c`，包含 `d239a7c` 的三处合辑修复：原生专辑查询加入 COMPILATION，显示与来源模型接受经审计的类型 5；精确类、PID/catalog、成员来源及署名保护保留。新增的生产差异只有 `ModuleAccess`：持久授权须精确 URI READ 权限读回才确认；临时失败后每 30 秒最多重试一次；正常发起连接可重置尝试，CAS 防止旧尝试覆盖新状态。未修改 provider/UID 校验、音频或网络调度。
> 原有完整隔离构建门禁、模块构建、测试 APK 构建及受保护封装已完成。仅新增 3 个直接编译生产类的小回归：旧版在失败后重试、领取后读回两项确实失败，修复版三项全部通过；这些合成检查不替代页面证据。
>
> 已签名 APK：`build/device-live/session-20261030-autonomous/AM-Enhancer-0.1.0-c8c5244-signed.apk`；SHA-256 `ac9011c2b27ba73c59af858c35ef1f7aff03ab89b388381cf844cbed711a30d8`。
> BuildStamp `5597e26917246638cf52724007479827f5add653165cec738c37b46272056046`。证书与现装匹配：`eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`。独立 v2/v3、16 KiB ZIP/ELF、32 个条目、30 项受保护载荷、17 项红色图标全部通过；native/bridge 和更新信任资产未变，包名及 0.1.0/4008 保持不变。
> 正常 `adb install -r` 成功，手机回拉 SHA 与上述签名包一致。更新后经原生“音乐内容语言”正常恢复连接，随后在确认暂停后正常冷启动：PID 19357 的 `HOOK_LOADED` 实际提交与 BuildStamp 均匹配新包，持久授权读回及 revision=11 自动恢复，启动加载 3275 条缓存。最终无 Root provider 诊断采集 COMPLETE；不是仅凭安装版本号判断注入。
>
> **最终包页面 PASS（仅此定点范围）：** 资料库《I Am What I Am》卡片艺人和专辑页头艺人均为“张国荣”；未点歌曲或播放。冷启动后列表第一次 ADB UI 采样在过滤操作后 4514 ms 已为中文，详情第一次采样在点击专辑标题后 4198 ms 已为中文；均包含采样开销，只是观察上界，不是精确首字渲染时间或全冷缓存性能。
> 列表热缓存窗口 source_requests 62→62、HTTP 91→91、projection_hits 303→340；打开详情另有 2 个补充请求，最终 HTTP 93/93、active=0、source_requests=64、projection_hits=703、name_cache_hits=2、loaded_records=3288、runtime_error=false。最终包实测 HTTP/前台许可峰值 20，采样时可见任务同时运行 16；16 通道/32 许可上限保留。此前中间包 d239 实测峰值 32 属于另一进程，不混作最终包峰值。
> 最终进程的 visible_failures=8 已对应 8 次启动期间 HostNotReadyException/WAITING_HOST，按每任务就绪退避处理，不是 8 次 HTTP 失败。此前 d239 另有一个非目标资源官方 404/不可用，不能声称全库已完全本地化。最终详情读回稳定为“张国荣”，媒体音量 0、暂停。
>
> **剩余范围：** R01–R18 全矩阵本轮逐项 NOT_RUN，广泛页面由用户验收；离线按用户要求 NOT_RUN。主页推荐、广播全部入口、陈奕迅专辑全部行、资料库艺人全列表等不能继承旧包结果为最终包 PASS。宇多田光同 ID 18756224 的中国大陆官方网页标题仍为 Utada；该次实际 Music API 的 name/targetTitle 尚未独立重采，未硬编码中文别名，也不计作已修复。
> **历史异常须保留：** 旧 a59/PID 3341 曾在 ADB 媒体控制尝试期间因媒体按键回调 `packageName should be nonempty` 异常退出；不是成功受控暂停或正常重载，也未证明是新包回归。后续不要再用 `cmd media_session monitor/dispatch` 控制宿主；本轮最终包重载均使用先读回暂停再正常启动的路径。
> 本地凭据：`build/device-live/isolated-c8c5244a2543/receipt.json`、`build/device-live/module-access-regression-20261101/result.json`；上述 session 下的 `c8c5244-delivery-state.json`、`signed-c8c5244-independent-verification.json`、`install-c8c5244a2543.json`、`c8c5244-cold-start-20261101T024157Z.json`、`c8c5244-leslie-final-20261101T024310Z.json`、`c8c5244-final-readback-20261101T024433Z.json`、`c8c5244-provider-final/`。原始/脱敏设备日志、Apple DEX 与签名材料均仅留本地，不提交。

> **2026-10-31 历史范围：四处定点修复已安装，用户负责页面验收。**
> 用户最新要求：“你别写这么多测试用的东西了。我来测试吧”。停止批量页面扫描、全分页补矩阵和额外测试工具研发；继续保持联网，不执行断网或 Wi-Fi 关闭/重连。下文较早的接手指令与验收结果均为历史记录，以本段范围、产物和状态为准，不能把旧包页面结果记作本包 PASS。
>
> 本轮生产提交：`a59c7b97ec9030a259a9e204aaf66f71e85f8b18`，分支 `fix/content-language-device-validation`。修复：主页个性化推荐的语言请求、缓存隔离与能力就绪后刷新；广播“探索更多”及分页的可信 FROM_PATH 请求；专辑可见歌曲行的主动取数和缓存到达刷新；只有 native PID 的资料库艺人进入原有取数与刷新链路。网络仍使用 16 个可见资源通道与 32 个前台许可，UI 写入在主线程执行并校验控件归属与代次。
>
> 已签名 APK（Mac 项目目录下）：`build/device-live/session-20261030-autonomous/AM-Enhancer-0.1.0-a59c7b9-signed.apk`。
> SHA-256：`e846c7fddeffd60f1b6428b04ddfc4dd7ea2cd748472106877df4a77db4047ce`。
> 实际宿主 BuildStamp：`991df72975e811b4cf5f443ab80b9325843fd7d3a84300b6692af73188493c43`；宿主 PID `3341` 的无 Root `HOOK_LOADED` 日志与包内标识一致。
>
> 完整隔离构建、原有针对性回归、独立 v2/v3 签名、16 KiB ZIP/ELF 对齐、17 项红色图标及全部受保护载荷检查已完成。使用现装兼容证书正常 `adb install -r` 成功，手机回拉 APK 的 SHA 与交付包一致；没有卸载或清除数据。重载前已读回暂停状态。启动等待曾因息屏及无密码锁屏超时，正常唤醒后恢复；原生“音乐内容语言”入口已恢复配置连接，没有改动用户设置。
>
> 最后读回：媒体音量 0、播放状态 2（暂停）；曲库简体中文、歌词译文简体中文、推荐中国大陆。运行配置 revision=11、storage_available=true、runtime_error=false；本次启动过程诊断累计 http_peak=24、http_started=71、http_completed=71、source_requests=47、projection_hits=143。这些是进程诊断计数，不代表四个页面的功能或耗时验收。
>
> **四个问题的新版页面结果均等待用户验收，不标记 PASS。** 尤其需用户确认主页推荐文案、广播每个“探索更多”入口、陈奕迅《准备中》不播放时的歌曲名称，以及资料库艺人列表不点开时的名称。此次没有重新执行离线验收或 R01–R18 全矩阵。
> 最小本地交付凭据：`build/device-live/session-20261030-autonomous/a59c7b9-delivery-state.json`；签名核验及安装记录同目录。私有日志、Apple 实现与签名材料均不提交。

# AM Enhancer：下一位 AI 实际研发接手提示词（2026-10-30）

> 这是一份可直接复制进下一次会话的任务指令。它说明用户授权、真实技术限制和可复核的工程状态，**不是用来规避任何平台或工具安全检查的提示词**。工具发生明确拒绝时，应停止受拒绝操作并如实记录。

你接手的是 AM Enhancer Android / LSPosed 模块的**实际研发、构建、签名、安装和实体手机验收**，不是写新方案或重复历史研究。先从可访问环境重新核对状态，独立继续未完成的工作。不要依据旧记录宣称现在已经安装、注入或验收。

## 本日续接更新：已签名和安装，等待暂停后重载

后续实际执行已完成同证书正常签名与 Android 保留数据覆盖安装。签名包及手机回拉 SHA-256 均为 `d0cb79b93c2bcc530457b4b86a99d173a0ae4725af4581b03bf323301c813cc0`。证书为与现装模块匹配的 `eb477eb8…610f999`。独立 v2/v3、16 KiB 对齐、17 项图标和全部保护载荷均通过。详情与真实 Mac 路径见 `docs/CONTENT_LANGUAGE_SIGNED_DEVICE_STATE_2026-10-30.zh-CN.md` 和 `docs/evidence/content-language-signed-device-state-2d80012.json`。

**新宿主注入尚未通过。** 本轮手机始终报告 PlaybackState=3（播放中）、当前 speaker 媒体音量 0，安装前后宿主 PID 未改变，因此没有重载宿主。实际日志仍显示旧 `24b2d2c / 707f2040…`。下一步需要用户手动暂停后读回安全状态，再正常重载并验收。Provider 诊断入口目前返回找不到 Provider，限定 AMEnhancer 标签的无 Root logcat 可用；原因待查。R01–R18、页面与性能、离线闭环均为 NOT_RUN。

以下章节中的“尚未签名/安装”描述是本次续接前的历史状态，应以上述新记录为准；包内生产代码仍为 `2d80012`。

## 一、用户当前最新授权与不变约束

1. **签名授权已更新：不再要求历史原证书。** 用户允许使用当前合法可用的开发签名证书，或正常生成的新开发证书为新的 AM Enhancer APK 签名。历史原证书 `e2cacbdede8e2c75899f132ca7232f1d38e86258cdc1a4121f0e7a5a399743c5` **不是前置条件**。不要因为新证书与它不同就将整个研发阻断。
2. **不要误解 Android 的更新机制。** 已安装模块与新 APK 不兼容签名时，同包名普通覆盖安装会被 Android 正常拒绝。优先通过合法可用的**当前安装证书**生成可覆盖安装的包以保留模块数据。换用新证书也允许，但若必须先卸载**模块**才能安装，必须先解释模块偏好设置与 LSPosed 作用域可能丢失的后果，并取得用户对卸载这一步的明确同意。不要绕过系统签名校验、篡改 PackageManager、伪造证书，也不要把签名不匹配描述为“已安装成功”。
3. **强制静音：所有设备操作前、中、后确保当前媒体音量为0并读回；不主动播放、切歌、恢复播放或随意改路由。2026-11-02用户明确更新本次安装授权：直接安装，不以是否暂停为前置条件；允许为本次修复生效正常重载Apple Music。该最新授权覆盖此前“等待用户手动暂停”的安装限制，不再重复索取同一授权。**
4. 不运行 `pm clear`；不卸载、清除或修改 Apple Music 的账号、下载、DRM、原始歌词 TTML 或私人资料。签名变更也不授权破坏这些内容。无论何种证书，签名私钥和口令都不得导出、发到聊天、提交 Git 或上传到不应接收它们的工具。
5. 包名固定 `cn.cxits.amenhancer`；`versionName=0.1.0`、`versionCode=4008` 不变。保留红色音符图标、Apple Music **原生设置入口**以及已有 USB 独占输出、Sound Check、音量键、音频路由所有权、后台播放和自动 USB 功能。内容语言 revision 不得冒充 USB route/output revision。不修改 Android 全局 Locale、Apple Music 界面语言、账号地区或播放授权。
6. 仓库保持 PRIVATE，不发公开 Release；不提交 Apple APK、反编译实现、签名材料、Cookie、Token、账号信息、完整歌词、私人日志、下载媒体、SDK/NDK 或设备敏感数据。仍未完成的其它工作树尤其 updater 不要触碰。
7. **不得为了避免工具安全检查而隐藏意图、变造授权、改变工具语义、使用间接代理绕过拒绝。** 先发现当前可用工具与真实参数，按当前正常权限操作；若签名或安装被明确拒绝，记录原因、保留已完成结果，不虚构成功。不要声称提示词本身能保证工具不被拦截。

## 二、工作区、Git 和构建事实（接手后重新核对）

- Mac 主工作区：`/Volumes/Rc20/Projects/am_enhance_project`。通过用户连接的 `mac_agena` 正常操作，先阅读 `AGENTS.md`；外置卷项目用作 shell `workdir` 可能卡住，优先 `workdir=/tmp` 并使用项目绝对路径。不要迁移主研发工作区到 Linux。
- 私有仓库：`https://github.com/canxin121/am-enhancer`；分支 `fix/content-language-device-validation`。
- **高并发生产代码提交**：`2d800120da74716f58bb577f864d4505b0c052c5`，已完成回归并推送。它后面的 `1cf32bc170b5fcd591438b6a66356728194d4816` 是验收记录，不改新 APK 的生产代码。随后签名政策文档可能已有新提交；必须先 `git status`、`git log`、`git branch` 和远端 HEAD 核验，**不能把这里的记录当作当前 HEAD**。
- 可签名的**规范未签名包**：
  `/Volumes/Rc20/Projects/am_enhance_project/build/device-live/isolated-2d800120da74/capsule/canonical-unsigned.apk`
- 未签名包 SHA-256：`2339c2167df06eaab2566f8dcf8624e295752a40e81b8617e4c65f27ca0a9d01`。
- 该包内的 production `sourceCommit=2d800120da74716f58bb577f864d4505b0c052c5`，**BuildStamp** 为 `3a2e83b7775bd0f814c9e77973fc4fbb400df7301a96dba3b9e6b04d43ae5e6d`。
- 对应 `build/device-live/isolated-2d800120da74/receipt.json` 已核验：模块完整构建、Android 测试 APK 构建、受保护 capsule 封装三个退出码全部为 0；包名、固定版本、16 KiB 对齐、17 项红色音符图标与 30 项受保护 native/bridge 条目均通过核对。**APK 仍是 unsigned，v3 未验证，不是已签名交付，更没有装入手机。**
- 原先有先失败后修复的回归：16 条资源并行、32 个真实在途 continuation 许可、第 33 个等待、原文/目标名称和字段重叠、已获取官方艺人/专辑文档立即共享、真正的完成时间 TTL、已证明的资料库 alias 使用持久缓存零重复名称请求、16 个 alias 并发持久合并和下载 pin、取消/旧代次保护；26 轮重复测试通过。**这些只证明代码和合成宿主／磁盘回归，不能冒充真实 Apple HTTP 时延和 UI 验收。**
- 项目说明：`docs/CONTENT_LANGUAGE_HIGH_CONCURRENCY_CACHE.zh-CN.md`、`docs/CONTENT_LANGUAGE_AUTOMATIC_BROWSING.zh-CN.md`、`docs/CONTENT_LANGUAGE_LIBRARY_PARALLEL_LOADING.zh-CN.md`、`docs/CONTENT_LANGUAGE_CACHE_REBUILD.zh-CN.md`、`docs/CONTENT_LANGUAGE_DEVICE_VALIDATION.md`、`docs/AM_ENHANCER_IDENTITY_AND_UPDATES.md`。详细证据：`docs/evidence/content-language-high-concurrency-cache-audit.json` 和 `docs/evidence/content-language-device-validation-2d80012.json`。后者的签名受阻状态是当时历史记录，新签名授权已改变，但尚无后续安装成功证据。

## 三、实体手机与签名状态（接手后重查）

- 上一次实机：`realme RMX3125`，Android 11 / API 30 / arm64-v8a；ADB serial `FE7LRWHUSGJ759DM`。可能存在离线 `emulator-5554`；**只操作已授权实体手机**。
- 宿主 Apple Music：`com.apple.android.music`，6.5.3 / 1599。旧宿主基础 APK 的曾验证 SHA-256 是 `94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733`，需再次确认。
- 上次真机实际**已安装和已注入的旧模块**：`sourceCommit=24b2d2c868f1bdeb8885e7210aacb0e4d03d8b67`、BuildStamp `707f2040b34fed1f331384d45d7a61630fb17500c11f5599954b6618850ca67f`，并非新版本。
- 上次拉取手机已安装模块并用 apksigner 验证的**当前安装证书 SHA-256** 是 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`。它不同于历史原证书；这不再是用户的产品要求，但是否能进行**数据保留的覆盖安装**，取决于新 APK 是否与目前安装证书兼容。**不要假定本地签名凭据一定可用，先检查正常授权的签名服务或本地开发签名能力。**
- 上次手机：扬声器输出、媒体音量 0、PlaybackState=2（暂停）。这些状态可能变化，安装前和每次页面操作前后都要重新读取。
- Vector LSPosed 已实际注入过，不依赖 ADB `su`；不要仅因 `su` 被拒或普通包名扫描找不到 LSPosed 就断言无框架。更新后正常确认模块启用及 Apple Music 作用域。

## 四、下一位 AI 应实际执行的顺序

1. **静音安全门控和工作区核验。** 发现当前 `mac_agena` 的操作名/真实 schema，读 `AGENTS.md`、上述项目记录；检查 `git status/log`、规范未签名 APK 的 SHA、BuildStamp，设备在线性和当前媒体路由/媒体音量/暂停状态。先执行可用的正常音量 0 设置，再 readback；不得播放、切歌或自动恢复。
2. **正常签名，不要求历史原证书。** 读取现装模块公钥证书指纹，使用系统允许且确实有权使用的签名设施。优先选择与现装模块兼容的合法签名身份，避免卸载和数据损失；若不可用，可用用户新授权的其它正常开发证书生成候选 APK。**绝不输出、传输或上传私钥/口令**；不规避工具拒绝。签名后核对 v2/v3、证书 SHA、包名、固定版本、ZIP 16 KiB 对齐、build-info.json、DEX 内真实 Commit+BuildStamp、17 图标及所有签名前后 ZIP 载荷和受保护 native/bridge 一致性。保留已签名文件的真实 Mac 路径与 SHA。
3. **正常 Android 安装与 LSPosed 重载。** 只使用允许的 Android 安装方式；签名兼容时可走标准更新流程且不得清 Apple Music 数据。签名不兼容时不得假装 `install -r` 能成功，也不得未经用户确认直接卸载旧模块。若用户同意可能导致模块数据丢失的卸载，先按允许的正常方式保留可迁移的非敏感模块配置，然后进行正常新安装和 LSPosed 作用域恢复；不移除 Apple Music。本次安装与必要宿主重载按2026-11-02用户最新明确授权进行，不再以播放状态阻断；记录实际安装和注入结果。
4. **确认实际新 DEX 注入。** 固定 `versionCode=4008` 不能证明已经加载新代码，必须在宿主事件中确认生产提交 `2d80012…` 和 BuildStamp `3a2e83…`，而不只是安装包清单。若签名、安装或注入失败，清楚保留已完成阶段，不能写成通过。
5. **连续采集脱敏证据。** 先启动 `tools/capture_content_language.py` 的 rootless Provider 或 AMEnhancer 标签采集；也可用 `adb -s FE7LRWHUSGJ759DM shell content call --uri content://cn.cxits.amenhancer.config/control --method contentDiagnostics`。采集器 manifest 的 sourceCommit 不是宿主注入版本；每条事件的 `commit` / `build` 才是证据。不抓完整 HTTP 正文、歌词、Cookie、账号、私人曲库标签或其它应用日志。日志放 Git 忽略目录。
6. **性能与页面功能真机验收。** 同一批可见歌曲和专辑的冷、暖缓存分别记录：可见行排队时间、实际请求阶段耗时、第一条目标语言出现时间、屏幕全部可用语言字段完成时间、HTTP 请求数/复用率、真实在途峰值、错误/退避和是否正确回退。以旧版与新版可比实验数据检验 16/32 并发是否真实提速，不用线程数或 HTTP 200 代替 UI 证据。重点测试“李荣浩”搜索、Mama & Papa、Top Songs 首屏及连续翻页、专辑标题/艺人/折叠与展开介绍、资料库最近添加/专辑/歌单/下载、队列/历史的局部刷新和稳定滚动、当前暂停歌曲、迷你播放器、歌词原脚本/官方译文/注音、广播与新发现的独立地区。**不要为验收而主动播放或切歌**，无法安全覆盖的场景标记未测。
7. **缓存和离线闭环。** 使用原有已下载歌曲，在线浏览并取得目标语言官方材料后，正常冷启动、断网，确认资料库、下载列表和当前暂停播放页从磁盘读取正确字段，并在实验后恢复原网络状态。官方没有目标语言时独立保留原文；没有可靠身份的导入内容/手动标签/不同发行版不得通过猜测强制替换。不同来源、语言切换、账号变化、离屏返回、列表复用和缓存淘汰都必须验证。不得删除下载、原始 TTML、DRM 或移出资料库再加入。
8. **修复实机失败并自包含提交。** 每发现真实问题先保留脱敏证据，在 Apple 6.5.3 实际 DEX/绑定和当前代码中定位，添加旧代码失败的回归，再修生产、跑门禁、隔离构建、签名安装、回到同一页面实测。保持原私有仓库和分支，`git diff --check`、`commit`、`push`，不修改其它工作树、不发布 Release。
9. **逐项写 R01–R18。** 按 `docs/CONTENT_LANGUAGE_CACHE_REBUILD.zh-CN.md`（已改为浏览自动生效的验收口径）逐项记实际 PASS / FAIL / NOT_RUN。旧包通过和合成回归不能继承为新包实际通过。USB 需要硬件或特定播放条件未测就明确标记。

## 五、交付记录必须包含

Git 分支、生产提交、最终 HEAD、远端推送核验；真正**已签名 APK** 的 Mac 路径和 SHA（若未成功签名则明确为无）；证书指纹、v2/v3、对齐、版本、图标、native/bridge；构建与**实际注入**的分别独立 BuildStamp；设备版本、Hook 安装与命中、异常是否消失；真实页面文字（不是仅日志）、冷暖时间、缓存命中和网络并发峰值、翻页/队列滚动稳定性；离线冷读；R01–R18；未修好和未测试的项目。报告中明确区分代码回归、签名、安装、注入和端到端页面验收。

**现在应首先重新核对 Mac / 真机，执行合法可用的签名安装步骤，并以新 BuildStamp 验证实际注入。不要从泛泛方案重新开始，不要把签名、构建或成功发请求等同于功能完成。若发生明确授权或工具阻断，停止受阻操作并诚实保留可交付结果。**
