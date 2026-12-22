# TermKite · 纸鸢 Roadmap

本文档记录 TermKite 的演进计划与架构路线，开发入口见 [AGENTS.md](AGENTS.md)，现有实现与迁移顺序见[架构说明](docs/ARCHITECTURE.md)，产品基线见[功能清单](docs/FEATURES.md)。

## Phase 1 · 纯原生 v3.x 重构与核心体验（已完成）

- [x] **纯原生 Android ARM64 架构**：彻底剥离 React Native / Expo / iOS / Whip / 语音 / 打赏 / 楷体等历史包袱，基于 Kotlin + Jetpack Compose Material 3 Expressive + Rust (`russh` / `russh-sftp` / `vt100` + 直接 JNI) 构建，UI 坚持系统默认字体。
- [x] **原生 AI 工作区** 通过 SSH 与远端 Daemon 管理 Codex、Claude Code、Antigravity 和 Cursor 会话。
- [x] **成熟库驱动的富文本与代码编辑体验**：接入 `multiplatform-markdown-renderer`（含横向可滚动 GFM 表格）、**Rosemoe Sora Editor**（行号/缩放/换行/搜索/Undo/Redo/行号跳转 + `.md` 预览切换）、离线 `mermaid@11` 图表、原生 `JLaTeXMath` 公式、GitHub 风格 Diff 卡片、工具调用折叠时间线、官方 M3E 动效（`LoadingIndicator` / `LinearWavyProgressIndicator`）与 `compose-shimmer` 骨架屏。
- [x] **原生 SFTP 文件管理 & 原生终端（目标 60 fps）**：复用加密 SSH 通道，支持在线编辑与传输；终端支持系统默认输入法 + `ExtraKeysBar` + 可配置字体（内置 `JetBrains Mono` / 系统等宽 / 导入本地 `.ttf` `.otf`）与配色主题。
- [x] **后台保活与灵动岛 / 实况通知联动**：接入 Android 16 Live Updates 与小米澎湃超级岛（`miui.focus.param` protocol v3），实时展示 AI Agent 品牌图标、执行进度与等待审批状态，并在设置页提供权限诊断与跳转。
- [x] **命令行图标（v3.12.1）** 支持 Android 12+ 动态配色与 Android 13+ 单色主题图标，通知栏和官网沿用相同轮廓。

## Phase 2 · 深度体验增强（开发树 / 未发布）

以下区分代码已实现、夹具可重复验证及真机/厂商门禁；“开发树”不是某个已签名 APK 的承诺。服务仅走[原生 Rust 部署](remote-daemon/packaging/README.md)，不回退到 Python，也不删除历史版本的用户数据。

### AI 会话与协议

- [x] 远端 Daemon 独立部署，使用 Unix socket、JSON-RPC 和事件订阅。各协议适配器与普通终端分开维护，详见[架构说明](docs/ARCHITECTURE.md)。
- [x] 模拟回归覆盖断线重放、目录隔离、并发审批、过期和单次授权边界。
- [ ] **P0 · 真机验证** 在 Android ARM64 上实测四种 CLI 的启动、长对话、断线重连、权限请求和会话关闭。
- [ ] **P1 · 按能力展示操作** 开发树已按实际协议细分模型、结构化提问、审批和目录限定的历史。Codex 固定 App Server、Claude 固定 stream-json、AGY/Cursor/安装的 ACP 走 v1。未经账号与硬件对照的不勾选。
- [ ] **P2 · 扩展 CLI 与诊断**　开发树保留 43 个可安装的 ACP 映射（不等于全部实测）。在 AI 列表点主机菜单 → 导出诊断摘要，可在保存前看到完整字段：schema、应用 build、Android API、连接布尔、预定义平台/探测状态、配置错误布尔。不读取目录、指令、账号、设备 ID、聊天或原始日志，不自动发送。

### 其他体验改进

- [x] **终端文本选择与手势增强**
  - 已接入 `connectbot/termlib`（`libvterm`）原生 Compose 终端底座与 Rust 原始 PTY 字节流，支持长按拖选与水滴手柄/放大镜、识别 URL 与远端文件路径直达 Sora 编辑器、触摸点击与上下滑动鼠标上报（适配 `tmux` / `vim` / `less` / AI TUI）、DECCKM、Bracketed Paste、OSC 52/133、软键盘长按连续退格与中文组合输入浮层，以及可自定义快捷键的单行 `ExtraKeysBar`（右侧仅固定键盘按钮，预设添加与自定义文本/命令、三态修饰键、长按连发、选区操作条）与顶栏多标签/工具面板。
- [ ] **国产 ROM 灵动岛扩展与快捷审批**
  - 已提供[标准实况通知安全操作](docs/LIVE_APPROVALS.md)：仅可在解锁并二次核实同一请求后拒绝一次；允许必须在应用内查看完整请求。OPPO 流体云和 vivo 原子岛专属模板及实机上屏尚未验收。
- [ ] **SFTP 批量操作与传输进度**
  - [开发树](docs/SFTP_BATCH.md)已实现多选下载、精确非递归删除、取消、进度通知；合成 SFTP 验证数据、文件变更、断线与范围，不把它当真机通知验收。
- [ ] **端口转发、ProxyJump 与自动发现**
  - 开发树含[显式逐跳验钥、双向 loopback 转发](docs/SSH_ROUTES.md)及[手动导入 OpenSSH、所选已连接主机的 Tailscale 设备清单](docs/HOST_IMPORT.md)。不探测任意地址、不默认开启转发、不读取私钥或执行 ProxyCommand。真机、真实 tailnet 与平台原生 CI 的验收另计。
