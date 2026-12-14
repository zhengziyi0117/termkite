# TermKite 功能与回归清单

从 [AGENTS.md](../AGENTS.md) 拆出的产品基线。勾选表示已有相关入口或实现，真机兼容性、故障恢复和性能仍需按场景验证。改动一个功能时同步维护对应条目。规划优先级见 [ROADMAP.md](../ROADMAP.md)。

## 1 信息架构与五 Tab 导航（`MainShell`）

- [x] **底部 5 Tab 导航** `主机`、`AI`（带在线会话/Herdr 数量角标）、`文件`（SFTP）、`终端`（带活跃连接角标）、`设置`。在 AI 与终端页面弹出输入法时自动隐藏底栏释放可视空间。
- [x] **多主机多会话管理** 支持同时保持多个 SSH 会话在线、主机卡片一键直达 AI / 文件 / 终端（界面精简，不堆砌无意义的延迟 ms 数值）。

## 2 原生 Herdr Core AI 对话控制台（核心主场景，`HerdrScreen` + `HerdrChatSheets`）

- [x] **Herdr Core 探测与零终端接入**
  - 产品以新版 Herdr Core 为目标，现有 `hc` 和 `herdr` 两条通信路径见[架构说明](ARCHITECTURE.md)。自动探测远端安装与运行状态。未安装时提供清晰引导卡片。
  - 免进终端直接展示全部 AI 会话列表（下拉刷新 + Shimmer 骨架屏）、支持新建会话与关闭/销毁会话。
- [x] **多 AI CLI 适配、品牌图标与启动控制**
  - 原生支持 **`agy`（Antigravity）**、**`claude`（Claude Code）**、**`codex`**、**`gemini`**、**`opencode`**、**`deepseek`** 及自定义命令启动，全链路配备专属矢量品牌图标（会话列表、对话顶栏、AI 回复头像、新建对话、模型列表、设置页与灵动岛通知徽章统一一致）。
  - **4 种权限/运行模式** `标准安全审批 (DEFAULT)`、`自动放行安全操作 (AUTO)`、`规划模式 (PLAN)`、`权限全放开 (YOLO)`（自动拼装 `--dangerously-skip-permissions` / `--dangerously-bypass-approvals-and-sandbox` / `--permission-mode` / `-s read-only` 等原生参数）。
  - 支持开启「续接上次会话（`--continue` / `resume --last`）」、自定义默认 Agent / 默认权限模式 / 默认模型（持久化在设置页）。
- [x] **远端真实能力自动发现（`core/src/agent_meta.rs`）**
  - 自动探测远端真实可用模型列表与默认配置（`agy` / `claude` / `codex`）。
  - 自动扫描远端项目级与用户级自定义斜杠命令及 Skills，与内置斜杠命令智能合并（`SlashCommandSheet`）。
  - 自动拉取并展示模型配额/用量额度（`QuotaBucket`，含剩余百分比、5h/weekly 窗口与重置时间，支持按当前模型高亮展示）。
- [x] **类 ChatGPT 原生富文本对话流**
  - **GFM Markdown 渲染** 标题、列表、引用、行内代码、链接，以及**横向可滚动宽表**（`ScrollableMarkdownTable`）。
  - **增强代码块** 35+ 语言语法高亮、固定行号栏、行数徽章、超长自动折叠、一键复制、**全屏 Rosemoe Sora Editor 视图**。
  - **离线 Mermaid 图表** 深浅色主题同步、高度自适应、图表 ↔ 源码切换、全屏双指缩放查看。
  - **原生 LaTeX 数学公式** 支持 `$$...$$` 块级公式及 `latex`/`math`/`tex` 代码块原生渲染。
  - **GitHub 风格 Diff 卡片** `diff`/`patch` 按 `+`（绿）/ `-`（红）/ `@@`（靛蓝）着色并统计 `+N / -M`，超长自动折叠。
  - **思考过程 & 可点击工具调用详情** 思考过程带字数统计与左侧强调条可折叠展示。连续 `>=2` 个工具调用自动收起为「已执行 N 步」时间线卡片并按 Bash/Edit/Read/Search/Web/MCP 分类配图标。**每一步工具调用均可点击展开详情 Sheet**，查看可用的调用参数/指令、执行输出、异常状态与一键复制/直达打开文件。
  - **草稿持久化与防丢消息发送** `SecureStore` 保存草稿文本，`SessionManager` 在内存中管理待发附件、当前会话和发送队列。切 Tab 时保留输入，重连及进程重启需单独验证。消息发送运行在独立长生命周期协程并自动重试，支持「发送中 / 已发送 / 失败重试」状态展示，Rust 侧在 fallback 提交时插入 150 ms 间隔以减少 TUI 吞回车的情况。
  - **回复操作栏 & 智能贴底** 每条 AI 回复支持一键复制。新消息到达时处于底部自动跟随，上滑翻阅历史时不抢滚动。
