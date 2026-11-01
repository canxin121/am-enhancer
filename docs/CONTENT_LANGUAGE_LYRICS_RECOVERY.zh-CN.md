# 日语歌词注音与中文译文：First Love 定点排查

本次围绕用户指定的《First Love (Remastered 2014)》验证，结论只适用于当前手机、当前账号和本次取得的官方素材。

## 实机结论

- 原始配置把“注音语言”和“注音脚本”分别设为简体中文、Hans；译文和注音显示均跟随 Apple 开关。
- 改为日语 `ja-JP`、拉丁字母 `Latn`，并选择“显示（仅素材实际可用时）”后，官方发音素材可被正常选择。
- 当前歌词原文为日语 `ja`。实际缓存提供一个发音候选 `ja-Latn`，native 选择结果为 AVAILABLE。手机当前视口出现 27 个非空且包含 Latin 字母的 pronunciation_word。
- 中文译文目标仍为 `zh-Hans`，显示为 on；当前返回和缓存的译文候选为 0，结果为 OFFICIAL_UNAVAILABLE。没有把“未显示”直接推断为“官方无素材”，而是在成功补取后重新解析缓存并核对了候选列表。
- 原文脚本 Hans 沿用既有用户配置；日语不具备该脚本时仍保留日文原文，未阻断独立罗马音选择。
- 上述设置修改、冷启动和目标页面读回期间，当前歌曲保持暂停，位置约 5620 ms，speaker 媒体音量 0。没有主动播放、切歌或改变输出路由。构建期间手机后来开始播放另一首歌，因此安装前暂停检查未通过，尚未更新模块。

模块目前选择、缓存和显示同一发行版本的官方歌词素材，不生成官方没有提供的中文译文。Apple 也说明翻译和发音只覆盖部分歌曲和语言：
https://artists.apple.com/support/1112-send-your-lyrics-to-apple-music

这不能外推为全部日语歌均有罗马音，也不能外推为所有《First Love》发行版本和地区都没有中文译文。

## 另一个真实缺陷：在线暂态失败后不自动恢复

保存新歌词目标后，原有 native 来源证据出现修订变化。来源检查正确抛出 `InventoryChangedException`，当前歌词补取在进入官方 baseline 和素材请求之前中止。旧 Runtime 将该项记为可重试并设置 30 秒退避，但维护入口只调用歌词的“网络恢复后重试”，没有处理持续联网时退避到期的情况。关闭再打开歌词面板未重新发起获取；暂停冷启动后重新证明来源，才成功显示罗马音。

修复提交：`38524cbbf304ff7890f18702e16c4fa4d1cfbfe6`。

生产修改仅在 `ContentLanguageRuntime.java`：

1. 维护成功后检查歌词队列的已到期暂态失败。
2. 使用现有 `retryReady` 释放退避记录，再由 `retryObserved` 重新读取当前歌词 owner。
3. 不直接重放旧 Task；原有账号、策略代次、歌曲身份、完整原文组和 native 修订检查继续执行。
4. 终止性官方无素材、storage blocked 和已关闭 owner 不会因此获得获取权限。
5. 可选恢复的网络状态异常被限制在自身边界，不清除已发布的曲库名称缓存。

恢复仍受 30 秒退避和成功的维护轮次约束，不承诺即时完成。

## 回归证据

新增同一行为回归先针对旧生产运行，明确在“持续联网、退避到期后恢复当前歌词”断言超时失败；应用修复后，45 项歌词自动获取与恢复断言通过。

覆盖暂态来源失败前禁止获取、恢复时再次来源证明、退避未到不请求、可选网络探测异常、成功缓存不重复请求、owner 关闭、选择/代次变化、终止性缺项及持久化阻断。模拟测试使用合成 host，不冒充手机上的故障注入。

定点命令：

```bash
python3 tests/test_content_runtime_fixtures.py --case lyrics --build-dir <新的独立目录>
```

脱敏证据索引：`docs/evidence/content-language-lyrics-first-love-availability.json`。运行日志与 UI 树保存在 Git 忽略的 `build/device-live/lyrics-first-love-20261101/`，不含在源码提交中。

## 交付状态

罗马音已在修改前的实际安装包上，通过正确设置和成功补取获得实机验证；该结果不能冒充新 APK 验收。

修复提交的完整隔离构建成功，主模块、测试 APK 与规范封装均完成，耗时 391 秒。目标恢复回归 45 项通过，完整 Runtime/disk 门禁 575 项通过。测试 APK 仅构建，未在手机执行。

已签名包：`build/device-live/lyrics-first-love-20261101/AM-Enhancer-0.1.0-38524cb-signed.apk`。

SHA-256：`7f04c0f72bcae85c8f38babb8b5c6ee97e5a29975891f838991c8abdbf57b59b`。BuildStamp：`aaac6a5190d87bc5706030ec57341583f45955cfde42f21251457e3ab80f9e28`。版本仍为 `0.1.0 / 4008`。

v2/v3 签名、16 KiB ZIP/ELF、32 个条目、30 个受保护载荷和 17 个图标条目均独立核验通过；native、bridge、更新信任资产与归档基础包一致。

**安装尚未执行。** 安装脚本第一步读到状态 3（正在播放），且已不是目标歌曲，暂停门禁中止；没有进入安装、回拉 APK 或重载宿主。设备仍是此前安装的 `cd58314a27fb599e27934fe1e8665cac9c213ad7`。这不是签名或编译失败。

下一步在读到暂停后，用既有 `install_verified_candidate.py` 同证书覆盖更新；确认实际宿主注入上述提交和 BuildStamp、revision 14 设置保留，并对同一发行版 First Love 读回页面。此前 27 个注音文字节点不代表新包验收，合成恢复回归不代表真机故障注入。离线、USB 播放及全目录页面未扩展测试。

状态索引：`build/device-live/lyrics-first-love-20261101/delivery-state.json`；独立签名核验：同目录 `signed-verification.json`。
