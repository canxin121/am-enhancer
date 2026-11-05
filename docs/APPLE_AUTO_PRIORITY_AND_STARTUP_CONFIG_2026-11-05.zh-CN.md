# Apple 官方优先与模块配置冷启动恢复

本轮独立修复两条路径：

1. 自动选源时，翻译和注音分别判断。已验证原始 Apple Native 歌词含非空内容时，Apple 无条件优先，不参与 QQ/网易来源分数竞争。用户明确手动选择外部来源仍可覆盖 AUTO；仅原生实际应用成功才显示勾选。
2. 模块重新安装后，Apple Music 可能因 Android 11+ Provider 可见性/URI grant 被更新撤销，导致初次 runtimeHello 失败，直到用户打开设置执行显式服务连接才能读取旧设置。这不是设置被删除。新增非导出 HostAccessPackageUpdatedReceiver，只响应系统 MY_PACKAGE_REPLACED，在模块身份下通过 PackageManager 核验同一用户内已安装的 Apple Music，仅对该固定应用恢复现有 content://cn.cxits.amenhancer.config/control 的读取 URI 权限。尽力提供可持久权限；ROM 仅拒绝持久标记时退回同 URI 临时读取。全拒绝则保留显式连接入口，不绕过安全限制。

HostRuntime 在 Apple Music 的 Application.attach 就启动配置轮询，权限恢复后读取原来的模块私有配置并应用，不需要进入设置页。没有修改 Apple Music 偏好、全局权限、USB 音频代码或声学设置。

覆盖的回归包括：
- 6.5.3 AUTO 确认真实 Apple 翻译原生应用，避免只有候选却没有选上。
- 7.0.0 原生非空翻译与注音都由 AUTO 选上，提供者分数无权优先；手动外部来源仍能切换。
- 原生某一轴不存在或为空时只对该轴采用外部内容。
- 模块更新以前无法读取 Provider，系统更新广播后恢复读取原保存语言；错误广播、伪造模块 Context、Apple 未安装、平台拒绝、只拒绝持久 flag、重复更新等安全分支。
- Receiver 在 Manifest 中不可导出，授权唯一目标和唯一精确 URI。

模拟器验证不是实机证明：ROM 可能拒绝 URI grant 或未及时投递包更新广播；此时仍可通过设置显式连接。源码编译、完整构建、签名、手机安装与实际冷启动验收分开记录。版本维持 0.1.0 (4008)，稳定 main 不修改。
