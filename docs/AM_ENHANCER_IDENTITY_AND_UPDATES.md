# AM Enhancer · 项目标识与更新机制

## 现在的身份

- 显示名称（模块 / Android App / LSPosed）：**AM Enhancer**
- **新 Android 包名**：`cn.cxits.amenhancer`。不保留旧的 `cn.cxits.amenhancer` 别名、Provider authorities 或旧的安装覆盖机制。新签名 APK 与旧包并存；用户第一次安装需要在 LSPosed 选择新的模块、勾选 Apple Music 作用域并重启。旧模块不要同时启用，以免两个模块重复 Hook。
- LSPosed 主入口：`cn.cxits.amenhancer.HookEntry`；音频 NativeUsb JNI、LegacyAudioSinkBridge、Provider authority、全部 Android instrumented tests 均迁移到新命名空间。宿主 `com.apple.android.music` 的实际包名及适配版本不改变。
- 固定 `versionName=0.1.0`，`versionCode=4008`；**不再要求使用历史原证书签名开发 APK**，也不自动升级版本号。独立 `BuildStamp` 可识别同版本不同构建。详见下一节“开发签名与 Android 更新的区别”。

## 开发签名与 Android 更新的区别（2026-10-30 用户更新授权）

用户明确允许 AM Enhancer 后续开发构建使用正常可用的本地开发证书或新证书，**旧的原签名证书不再是研发构建和交付的前置条件**。优先选择和手机当前安装模块一致、可合法使用的证书，以便不丢模块设置地覆盖安装；如果拿不到当前证书，也允许制作另一张开发证书并验证签名产物。

**这并不改变 Android 的应用更新规则**：同包名、不同签名的 APK 不能普通覆盖安装，仍必须经过系统支持的签名轮换机制或合法的新安装流程。不得绕过系统签名验证、伪造证书或静默清除模块设置。若必须卸载旧模块才能换证书，先确认模块专属配置、LSPosed 作用域可能丢失的影响，取得用户对卸载这一步的具体同意；不要卸载 Apple Music、`pm clear` Apple Music、删除音乐下载或 DRM 材料。正式安装后按正常 LSPosed 机制重载宿主，并以真实注入事件的 `sourceCommit` 与 BuildStamp 验收。

新签名必须验证证书指纹、APK v2/v3、16 KiB 对齐、包名、固定版本、图标、嵌入的源码提交和 BuildStamp，及受保护 native/bridge 载荷。私钥与口令留在本地许可的签名设施，不提交 Git，不上传私钥、Cookie、Token 或私人日志。此前各阶段写下的原证书指纹与签名阻断属于当时的历史事实，并非目前仍有效的签名要求。

## Apple Music 原生设置中的一级选项

分类名 `AM Enhancer`，十个直接可见的原生 Apple Preferences：`USB 独占`、`输出设备`、`音频信息`、`输出规格`、`日志`、**`检查更新`**、**`安装更新`**、**`项目 GitHub`**、**`作者 GitHub`**、**`作者博客`**。没有二级“关于”、隐藏作者列表或模块独立设置页。三个外部地址仅指向固定可信的 HTTPS URL：

- 项目发布仓库：<https://github.com/canxin121/am-enhancer-releases>
- 作者：<https://github.com/canxin121>
- 博客：<https://blog.cxits.cn>

私有源代码仓库仍为 `canxin121/am-enhancer`，公网发布仓库仅负责 APK 和验证信息，原仓库 URL 兼容已有引用。仓库 URL 的旧 slug 不代表 App 名称。

## 检查更新

公开仓库的 `update.json` 是以 X.509/RSA-SHA256 签名的封装，包内附带经过 SHA-256 固定的 `update-certificate.der`。控制服务通过 HTTPS 读取有限长度清单，不接受任意镜像、私有仓库凭据或可跳转到其它主机的下载链接。验证签名成功后**才**使用可用性、版本号、独立 build epoch、构建ID、APK SHA-256、字节长度等字段。等版本号时仅比当前实际运行构建新的 build epoch 才提示更新，且 buildId 必须不同。

**当前公共发布清单的签名状态为 `available=false / distribution_pending`。** 这时“检查更新”明确提示公开通道尚未开放，不会把私有 draft 当作已发布，也不会悄悄把 `0.1.0` 升成 `0.1.1`。未来发布一个新的、正确签名且 `available=true` 的清单后，无需修改应用代码即可识别新构建。要提供真正公网自动下载安装，发布维护者仍需先正式放出对应 APK（不是 Draft）并同步重新签名的公开清单。

## 安装更新

顶层“安装更新”按钮可从 Android 系统文件选择器选取 APK。也可以在检查签名清单发现公开可用的新版本后直接选择下载。下载必须位于 `https://github.com/canxin121/am-enhancer-releases/releases/download/...apk`，仅允许 GitHub 已知发布资产 HTTPS 重定向主机。**内置更新器仍要求** APK 为 `cn.cxits.amenhancer`、与其信任策略和当前安装签名兼容、构建元数据正确，且 Android `versionCode`/构建 epoch 符合升级规则。错误签名、旧包、旧构建或被修改的数据均拒绝，不会静默执行安装。这是更新器自身的安全边界，不禁止研发人员通过 Android 正常授权的安装流程使用新的开发证书。

仅在用户明确点按后使用 Android `PackageInstaller` 提交经过重校验的 APK；当系统需要时，使用 **“允许从此来源安装应用”** 系统授权界面，最终仍必须由用户点确认。安装完成提示重启设备，使 LSPosed 重新加载模块。更新器 Activity 不导出，不公开接收其它包的任意安装 Intent，不收集 GitHub token，不修改 Apple Music 自身 APK。

本版新加的权限：`android.permission.INTERNET`（检查公开签名更新）与 `android.permission.REQUEST_INSTALL_PACKAGES`（经用户明确操作安装）。没有使用 root 直接替换 APK 或后台无提示更新。

## 测试限制

真实 Android14/17 PackageManager、RSA 清单签名验证、已安装APK证书/包名校验、相同 build 拒绝、新包名 Xposed 入口、NativeUsb JNI、原版 Apple Preferences 和正常系统音频测试。实体 DAC 音质/厂商 USB 默认应用弹窗仍需在用户设备上验收。在线 APK 通道仍为未发布状态，所以无法进行一笔真实公网新版本的全流程下载测试；更新实现对于已发布签名包将严格遵守同一信任规则。
