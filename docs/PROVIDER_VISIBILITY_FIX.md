# 0.1.0 同版本修复：Unknown authority org.research.amhifi.config

## 原因与真实复现

用户截图显示原生Apple设置项已成功注入，但调用模块配置服务时系统返回`Unknown authority org.research.amhifi.config`。本次使用API37普通Activity、独立测试签名、没有`<queries>`、没有`QUERY_ALL_PACKAGES`、没有测试仪器预授权，在旧APK上复现完全相同的错误。模块UID查询、ContentProvider客户端和音量订阅同时不可用。

之前的host-settings测试夹具额外声明了模块包和provider查询，这与真实Apple Music不一致，掩盖了冷安装可见性问题。此声明已移除，新增独立无queries测试，不能再用该便利条件当作真实兼容证明。

Android11+会过滤跨应用包/provider可见性；显式启动另一个应用的Activity不要求它先对调用方可见，获得指定provider URI权限后该provider应用会成为可见。[1][2]

## 修复

- 只增加一个显式服务连接入口`HostBootstrapActivity`，无启动器、无设置界面。它必须收到系统提供的真实`getCallingPackage/getCallingActivity`，且调用方为当前用户安装的`com.apple.android.music`；不信任Intent额外字段、referrer或调用者自报包名。
- 只给Apple确切的`content://org.research.amhifi.config/control`读取/可持久URI授权，不开放任意路径，不请求全包查询权限，不修改Apple APK，不全局Hook包管理器。
- 生产宿主代码取得该授权后保存读取权，模块进程重启/Apple其他进程及实际模拟器重启后仍可用。异常系统不支持持久化时保持临时访问，必要时允许重新连接。
- 设置页把该错误改为“点击连接模块服务”，点击后短暂完成服务握手并返回Apple设置；不再误导用户去打开不存在的模块设置页。
- 初次配置读取失败后仍启动轮询；服务恢复时补做USB音量观察者订阅，避免设置恢复但后台音量状态仍失联。
- USB硬件授权、设备租约、用户音量安全确认、实际Binder UID校验没有被放宽。握手不会启用USB或开始播放。

## 验证

旧APK无queries冷启动重现；新APK首次连接；Apple第二进程；模块进程强制停止再启动；实际模拟器重启；伪造包名的无关调用方拒绝；生产HostRuntime/UsbVolumeController在初始不可见后恢复并自行持久化授权，均已检查。

真实Apple6.5.3偏好类/资源和实际系统ZIP保存测试改用无queries夹具，52项通过。音频/Sound Check/日志/后台音量使用本次同SHA的APK重新执行。

这确认了截图所对应的可复现服务可见性缺陷，不代表用户实体机的所有ROM策略或USB硬件已经端到端验收。

## 安装

版本号仍是0.1.0，versionCode4008和签名不变。用当前修复APK覆盖安装后重启手机，进入Apple Music→设置→USB HiFi→USB独占播放。首次点选会连接模块服务并返回；随后选择DAC并完成正常系统USB授权。无需卸载Apple Music或清除其数据。

模块与Apple必须在同一Android用户/工作资料内。若系统独立容器不允许跨应用访问，会给出相应连接提示，而不是反复弹原始Unknown authority。

## 官方依据

[1] Android package visibility automatic rules: https://developer.android.com/training/package-visibility/automatic
[2] Limited visibility common use cases: https://developer.android.com/training/package-visibility/use-cases
[3] Context.grantUriPermission: https://developer.android.com/reference/android/content/Context#grantUriPermission(java.lang.String,%20android.net.Uri,%20int)
