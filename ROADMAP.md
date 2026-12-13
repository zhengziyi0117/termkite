# TermKite · 纸鸢 Roadmap

本文档记录 TermKite 的演进计划与架构路线。

## Phase 1 · 纯原生 v3.x 彻底重构与核心能力（已完成）

- [x] **彻底剥离 React Native / Expo / iOS / Whip 历史包袱**：归档旧版，移除 WebView、语音通话、应用内购、LaTeX、16 MB 楷体与 UniFFI C++ 胶水层。
- [x] **Kotlin Jetpack Compose Material 3 全新 UI**：支持深色/浅色与 Android 12+ Material You 动态取色，UI 回归系统原生默认字体，在线主机卡片直达 Herdr / SFTP / 终端。
- [x] **极简 Rust 核心 (`core/`)**：使用 `russh` + `russh-sftp` + `vt100` + 直接 JNI，APK 体积从 128 MB 压缩至 **~3 MB** 级别，CI 编译提速至 **3 分钟左右**。
- [x] **原生 Herdr 数据捕捉控制台（免进终端）**：直接通过 Herdr Core (`hc`) 与 Legacy (`herdr`) 协议捕捉全部会话/Agent 状态与实时输出，原生卡片内自动轮询预览、可自由划选复制文本、一键审批（`y`/`n`/`Enter`/`Ctrl+C`）、发送指令及新建/关闭任务。
- [x] **原生 SFTP 文件浏览、在线编辑与传输**：复用加密 SSH 通道，支持面包屑导航、搜索/排序、代码与日志在线查看编辑保存、手机上传与下载、新建文件夹、重命名与删除。
- [x] **60fps 原生 Canvas 终端 & 终端字体完全可配置**：内置 `JetBrains Mono`，支持系统等宽与导入本地 `.ttf` / `.otf` 字体、实时预览字号/行高/光标样式。
- [x] **后台保活与实况通知基础适配**：`SshForegroundService` 接入 Android 16 Live Updates (`requestPromotedOngoing`) 与澎湃焦点通知元数据。

## Phase 2 · 深度体验增强（下一步）

- [ ] **终端文本选择与手势增强**
  - 长按拖选终端文本复制、识别 URL 一键打开、鼠标上报模式（SGR 1006）。
- [ ] **国产 ROM 灵动岛深度定制样式**
  - 针对小米澎湃 OS 超级岛（HyperIsland）、OPPO ColorOS 流体云、vivo OriginOS 原子岛进一步补充富文本卡片模板与 Agent 等待确认快捷审批按钮。
- [ ] **端口转发 & SSH Jump Host (ProxyJump)**
  - 支持本地/远程端口转发规则（`-L` / `-R`）与跳板机链式连接。
- [ ] **Tailscale 设备自动发现**
  - 可选接入 Tailscale API 或导入 `~/.ssh/config`，一键同步多台开发机。
