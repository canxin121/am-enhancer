# 6.5.3 原始 HTTP 异常适配

## 实际失败边界

Android 11 实体宿主运行诊断提交 `2d23b27` 时，重建进入已授权只读名称请求后，在 `T7.f.onResponse` 抛出混淆异常 `b`。此前 `cleanFailure` 仅识别具名 `com.apple.android.music.model.ServerException`，该异常因而越过缺失素材、授权及网络等待的分类路径，使整个任务进入失败状态。

这里没有把 HTTP 请求成功、参数包含目标语言或 Hook 安装计数当作目标文字显示成功。原始响应正文、歌曲标识、账号和设备日志不进入仓库。

## 独立 DEX 核查

核查对象是从当前手机只读取得的 Apple Music 6.5.3 / 1599，APK SHA-256：

`94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733`

JADX 与独立 `dexdump` 均确认以下 ABI 事实：

* `LA8/b;` 是 `java.lang.Exception` 的 public final 直接子类。
* `(int, String)` 构造器将响应状态写入 public final 实例字段 `a:I`。
* `T7.f.onResponse` 从响应对象的整数状态字段取得该参数，然后通过 Kotlin Result.Failure 恢复 continuation。
* 另一个字符串字段是响应正文，不用于分类，也不读取、记录或保留在新异常的 cause 中。

原始反编译和指令输出仅保留在被忽略的本机构建目录。

## 修复范围

仅对确切类名、直接父类、final 类、公开 final 非静态整数状态字段及构造器全部匹配的异常，接入已有状态策略。401/403 进入已有授权状态；404 进入缺失素材分支；其它 400–599 响应进入 IO/等待重试路径。未知类、结构不符或非错误范围的状态不猜测分类，不从错误消息解析状态。

同步反射抛出和异步 continuation 恢复均调用相同的生产归一化方法。没有更改账号、storefront 身份、Cookie、权限、播放对象、USB route/output revision 或 Apple 私有数据库。

## 可重复回归

运行 `python3 tests/test_content_inventory_fixtures.py`，包含库存适配检查及 `ContentLanguageHttpFailureTests`。新增测试在修复前失败；修复后通过 58 项状态分类、反射包裹、同步/恢复回调、未知异常保留和响应正文不读取检查。所有测试宿主均为合成夹具，不包含 Apple 实现，也不代表实机联网、目标语言显示或断网冷启动验收通过。

后续按**当前授权的开发签名策略**正常签名安装（不再要求历史原证书；覆盖更新仍遵守 Android 签名兼容规则）及实机复测结果保留在 Mac 的忽略目录 `build/device-live/`，不能以本回归替代 R01–R18。
