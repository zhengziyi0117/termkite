# TermKite 功能与回归清单

从 [AGENTS.md](../AGENTS.md) 拆出的产品基线。勾选表示已有相关入口或实现，真机兼容性、故障恢复和性能仍需按场景验证。改动一个功能时同步维护对应条目。规划优先级见 [ROADMAP.md](../ROADMAP.md)。

## 1 信息架构与两级导航（`MainShell`）

- [x] **两级底部导航** 首页为 `主机` 和 `设置`。进入主机后为 `AI`、`文件`、`终端`，数量角标只统计当前主机。在 AI 对话流中隐藏底栏；终端内输入法弹起与关闭时底栏稳定停留在键盘后方，`ExtraKeysBar` 随 `imePadding` 顺滑贴合键盘上沿而不闪跳。
- [x] **多主机多会话管理** 支持同时保持多个 SSH 会话在线、主机卡片一键直达 AI / 文件 / 终端（界面精简，不堆砌无意义的延迟 ms 数值）。

## 2 原生 Herdr Core AI 对话控制台（核心主场景，`HerdrScreen` + `HerdrChatSheets`）

- [x] **轻量总 Daemon 与 Herdr Core 双路径接入**
  - `TERMKITE_HERDR_PROBE_V5` 优先探测远端 `python3` 与已安装的 AI CLI（`agy` / `cursor-agent` / `codex` / `claude`），命中时自动同步启动 `~/.cache/termkite/termkite_daemon.py`（`0600` Unix Socket、断线事件缓冲与单条 `--subscribe` 增量流），免装 Herdr、免注入 Hook 即可进行结构化对话与原生权限审批（真机 SSH 实连待测）；未命中时仍自动回退探测 `herdr` / `hc`。未检测到可用后端时提供清晰引导与重测入口。
  - 免进终端直接展示全部 AI 会话列表（下拉刷新 + Shimmer 骨架屏、自动读取 Herdr 元数据及精确绑定的 Agy/Codex/Claude/Cursor 会话标题与简介、自动过滤同 Tab 分屏伴随普通 Shell 窗格）、支持新建会话与关闭/销毁会话。
- [x] **多 AI CLI 适配、品牌图标与启动控制**
  - 原生支持 **`agy`（Antigravity）**、**`claude`（Claude Code）**、**`codex`**、**`cursor`（`cursor-agent`）**、**`gemini`**、**`deepseek`** 及自定义命令启动，全链路配备专属矢量品牌图标（会话列表、对话顶栏、AI 回复头像、新建对话、模型列表、设置页与灵动岛通知徽章统一一致）。
  - **4 种权限/运行模式** `标准安全审批 (DEFAULT)`、`自动放行安全操作 (AUTO)`、`规划模式 (PLAN)`、`权限全放开 (YOLO)`（自动拼装 `--dangerously-skip-permissions` / `--dangerously-bypass-approvals-and-sandbox` / `--yolo` / `--auto-review` / `--permission-mode` / `-s read-only` 等原生参数）。
  - 支持开启「续接上次会话（`--continue` / `resume --last`）」、自定义默认 Agent / 默认权限模式 / 默认模型（持久化在设置页）。
- [x] **远端真实能力自动发现（`core/src/agent_meta.rs`）**
  - 自动探测远端真实可用模型列表、CLI 版本与默认配置（`agy` / `claude` / `codex` / `cursor`）。Cursor 在 `cursor-agent models` 只返回 `auto` 时改读账号目录（ACP `cursor/list_available_models`），并用本机登录态查询套餐剩余额度；上下文占用按记录里的 token 计算。自动过滤内部执行 Worker 模型（`*-worker*`）避免覆盖活跃模型或误占列表行；在 `agy >= 1.5.14` 上原生支持 Orchestrator 双模型调度（按账号真实可用模型动态选配 Planner / Executor 及其 Effort 并原子写回远端 `settings.json`，旧版自动回退预设别名），Agy 移除顶部冗余 `/effort` 栏（直接点击模型卡片内联强度胶囊），`Fast` 卡片徽章仅用于 Cursor 显式 `-fast` 模型变体。
  - Codex 的模型、推理强度和速度优先读取当前窗口状态栏，再用已绑定会话的记录和主机默认配置补全。顶栏与模型面板共用会话状态，按模型 ID 高亮。切换使用新版 `/model --reasoning=…` 和 `/model --speed=…`，未确认时提示查看终端，不自动重发。
  - 自动扫描远端项目级与用户级自定义斜杠命令及 Skills，与内置斜杠命令智能合并（`SlashCommandSheet`）；`/new`、`/clear` 与 `/reset` 按 Agy / Claude Code / Codex / Cursor 原生命令语义路由，并在重置后进行状态校验与旧记录隔离防回弹。
  - 自动拉取并展示模型配额/用量额度（`QuotaBucket`，含剩余百分比、5h/weekly 窗口与重置时间，支持按当前模型高亮展示）。
