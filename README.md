<div align="center">
  <img src="docs/assets/am-enhancer-icon.png" alt="AM Enhancer" width="112" />

  <h1>AM Enhancer</h1>

  <p><strong>为 Android 端 Apple Music 打造的轻量增强模块</strong></p>
  <p>USB 独占 Hi-Fi 输出 · 内容语言与地区自定义 · 歌词翻译与注音增强 · 原生设置无缝集成</p>

  <p>
    <img src="https://img.shields.io/badge/Version-0.1.0-fa233b?style=flat-square" alt="Version 0.1.0" />
    <img src="https://img.shields.io/badge/Apple%20Music-6.5.3%20%7C%207.0.0+-222222?style=flat-square" alt="Apple Music 6.5.3 & 7.0.0+" />
    <img src="https://img.shields.io/badge/Platform-Android%20(LSPosed%20%7C%20免%20Root%20便携版)-3ddc84?style=flat-square" alt="Android LSPosed & Non-Root" />
    <img src="https://img.shields.io/badge/License-MIT-0969da?style=flat-square" alt="MIT License" />
  </p>

  <p>
    <a href="#核心功能">核心功能</a> ·
    <a href="#界面预览">界面预览</a> ·
    <a href="#安装指南">安装指南</a> ·
    <a href="#使用教程">使用教程</a> ·
    <a href="#常见问题">常见问题</a>
  </p>
</div>

<br />

## 核心功能

- **USB 独占 Hi-Fi 输出**：接入外置 USB DAC（小尾巴/解码耳放）自动切换独占直出，保留音源原始采样率，插拔即用，无需重启 Apple Music；拔出设备或关闭开关后自动暂停并恢复系统输出。
- **自定义语言与地区**：自由设置曲目、艺人、专辑名称及简介的显示语言，并可独立切换首页、新发现与广播的展示地区，不影响原有账号订阅与资料库。
- **歌词翻译与注音增强**：支持外语歌词的中文翻译与罗马音注音显示，并可在 Apple Music 官方、网易云音乐、QQ 音乐等多个来源之间一键切换。
- **完全融入原生界面**：没有多余的桌面图标和独立 App，所有开关与选项都直接整合在 Apple Music 原生「设置」页面中，风格统一、上手即用。

---

## 界面预览

<div align="center">
  <table>
    <tr>
      <td align="center" width="33%">
        <img src="assets/app_pic(2).jpg" alt="Apple Music 原生设置入口" width="230" />
        <br />
        <sub><b>原生设置入口</b><br />直接集成于 Apple Music 设置页</sub>
      </td>
      <td align="center" width="33%">
        <img src="assets/app_pic(3).jpg" alt="实时音频信息弹窗" width="230" />
        <br />
        <sub><b>实时音频信息</b><br />点击音质标签查看音源与 DAC 输出</sub>
      </td>
      <td align="center" width="33%">
        <img src="assets/app_pic(5).jpg" alt="歌词翻译与注音效果" width="230" />
        <br />
        <sub><b>歌词翻译与注音</b><br />原文、罗马音与译文自然排版</sub>
      </td>
    </tr>
  </table>
  <table>
    <tr>
      <td align="center" width="50%">
        <img src="assets/app_pic(1).jpg" alt="歌词翻译来源选择" width="230" />
        <br />
        <sub><b>翻译来源切换</b><br />支持官方、网易云音乐、QQ 音乐</sub>
      </td>
      <td align="center" width="50%">
        <img src="assets/app_pic(4).jpg" alt="歌词注音来源选择" width="230" />
        <br />
        <sub><b>注音来源切换</b><br />多来源自由匹配，随时刷新</sub>
      </td>
    </tr>
  </table>
</div>

---

## 安装指南

