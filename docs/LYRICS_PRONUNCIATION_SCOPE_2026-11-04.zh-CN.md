# 外部注音作用范围与来源真实性修复

> 后续实机反馈揭示 `539e00d` 的原生 ABI 回归：不存在的 `SongInfoNative.getPronunciation()` 使歌词 Hook 与来源入口未能安装。本文件保留当时的对齐分析和离线结果；该 APK 不能视为已验收版本。后续源码修复及更正后的验证见 [原生 ABI 回归记录](LYRICS_NATIVE_ABI_REGRESSION_2026-11-04.zh-CN.md)。

## 本轮状态

起点为 `build/lyrics-source-worktree` 的 `fix/lyrics-actual-source-v7 @ 5f1b07f997a3b6a936cc08f0f6b6e528e24f9d23`，工作树干净。稳定 `main @ 2fe40d8` 未修改。公开版本保持 `0.1.0 / 4008`。

本轮第一次 `adb devices -l` 识别到 PJZ110，随后在读取系统版本、应用版本及当前安装 APK 之前设备断开。之后设备列表为空。因此本轮尚不能确认当前手机 Apple Music 版本、当前安装 sourceCommit 或签名；任何旧 APK 均只作为历史记录，不能代替当前手机证据。

## 已找到的排版根因

旧 `ContentLanguageExternalLyricsDocument.additions()` 把整句外部罗马音包装成一个带 begin/end 的 TTML span，begin 取 Apple 原文段落开始时间，end 取段落结束时间。保留原文 body 字节及原始时间轴仍不足以保证渲染正确。

对本地已存的两个 Apple APK 做只读检查后，两个版本的逐字歌词适配器都表现出相同契约：先以 pronunciation word 的 begin 为键建立映射，再以每个 original word 的 begin 查找注音，并为该原文词和该注音建立一个垂直布局组。注音 span 的 end 并不把布局作用范围扩展到剩余原文词。因此，整句注音从首词开始时，只会绑定首词，导致“首字、整句罗马音、剩余原文”的错误阅读顺序。

检查对象：

| Apple Music | 本地 APK SHA-256 | 结构证据 |
| --- | --- | --- |
| 6.5.3 / 1599 | `94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733` | 原文词 begin 查找 pronunciation begin 的映射，创建词/注音布局组 |
| 7.0.0 / 1614 | `0b063d70fc55b8a7a1f304ef8a1e8a60b59aa22cd18ab911034d8852a2278bbc` | 同一开始时间映射和词/注音布局逻辑 |

历史真机截图 `build/device-live/apple700-abi-audit/lyrics-final-validation/player.png` 中可直接观察到上述错误，证明此前“有非空注音”的验收没有覆盖阅读顺序。截图、Apple APK 和反编译实现只保存在 Git 忽略目录，不提交。

另有独立的映射风险：翻译和注音共用宽松的逐 p 文本匹配；局部原文也可能匹配整句外部原文；辅助行使用最近时间戳；同文本副歌被直接复用；缺少完整原生词及背景声作用范围模型。

来源真实性也存在已确认的问题：

1. `Projection` 只检查整个 TTML 是否改变，翻译成功就可能同时携带实际没有写入的注音来源。
2. 原先官方非空检测使用 `getHtmlTranslation` / `getHtmlPronunciation`，两版真实 `LyricsLineNative` ABI 均没有这些成员；实际成员是 `getHtmlTranslationLineText` / `getHtmlPronunciationLineText`。旧合成宿主模拟了错误方法，因此未暴露该错误。
3. 6.5.3 的菜单调用三参数 `attach`，实际来源回调固定为空、官方候选回调固定为 false，无法显示真实勾选和官方候选。
4. 7.0 的官方注音可用性在投影前固定为 false；部分生效判断只检查语言存在，没有验证 setter、getter 和对应非空内容；切到不支持的新歌曲时旧 owner 未撤销。
5. 同语言官方/外部轨如果只是并列追加，不能证明原生解析器选中了哪一条。官方探测如果在 live pointer 上遍历 setter，也会影响用户原本的选择。

## 修复契约