- [x] **类 ChatGPT 原生富文本对话流**
  - **GFM Markdown 渲染** 标题、列表、引用、行内代码、链接，以及**横向可滚动宽表**（`ScrollableMarkdownTable`）。
  - **增强代码块** 35+ 语言语法高亮、固定行号栏、行数徽章、超长自动折叠、一键复制、**全屏 Rosemoe Sora Editor 视图**。
  - **离线 Mermaid 图表** 深浅色主题同步、高度自适应、图表 ↔ 源码切换、全屏双指缩放查看。通过官方 `WebViewAssetLoader` + `securityLevel: 'strict'` 沙箱加载内置静态资源，拒绝外部网络请求/导航并使用 `textContent` 安全回退。
  - **原生 LaTeX 数学公式** 支持 `$$...$$` 块级公式及 `latex`/`math`/`tex` 代码块原生渲染。
  - **GitHub 风格 Diff 卡片** `diff`/`patch` 按 `+`（绿）/ `-`（红）/ `@@`（靛蓝）着色并统计 `+N / -M`，超长自动折叠。
  - **思考过程 & 可点击工具调用详情** 思考过程带字数统计与左侧强调条可折叠展示。连续 `>=2` 个工具调用自动收起为「已执行 N 步」时间线卡片并按 Bash/Edit/Read/Search/Web/MCP 分类配图标。**每一步工具调用均可点击展开详情 Sheet**，查看调用参数、执行输出和状态，支持一键复制或打开文件。无法判断命令是否成功时显示「状态未知」。
  - **严格会话绑定、增量读取与单次防重复发送** 结构化日志仅在精确路径或会话 ID（及 Claude 单文件目录）可核验时绑定，禁止按全局最新文件猜测，未绑定时等待记录，仍可打开原始终端。已绑定日志按 inode/offset 增量读取。Codex 同一消息的两路事件合并显示，用户连续发送的相同提问仍分别保留。草稿按 `hostId::targetId` 持久化、附件与发件队列按 `sessionId|targetId` 隔离，发送运行在独立长生命周期协程且超时后先对账绝不盲目双发，支持「发送中 / 已发送 / 超时待确认 / 失败恢复草稿与重试」状态。
  - **回复操作栏、用量指标与智能贴底** 每条 AI 回复支持一键复制并在操作栏右侧展示纯模型输出 Token 与生成速度 TPS（点击可展开输入/缓存/耗时明细，缺失可靠时间戳时不伪造速度）。顶栏在正常在线时仅以头像角标绿点指示连接、仅保留单个上下文占用圆环（低额度时附带角标提醒），断开或重连中再显式弹出状态胶囊。新消息到达时处于底部自动跟随，上滑翻阅历史时不抢滚动。
