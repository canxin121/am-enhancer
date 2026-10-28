# AM Enhancer 0.1.0：原生设置导航、实时输出配置与音质弹窗

本次保持 **versionName 0.1.0、versionCode 4008、签名、权限、USB自动接管和后台音频策略不变**。不引入新的权限、音频格式模拟器或单独设置应用。

## 音频信息 → 设置

音频信息居中小窗口右上角保持“设置”（左）及“关闭”（右）。单击“设置”先关闭此窗口，再经 Apple Music `BaseActivity.onOptionsItemSelected(R.id.settings)` 触发宿主自己的 `NavigationIntentFragmentRequestCode.SETTINGS` 路径。**不再打开模块的 `UsbSettingsPanel` 小窗口**。通过实际6.5.3 BaseActivity代码和 native settings 菜单资源定位；测试宿主会模拟并核对同一个菜单动作。若宿主版本不支持或页面已关闭，保守提示失败，不启动一个伪造的设置页面。

## 输出规格立即生效

使用原来的三个选择：目标采样率、优先位深、USB缓冲。位深列表修复：移除 AlertDialog.Builder.setSingleChoiceItems 后的 setMessage 覆盖；原生单选项可以选中“自动 / 16 / 24 / 32位”。位深是候选优先级，不会为了满足16位偏好而截断24位音乐；DAC实际支持范围仍由原生打开和时钟读回确定。

删除“当前输出：…”和“固定采样率…下次USB连接生效”等说明小字，窗口只展示三个可操作行与“保存”。

**保存事务：** provider持久化新偏好并生成独立 `outputConfigRevision`；不改 `mode`、`armed`、USB自动接管开关和播放路由revision。真正有DAC lease时通知现有USB Binder owner，新revision会由USB owner工作线程接管；播放器原`Transport`、排队的PCM、已完成的媒体时钟、原播放/暂停意图不变。工作线程只关闭旧的物理USB句柄，然后按实际硬件协商/读回重新申请输出；不打开两个同时独占的DAC句柄，不伪造完成帧，也不让音频误走扬声器。通知丢失时仍可通过现有监控读取新revision恢复。

UI只在新的USB会话真实报告 `audio.outputConfigRevision == savedRevision` 后提示“已应用”；DAC不支持目标采样率时报告回退；硬件切换失败或超时提示日志，不假报成功。因时钟/位深更换必须重新配置DAC，可能存在短暂的声音间隔，**不承诺物理硬件零间断切换**。没有DAC时保存待连接，真的拔出时保留配置等待下一次插入。

## USB未开启时的原生音质窗口

Hook只针对 Apple Music播放页原始`audio_badge_with_text`标签。除非自动USB偏好启用、当前路由为USB、且有真实物理owner三项**同时成立**，否则 `performClick` 完全不拦截，交给 Apple Music 自己的原音质/无损说明弹窗。USB并未真正接管时也不冒用模块音频信息。

## 测试方法及边界

纯Java仲裁测试在已开始播放、USB确实完成部分帧时保存多个版本，核查只有一个物理owner，新版本应用后待输出PCM逐字节一致、时钟准确、不自动续播；重复保存不额外重启DAC。

API37测试真正的ConfigProvider、注册的owner Binder、选中位深的原生列表及宿主设置菜单请求，校验revision/lease独立性，未开启USB不创建替代弹窗。保留原有AudioTrack、原生PCM、设备拔出与日志ZIP导出回归。

软件测试使用模拟USB/DAC以及Apple6.5.3原生资源的合成宿主。**未在用户实体DAC、蓝牙或LSPosed上的真实Apple账户进程实测**，因此只能确认软件状态与样本流程，并不能宣称任意DAC切换都无噪音/绝不会短暂停顿。
