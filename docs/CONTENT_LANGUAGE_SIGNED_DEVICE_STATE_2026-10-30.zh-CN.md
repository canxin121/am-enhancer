# 2d80012 实机续接：已签名、已覆盖安装，等待暂停后重载

记录日期：2026-10-30（Asia/Singapore）。

## 当前结论

规范 2d80012 APK 已使用与当前安装模块相同的本地开发证书完成签名，并通过 Android 正常 `adb install -r` 成功覆盖安装。独立回拉手机 APK 后 SHA-256 完全相同。没有卸载模块或 Apple Music，没有清除任何应用数据。

**新宿主注入和端到端页面验收尚未执行。** 手机 Apple Music 在所有本轮状态读回中均为 `PlaybackState=3`（正在播放），其 PID 在安装前后保持不变。遵照用户与接手记录的安全要求，没有为了加载 Hook 结束宿主；下一步必须在用户手动暂停后重新读回音量与状态，再正常重载。

本轮重新读取的宿主日志仍是旧注入 `24b2d2c / 707f2040…`。固定版本号、成功安装和新 APK 内 BuildStamp 不能替代新宿主注入证据。

## Git 与构建来源

- 分支：`fix/content-language-device-validation`。
- 接手时本地和远端 HEAD：`2a7904fddea4a7f0d9b99979cc4819202561c9f4`，工作区干净。
- APK 生产代码提交：`2d800120da74716f58bb577f864d4505b0c052c5`。
- 本轮复用并独立核验已有规范构建，没有修改生产代码；历史构建退出码和回归不能当成本轮实机通过。
- 未触碰其它工作树或 updater。

## 真实已签名产物

Mac 路径：

```text
/Volumes/Rc20/Projects/am_enhance_project/build/device-live/session-20261030-resume/AM-Enhancer-0.1.0-2d80012-signed.apk
```

- SHA-256：`d0cb79b93c2bcc530457b4b86a99d173a0ae4725af4581b03bf323301c813cc0`。
- 开发证书 SHA-256：`eb477eb8fb3bdbfe3dbc491ef8f7319fb9d7a324673b9e54d4dba1e24610f999`，与本轮从手机拉取的旧模块证书一致。
- 新包 BuildStamp：`3a2e83b7775bd0f814c9e77973fc4fbb400df7301a96dba3b9e6b04d43ae5e6d`。
- 包名：`cn.cxits.amenhancer`；版本：`0.1.0 / 4008`。
- 规范未签名输入 SHA-256：`2339c2167df06eaab2566f8dcf8624e295752a40e81b8617e4c65f27ca0a9d01`。

使用项目已有本地签名 helper，凭据只在本地进程读取。没有把私钥或口令写入日志、聊天、提交或上传。没有更改应用内更新器信任规则。

### 独立校验结果

| 校验 | 结果 |
|---|---|
| 包名、versionName、versionCode | PASS |
| 安装证书与新包证书兼容 | PASS |
| APK v2 密码学验证 | PASS，验证器限定 API 24–27 |
| APK v3 密码学验证 | PASS，验证器限定 API 30 |
| 16 KiB native ZIP 对齐 | PASS，三个 ABI 均独立检查偏移 |
| BuildStamp JSON 与 DEX 中 Commit/BuildStamp | PASS |
| 红色音符 17 项资源 | PASS，与封装 manifest 一致 |
| 30 项保护条目，包括 native/bridge | PASS |
| 全部 32 条 ZIP 数据载荷签名前后逐字节一致 | PASS |
| 正常覆盖安装 | PASS，系统返回 Success |
| 手机回拉 APK 与签名交付 SHA 一致 | PASS |
| 新 DEX 实际注入 | NOT_RUN，宿主仍播放，未重载 |

v2/v3 的 SDK 参数仅用于分别验证签名方案，不代表新增 Android 24–27 运行兼容性。默认验证选择 v3 时输出的 v2=false 不代表 v2 签名缺失；本轮已分别验证两种方案。

## 手机与安全读回

- realme RMX3125，Android 11 / API 30。
- Apple Music：`com.apple.android.music / 6.5.3 / 1599`。
- 安装时间：2026-10-30 18:00:26（Asia/Singapore）。
- 操作前后当前扬声器媒体音量均为 0，当前路由均为 speaker。
- 安装前后宿主 PID 不变；播放状态均为 3。
- 没有请求播放、切歌、恢复播放、输出路由切换、宿主强制结束、应用数据清除或网络状态变更。
- 没有启动或操作模拟器。
- 没有重新勾选/更改 LSPosed 作用域；新运行时启用状态仍待暂停后实核，不能以正常更新推定其已验证。

## 实际运行时与诊断问题

