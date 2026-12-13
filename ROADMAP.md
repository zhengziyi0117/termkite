# TermKite · 纸鸢 Roadmap

本文档记录 TermKite 的演进计划与架构路线。

## Phase 1 · 纯原生 v3.0.0 彻底重构（已完成）

- [x] **彻底剥离 React Native / Expo / iOS / Whip 历史包袱**：归档旧版至 `legacy-rn` 分支，移除 WebView、语音通话、应用内购、LaTeX、16 MB 楷体与 UniFFI C++ 胶水层。
- [x] **Kotlin Jetpack Compose Material 3 全新 UI**：支持深色/浅色与 Android 12+ Material You 动态取色，UI 回归系统原生默认字体。
- [x] **极简 Rust 核心 (`core/`)**：使用 `russh` + `vt100` + 直接 JNI，APK 体积从 128 MB 压缩至 **< 10 MB** 级别，CI 编译提速至 **2–4 分钟**。
- [x] **60fps 原生 Canvas 终端**：硬件加速绘制、ANSI/256/TrueColor 色彩、CJK 宽字符对齐、双指缩放字号、2000 行回滚缓冲与快捷扩展键栏。
- [x] **终端字体完全可配置**：内置 `JetBrains Mono`，支持系统等宽与导入本地 `.ttf` / `.otf` 字体、实时预览字号/行高/光标样式。
- [x] **可靠 Herdr 自动探测**：自动同时识别 `hc` (Herdr Core) 与 `herdr` (Legacy)，全面覆盖非交互 SSH 常见路径，支持会话列表直连与一键安装。
- [x] **后台保活与实况通知基础适配**：`SshForegroundService` 接入 Android 16 Live Updates (`requestPromotedOngoing`) 与澎湃焦点通知元数据。

## Phase 2 · 深度体验增强（进行中 / 下一步）

- [ ] **终端文本选择与手势增强**
  - 长按拖选终端文本复制、识别 URL 一键打开、三指/双击快速选词。
  - 鼠标上报模式（SGR 1006）完整支持 `tmux` / `vim` / `htop` / `herdr` 触控点击与滚轮。
- [ ] **国产 ROM 灵动岛深度定制样式**
  - 针对小米澎湃 OS 超级岛（HyperIsland）、OPPO ColorOS 流体云、vivo OriginOS 原子岛进一步补充富文本卡片模板与快捷操作按钮。
  - Android 16 `Notification.ProgressStyle` 长任务进度条联动。
- [ ] **SFTP 文件浏览与传输**
  - 在 Rust 核心中复用现有 `russh` 会话通道实现轻量 SFTP 上传/下载与远端文件预览。
- [ ] **端口转发 & SSH Jump Host (ProxyJump)**
  - 支持本地/远程端口转发规则（`-L` / `-R`）与跳板机链式连接。
- [ ] **Tailscale 设备自动发现**
  - 可选接入 Tailscale API 或导入 `~/.ssh/config`，一键同步多台开发机。