- 翻译与注音独立对齐，分别返回实际写入回执。
- 注音先验证完整原文句子/组及出现位置，再验证作用范围。多 p 组不会借用第一个 key 代表整句。
- 行级 LRC 不会被伪装成逐字音译；多词原文没有可靠词级证据时跳过。
- QQ QRC 若同时提供原文和音译逐词时间，仅在原文字边界以及同来源时间区间严格吻合时使用；输出沿用 Apple 已有词的 begin/end。不得按词序号、最近时间或字符比例猜配。
- 不生成零宽占位词或虚构的结束时间，不改变 Apple body、原文字词或播放时间轴。
- 同语言外部轨必须有唯一、可追踪的写入结果；官方轨的候选证据来自未注入外部内容的独立原生 baseline。
- 偏好保存、下载、TTML 写入、原生选中是不同阶段。只有当前歌曲/账号/queue 对应原生对象的真实选择和非空内容才用于勾选。
- 6.5.3 与 7.0 的来源入口均传递实际来源/官方轨证据；重新解析要跟踪当前 pointer，旧异步结果不能重新成为当前状态。

## 真实外部数据检查

2026-11-04 使用既有匿名接口检查了用户指定歌曲的 252 秒同艺人候选；未发送用户账号、Apple Token 或 Cookie，也未把歌词正文提交进仓库。

| 来源 | 真实材料及生产助手结果 | 能证明的范围 |
| --- | --- | --- |
| QQ | 原文/roma 各 48 个行标记；严格解析保留原文 44 行/370 词、roma 27 行/286 词；27 对具有完全相同的行时间区间，其中 25 行能够完整消费 232 个原文词与 261 个 roma 词 | 证明同来源词级时间区间可用；使用的是源原文词向量及重置后的时钟，没有本轮真实 Apple 词向量，因此不等于 25 行 Apple 实机显示通过 |
| 网易 | 原文 YRC 49 行/396 个逐词标记；romalrc 与 yromalrc 都只有行时间，没有注音逐词标记 | 只有原文逐词时间不能证明注音逐词对应；Apple 多词原文不能据此生成一个整句假词 |

真实 QQ 材料还暴露了合成输入没有覆盖的格式：933 字符的有界元数据前缀，以及各轨中恰好位于相邻真词边界的零时长纯空白 tick。助手仅识别完整元数据标签并忽略经验证的零时长格式标记；正时长全空行、重叠、跨边界或有剩余未消费词的行仍跳过。初版助手对该真实原文返回 0 行的失败，以及修正后的上述结果，都保留在 Git 忽略的脱敏诊断记录中。

## 来源列表

保留原生歌词菜单入口，将来源弹窗改为紧凑歌曲行：小型平台标识、歌名、歌手、专辑与平台、右侧实际来源勾选，使用宿主深浅主题和细分隔线。移除状态卡、相关程度宣传文案以及 AUTO/OFF 假来源。保存来源偏好不产生乐观勾选。

## 验证边界

提交前定向测试已通过：Document 62、Words 77、NativeSource 25、Provider 49、6.5 host/source/menu 25、7.0 37 项断言，以及 fixture 中既有自动获取、所有权、菜单和原生投影测试。新增首词错误绑定回归针对旧 `5f1b07f` 精确失败、针对修复实现通过。来源列表通过实际 Android SDK 35 / Java 8 编译，`git diff --check` 通过。

## 完整构建与候选 APK

代码提交：`539e00d95fda24bf1d2d4d62bc1f76c9caefe21d`，分支仍为 `fix/lyrics-actual-source-v7`。运行用户要求的完整命令：

```bash
AMHIFI_UNSIGNED_ONLY=1 bash build.sh
```

后台构建进程实际退出码为 0，日志以 `Compilation complete: unsigned APK only; no signing key accessed.` 结束。完整日志位于项目根目录的 Git 忽略路径 `build/lyrics-diagnostics-20261104/full-build-539e00d.log`。除上述歌词回归外，构建内的 CTest 2/2、核心 12,468、日志隐私 115、USB 用户音量 1,983、material 并发 181、runtime/disk 787 项及其余既有门禁均通过；图标检查 17 项通过。Java 8 弃用、测试反射 final 字段的未来限制等提示均未导致本轮构建失败。