- [x] **交互菜单、附件与远程文件联动**
  - **统一 ACP 结构化提问卡片（`AcpQuestionCard`）** 支持统一 Daemon 下的 `ask_question`、Codex `requestUserInput` 与 Claude `AskUserQuestion`，原生展示单选、多选、多题切换、推荐徽章与自定义输入；移除旧版终端菜单抓键逻辑，非 Daemon 会话等待时可点「在终端确认」查看原文。
  - **Hook 审批桥接** 远端需有 Python 3。按工具启用 Claude、Codex、Antigravity 或 Cursor。Claude / Codex 走 `PermissionRequest`，Antigravity 走 `PreToolUse`，Cursor 走 `beforeShellExecution` / `beforeMCPExecution`。没有租约、超时或交回终端时，各自 CLI 继续自己的确认；`--yolo` 不拦截。Cursor 写文件仍由终端菜单承接。核对请求与会话绑定、过期、断连、终端已处理、禁用与卸载路径。
  - **运行模式实时切换（`ModeControlSheet`）** 对话中随时切换审批模式、中断运行（`Ctrl+C`）或发送快捷控制键。
  - **会话上下文与额度面板（`ChatContextSheet`）** 以官方 M3E `LinearWavyProgressIndicator` 展示当前会话上下文占用、累计输入/缓存/输出 Token 与平均生成速度 TPS，并与下方账号配额池剩余额度明确分区。
  - **多类型附件（`AttachmentActionSheet`）** 支持从手机相册选图经 SFTP 上传并自动附加路径（对话气泡中内联加载可点击全屏缩放的缩略图），也支持直接浏览远端目录选取远程文件（`RemoteFilePickerSheet`）引用到对话中。
  - **文件超链接直达编辑器（`ChatRemoteFileViewerSheet`）** 点击消息中的 `file://` 或远程文件路径，直接经 SFTP 用 Rosemoe Sora Editor 打开并跳转高亮指定行号，支持在线编辑保存及 `.md` 预览切换。
- [ ] **实时事件流升级（规划）** 先验证目标服务的事件订阅能力和重连语义，再逐步替换定时轮询，降低延迟与耗电。
- [ ] **通知栏快捷审批（规划）** Agent 等待确认时在实况通知/灵动岛直接提供快捷批准/拒绝操作。

## 3 原生 SFTP 文件管理与代码编辑器（`SftpScreen`）

- [x] 复用已建立的加密 SSH 通道，零二次认证，支持多主机切换。
- [x] 面包屑路径导航、目录搜索与排序、下拉刷新与 Shimmer 骨架屏。
- [x] 文件上传（手机 → 远端）、下载（远端 → 手机）、新建文件夹、重命名、删除。
- [x] **Rosemoe Sora Editor 在线查看与安全编辑** 支持行号、双指缩放字号、自动换行开关、文件内搜索定位、Undo/Redo；与聊天文件弹层共用 `RemoteFileEditorController`，分离读取/保存错误、失败保留编辑器和草稿，经同目录临时文件 + 字节完整性校验 + 权限保留 + `posix-rename@openssh.com` 原子替换安全保存，并对符号链接及非 UTF-8 文件自动锁定只读保护。
- [x] **多格式预览** `.md` 支持 Markdown 预览 ↔ 源码编辑切换。常见图片格式支持采样预览与双指缩放查看。
- [ ] 批量多选操作（批量下载/删除）与大文件传输进度通知增强（规划）。

## 4 原生终端（`TerminalScreen` + `TermlibTerminalSurface`）