安装前后限定 `AMEnhancer` 标签、无 Root 的脱敏 logcat 均观察到旧宿主事件：

- commit：`24b2d2c868f1bdeb8885e7210aacb0e4d03d8b67`。
- build：`707f2040b34fed1f331384d45d7a61630fb17500c11f5599954b6618850ca67f`。

`contentDiagnostics` 的默认用户调用与显式 `--user 0` 调用均返回 `Could not find provider: cn.cxits.amenhancer.config`。APK manifest 与 PackageManager 均有正确 authority，模块 installed=true、hidden=false、suspended=false、stopped=false，当前用户为 0；根因尚未确认。没有规避 Provider 身份校验或改动系统权限。限定标签的无 Root logcat 采集可用。

另有可观测性限制：`ContentLanguageRuntime.status()` 中的完整请求/名称缓存命中/传输峰值目前未由生产 Provider 导出。trace 有限流和丢失计数，事件数量不能直接当作完整 HTTP 请求数或完整缓存命中率。该限制需要在性能验收中明确处理，不得把 16/32 配置上限写成实际峰值。

## 页面、性能与离线

新运行时未加载，所以搜索、Top Songs 全部分页、艺人、专辑、官方介绍、资料库、下载、歌单、队列、历史、迷你播放器、当前暂停歌曲、歌词原文/官方译文/注音、广播与新发现均为 **NOT_RUN**。没有把旧运行时页面或旧日志当成新包结果。

冷/热缓存首项中文时间、整屏完成时间、完整 HTTP 数量、缓存命中、真实并发峰值、失败退避及最终页面刷新均未测量，记录为 null/NOT_RUN，不是 0。队列/历史滚动稳定性与当前暂停歌曲自动更新也未测量。

联网获取 → 正常冷启动 → 断网读取的持久化闭环为 **NOT_RUN**。没有修改下载、原始 TTML、DRM、账号或网络。

## R01–R18

采用 `docs/CONTENT_LANGUAGE_AUTOMATIC_BROWSING.zh-CN.md` 的当前自动浏览验收口径。以下结果全部针对本次新运行时；旧版本与合成回归不继承。

| 编号 | 内容 | 状态 |
|---|---|---|
| R01 | 旧资料库项目浏览时自动获取 | NOT_RUN |
| R02 | 语言选择覆盖旧缓存并跨重启保留 | NOT_RUN |
| R03 | 既有下载在线获取后冷启动离线读取 | NOT_RUN |
| R04 | 离线原文回退与联网后页面续取 | NOT_RUN |
| R05 | 原始歌词与译文/注音素材独立持久化 | NOT_RUN |
| R06 | 官方缺失按字段回退 | NOT_RUN |
| R07 | 全部分页与不同下载页可见项发现 | NOT_RUN |
| R08 | 快速语言切换与迟到结果隔离 | NOT_RUN |
| R09 | 重启保留已提交缓存并恢复获取 | NOT_RUN |
| R10 | 跟随官方时撤销投影、保留原记录 | NOT_RUN |
| R11 | 账号与本地库实例隔离 | NOT_RUN |
| R12 | 发行版/显式/现场版身份匹配 | NOT_RUN |
| R13 | 导入内容与手动标签保留 | NOT_RUN |
| R14 | 宿主同步/模型重建/当前歌曲更新 | NOT_RUN |
| R15 | 空间不足、持久化失败和淘汰边界 | NOT_RUN |
| R16 | 增量浏览、重复列表、下载去重持久化 | NOT_RUN |
| R17 | USB 所有权、路由、revision 与播放保护 | NOT_RUN |
| R18 | 各页面、通知锁屏、复用与滚动稳定性 | NOT_RUN |

本轮安装期间静音、宿主 PID 与播放状态未改变的事实不能单独使 R17 或 USB 硬件验收通过。

## 证据与下一步

可提交的脱敏摘要：`docs/evidence/content-language-signed-device-state-2d80012.json`。

本地未提交证据位于 `build/device-live/session-20261030-resume/`：

- `signed-independent-verification.json`：签名、对齐、载荷与构建身份。
- `installation-receipt.json`：正常更新、安装前后安全状态、手机回拉 SHA。
- `postinstall-runtime.json`：新旧安装/注入分离和 Provider 问题。
- `baseline-logcat/`：既有无 Root 采集器的脱敏事件；属于旧运行时。

**下一步是用户手动暂停 Apple Music。** 暂停后重新读回当前媒体音量 0 与播放状态，再进行正常宿主重载、LSPosed 作用域实核、新 BuildStamp 注入确认、Provider 故障定位及新包各页面/性能/离线验收。本记录不表示整个研发任务已经完成。
