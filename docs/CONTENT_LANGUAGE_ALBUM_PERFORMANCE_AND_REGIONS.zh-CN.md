# 内容语言：专辑、加载速度与展示地区阶段记录

本阶段日期：2026-10-29。这里记录生产修复与回归边界；实际安装、注入身份和页面验收必须另取设备证据。

## 实际问题

当前设备曾实际运行 `399a52815f520ee2c012521a4249cc1cbd83cf5c`，BuildStamp 为 `d66a644e97fda057700b4f3e6ae2ea8629f670b0e8ef31ad50c4ff644fa282ce`。李荣浩艺人页及 Top Songs 首屏和后续三个视图已观察到中文名称、艺人字段，用户也确认名称能正确更新。但后续行存在显著等待；同一采集窗口中，七个资源从入队到开始获取分别等待约 7、3386、6863、12265、21388、27120、32739 毫秒。这不是最终绘制延迟，也不能作为新实现的测速结果。

该版本的专辑显示仍未闭合。真实 DEX 显示静态专辑 header 使用 `AlbumPageController$c extends y`，此前精确 bare-y 检查拒绝了实际模型；普通三名称缓存也没有专辑 `editorialNotes.standard` 的完整链路。广播和新发现走 editorial 请求，现代广播另用 `getGroupResponse` 的独立参数 map，原有普通 catalog namespace 适配无法覆盖这个入口。

## 本阶段生产改动

- 可见歌曲最多八首批量预取官方原文和目标材料；第一次调度仅聚合 32 毫秒，后续队列立即续行。批结果先验证整个身份集合，原文三字段不匹配时保留既有 typed singleton 验证路径。批量材料不能直接成为显示缓存。
- 同一次资源处理内复用完全一致的授权原始读取，最多 16 项、1 MiB；退出即清理，账号、内容代次、能力代次和真实网络许可变化均拒绝迟到结果。
- 当前可见行可在批量任务的歌词阶段之前得到一次处理机会。原生调用与持久写入仍在既有单一 worker 中执行，不并发修改未知宿主对象。
- 强制重建只在本次 `Runner.run` 内复用已经正式写入的确切 Entry；每个来源成员仍核对完整原文、保留标记、storefront 和任务身份，单独激活 alias、处理歌词。旧缓存、可重试字段失败、冲突、已撤销 alias 和新一次 run 不获得复用资格。
- 静态专辑 header 支持实际 `$c`，并验证直接 Album/controller 身份与 callback 归属；仍拒绝任意未知子类。
- 专辑官方介绍增加独立的缓存 v2、完整名称组和原始 HTML 证明。折叠介绍使用宿主已核对的 DataBinding 渲染路径；“更多”弹窗保留原始 Fragment arguments，只更新仍属于当前 Album 的当前控件。没有生成译文，没有修改 Epoxy 模型或私有数据库。
- 原生“音乐内容语言”增加“广播与新发现的展示地区”。默认跟随账号，地区与元数据语言分别选择。只有经审计的 editorial GET 路径可使用选定展示地区，账号、订阅地区、认证头和播放授权保持原状。选择地区没有所选语言时使用其官方默认语言并记录原因。
- 地区能力在原有 worker 中提前读取，五分钟有界节流；仅选择地区也可初始化，不需要先启动曲库重建。可选预热失败保留已经有效的名称快照。原生本地库实例变化也必须撤销旧的账号/本地库请求 scope。

## 已执行的生产代码回归

已经保存旧实现失败与修复后结果，原始执行记录位于忽略的 `build/device-live/`。可提交的脱敏摘要位于 `docs/evidence/`：

- `content-language-album-editorial-audit.json`：实际字段/方法合同、header 61、display 179、介绍 resolver/cache 46、最终介绍 binding/Dialog 66 项断言。
- `content-language-visible-batch-audit.json`：可见批量 200 项断言、原始读取复用 12 项，以及旧包等待样本。
- `content-language-forced-alias-reuse-audit.json`：typed/lyrics pipeline 共 92 项断言，含本次 24 项 force alias 边界；真实磁盘缓存另有 87 项断言。
- `content-language-editorial-region-audit.json`：请求策略/Scope 110 项，assembler/client 回调 262 项；包含真实分组调用链与明确排除项。
- 原生偏好存储 27 项断言，验证展示地区原子保存、固定内容 revision、无关设置保留、失败回滚与冷读。
- 地区能力预热真实 HostSource 29 项断言；Runtime 最终 237 项，失败隔离另有 31 项。本地库实例失效的旧失败已复现，修复后撤销旧请求能力的回归通过，详见 `content-language-editorial-warm-audit.json`。

以上是合成宿主合同与真实模块代码/磁盘的回归，不包含 Apple HTTP、LSPosed 或手机 UI 执行。完整生产构建、Android 测试 APK 构建和受保护 native/bridge 封装仍是交付门槛。

## 必须保留的验收边界

专辑新字段、批量提速、选定地区官方响应与当前页面、全量资料库、原有下载冷启动断网、歌词、R01–R18 均须在新 BuildStamp 下逐项记录，不能继承旧包页面结果。

新地区能力未就绪时已经读取过的 command 保持原 AUTO 选择，不能原地更换宿主缓存键。当前实现没有新增持久离线 feed 正文缓存；旧 Radio2 直接入口、未审计的分组 FROM_PATH 和个性化分组不在本次适配范围。没有现场验证之前，不承诺当前页自动刷新或跨进程离线地区 feed。

专辑介绍 Dialog 若在进程恢复后没有构造器到 Album 的归属证明，会保留原始 arguments；不会按标题或相同 HTML 猜身份。本地资料库的原始索引、排序和分组也没有通过改写 Apple 私有数据库来替换，R18 必须分开验收。

全程保持当前媒体输出音量 0，不主动播放、切歌或恢复播放。实际会话在播放时，不强制结束宿主进行重载。仓库保持私有，不发布 Release；Apple 实现、私人日志、完整正文、账号凭据和签名私钥不进入 Git。
