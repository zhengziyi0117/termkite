# TermKite · 纸鸢 Roadmap

本文档记录 TermKite 的演进计划与架构路线，开发入口见 [AGENTS.md](AGENTS.md)，现有实现与迁移顺序见[架构说明](docs/ARCHITECTURE.md)，产品基线见[功能清单](docs/FEATURES.md)。

## Phase 1 · 纯原生 v3.x 重构与核心体验（已完成）

- [x] **纯原生 Android ARM64 架构**：彻底剥离 React Native / Expo / iOS / Whip / 语音 / 打赏 / 楷体等历史包袱，基于 Kotlin + Jetpack Compose Material 3 Expressive + Rust (`russh` / `russh-sftp` / `vt100` + 直接 JNI) 构建，UI 坚持系统默认字体。
- [x] **原生 AI 工作区** 通过 SSH 与远端 Daemon 管理 Codex、Claude Code、Antigravity 和 Grok Build（原 Cursor）会话。
- [x] **成熟库驱动的富文本与代码编辑体验**：接入 `multiplatform-markdown-renderer`（含横向可滚动 GFM 表格）、**Rosemoe Sora Editor**（行号/缩放/换行/搜索/Undo/Redo/行号跳转 + `.md` 预览切换）、离线 `mermaid@11` 图表、原生 `JLaTeXMath` 公式、GitHub 风格 Diff 卡片、工具调用折叠时间线、官方 M3E 动效（`LoadingIndicator` / `LinearWavyProgressIndicator`）与 `compose-shimmer` 骨架屏。
- [x] **原生 SFTP 文件管理 & 原生终端（目标 60 fps）**：复用加密 SSH 通道，支持在线编辑与传输；终端支持系统默认输入法 + `ExtraKeysBar` + 可配置字体（内置 `JetBrains Mono` / 系统等宽 / 导入本地 `.ttf` `.otf`）与配色主题。
- [x] **后台保活与灵动岛 / 实况通知联动**：接入 Android 16 Live Updates 与小米澎湃超级岛（`miui.focus.param` protocol v3），实时展示 AI Agent 品牌图标、执行进度与等待审批状态，并在设置页提供权限诊断与跳转。
- [x] **命令行图标（v3.12.1）** 支持 Android 12+ 动态配色与 Android 13+ 单色主题图标，通知栏和官网沿用相同轮廓。

## Phase 2 · 深度体验增强