- [x] **交互菜单、附件与远程文件联动**
  - **原生交互式菜单捕捉（`NativeInteractiveMenuCard`）** 自动识别远端 CLI 弹出的交互选择/审批菜单，转化为原生卡片点选交互（替代进终端按上下键）。
  - **运行模式实时切换（`ModeControlSheet`）** 对话中随时切换审批模式、中断运行（`Ctrl+C`）或发送快捷控制键。
  - **会话上下文与额度面板（`ChatContextSheet`）** 以官方 M3E `LinearWavyProgressIndicator` 展示上下文 Token 占比、模型/工作目录元信息、各配额池剩余额度。
  - **多类型附件（`AttachmentActionSheet`）** 支持从手机相册选图经 SFTP 上传并自动附加路径（对话气泡中内联加载可点击全屏缩放的缩略图），也支持直接浏览远端目录选取远程文件（`RemoteFilePickerSheet`）引用到对话中。
  - **文件超链接直达编辑器（`ChatRemoteFileViewerSheet`）** 点击消息中的 `file://` 或远程文件路径，直接经 SFTP 用 Rosemoe Sora Editor 打开并跳转高亮指定行号，支持在线编辑保存及 `.md` 预览切换。
- [ ] **实时事件流升级（规划）** 先验证目标服务的事件订阅能力和重连语义，再逐步替换定时轮询，降低延迟与耗电。
- [ ] **通知栏快捷审批（规划）** Agent 等待确认时在实况通知/灵动岛直接提供快捷批准/拒绝操作。

## 3 原生 SFTP 文件管理与代码编辑器（`SftpScreen`）

- [x] 复用已建立的加密 SSH 通道，零二次认证，支持多主机切换。
- [x] 面包屑路径导航、目录搜索与排序、下拉刷新与 Shimmer 骨架屏。
- [x] 文件上传（手机 → 远端）、下载（远端 → 手机）、新建文件夹、重命名、删除。
- [x] **Rosemoe Sora Editor 在线查看与编辑** 支持行号、双指缩放字号、自动换行开关、文件内搜索定位、Undo/Redo、修改后直接 SFTP 写回保存。
- [x] **多格式预览** `.md` 支持 Markdown 预览 ↔ 源码编辑切换。常见图片格式支持采样预览与双指缩放查看。
- [ ] 批量多选操作（批量下载/删除）与大文件传输进度通知增强（规划）。

## 4 原生终端（目标 60 fps，`TerminalScreen` + `NativeTerminalView`）

- [x] Rust `vt100` 完整终端状态机 + 原生 Canvas 渲染，支持多会话 Tab 切换与历史回滚（Scrollback）。
- [x] 支持 Android 系统默认输入法键盘（中文/英文/粘贴）+ 底部扩展快捷键栏（`ExtraKeysBar`：`Esc`、`Tab`、`Ctrl`、`Alt`、方向键、常用符号等）。
- [x] 终端支持多套内置配色主题（如 Tokyo Night 等）、内置 `JetBrains Mono` / 系统等宽 / 导入本地 `.ttf` `.otf` 自定义字体、字号/行高/光标样式（竖线/方块/下划线）实时调节。
- [ ] 长按拖选文本复制、自动识别终端内 URL 点击打开、鼠标上报模式 SGR 1006（规划）。

## 5 后台保活、实况通知与灵动岛（`SshForegroundService`）

- [x] 前台服务用于维持 SSH 长连接，需覆盖系统超时和进程重启，支持保持屏幕常亮开关。
- [x] 已接入 **Android 16 Live Updates**（`POST_PROMOTED_NOTIFICATIONS`、`setRequestPromotedOngoing`、`setShortCriticalText`）与 **小米澎湃超级岛 / 焦点通知（`miui.focus.param` protocol v3 + `miui.focus.pics` + `miui.focus.actions`）**，请求展示 Agent 图标、运行和待确认状态，实际效果需按系统版本与设备验证。
- [x] 设置页内置设备灵动岛能力诊断、一键「测试灵动岛效果」（预览 `Agy 运行中` / `Claude 待审批`）及通知/超级岛权限直达入口。
- [ ] 进一步适配 OPPO ColorOS 流体云、vivo OriginOS 原子岛专属扩展模板与通知栏直接发送审批指令（规划）。

## 6 主机、密钥、设置与网络能力（`HostsScreen` / `HostEditorSheet` / `KeychainSheet` / `SettingsScreen`）

- [x] 主机配置支持增删改查，可使用密码认证 / SSH 私钥认证（密钥库关联或内联私钥 + 口令）、自定义端口、启动命令、Tailscale 标记与最近连接记录。
- [x] 正常路径使用 `EncryptedSharedPreferences` 和 Android Keystore（初始化失败时的降级风险见[评审](TermKite-v3.8.0-3756e65-review.md)），支持客户端本地生成 Ed25519 密钥对、一键复制公钥、指纹展示与密钥管理。
- [x] 外观与偏好设置支持跟随系统 / 深色 / 浅色主题、Android 12+ Material You 动态取色、终端字体与配色预览、AI 默认 Agent / 默认权限模式 / 默认续接会话配置。
- [ ] SSH 本地/远程端口转发（`-L` / `-R`）与跳板机（ProxyJump）（规划）。
- [ ] Tailscale 设备自动发现 & 导入 `~/.ssh/config` 一键同步多台主机（规划）。
