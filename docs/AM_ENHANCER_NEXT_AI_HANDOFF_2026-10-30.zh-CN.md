> **2026-11-01 最新：资料库合辑遗漏已修复并安装，等待宿主暂停后重载。**
> 延续用户最新范围：保持联网，不执行断网；用户负责页面验收，不新增批量页面扫描或测试框架。媒体音量操作前后读回 0，不播放、切歌、改路由，不结束播放中的宿主。
>
> 生产提交 `d239a7c8863b68183acc70fdc65c34df72b769d4`。对照 6.5.3 实际 DEX，修复三处合辑漏接：H5 专辑查询在默认 ALBUM 掩码上加入 COMPILATION；显示模型与来源模型接受经审计的专辑类型 5。索引与 offset 重读使用相同查询；精确类、PID/catalog、完整成员来源及署名保护保留。16 个可见资源通道、32 个前台许可、主线程 UI 写入均未改变。
> 仅在既有 NativeCollections suite 补最小回归：旧 HEAD 的 HostSource 在可见合辑 PID 查找处失败，修复版 230 项断言通过，导入/自定义成员和多艺人署名保护仍通过。完整隔离模块构建、原有构建门禁、测试 APK 构建和 capsule 封装完成；这些不是新包页面验收。
>
> 已签名 APK：`build/device-live/session-20261030-autonomous/AM-Enhancer-0.1.0-d239a7c-signed.apk`；SHA-256 `59f82cd564e0fd31a2635fc0e03cec206ebd883cf267fa366b8cf288bdc6c1c6`。
> 新包 BuildStamp `c74462f65d896ad4e56aee3a44c9df269da17b91cbed562b3b84f9bc86485ee1`。使用现装兼容的本地开发证书 `eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999` 正常签名；独立 v2/v3、16 KiB ZIP/ELF、32 项包条目、30 项受保护载荷和 17 项红色图标均通过。包名及 0.1.0/4008 不变；私钥和口令未导出。
> 正常 `adb install -r` 成功，手机回拉 APK 的 SHA 与签名包一致；未卸载或清数据。更新后通过宿主原生“音乐内容语言”入口恢复正常配置连接，无 Root provider 诊断已恢复 COMPLETE；曲库简体中文、歌词译文简体中文、推荐中国大陆保持原值。
>
> **实际宿主仍为旧代码，不能标记本修复已注入或页面 PASS。** 最后读回媒体音量 0、播放状态 3、PID 3341 不变。新采集的 `RUNTIME_RELOAD_REQUIRED` 明确给出 loaded=`991df72975e811b4cf5f443ab80b9325843fd7d3a84300b6692af73188493c43`、installed=`c74462f65d896ad4e56aee3a44c9df269da17b91cbed562b3b84f9bc86485ee1`；旧宿主提交仍为 `a59c7b97ec9030a259a9e204aaf66f71e85f8b18`。因为仍在播放，没有强制停止或重载宿主。
> 下一步仅在重新读回宿主暂停后正常重载，核对实际新 BuildStamp，再由用户验证资料库合辑卡片和页头的艺人名称。新包页面、冷/热加载耗时、缓存与并发实测、R01–R18 均未重新验收；不把旧进程计数、合成回归或安装成功当作通过。离线测试按用户要求不执行。
> 本地凭据：`build/device-live/isolated-d239a7c8863b/receipt.json`、`build/device-live/compilation-source-regression-20261031/result.json`，以及上述 session 目录内的 `signed-d239a7c-independent-verification.json`、`install-d239a7c8863b.json`、`d239a7c-connected-readback.json`。设备诊断与 DEX 审计材料仅保留本地，不提交。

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
3. **强制静音：所有设备操作前、中、后确保当前媒体音量为 0，并读回。禁止主动播放、切歌、恢复播放，不随意切换音频路由。如果当前 Apple Music 仍在播放，不得为加载 Hook 强制结束它；先处理不需要重载宿主的部分，必要时请用户手动暂停。**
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
3. **正常 Android 安装与 LSPosed 重载。** 只使用允许的 Android 安装方式；签名兼容时可走标准更新流程且不得清 Apple Music 数据。签名不兼容时不得假装 `install -r` 能成功，也不得未经用户确认直接卸载旧模块。若用户同意可能导致模块数据丢失的卸载，先按允许的正常方式保留可迁移的非敏感模块配置，然后进行正常新安装和 LSPosed 作用域恢复；不移除 Apple Music。任何 UI 刷新、宿主重新加载只能在确认**当前不播放**时进行，不能在播放中杀进程。
4. **确认实际新 DEX 注入。** 固定 `versionCode=4008` 不能证明已经加载新代码，必须在宿主事件中确认生产提交 `2d80012…` 和 BuildStamp `3a2e83…`，而不只是安装包清单。若签名、安装或注入失败，清楚保留已完成阶段，不能写成通过。
5. **连续采集脱敏证据。** 先启动 `tools/capture_content_language.py` 的 rootless Provider 或 AMEnhancer 标签采集；也可用 `adb -s FE7LRWHUSGJ759DM shell content call --uri content://cn.cxits.amenhancer.config/control --method contentDiagnostics`。采集器 manifest 的 sourceCommit 不是宿主注入版本；每条事件的 `commit` / `build` 才是证据。不抓完整 HTTP 正文、歌词、Cookie、账号、私人曲库标签或其它应用日志。日志放 Git 忽略目录。
6. **性能与页面功能真机验收。** 同一批可见歌曲和专辑的冷、暖缓存分别记录：可见行排队时间、实际请求阶段耗时、第一条目标语言出现时间、屏幕全部可用语言字段完成时间、HTTP 请求数/复用率、真实在途峰值、错误/退避和是否正确回退。以旧版与新版可比实验数据检验 16/32 并发是否真实提速，不用线程数或 HTTP 200 代替 UI 证据。重点测试“李荣浩”搜索、Mama & Papa、Top Songs 首屏及连续翻页、专辑标题/艺人/折叠与展开介绍、资料库最近添加/专辑/歌单/下载、队列/历史的局部刷新和稳定滚动、当前暂停歌曲、迷你播放器、歌词原脚本/官方译文/注音、广播与新发现的独立地区。**不要为验收而主动播放或切歌**，无法安全覆盖的场景标记未测。
7. **缓存和离线闭环。** 使用原有已下载歌曲，在线浏览并取得目标语言官方材料后，正常冷启动、断网，确认资料库、下载列表和当前暂停播放页从磁盘读取正确字段，并在实验后恢复原网络状态。官方没有目标语言时独立保留原文；没有可靠身份的导入内容/手动标签/不同发行版不得通过猜测强制替换。不同来源、语言切换、账号变化、离屏返回、列表复用和缓存淘汰都必须验证。不得删除下载、原始 TTML、DRM 或移出资料库再加入。
8. **修复实机失败并自包含提交。** 每发现真实问题先保留脱敏证据，在 Apple 6.5.3 实际 DEX/绑定和当前代码中定位，添加旧代码失败的回归，再修生产、跑门禁、隔离构建、签名安装、回到同一页面实测。保持原私有仓库和分支，`git diff --check`、`commit`、`push`，不修改其它工作树、不发布 Release。
9. **逐项写 R01–R18。** 按 `docs/CONTENT_LANGUAGE_CACHE_REBUILD.zh-CN.md`（已改为浏览自动生效的验收口径）逐项记实际 PASS / FAIL / NOT_RUN。旧包通过和合成回归不能继承为新包实际通过。USB 需要硬件或特定播放条件未测就明确标记。

## 五、交付记录必须包含

Git 分支、生产提交、最终 HEAD、远端推送核验；真正**已签名 APK** 的 Mac 路径和 SHA（若未成功签名则明确为无）；证书指纹、v2/v3、对齐、版本、图标、native/bridge；构建与**实际注入**的分别独立 BuildStamp；设备版本、Hook 安装与命中、异常是否消失；真实页面文字（不是仅日志）、冷暖时间、缓存命中和网络并发峰值、翻页/队列滚动稳定性；离线冷读；R01–R18；未修好和未测试的项目。报告中明确区分代码回归、签名、安装、注入和端到端页面验收。

**现在应首先重新核对 Mac / 真机，执行合法可用的签名安装步骤，并以新 BuildStamp 验证实际注入。不要从泛泛方案重新开始，不要把签名、构建或成功发请求等同于功能完成。若发生明确授权或工具阻断，停止受阻操作并诚实保留可交付结果。**
