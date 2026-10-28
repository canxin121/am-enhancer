# AM Enhancer 0.1.0 — 使用 Android 自己的「连接此 USB 设备时始终打开」选项

## 事实与上一版问题

Android 的 `UsbManager.requestPermission(device, PendingIntent)` 是临时USB授权请求。对于声明并匹配同一设备的 `USB_DEVICE_ATTACHED` 活动，系统 `UsbUserSettingsManager.canBeDefault(device, packageName)` 为真时，AOSP `UsbPermissionActivity` 会显示「连接USB设备时始终打开此应用」复选框；勾选后由系统的 `setDefaultPackage()` 保存设备默认处理包。**这个状态属于 Android USB 服务，不是本模块本地的 `launchAppleOnDacAttach` preference。**

上一版给 Apple Music 设置额外加入了一个名为“连接 DAC 时打开 Apple Music”的本地 switch，并让它决定是否启动 Apple Music。这会在用户已经勾选系统复选框却把模块开关关闭时，错误地阻止真正的系统默认应用行为；甚至同时关闭 USB 独占时，会把 USB intent 处理组件彻底禁用，使 Android 不再匹配既有默认 USB 程序。此设计已撤销。

## 当前行为

- Apple Music 设置的 USB HiFi 分类不再有伪造的启动开关，只保留**USB独占**和其它音质、输出、日志选项。
- 模块声明适用于 `USB Audio Streaming` 接口的 `USB_DEVICE_ATTACHED` Activity（`class=1 subclass=2`）；即使当前 USB 独占被关掉，仍保持 Android 系统可匹配的状态。它不会针对普通键鼠、存储设备注册全局 USB 处理器。
- **打开 USB 独占并连接DAC**：Android 若尚未授权模块，则系统授权对话框在满足条件时会提供「连接时始终打开」选项。用户自行决定是否勾选；模块无权代选，也不调用隐藏的系统默认应用接口。
- **下一次插入**：如果用户已在 Android 系统选择此模块作为默认 USB 程序，Android 会将真实 DAC 的 `USB_DEVICE_ATTACHED` 事件发送到 `UsbAutoAttachActivity`。该 Activity 在核对系统实际枚举的设备、音频输出接口、VID/PID 与系统 USB 权限后启动真正安装的 `com.apple.android.music` 主界面。不能自动开始播放，也不会要求音量全开。
- **不管系统是否设置默认打开**：模块的 `usbAutoEnabled` 独立记住长期自动独占意愿。拔出DAC只暂停/停止本次物理 USB，释放设备和过期授权；重新插入后重新扫描并尝试接管，不把持续偏好写成关闭。
- 因为 Android USB 处理器始终在包管理器里有资格匹配，即使USB独占关掉，只要用户仍将AM Enhancer设为系统默认USB处理应用，系统依旧可能启动Apple Music；取消须由用户在Android设置中清除USB默认应用，而不是用隐藏的模块开关绕过。

## 旧版本升级修复

上一版有代码利用 `PackageManager.setComponentEnabledSetting` 将 USB 处理 Activity 禁用，这种禁用覆盖可能在 APK 更新之后一直保存。新构建的 manifest 将 USB处理Activity设置为 `enabled=true`；新增 `ACTION_MY_PACKAGE_REPLACED` 接收器，并在 provider 启动时额外检查，将旧包管理器覆盖状态恢复为 `DEFAULT`。不会覆盖、读取或擅自设置用户在Android系统USB服务中选的默认程序。

原模块本地 `launchAppleOnDacAttach` 值删除，不作为启动判定、UI勾选或者系统已授权的依据。升级前就曾在系统选择“始终打开”的用户可继续由系统处理USB设备；如果厂商ROM在升级后清除之前的默认设置，则必须在下一次系统弹窗中重新勾选。

## 为什么你手机可能有/没有复选框

实际 AOSP `UsbPermissionActivity` 判断 `canBeDefault` 才会显示复选框；如果DAC同时包含录音输入接口、模块没有 Android `RECORD_AUDIO` 权限且系统需要显示录音警告，AOSP也可能隐藏「始终打开」。本模块不会仅为让复选框出现而添加录音权限。某些厂商ROM、系统已有的USB默认程序、已经授权但未重新枚举的设备、应用被冻结或者锁屏条件，也会改变是否弹出系统UI。

如果此刻已经授权且无弹窗，`UsbManager.requestPermission` 可以直接返回成功，不会为了应用重新展示系统复选框。这时应断开重插DAC，必要时在Android系统的应用默认打开/USB设备处理配置中清理旧默认程序。系统设置路径随ROM变化，不应在模块伪造一个“已设默认”状态。

## 源码参考

- AOSP `UsbPermissionActivity`: https://android.googlesource.com/platform/frameworks/base/+/c231302191e6/packages/SystemUI/src/com/android/systemui/usb/UsbPermissionActivity.java
- AOSP `UsbUserSettingsManager.canBeDefault`: https://android.googlesource.com/platform/frameworks/base/+/6acb1cfda8d2/services/usb/java/com/android/server/usb/UsbUserSettingsManager.java
- Android USB Host: https://developer.android.com/develop/connectivity/usb/host

## 验证边界

仪器测试实际运行 Android PackageManager/ConfigProvider，验证系统 handler 在安装/禁用 USB 独占时可发现、USB过滤器匹配 Audio Streaming、旧包升级能重启用组件、本地伪开关已不存在、原 USB独占开关拔出后保持开启、没真实 DAC/权限的伪 Intent 不会启动其它应用。真实设备弹窗由手机 SystemUI 控制，模拟器没有实体DAC，不能宣称已在用户手机真正看到复选框或实测完整USB插拔。

版本仍是0.1.0/4008，签名保持不变；安装新LSPosed代码后需一次性重启手机。正常拔插、设置系统默认后无需重启Apple Music。