随后使用项目既有 `signing/local-20261030/sign-apk.py` 与本地证书生成候选包，没有修改签名身份或读取输出密钥口令。

- 签名包：`/Volumes/Rc20/Projects/am_enhance_project/build/lyrics-diagnostics-20261104/AM-Enhancer-0.1.0-539e00d-signed.apk`
- APK SHA-256：`0dde3e348897c9f56f0982a7ed91968d0532a5434ed7a41b9bc3d9900734a51a`
- 证书 SHA-256：`eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`
- 内嵌 sourceCommit：`539e00d95fda24bf1d2d4d62bc1f76c9caefe21d`
- 内嵌 Build ID：`785e98844933a2644cca8f67723a851db530178d78308d16b4c975da49e1d5f2`
- 版本：`0.1.0 / 4008`，未改变。

独立包核验通过：ZIP 完整性；包名、版本与配置 authority；无启动器入口；BuildStamp 同时存在于资源及 DEX；Xposed 入口；三 ABI JNI 库；16 KiB ZIP 对齐；无签名密钥和字体打包。签名前后 ZIP 成员内容相同。与保留的 `5f1b07f` 未签名基线比较，三个 ABI 的 USB 原生库与 `legacy-sink.dex` 均逐字节相同。

默认 `apksigner verify` 在 manifest 的 minSdk 30 范围验证 v3 成功，不报告 v2 已验证；单独以 SDK 24–27 范围验证 v2 也成功，两个方案证书一致。这是两次不同 SDK 范围的验证，不曾通过修改 APK 或放宽签名失败断言来获得通过。

签名证书与本地历史 `installed-before.apk` 一致，但这仅为历史证据。**当前手机证书仍未读取，不能宣称已满足当前设备同证书覆盖安装条件。**

脱敏汇总见 [构建与验收证据](evidence/lyrics-pronunciation-scope-20261104.json)。本记录的后续文档提交不改变候选 APK 对应的修复代码提交。

## 尚未完成的实机验收

最后一次只读检查中，ADB 没有列出任何设备，USB 产品枚举也没有发现 PJZ110、RMX3125 或 Android/OPPO/OnePlus/realme/MTP 匹配项。本轮没有安装新模块，没有清除应用数据、卸载模块或修改 USB 音频设置。

| 验收项目 | 本轮结果 |
| --- | --- |
| 首词错误绑定的旧实现失败、新实现通过 | JVM/XML 回归通过 |
| 完整构建及签名包完整性 | 通过 |
| 真实 QQ/网易数据结构检查 | 已完成；范围见上表 |
| 当前手机系统、Apple Music 版本、已安装 sourceCommit 和证书 | 设备断开，未确认 |
| 保留数据覆盖安装及运行时注入 BuildStamp | 未执行 |
| 新 APK 的《One Last Kiss》原文/官方/网易/QQ 视觉对照 | 未执行 |
| 翻译与注音独立开关、重复副歌、同步、切歌与重解析 | 代码回归通过；真机未验收 |
| 来源真实勾选、Apple 官方切回、深浅色紧凑列表 | 代码与编译检查通过；真机未验收 |

网易此次返回的注音只有行时间；在 Apple 多词原文上无法证明正确作用范围时，本实现主动跳过该行。因此不能声称网易注音已完整支持用户指定歌曲。QQ 的 25 行成功来自同来源词区间验证，仍需当前 Apple 原生词向量和实际显示确认覆盖率。

设备重新连接后，必须先读取实际应用版本、已安装 APK 的内嵌 sourceCommit 与证书，再决定是否可执行保留数据覆盖安装；随后完成关闭外部注音的原文对照、确有官方轨时的官方对照、网易/QQ 分别切换、原文连续性与重复副歌、翻译/注音独立开关、切歌/重解析、实际来源勾选和深浅主题列表检查。

**本轮不记为全部验收通过。** JVM fixture、源码编译、匿名接口数据、历史截图及 APK 静态检查均不能替代新构建的真实手机显示验收。