前往 [GitHub Releases](https://github.com/canxin121/am-enhancer/releases) 根据你的设备环境选择以下任一方式安装：

### 方式一：免 Root 便携版（无需解锁 / 无需 LSPosed）
1. 下载最新 Release 中的 **`AppleMusic-7.0.3-am-enhancer-0.1.0.apk`**（内嵌模块的 Apple Music 便携版）以及配套的 **`am-enhancer-0.1.0.apk`**（提供设置服务、USB 独占授权与更新安装器）。
2. 如手机上已安装官方版 Apple Music，因签名不同需先卸载原版（或安装到工作资料隔离使用）。
3. 依次安装两个 APK，直接打开 Apple Music 登录使用即可。

### 方式二：LSPosed 模块版（适合已 Root 设备）
- 已配置 **LSPosed** 框架，且已安装官方 **Apple Music** `6.5.3` 或 `7.0.0` 及以上版本。
1. 下载最新 Release 中的 **`am-enhancer-0.1.0.apk`** 并安装。
2. 打开 **LSPosed 管理器** → 进入「模块」→ 启用 **AM Enhancer**。
3. 在模块作用域中勾选 **Apple Music**（`com.apple.android.music`）。
4. 强制停止并重新打开 Apple Music（首次安装或大版本覆盖安装建议重启一次手机以确保模块完整生效）。

> **提示**：AM Enhancer 没有桌面启动图标。安装成功后，直接打开 **Apple Music → 右上角菜单 → 设置**，向下滑动即可看到 **AM Enhancer** 分组。

---

## 使用教程

### 1. 开启 USB 独占播放
1. 打开 **Apple Music → 设置 → AM Enhancer**，开启 **USB 独占** 开关。
2. 插入 USB DAC 设备，在系统弹出的 USB 权限窗口中点击允许。
   - 若希望以后插入该 DAC 时自动打开 Apple Music，可勾选系统弹窗中的「连接此 USB 设备时始终打开 AM Enhancer」（打开后不会自动播放，放心接入）。
3. 开始播放音乐后，点击播放页的 **音质标签**（或设置中的 **音频信息**），即可随时查看当前连接设备、音源 PCM 规格与 DAC 实际输出规格。
4. 如需自定义采样率或位深偏好，可在 **输出规格** 中进行调整（默认保持原采样率输出）。

> **听音安全提醒**：首次授权并连接 USB DAC 前，建议先摘下耳机并将硬件音量调低，避免初始音量过大损伤听力。

### 2. 自定义内容语言与展示地区
1. 进入 **Apple Music → 设置 → AM Enhancer → 语言与地区**。
2. **语言**：选择你偏好的显示语言（如跟随系统、简体中文、日文等），用于统一显示歌曲、艺人、专辑名称、官方介绍与歌词译文。
3. **地区**：选择首页、新发现与广播的展示地区；切换地区不会影响你当前的 Apple Music 账号、资料库和收藏内容。

### 3. 切换歌词翻译与注音来源
1. 在歌曲播放页打开歌词界面，可通过歌词菜单独立开关 **显示发音** 与 **显示翻译**。
2. 如果当前歌曲缺少官方译文或注音，或你想更换更贴合的版本，在菜单中打开 **翻译来源** 或 **注音来源**。
3. 在列表中选择 **Apple Music**、**网易云音乐** 或 **QQ 音乐** 的匹配结果，点击 **完成** 即可立即生效。

### 4. 检查与更新
- 在 **Apple Music → 设置 → AM Enhancer** 中点击 **检查更新**，会自动识别你当前使用的是 **免 Root 便携版** 还是 **LSPosed 模块版**：
  - **免 Root 便携版**：会同时检查 `AppleMusic-*-am-enhancer-*.apk` 便携版与配套 `am-enhancer-*.apk` 模块的更新，并按顺序引导将两个安装包更新到相同版本；若两者版本不一致，增强功能会自动暂停并提示同步更新，避免异常。
  - **LSPosed 模块版**：检查并更新模块本体 `am-enhancer-*.apk`。
- 也可以点击 **安装更新**，选择本地已下载的官方签名 APK 进行校验并安装。

---

## 常见问题

**Q：安装后为什么在手机桌面上找不到 AM Enhancer 图标？**  
这是正常设计。AM Enhancer 是一款纯集成式模块，所有功能入口都位于 **Apple Music → 设置 → AM Enhancer** 中，无需额外打开独立 App。

**Q：拔掉 DAC 或关闭 USB 独占后，为什么音乐会暂停？**  
为了避免突然切回手机扬声器造成外放尴尬，断开 DAC 或关闭 USB 独占时会自动暂停播放并恢复系统默认音量，直接点击播放键即可继续通过系统当前音频设备收听。

**Q：支持哪些版本的 Apple Music？**  
当前维护支持 **Apple Music 6.5.3** 以及 **7.0.0 及以上版本**。

**Q：遇到问题怎么反馈？**  
可以在 **AM Enhancer → 日志** 中导出脱敏日志，附带你的 Apple Music 版本号与复现步骤进行反馈。

---

<details>
<summary><b>更多文档与开源声明（开发者 / 进阶参考）</b></summary>

- [版本适配策略](docs/APPLE_VERSION_COMPATIBILITY.md)
- [逐版功能检查清单](docs/APPLE_MUSIC_FUNCTION_CHECKLIST.zh-CN.md)
- [项目身份与更新机制](docs/AM_ENHANCER_IDENTITY_AND_UPDATES.md)
- [音质策略说明](docs/AUDIO_QUALITY.md)
- [从源码构建（BUILD.md）](docs/BUILD.md)
- [第三方开源声明](THIRD_PARTY_NOTICES.md)

</details>

<div align="center">
  <br />
  <sub>
    <a href="https://github.com/canxin121/am-enhancer">项目仓库</a> ·
    <a href="https://github.com/canxin121">作者 GitHub</a> ·
    <a href="https://blog.cxits.cn">作者博客</a> ·
    <a href="LICENSE">MIT License</a>
  </sub>
</div>