- [x] **ConnectBot `termlib`（`libvterm`）原生 Compose 终端底座** Rust 侧通过直接 JNI（`nativeDrainOutput`）输出有界原始 PTY 字节流，`SessionManager`（`TerminalSessionHost`）为每个会话独立维护后台字节泵与 `TerminalEmulator` 状态机，切 Tab / 切页不丢屏与 Scrollback；支持 90 ms 防抖 PTY 尺寸同步、DECCKM、Bracketed Paste、OSC 52 剪贴板同步、OSC 133 最近命令输出提取与 Kitty / iTerm2 内联图片按会话开关。
- [x] **文本选择、链接与触摸鼠标上报** 支持长按或工具栏触发拖选（水滴手柄与放大镜、按字/词/行切换、全选当前屏）、终端内 URL 自动识别与 OSC 8 超链接点击打开、从选区或最近命令输出识别远端文件路径并直达 Sora 编辑器（`ChatRemoteFileViewerSheet`）；基于 PTY 私有模式跟踪（`?1000`/`?1002`/`?1003`/`?1006`/`?1015`/`?1049`/`?1`）支持终端内单指点击定位与上下滑动/惯性滚动上报（适配 `tmux`、`vim`、`less` 与 AI TUI，并在终端工具栏提供按需开关）。
- [x] **中文输入与可自定义 `ExtraKeysBar` / 工具面板** 支持系统输入法与 `termlib` 光标处中文/语音组合输入浮层（`ComposeController`）；`ExtraKeysBar` 采用两页布局，支持从预设添加或自定义文本/命令/`Ctrl` 组合/特殊键、排序删改与恢复默认（支持在「终端工具」或「设置」编辑，超出单行容量自动切换横向滑动），保留 `CTRL`/`ALT`/`SHIFT` 三态（单击粘滞、双击或长按锁定）、方向与导航键长按连发、选中态自动切换为选区操作条、多行粘贴安全确认；顶栏支持当前主机新建终端标签页、活跃会话防误关确认及「终端工具」Sheet（字号步进、清屏、识别链接/文件、复制最近命令输出）。
- [x] 终端支持多套内置配色主题（如 Tokyo Night 等）、内置 `JetBrains Mono` / 系统等宽 / 导入本地 `.ttf` `.otf` 自定义字体、字号与默认光标样式（竖线/方块/下划线）实时调节。

## 5 后台保活、实况通知与灵动岛（`SshForegroundService`）

- [x] 前台服务维持 SSH 长连接并覆盖 Android 15 `onTimeout` 优雅收尾与前台恢复提示，支持保持屏幕常亮开关。
- [x] 已接入 **Android 16 Live Updates**（`POST_PROMOTED_NOTIFICATIONS`、`setRequestPromotedOngoing`、`setShortCriticalText`）与 **小米澎湃超级岛 / 焦点通知（`miui.focus.param` protocol v3 + `miui.focus.pics` + `miui.focus.actions`）**，保留真实来源主机/会话/对话路由、支持点击「立即审批」直达对应会话、锁屏隐私脱敏摘要，并将上下文占用与真实任务进度明确分离（不伪造固定进度）。
- [x] 设置页内置设备灵动岛能力诊断与通知/超级岛权限直达入口。
- [ ] 进一步适配 OPPO ColorOS 流体云、vivo OriginOS 原子岛专属扩展模板与通知栏直接发送审批指令（规划）。

## 6 主机、密钥、设置与网络能力（`HostsScreen` / `HostEditorSheet` / `KeychainSheet` / `SettingsScreen`）

- [x] 主机配置支持增删改查，可使用密码认证 / SSH 私钥认证（密钥库关联或内联私钥 + 口令）、自定义端口、Tailscale 地址识别与最近连接记录。
- [x] SSH 主机密钥首次连接（TOFU）SHA-256 指纹核验与密钥变更前高危拦截，使用 `EncryptedSharedPreferences` + Android Keystore 加密存储凭据（Keystore 不可用时仅内存临时态且严禁明文回退，恢复后自动迁移遗留降级数据并读回校验后清理），支持客户端本地生成 Ed25519 密钥对、一键复制公钥、指纹展示与密钥管理。
- [x] v3.12.1 桌面图标采用命令行提示符。普通模式保留深色背景和白色光标，箭头在 Android 12+ 跟随系统强调色，旧版本显示荧光绿。Android 13+ 支持主题图标的桌面可对整个单色图层统一着色。
- [x] 外观与偏好设置支持跟随系统 / 深色 / 浅色主题、Android 12+ Material You 动态取色、终端字体与配色预览、AI 默认 Agent / 默认权限模式 / 默认续接会话配置。
- [x] **应用内自动更新**：支持启动时自动检查（最短间隔 6 小时）与设置页手动检查 GitHub Releases 最新正式版、支持忽略指定版本、流式下载并核对包名，有预期 SHA-256 时比对文件摘要，经 `FileProvider` 与 `REQUEST_INSTALL_PACKAGES` 唤起系统安装器完成原地升级。
- [ ] SSH 本地/远程端口转发（`-L` / `-R`）与跳板机（ProxyJump）（规划）。
- [ ] Tailscale 设备自动发现 & 导入 `~/.ssh/config` 一键同步多台主机（规划）。
