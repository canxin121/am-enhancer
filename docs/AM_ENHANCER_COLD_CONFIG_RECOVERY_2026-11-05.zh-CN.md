# AM Enhancer：不进入设置即可在冷启动恢复旧配置

## 根因

用户报告：保留数据覆盖安装模块，退出并重新打开 Apple Music 后，旧语言等选项不生效；只有进入原生设置中的模块菜单后才恢复。

模块保存的配置仍位于模块自己的 SharedPreferences。HostRuntime 在 Apple Music Application.attach 和后续轮询中通过 ConfigProvider.runtimeHello 读取。Android 厂商系统可能过滤跨应用 Provider，导致 CONFIG_UNAVAILABLE 和 CONFIG_REFRESH_FAILED。

上一版更新接收器和显式前台广播不足以确保及时恢复。RMX3125、Apple Music 7.0.0 (1614) 上，a0df114 目标构建确实注入并发送 HOST_ACCESS_COLD_REQUEST，但 17 秒内没有 CONFIG_COLD_APPLIED。先前 PJZ110 在相似恢复流程中出现过约 95 秒后台延迟，但不能将两部手机的时间作为同一试验。

## 本次修复（源码提交 efe26e1）

1. 原有低成本广播及 2 秒配置轮询保持不变。只有真正读不到配置 Provider 时，HostRuntime 才标记 coldConfigAccessMissing；成功读取后撤销。
2. 仅 Apple Music 主进程注册标准 Application.ActivityLifecycleCallbacks。当前台 Apple Activity 恢复，且已证实配置服务仍不可见时，使用已存在的 ModuleAccess.connect(Activity) 启动透明的 HostBootstrapActivity，不需要用户进入设置。
3. 原生 bootstrap 用 Android 平台提供的 getCallingPackage/getCallingActivity 加上真实安装的 Apple UID 验证调用方。权限固定为 Apple Music 对精确 control URI 的读取权，不能写入，也不会启用 USB/修改音频。
4. 透明 Activity 返回时，模块控制线程尝试提前重新读取原有配置；原有轮询继续。自动尝试每次进程最多 2 次、每次至少相隔 10 秒，失败时仍提供原有手动连接入口，不绕过平台拒绝。
5. 成功应用原来保存的 contentLanguages 设置后，输出一次脱敏 CONFIG_COLD_APPLIED 回执。成功后不会循环拉起连接。

## 真实 7.0 手机验收（诊断版）

RMX3125，Android 11，Apple Music 7.0.0 (1614)。诊断包与原模块签名相同，保留用户数据直接覆盖，且确认手机 APK 字节等同签名包。全过程没有点开模块或 Apple Music 设置。

- 第一次冷启动：正确 Hook 先初始化、CONFIG_UNAVAILABLE，随后自动 HOST_ACCESS_ACTIVITY_BOOTSTRAP，最后 CONFIG_COLD_APPLIED。由 Hook 注入到旧配置恢复耗时 1.45 秒。
- Android 系统权限表证实模块至 Apple Music 的固定 control URI 的持久读取权已存在。
- 第二次冷启动：正确 Hook 加载后，原保存配置在 0.15 秒内自动恢复，未进入设置，也没有额外自动连接循环。

以上为可复核的真实日志回执，不含歌曲、帐号或用户配置值。诊断构建不是最终 APK，因此正式代码提交的完整构建、签名、安装和再次冷启动将在最终机器证据中另行记录。

## 安全、兼容和限度

没有改动 Apple APK、USB DAC、Sound Check、音频原生库、任何音量键策略或模块公开版本 0.1.0 (4008)。没有添加启动器、包管理器 Hook、写入 URI 授权或全局权限。

新增 11 项合成 Activity 生命周期回归：前台真实 Apple Activity、拒绝其他应用、结束中的 Activity 不触发、原配置已加载不触发、前台回到原 Activity 后读取、10 秒节流、最多两次连接、成功后关闭重连。既有 ModuleAccess 与恢复广播安全回归仍执行。

此次 6.5.3 原实体机没有在线，不能声称其最终冷启动也已在本轮实机验收；通用 Activity/Provider 逻辑通过相同生产源码测试，6.5.3 原生歌词回归在完整门禁内。

## 机器证据

- build/lyrics-coldstart-20261105/acceptance-rmx3125/coldstart-first.json：新手机 7.0 旧方案无设置启动 17 秒没有成功。
- build/lyrics-coldstart-20261105/activity-coldstart-1.json：新的前台连接首次 1.45 秒恢复。
- build/lyrics-coldstart-20261105/activity-coldstart-repeat.json：第二次 0.15 秒恢复。
- build/lyrics-coldstart-20261105：提交、构建、签名、USB载荷不变校验及最终交付记录。

完整签名包和正式安装的机器可核验摘要在 docs/evidence/am-enhancer-cold-config-recovery-20261105.json 中汇总。

## 正式构建与最终实机交付

正式源码提交：efe26e1a0c47afd771a539a1b47254ba75931211。完整构建命令 AMHIFI_UNSIGNED_ONLY=1 bash build.sh 退出码 0。
正式版保留数据覆盖安装在 RMX3125、Apple Music 7.0.0（1614）；签名证书与旧版一致，回读手机 APK 与本次发布包逐字节相同。未清除任何应用数据，也未打开设置或修改 USB 音频设置。
正式包第一次冷启动实际当前进程记录 CONFIG_COLD_APPLIED，观察约 1.88 秒；**第二次正式包冷启动独立保存机器证据：1.81 秒**，HOOK_LOADED 匹配正式源码与 Build ID，HOST_ACCESS_ACTIVITY_BOOTSTRAP 后获得持久读取权限，成功自动应用原先保存的配置。Apple MainActivity 已恢复在前台。
正式包：/Volumes/Rc20/Projects/am_enhance_project/build/lyrics-coldstart-20261105/AM-Enhancer-0.1.0-efe26e1-signed.apk
签名包 SHA-256：ab47e584b8d35890f1bc20a14ab47225c32b4f595f96b7aac22e8b85d14cb81b
Build ID：fbaf57396a4e6a1f251afb6c4b0b1d9e74a706fe2d19e4b447438885ad2e63fb
验证：V2（含 API24–27 独立检查）、V3、16KiB ZIP、固定 0.1.0 (4008)、图标 17 项。三架构 USB 原生库和 legacy-sink 桥接载荷与上版逐字节一致。
完整测试：核心 12468、日志隐私 115、ADB 诊断隐私 51、Activity 冷启动回退 11、URI 权限 21、6.5 原生歌词菜单 149、7.0 原生歌词 59、Ctest 2/2 全通过。
原来 6.5.3 的 PJZ110 没有在本轮重新在线，因此仅保留其之前的故障背景，不把 7.0 的真实设备正向结果错误宣称为 6.5.3 的实测。
可复核 JSON：docs/evidence/am-enhancer-cold-config-recovery-20261105.json。
