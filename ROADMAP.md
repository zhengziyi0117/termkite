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

### 轻量总 Daemon 与统一 ACP 直连（优先方向，逐步替代 Herdr）

目标是在不依赖 Herdr 的前提下，在远端按需运行一个只监听本机 Unix Socket 的轻量总 Daemon：对外统一暴露标准 **ACP**（含进程保活与断线事件缓冲），对内透传 `agy acp`、`cursor-agent acp` 并将 `codex app-server`、`claude` 桥接为同一套协议，从而逐步替代现有的 Herdr、JSONL 猜绑定与 Hook 注入链路。详见[轻量总 Daemon 与统一 ACP 架构规划](docs/DIRECT_AGENT_PLAN.md)。

- [x] **Stage 0 · 协议实测与最小原型**：已完成 `agy acp`、`cursor-agent acp`、`codex app-server` 与 `claude stream-json` 探测，并通过 `core/tests/test_daemon.py` 本机保活/断连重放/审批验证。
- [x] **Stage 1 · 总 Daemon 骨架与手机端客户端**：已完成 `core/src/daemon/script.py`（`0600` Socket、事件缓冲）与 Rust 侧 `daemon` 客户端、单连接 `--subscribe` 缓存及 `V5` 探测接入。
- [x] **Stage 2 · Codex 与 Claude 适配收口**：已完成同一总 Daemon 内的 `CodexAppServerAdapter` 与 `ClaudeStreamAdapter` 编码与 Mock 集成测试（真机 SSH 多场景待测）。
- [ ] **Stage 3 · 真机验证与 Herdr 彻底退场**：完成 Android ARM64 真机 SSH 实连、长会话/弱网验证及兼容通道评估后，移除既有 Herdr / Hook / 菜单抓取路径。

### 既有 Herdr 会话兼容（低优先级 / 过渡参考）

新 AI 能力优先围绕上述轻量总 Daemon 与统一 ACP 推进；[docs/HERDR_PLAN.md](docs/HERDR_PLAN.md) 仅作为过渡期既有 Herdr 窗口接管与事件订阅的参考方案，不再作为长期主线投入。

- [ ] **P0 · 会话级审批**　统一请求状态，先验证「智能跟随」，再支持「手机优先」和「电脑优先」。切换会话、断网和重复操作都不能让旧请求误生效。
- [ ] **P0 · 兼容性回归**　为 Codex、Claude、Agy、Cursor 建立合成样例，覆盖会话绑定、日志增量、工具结果、审批与菜单误识别。
- [ ] **P1 · Herdr Core 事件订阅**　复用现有面板刷新，按事件更新受影响的会话。断线后核对快照，不支持订阅时保留轮询。
- [ ] **P1 · 按能力展示操作**　分别判断日志、审批、模型切换等能力。缺少可靠接口时，保留原始终端入口。
- [ ] **P2 · 扩展 CLI 与诊断**　按实际需求逐个接入，评估由用户主动导出脱敏诊断信息。

### 其他体验改进

- [x] **终端文本选择与手势增强**
  - 已接入 `connectbot/termlib`（`libvterm`）原生 Compose 终端底座与 Rust 原始 PTY 字节流，支持长按拖选与水滴手柄/放大镜、识别 URL 与远端文件路径直达 Sora 编辑器、触摸点击与上下滑动鼠标上报（适配 `tmux` / `vim` / `less` / AI TUI）、DECCKM、Bracketed Paste、OSC 52/133、中文组合输入浮层，以及可自定义快捷键的两页 `ExtraKeysBar`（预设添加与自定义文本/命令、三态修饰键、长按连发、选区操作条）与顶栏多标签/工具面板。
- [ ] **国产 ROM 灵动岛扩展与快捷审批**
  - 扩展 OPPO ColorOS 流体云、vivo OriginOS 原子岛专属模板，并在灵动岛/实况通知中支持一键审批 AI 指令。
- [ ] **SFTP 批量操作与传输进度**
  - 多选批量下载/删除、大文件传输实时进度通知。
- [ ] **端口转发、ProxyJump 与自动发现**
  - 支持本地/远程端口转发（`-L` / `-R`）、跳板机链式连接、Tailscale 设备自动发现与导入 `~/.ssh/config`。
