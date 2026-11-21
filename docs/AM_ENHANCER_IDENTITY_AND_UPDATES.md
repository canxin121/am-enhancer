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

`AM Enhancer` 分类包含十项原生设置，依次是「USB 独占」「输出设备」「音频信息」「输出规格」「语言与地区」「日志」「检查更新」「项目 GitHub」「作者 GitHub」和「作者博客」。三个外部入口使用固定的 HTTPS 地址。

- 项目发布仓库：<https://github.com/canxin121/am-enhancer-releases>
- 作者：<https://github.com/canxin121>
- 博客：<https://blog.cxits.cn>

私有源代码仓库仍为 `canxin121/am-enhancer`，公网发布仓库仅负责 APK 和验证信息，原仓库 URL 兼容已有引用。仓库 URL 的旧 slug 不代表 App 名称。

## 检查更新

公开仓库的 `update.json` 是以 X.509/RSA-SHA256 签名的封装，包内附带经过 SHA-256 固定的 `update-certificate.der`。控制服务通过 HTTPS 读取有限长度清单，不接受任意镜像、私有仓库凭据或可跳转到其它主机的下载链接。验证签名成功后**才**使用可用性、版本号、独立 build epoch、构建ID、APK SHA-256、字节长度等字段。等版本号时仅比当前实际运行构建新的 build epoch 才提示更新，且 buildId 必须不同。

**当前公共发布清单的签名状态为 `available=false / distribution_pending`。** 此时「检查更新」显示「公开更新暂不可用」。正式发布 APK 并更新签名清单为 `available=true` 后，版本相同且构建更新的发布也能被识别。

「检查更新」打开进度窗口。检查完成前再次点按会回到同一次检查。读取并验证签名清单期间显示正在检查，完成后显示可用性或失败原因。

## 从 GitHub 下载安装

签名清单确认有更新时，可从检查结果选择「下载 GitHub APK」。进度条按收到的字节数和签名清单中的文件大小更新。下载后校验文件摘要、包名、证书和构建信息，再由 Android 请求安装确认。

也可以从检查结果选择「查看 GitHub 发布」，在 Releases 下载已公开发布的 APK，打开文件后按 Android 的提示安装。[GitHub Releases](https://github.com/canxin121/am-enhancer-releases/releases)

覆盖安装要求 APK 的包名为 `cn.cxits.amenhancer`，且签名满足 Android 的更新校验。安装后重新打开 Apple Music，加载新版模块。

内部安装组件通过 `PackageInstaller` 提交候选 APK。提交前校验包名、证书、构建元数据与更新规则，由 Android 提供安装确认。

## 测试限制

真实 Android14/17 PackageManager、RSA 清单签名验证、已安装APK证书/包名校验、相同 build 拒绝、新包名 Xposed 入口、NativeUsb JNI、原版 Apple Preferences 和正常系统音频测试。实体 DAC 音质/厂商 USB 默认应用弹窗仍需在用户设备上验收。在线 APK 通道仍为未发布状态，所以无法进行一笔真实公网新版本的全流程下载测试；更新实现对于已发布签名包将严格遵守同一信任规则。
