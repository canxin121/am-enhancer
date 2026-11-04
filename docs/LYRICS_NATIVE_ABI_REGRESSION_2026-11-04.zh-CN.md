# 歌词原生 ABI 回归修复记录

## 回归范围

用户在 PJZ110、Apple Music 6.5.3（1599）上安装 `539e00d` 后报告翻译、注音及来源入口同时消失。当时已核对该手机安装包和签名，安装包与候选包逐字节一致；后续宿主启动回执中的 Build ID 和 sourceCommit 也对应 `539e00d`。因此不能将这一反馈归因于用户运行了旧模块。

用户随后要求先修复源码，暂停处理手机。此后的修复与验证只使用源码、真实 APK 的静态 ABI、JVM 回归和本地构建；不把这些验证称为新构建的实机验收。

## 确定根因

`539e00d` 在 `ContentLanguageLyricsNative` 的构造器预检中新增了：

```java
song.getDeclaredMethod("getPronunciation");
```

Apple Music 6.5.3 和 7.0.0 的真实 `SongInfoNative` 均没有这个成员。构造器因此在注册歌词 Hook 前抛出 `NoSuchMethodException`。6.5 路径清空 `nativeApi` 并跳过后续来源菜单安装，足以同时解释轨道功能和入口消失。

同一虚构 getter 还被 `selectedLanguage()` 用来判断实际注音来源。仅删除构造器检查不能恢复正确来源判断，必须一起改掉这条依赖。

测试生成的宿主替身错误地提供了 `getPronunciation()`，使 JVM 测试通过。修复测试必须先删除这个不存在的接口，再验证生产代码能初始化；不能保留虚构方法来迎合实现。

## 真实接口证据

检查对象为项目已保存的两个真实 Apple APK 的 DEX 接口库存，不是由测试替身生成的列表。独立审计检查了每版 43 个相关成员契约，各有 42 个匹配，唯一不匹配项都是 getPronunciation；并用真实 DEX 的访问标志复核新增 HTML getter、VM 可用性 getter 和 MutableLiveData.setValue(Object) 均可公开调用。7.0 fixture 共用了同一个 native mock，因此此前两套测试通过并不构成两份独立的 ABI 证据。

| 成员 | 6.5.3 / 1599 | 7.0.0 / 1614 |
| --- | --- | --- |
| `getPronunciation()` | 不存在 | 不存在 |
| `setPronunciation(String)` | `boolean` | `boolean` |
| `hasPronunciation(String)` | `boolean` | `boolean` |
| `getPronunciationLanguages()` | 原生 StringVector | 原生 StringVector |
| `getTranslation()` | `String` | `String` |
| `getScript()` | `String` | `String` |
| `getHtmlTranslationLineText()` | public native String | public native String |
| `getHtmlPronunciationLineText()` | public native String | public native String |

`SongInfoNative` 继承 `org.bytedeco.javacpp.Pointer`；`address()` 是继承的公开接口，不是 SongInfoNative 的声明方法。若使用地址作证据，必须保留代际和释放约束，不能将复用地址当成同一个活动对象。

两版歌词片段入口保持各自 ABI：6.5 的 `F2(SongInfoPtr)` 返回 boolean，7.0 的 F2 返回 void，不能套用同一个签名。

连接恢复后已补读真实调用顺序：两版 ViewModel 在线及离线路径先调用 setScript，再发布歌词结果；6.5 的 R2 和 7.0 的 F2 随后依次调用 setTranslation、匹配注音语言、调用 setPronunciation，并使用该 boolean 返回值更新可用性和按钮。两个片段方法都没有 getScript/setScript 调用。无匹配注音或原文语言已等于目标语言的分支不调用注音 setter，不能凭非空默认内容推断当前注音语言。原文 script 与注音选择因此保持独立，不能用 getScript 补造不存在的注音回读。

真实 APK SHA-256：

- 6.5.3：`94265bb6f75c6f62e45148504af8c860d8fadeee0ff142e13e667c9069058733`
- 7.0.0：`0b063d70fc55b8a7a1f304ef8a1e8a60b59aa22cd18ab911034d8852a2278bbc`

## 已完成的源码修复

生产修改集中在 `ContentLanguageLyricsNative.java`、`ContentLanguageLyricsHooks.java` 和 `ContentLanguageLyrics700Hooks.java`。

- 移除虚构 getter 的预检和来源依赖。翻译继续使用真实 getter；原文 script 不被当作注音语言。
- 按真实 parser root 的 Java 身份、native 地址及代际登记生命周期。同一 root 重复登记幂等，新 root 可以复用地址，但不能继承旧证据。
- 使用真实注音 setter 的成功结果与实际非空内容建立证据；模块反射调用和宿主原生调用均被覆盖，同一次调用不重复登记。
- 原子选择返回不可变内容证明。两版 material 保存本次返回值，不能在选择完成后再取另一轮调用的新内容，也不能在重绑定时用变化后的内容替换原预期来源。
- 行内容、注音词内容与真实词时间只参与内存指纹，不输出歌词或指纹日志。false、异常、空轨、内容变化、重叠 setter、script 变更、释放及重新解析都不能保留旧勾选。
- 指纹读取在生命周期 guard 内执行，root 强引用保留到最后一次原生读取后的地址校验，防止显式释放及 GC 生命周期窗口。
- 已请求析构的 root 使用弱 Java 身份退休记录；地址尚未清零时，迟到 parser 回调也不能重新登记同一对象。记录不依赖 Pointer 的地址相等语义。
- 共享 JavaCPP 释放观察器在进入歌词 guard 前先过滤 SongInfoPtr；其他 native/audio 对象不等待歌词锁。
- 当前 pointer、owner、账号、catalog 与 queue 校验继续保留。偏好、下载或语言可用性不构成当前来源；官方证据仍来自独立原始文档 baseline。

