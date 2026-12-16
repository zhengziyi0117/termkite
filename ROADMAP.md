# TermKite · 纸鸢 Roadmap

本文档记录 TermKite 的演进计划与架构路线，开发入口见 [AGENTS.md](AGENTS.md)，现有实现与迁移顺序见[架构说明](docs/ARCHITECTURE.md)，产品基线见[功能清单](docs/FEATURES.md)。

## Phase 1 · 纯原生 v3.x 重构与核心体验（已完成）

- [x] **纯原生 Android ARM64 架构**：彻底剥离 React Native / Expo / iOS / Whip / 语音 / 打赏 / 楷体等历史包袱，基于 Kotlin + Jetpack Compose Material 3 Expressive + Rust (`russh` / `russh-sftp` / `vt100` + 直接 JNI) 构建，UI 坚持系统默认字体。
- [x] **免进终端的原生 Herdr Core AI 对话控制台**：以新版 Herdr Core 为目标，原生支持 `agy` / `claude` / `codex` / `cursor` / `gemini` / `deepseek` 专属品牌图标（自动过滤同 Tab 分屏伴随 Shell 窗格）、4 种权限模式（含 YOLO 全放开）、Hook 审批桥接（Claude / Codex / Agy / Cursor）、自动发现远端真实模型/斜杠命令/Skills 与配额用量（Usage）、`/new` 与 `/clear` 分 CLI 重置适配、单环上下文与每轮 Token/TPS 遥测、原生交互式菜单捕捉、图片上传与远程文件引用、文件超链接直达编辑器。
- [x] **成熟库驱动的富文本与代码编辑体验**：接入 `multiplatform-markdown-renderer`（含横向可滚动 GFM 表格）、**Rosemoe Sora Editor**（行号/缩放/换行/搜索/Undo/Redo/行号跳转 + `.md` 预览切换）、离线 `mermaid@11` 图表、原生 `JLaTeXMath` 公式、GitHub 风格 Diff 卡片、工具调用折叠时间线、官方 M3E 动效（`LoadingIndicator` / `LinearWavyProgressIndicator`）与 `compose-shimmer` 骨架屏。
- [x] **原生 SFTP 文件管理 & 原生终端（目标 60 fps）**：复用加密 SSH 通道，支持在线编辑与传输；终端支持系统默认输入法 + `ExtraKeysBar` + 可配置字体（内置 `JetBrains Mono` / 系统等宽 / 导入本地 `.ttf` `.otf`）与配色主题。
- [x] **后台保活与灵动岛 / 实况通知联动**：接入 Android 16 Live Updates 与小米澎湃超级岛（`miui.focus.param` protocol v3），实时展示 AI Agent 品牌图标、执行进度与等待审批状态，并在设置页提供权限诊断与跳转。
- [x] **命令行图标（v3.12.1）** 支持 Android 12+ 动态配色与 Android 13+ 单色主题图标，通知栏和官网沿用相同轮廓。

## Phase 2 · 深度体验增强（进行中 / 下一步）

- [ ] **Herdr Core 实时事件流升级**
  - 先合并多处轮询，再核对目标版本的 `events.subscribe` 支持和断线续读能力。支持订阅时使用事件推送并在重连后补齐快照。
- [x] **终端文本选择与手势增强**
  - 已接入 `connectbot/termlib`（`libvterm`）原生 Compose 终端底座与 Rust 原始 PTY 字节流，支持长按拖选与水滴手柄/放大镜、识别 URL 与远端文件路径直达 Sora 编辑器、触摸点击与上下滑动鼠标上报（适配 `tmux` / `vim` / `less` / AI TUI）、DECCKM、Bracketed Paste、OSC 52/133、中文组合输入浮层，以及可自定义快捷键的两页 `ExtraKeysBar`（预设添加与自定义文本/命令、三态修饰键、长按连发、选区操作条）与顶栏多标签/工具面板。
- [ ] **国产 ROM 灵动岛扩展与快捷审批**
  - 扩展 OPPO ColorOS 流体云、vivo OriginOS 原子岛专属模板，并在灵动岛/实况通知中支持一键审批 AI 指令。
- [ ] **SFTP 批量操作与传输进度**
  - 多选批量下载/删除、大文件传输实时进度通知。
- [ ] **端口转发、ProxyJump 与自动发现**
  - 支持本地/远程端口转发（`-L` / `-R`）、跳板机链式连接、Tailscale 设备自动发现与导入 `~/.ssh/config`。
