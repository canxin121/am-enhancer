# 内容语言：ADB 日志与逐项失败隔离

## 已复现的问题

2026-10-29，RMX3125 / Android 11 / API 30，Apple Music 6.5.3 / 1599，实际安装诊断提交 247a366。全资料库扫描发现 947 项，名称处理阶段调用独立歌词重建时，`ContentLanguageLyricsNative.parse` 的原始第 68 行发行版身份检查抛出 `IllegalStateException`；异常穿过 `afterItem`，导致全任务 FAILED。证据仅留在 Mac 的忽略目录 `build/device-live/rebuild-first-failure-tail-20261029/`，不提交原始日志、账号或曲目标签。

这里尚未确定 native ID 是未赋值的负数，还是另一个正数 catalog ID。保留原身份拒绝条件，新增仅含 HMAC 关联和固定原因的诊断；不能通过忽略该检查冒充本曲官方歌词。

## 行为修改

元数据获取/响应验证和歌词获取分别处理。单项异常保存 FAILED 或 UNMATCHED，继续后续条目；已经激活的有效名称不因歌词失败撤销。最终明确显示部分完成与名称/歌词各自失败数，失败项可从持久检查点重试。HTTP/解析异常不是全设备断网证据，下一项仍检查真实网络条件。

账号变化、授权不可用、真实网络策略不允许、取消、库存完整性失败、存储写入失败和空间不足仍是安全暂停或中断边界；不吞掉这些错误，也不把不完整库存视作完整空库。

## 无 Root 读取有限历史

安装包含本实现的模块并按框架正常要求加载后，可用：

```sh
adb -s "$SERIAL" shell content call \
  --uri content://cn.cxits.amenhancer.config/control \
  --method contentDiagnostics

python3 tools/capture_content_language.py --source provider \
  --serial "$SERIAL" --seconds 300 --interval 2 \
  --output build/device-live/content-experiment

# 实时只查看本模块标签，不采集其他应用日志：
adb -s "$SERIAL" logcat -v threadtime -s 'AMEnhancer:I' '*:S'
```

Provider 入口只允许 ADB Shell、root 或本模块 UID，只有只读诊断方法，不放宽现有控制面认证。不需要 Magisk 授权，不执行 su，不读取 Apple 私有目录。诊断快照在 USB 控制锁之外读取。

最多返回 384 条、192 KiB 的近期记录；字段再次经过白名单，只包含请求模板、HMAC 资源关联、状态、代次、结果计数及脱敏栈。完整歌词、响应正文、标题、账号和凭据不进入出口。更早历史可能被轮转，完整实验应在操作前启动采集脚本；采集器有独立总输入/输出上限和去重清单。旧模块缺少该协议时明确报错，绝不自动切换 su。

## 验证边界

生产 Runner/Store 新增 36 项失败隔离回归、ADB 格式/权限/边界 21 项回归、Provider 采集 7 项回归，原采集器 51 项测试通过。完整 Mac 未签名构建通过，图标资源 17 项检查通过。这些不等于新包已经安装、实际注入、联网语言正确或离线冷启动验收。

此提交还没有补齐在线搜索/页面可见资源的按需重建；不能把已下载一首的名字替换推断为所有场景完成。R01–R18 的设备结果仍需逐项记录。