原有严格词粒度对齐、翻译/注音独立选择及紧凑来源列表继续保留。公开版本固定为 `0.1.0 / 4008`，稳定 main 未修改。

## 回归与静态验证

两套 fixture 已完整重新编译并通过：

| 验证项 | 通过数量 |
| --- | ---: |
| Native 来源真实性 | 27 |
| 新增注音生命周期及并发 | 134 |
| QRC 词时间证据 | 77 |
| Document 对齐与合并 | 62 |
| Provider / cache | 49 |
| 6.5 host / translation menu | 25 |
| 自动歌词获取 | 14 |
| 统一策略 / 获取显示 | 151 / 32 |
| 生产 Hook / ownership / menu | 308 / 11 / 83 |
| 受控刷新并发 | 1 次完成 |
| 7.0 popup / translation | 37 |

7.0 runner 也重新运行 Native 27、生命周期 134 和 QRC 77，没有将这些重复运行累计为新的独立用例。

新增生命周期测试覆盖了真实无 getter 的接口、继承 address、模块/宿主 setter 双路径、同 root 幂等、新对象地址复用、旧回调、同代际逆序完成、false/throw/空轨、同语言内容与词时间变化、原子回执、未登记及已关闭对象、baseline 隔离、script 未完成时禁读、扫描与释放并发，以及非歌词对象释放不被阻塞。

已完成两项精确负向证明：

1. 同一份不含 getPronunciation 的 fixture，针对 `539e00d` 的 Native 源码编译成功，但构造运行失败于 `NoSuchMethodException: SongInfoNative.getPronunciation()`；修复实现初始化通过。
2. 新退休窗口用例针对中间修复版本编译成功，但明确失败于“地址仍非零时，已请求释放的同 root 被重新登记”；最终弱身份退休实现通过该用例。

旧 Unified 测试补上真实流程中的 parser root 强持有；Hook 总数由 19 改为 24，同时明确验证两个真实 setter 和三个释放接口。没有通过保留虚构 getter 或放宽业务断言来获得测试通过。

`git diff --check` 通过，静态交叉审查无剩余确定阻断点。定向日志位于 worktree 的 `build/native-abi-fixtures653.log` 和 `build/native-abi-fixtures700.log`。首项负向证明位于项目根 `build/lyrics-diagnostics-20261104/native-abi-regression/result.json`；退休窗口旧版失败位于 worktree 的 `build/pronunciation-retirement-regression/red-result.json`。

## 完整构建与验收范围

已对代码提交 `4c38e74fd5ce9fcb6b8eb8465cee54dee9df06a4` 执行 `AMHIFI_UNSIGNED_ONLY=1 bash build.sh`，实际退出码为 **0**。新版两版歌词门禁、核心 12,468、日志隐私 115、ADB 诊断隐私 51、CTest 2/2 和图标检查 17 项均通过，Android 编译和未签名 APK 打包完成。仅有既有 Java 8 source/target、unchecked/deprecated API 及测试反射 final 字段的未来 JDK 提示，没有构建失败。

产物身份已独立验证：

- 内嵌 sourceCommit：`4c38e74fd5ce9fcb6b8eb8465cee54dee9df06a4`
- 版本：`0.1.0 / 4008`
- Build ID：`64a90e55c71ae41fd64ccb4cf3332cffa397e4a660229c0d0d2f91f021c70a82`
- APK SHA-256：`c99987ca84356fc01b93aae5ab898e4c849f814e90a8d7520be508e9c513af69`
- APK：`/Volumes/Rc20/Projects/am_enhance_project/build/lyrics-source-worktree/dist/am-enhancer-0.1.0-unsigned.apk`
- 资源与 DEX 中的 BuildStamp 一致；ZIP 完整性、16 KiB 对齐、Xposed 入口、固定版本及无启动器入口检查通过。
- 三个 ABI 的 USB 原生库和 `legacy-sink.dex` 与保留的 `5f1b07f` 基线逐字节相同。

完整日志位于项目根 `build/lyrics-diagnostics-20261104/full-build-native-abi-4c38e74.log`。脱敏汇总见 [源码回归与构建证据](evidence/lyrics-native-abi-regression-20261104.json)。本次产物为未签名包；本轮没有签名或安装新构建。后续仅补充证据的文档提交不改变该 APK 对应的代码提交。

本轮遵照用户要求只处理源码和本地验证，没有继续操作手机。真实 APK 的静态 ABI、JVM native/Xposed 模拟、编译和 APK 静态核验都不等于真实手机 parser、renderer 或歌词视觉验收。此前网易行级罗马音在多词 Apple 原文上仍按严格策略跳过，QQ 的实际 Apple 词边界覆盖率仍需要以后实机确认。
