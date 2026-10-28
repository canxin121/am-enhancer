> 本文记录上一版的实现。当前已删除模块本地的自动打开开关；Android 系统USB授权弹窗中的「始终打开」才是唯一默认应用设置。请以[当前Android系统USB默认处理](ANDROID_SYSTEM_USB_DEFAULT.md)为准。

# AM Enhancer 0.1.0 — USB DAC 接入启动 Apple Music 与持久自动接管

## 原生设置新增两项独立开关

- **USB 独占**：持久偏好`usbAutoEnabled`。开启后没有DAC也保持开启，当前会话使用瞬态`mode`/`armed`/`leased`；拔掉DAC只停止会话并还原系统输出，重插自动重新扫描授权和接管。它不负责强制启动 Apple Music。
- **连接 DAC 时打开 Apple Music**：持久偏好`launchAppleOnDacAttach`，**默认关闭**。启用后由Android的USB设备接入Activity过滤器注册系统处理入口；用户首次插入并选择“AM Enhancer · USB DAC”时可选择系统提供的“始终”默认处理选项，得到USB访问许可后模块会打开同一用户/资料中的正版包名`com.apple.android.music`主界面。它**只打开App，不擅自播放音乐**；即使USB独占关着也独立有效。

Android官方参考：https://developer.android.com/develop/connectivity/usb/host 。`USB_DEVICE_ATTACHED`属于由系统分发到Activity的USB设备接入Intent，普通动态BroadcastReceiver不能保证模块进程已被系统冻结/杀死时收到。模块新增**默认禁用**的`UsbAutoAttachActivity`，仅用户启用上述任一开关时通过`PackageManager.setComponentEnabledSetting`注册。过滤器只匹配USB Audio Streaming (`class=1, subclass=2`) 接口，不匹配每一个USB外设。Activity检查系统实际枚举的设备/VID/PID及音频输出接口；启动 Apple Music 还要该设备的系统USB权限和用户已启用独立启动选项，不接受Caller Intent指定其它App，重复插入短时间内去重，失败安全退出。任何OEM/其他默认USB应用的系统选择仍由用户控制，不能绕开系统权限对话框或保证所有机型无提示。

## 拔插后的状态与自动重连

持久`usbAutoEnabled`**只能由用户显式关闭USB独占开关**设为false。真实拔出或故障关闭旧lease，清理旧授权nonce、旧物理`deviceInstance`、等待状态和设备故障，记录`AUTO_USB_DETACHED policyRetained=true`；既有系统/蓝牙输出恢复及安全暂停规则不变。UI勾选始终来自持久`usbAutoEnabled`，而不是从可能已经关闭的`mode`猜测。插入事件清除同物理实例的旧尝试、重新扫描；系统接入Activity即使在模块进程已退出后也可以唤醒控制provider，确保新插入不依赖Apple Music一直前台运行。Android system chooser选择本模块并授权后仍使用原始安全控制流程。

另外记录USB打开时的`UsbDevice.getDeviceId()`。即使新连接使用了相同的/dev/bus/usb路径，只要Android报告了新物理实例ID或权限丢失，旧native USB输出也会安全暂停释放而不是假装旧lease仍然在播放；下一设备重新请求真实权限/时钟验证。旧模块没有存实例ID的现有用户可平滑迁移；单条不确定的detach广播不等同于真的拔出。重复attach广播不会清空同一实例正在进行的合法USB许可请求；真正拔出、不同实例或过期授权才清理旧nonce。

升级时先读取*迁移前*的旧mode/armed意愿，再把瞬态音轨安全关闭；避免升级过程先将mode重置为off，再错误地把用户长期USB开关初始化为false。

## 重要限制

- Android系统首先识别的处理应用是本模块“**AM Enhancer · USB DAC**”，它再打开Apple Music；**不是**向系统假冒Apple Music应用或修改苹果原APK的Manifest。
- 只有用户选择系统USB处理方式、Android允许访问设备、且已在设置启用“连接DAC时打开Apple Music”，才会自动打开。部分ROM默认应用/后台启动政策不同，需在系统弹窗中选择默认处理，不能保证首次静默启动。
- 没插DAC时不会假装音频独占成功，声音输出及系统音量保持原样；再次插入若需要USB授权，必须由用户确认。可以继续把USB独占开关保持为开启，授权/错误属于另一个状态。
- 系统实际输入/输出仍由原有原生UAC和Android PCM桥处理。本次未更改DSP、音频增益、音乐播放队列、蓝牙路由或版本号。App名固定`com.apple.android.music`，不根据签名、应用商店或未知包名猜测其它目标。

## 验证边界

Android14/17仪器测试会检查真实PackageManager组件默认禁用、两个开关独立启/停、原生Apple设置中的同款SwitchCompat、模拟设备拔出后保留auto偏好、清理旧设备授权/实例、同路径实例ID变化保护、模拟未授权/伪造USB接入不启动其它应用，以及先前PCM/渲染/安全退出回归。实体DAC热插拔及系统USB应用选择弹窗**不能在没有USB硬件的模拟器中证明**，需要用户实际手机验证，不会报告为已完成硬件端到端测试。

安装新LSPosed模块APK覆盖后一次性重启手机加载新代码；之后正常USB插拔不应要求重开Apple Music。版本仍是`0.1.0 / 4008`。