[v3.14.1 正式版](https://github.com/zhengziyi0117/termkite/releases/tag/v3.14.1) 包含 Rust 主机服务、下表三项架构调整、设置分组、品牌图标更新和聊天文件的滚动手势修复。多 Bot 协作单独在预览渠道验证。

以下区分代码已实现、夹具可重复验证及真机/厂商门禁；“开发树”不是某个已签名 APK 的承诺。服务仅走[原生 Rust 部署](remote-daemon/packaging/README.md)，不回退到 Python，也不删除历史版本的用户数据。

### 架构改进顺序

预览版 [#81](https://github.com/zhengziyi0117/termkite/actions/runs/52104250381) 包含设置分类和图标调整。预览版 [#82](https://github.com/zhengziyi0117/termkite/actions/runs/52107559877) 包含下表三项架构改动。两版 APK 内的 Linux ARM64 和 x86_64 主机程序分别逐字节一致。

| 顺序 | 当前情况 | 验收方式 |
| --- | --- | --- |
| 1. AI 面板刷新 | 开发树已从 `SessionManager` 拆出 [AiDashboardStore](app/src/main/java/io/github/zhengziyi0117/termkite/data/AiDashboardStore.kt)。页面离开时只取消自身等待。 | [JVM 测试](app/src/test/java/io/github/zhengziyi0117/termkite/data/AiDashboardStoreTest.kt) 覆盖并发、重试、乱序和重连。真机切页时仍需同时核对列表和实况通知。 |
| 2. 连接健康检查 | 开发树已拆出 [SessionHealth](app/src/main/java/io/github/zhengziyi0117/termkite/data/SessionHealth.kt)。检查结果只更新仍匹配的连接，重连完成时若原标签已关闭则释放新连接。 | [JVM 测试](app/src/test/java/io/github/zhengziyi0117/termkite/data/SessionHealthTest.kt) 覆盖增删标签、重连、切换当前标签及 AI 探测更新。真机仍需切换网络验证。 |
| 3. 按协议展示控件 | 开发树已在 [DaemonUiPolicy](app/src/main/java/io/github/zhengziyi0117/termkite/data/DaemonUiPolicy.kt) 分开判断模型、会话参数和权限。聊天顶栏、面板、斜杠菜单和手输命令共用当前会话的选项。 | [JVM 测试](app/src/test/java/io/github/zhengziyi0117/termkite/data/SessionControlsTest.kt) 覆盖无选项、仅参数、仅权限、模型与权限并存、协议值校验及选项变化。真机仍需验证重载和危险模式二次确认。 |

真机和真实 CLI 验收独立记录在下面的任务中。

### AI 会话与协议

- [x] 远端 Daemon 独立部署，使用 Unix socket、JSON-RPC 和事件订阅。各协议适配器与普通终端分开维护，详见[架构说明](docs/ARCHITECTURE.md)。
- [x] 模拟回归覆盖断线重放、目录隔离、并发审批、过期和单次授权边界。
- [ ] **P0 · 真机验证** 在 Android ARM64 上实测四种 CLI 的启动、长对话、断线重连、权限请求和会话关闭。
- [ ] **P1 · 按能力展示操作** 用真实会话核对模型、会话参数、权限、结构化提问、审批和目录限定的历史。Codex App Server 核对当前权限与下一轮权限，Claude stream-json 核对缺失能力时的入口，AGY 和 Grok Build ACP 核对重载前后选项与危险模式确认。
- [ ] **P2 · 扩展 CLI 与诊断**　开发树保留 43 个可安装的 ACP 映射（不等于全部实测）。在 AI 列表点主机菜单 → 导出诊断摘要，可在保存前看到完整字段：schema、应用 build、Android API、连接布尔、预定义平台/探测状态、配置错误布尔。不读取目录、指令、账号、设备 ID、聊天或原始日志，不自动发送。

### 多 Bot 协作与按需启动

**3.15.0-preview 首轮试用** 把当前 SSH 连接下已有的 AI 会话当作 Bot。回复旁「协作」可以跨目录、跨 Harness 发送单条引用和可编辑任务。用户确认后进入目标会话，审批由目标处理，结果由用户选一条「回传」。目标忙时禁用，双方原草稿和附件均保留。此版不提供自动回传、后台委派、自动休眠和常驻配置。

交互参考 [Orca 的同主机任务交接](https://orca.dev/docs/bots) 和 [Alma 的咨询与委派](https://github.com/yetone/alma/blob/main/electron/skills/bundled/bots/SKILL.md)。纸鸢先用用户可见的单条消息验证跨会话协作，后续再按实际回合追踪结果。

**终端**继续支持直接运行单个 Harness，也可以在主机上使用 [Herdr](https://herdr.dev/tui/docs/agents/) 管理终端窗格。**AI 页**保留单会话聊天，重点解决同一主机、不同目录和不同 Harness 之间的协作。会话通信只用 TermKite Daemon 的原生协议。终端里独立启动的进程由用户管理，AI 页不读屏、不代按键、不回收它们。

#### 后续交互规划

以跨项目联调为例，Codex 在服务端项目里改了接口，Claude 在客户端项目里检查兼容性。用户在 Codex 回复旁点「协作」，从底部面板选择 Claude，核对目录和要分享的内容。无需新建群聊或切换主机。

| 操作 | 用户停留的位置 | 结果 |
| --- | --- | --- |
| 请它检查 | 原会话 | Claude 独立完成一轮，原会话显示进度和可展开的结果。点「让 Codex 继续」才把结果交给 Codex。 |
| 交接给它 | 目标会话 | 选中的正文放入可编辑草稿，用户核对后发送。保留原对话，已有草稿和附件不被覆盖。 |

选择器显示 Bot 名称、工具、目录和状态。同名时展示完整路径和会话短 ID。发出前预览选中的正文、补充要求和结果返回位置。双方各用自己的目录和权限，审批留在实际执行的会话。接收的文本按引用处理，不能触发斜杠控制命令。

#### 后续自动回传规划

1. **用户指定对象。** 同一 Daemon 内登记本次协作及来源、目标、各自的原生会话和对应回合。复用 [Backend 与事件通道](remote-daemon/src/api.rs)，无需为每个 Bot 新开 SSH、订阅或 Daemon。目标忙时等待或取消，不能插进其他任务。重连后按本次协作 ID 核对，不能按最新消息猜测或自动重发。
2. **按回合带回结果。** 先让 [Codex](remote-daemon/src/codex.rs)、[Claude](remote-daemon/src/claude.rs) 和 [ACP](remote-daemon/src/provider.rs) 区分成功、取消、失败和等待用户。只回传本次成功回合的可见正文。重置、更换会话或结果不完整时提示用户核对。显示结果卡和启动下一轮是两个独立操作。
3. **按授权互相提问。** 后续只让模型看到用户选定的协作对象及职责。发起端按能力接入原生工具或 [MCP 工具](https://modelcontextprotocol.io/specification/2025-11-25/server/tools)，接收端仍可通过普通提示词作答。经授权后，答案按原工具调用 ID 返回，发起方可在原任务内继续。首次只允许一次提问和一次答复，设超时、取消和去重，禁止收到消息后自动层层转派。不支持工具的发起端保留手动入口。参考 [Claude Code 跨会话消息](https://code.claude.com/docs/en/cross-session-messaging)。

#### 按需启动、空闲休眠与 Recap（规划）

- **用到再启动。** Bot 配置只记录名称、职责、主机、Harness 和默认目录。查看列表、历史或回顾不启动进程。用户发送消息或确认协作时，由同一 [Daemon](remote-daemon/src/state.rs) 唤醒对应会话。多台手机同时唤醒同一会话只启动一次。用户无需设置并发数量或指定常驻。
- **默认空闲 1 小时后休眠。** 从最后一次实际交互或任务结束中较晚的时刻起算，心跳、刷新和列表订阅不重置计时。运行中、有后台活动、待审批、待回答、排队消息或写入结果未确认时不休眠。只释放能可靠恢复的 Harness 进程，保留会话、原生 ID 和最近快照。现有关闭会话会移除记录，不能复用为休眠。
- **回来先看 Recap。** 在原对话提供可折叠的「上次进展」，优先展示原生协议给出的回顾和下一步。没有 Recap 时沿用已有会话摘要，两者都没有就隐藏。仅显示该主机、该会话的内容，不自动发消息生成摘要，也不把摘要交给其他 Bot。
- **继续时原生恢复。** 先验证 Codex，再按 Claude 和各 ACP 客户端的能力开放。Recap 只帮助人回顾，继续对话仍要按原主机、工具、目录和原生 ID 恢复。无法可靠恢复的会话暂不自动休眠。恢复失败时保留记录和待发内容，不新建替代会话或续接最近记录。
- **按工具逐步开放配置。** 每个 Bot 可以指定默认目录，新建会话时允许临时切换。仅在工具提供可靠的上下文用量和原生压缩能力时开放自定义 Compact 阈值。休眠和查看 Recap 都不触发压缩。

**首批验收** 在同一主机跨项目完成一次问答，验证取消和重连不会误报成功或重复提交。模拟空闲 59 分钟、满 1 小时和等待审批超过 1 小时，核对进程与会话记录。分别测试有无 Recap、只读回顾、两台手机同时唤醒、原生恢复失败，以及终端和 Herdr 进程不受影响。

#### 服务复用与升级

同一远端账号和 HOME 下，当前[主机包摘要决定运行目录](core/src/daemon/deployment.rs)，每个运行目录由[独占锁](remote-daemon/src/transport.rs)保护。多 Bot 复用已有 SSH 连接、事件订阅和会话列表，以各自的 `target_id` 路由。只在用户启动会话时创建对应 CLI 后端。交接前核对双方的连接、目标、原生会话 ID 和目录。

- [x] v3.14.1 已修复[跨版本清理](remote-daemon/src/retire.rs)。程序与运行目录一起移到 `managed` 下，避开旧版扫描器。自动清理只回收已退出的实例。Preview #82 尚未包含修复，升级时需要重新部署，旧内存会话不跨版本迁移。
- [ ] 实机验证两个客户端先后部署、升级时待审批和断线重连。已用 #82 与开发树源码在临时目录交替启动，两边模拟会话均能保留。见[生命周期回归](remote-daemon/qa/test_lifecycle.py)。

### 其他体验改进

- [x] **终端文本选择与手势增强**
  - 已接入 `connectbot/termlib`（`libvterm`）原生 Compose 终端底座与 Rust 原始 PTY 字节流，支持长按拖选与水滴手柄/放大镜、识别 URL 与远端文件路径直达 Sora 编辑器、触摸点击与上下滑动鼠标上报（适配 `tmux` / `vim` / `less` / AI TUI）、DECCKM、Bracketed Paste、OSC 52/133、软键盘长按连续退格与中文组合输入浮层，以及可自定义快捷键的单行 `ExtraKeysBar`（右侧仅固定键盘按钮，预设添加与自定义文本/命令、三态修饰键、长按连发、选区操作条）与顶栏多标签/工具面板。
- [ ] **国产 ROM 灵动岛扩展与快捷审批**
  - 已提供[标准实况通知安全操作](docs/LIVE_APPROVALS.md)：仅可在解锁并二次核实同一请求后拒绝一次；允许必须在应用内查看完整请求。OPPO 流体云和 vivo 原子岛专属模板及实机上屏尚未验收。
- [ ] **SFTP 批量操作与传输进度**
  - [开发树](docs/SFTP_BATCH.md)已实现多选下载、精确非递归删除、取消、进度通知；合成 SFTP 验证数据、文件变更、断线与范围，不把它当真机通知验收。
- [ ] **端口转发、ProxyJump 与自动发现**
  - 开发树含[显式逐跳验钥、双向 loopback 转发](docs/SSH_ROUTES.md)及[手动导入 OpenSSH、所选已连接主机的 Tailscale 设备清单](docs/HOST_IMPORT.md)。不探测任意地址、不默认开启转发、不读取私钥或执行 ProxyCommand。真机、真实 tailnet 与平台原生 CI 的验收另计。
