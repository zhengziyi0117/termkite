# TermKite 架构与数据流

[开发入口](../AGENTS.md) · [工具选型](TOOLS.md) · [功能清单](FEATURES.md)

## 从用户动作找到实现

当前 Android 应用使用 `:app` 和 Rust `core` 两个主要构建单元。[Rust 主机服务](../remote-daemon/README.md) 按 SSH 主机平台独立构建并嵌入 Android 包；不会回退到旧 Python 服务。下图展示运行时调用。界面通过 StateFlow 观察状态，终端高频帧有独立路径。

```text
TermKiteApp 创建 SessionManager
MainShell / 页面 ⇄ SessionManager ──┬── SecureStore
                                   ├── AppUpdateManager → GitHub Releases / 系统安装器
                                   ├── SshForegroundService → 系统通知
                                   ├── TerminalSessionHost ⇄ termlib (libvterm)
                                   └── RustBridge.kt
TerminalSessionHost ⇄ RustBridge.kt（原始 PTY 字节流 drainOutput、输入、防抖尺寸）

RustBridge.kt ⇄ JNI lib.rs ⇄ SessionRegistry ──┬── SSH / PTY（有界原始字节缓冲）
                                              ├── SFTP
                                              └── SSH exec ⇄ termkite-daemon ⇄ Unix socket
                                                                   ├── Codex App Server
                                                                   ├── Claude Code stream-json
                                                                   └── ACP v1 (agy / cursor-agent / acp:<id>)
```

| 工作内容 | Android 入口 | Rust 入口 |
| --- | --- | --- |
| 连接、主机与密钥 | [SessionManager](../app/src/main/java/io/github/zhengziyi0117/termkite/data/SessionManager.kt)、[SecureStore](../app/src/main/java/io/github/zhengziyi0117/termkite/data/SecureStore.kt) | [ssh.rs](../core/src/ssh.rs)、[keygen.rs](../core/src/keygen.rs) |
| 聊天、工具详情、模型与额度 | [AiScreen](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/AiScreen.kt)、[AiChatSheets](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/AiChatSheets.kt)、[AI 面板刷新](../app/src/main/java/io/github/zhengziyi0117/termkite/data/AiDashboardStore.kt)、[工具和后台活动图标](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/AiToolIcons.kt)、[QueuedPromptsStrip](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/QueuedPromptsStrip.kt)、[SessionIdFormatter](../app/src/main/java/io/github/zhengziyi0117/termkite/data/SessionIdFormatter.kt) | [探测](../core/src/daemon/probe.rs)、[部署与订阅](../core/src/daemon/mod.rs)、[增量缓存](../core/src/daemon/live_cache.rs)、[协议](../core/src/daemon/protocol.rs)、[能力发现](../core/src/agent_meta.rs) |
| 文件浏览、聊天中的文件链接 | [SftpScreen](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/SftpScreen.kt)、[文件类型图标](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/RemoteFileIcon.kt)、[RemoteFilePreview](../app/src/main/java/io/github/zhengziyi0117/termkite/data/RemoteFilePreview.kt)、[RemoteFilePreviewPanes](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/RemoteFilePreviewPanes.kt)、[Sora 编辑器](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/SoraCodeEditorView.kt) | [sftp.rs](../core/src/sftp.rs) |
| 终端、快捷键栏、修饰键与链接识别 | [TermlibTerminalSurface](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/NativeTerminalView.kt)、[TerminalImeInputView](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/TerminalImeInputView.kt)、[TerminalImeSession](../app/src/main/java/io/github/zhengziyi0117/termkite/data/TerminalImeSession.kt)、[TerminalSessionHost](../app/src/main/java/io/github/zhengziyi0117/termkite/data/TerminalSessionHost.kt)、[ExtraKeysBar](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/ExtraKeysBar.kt) | [ssh.rs](../core/src/ssh.rs) |
| 同主机协作（Preview） | [协作入口](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/ChatHandoff.kt)、[确认弹层](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/BotHandoffSheet.kt)、[会话与正文校验](../app/src/main/java/io/github/zhengziyi0117/termkite/data/BotHandoff.kt) | [专用请求](../core/src/daemon/handoff.rs) 和 [Daemon 校验](../remote-daemon/src/state/handoff.rs) |
| 审批与提问 | [审批卡片](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/ApprovalCard.kt)、[提问卡片](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/AcpQuestionCard.kt) | [请求路由与过期处理](../remote-daemon/src/state.rs) |
| 应用更新 | [AppUpdateManager](../app/src/main/java/io/github/zhengziyi0117/termkite/data/AppUpdateManager.kt)、[发布元数据](../app/src/main/java/io/github/zhengziyi0117/termkite/data/UpdateReleaseMetadata.kt)、[预览版本比较](../app/src/main/java/io/github/zhengziyi0117/termkite/data/PreviewUpdates.kt)、[AppUpdateSheet](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/AppUpdateSheet.kt) | 仅 Android 端 |
| 设置分类和详情 | [MainShell](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/MainShell.kt)、[SettingsScreen](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/SettingsScreen.kt)、[终端设置](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/TerminalSettings.kt)、[更新设置](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/UpdateSettingsSection.kt) | 页面选择由 MainShell 保存，偏好仍由 SessionManager 管理 |
| 实况通知 | [SshForegroundService](../app/src/main/java/io/github/zhengziyi0117/termkite/service/SshForegroundService.kt)、[通知设置与权限诊断](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/NotificationSettings.kt) | 复用会话状态和面板快照 |

**跨语言变更** 同时核对 [RustBridge.kt](../app/src/main/java/io/github/zhengziyi0117/termkite/nativecore/RustBridge.kt) 的方法签名、DTO、序列化字段名和 [lib.rs](../core/src/lib.rs) 的 JNI 导出、返回值与错误封装。多数操作使用 JSON 响应，终端输入与 PTY 原始输出走字节数组（`drainOutput` 无输出时返回空值）。新增字段需测试缺失、空值和未知字段。用同一份脱敏样例覆盖两端。

## AI 会话如何运行

1. 新建和续接共用结构化请求，工具、权限模式、目录、续接 ID 与继续上次的标志分别传递。会话 ID 按原值处理，不拼成 CLI 命令。SSH 连接时只读探测远端平台及匹配包，已部署时用离线探测列出可用 CLI。普通 SSH 主机可独立使用终端与文件。AI 工作区不会读取 PTY、会话日志或终端菜单。
2. [Android 部署端](../core/src/daemon/deployment.rs) 按 OS/CPU 选择 APK 内主机包。用户主动刷新 AI 工作区时，通过 SSH 校验 SHA-256 并[原子安装](../core/src/daemon/deploy.sh)。v3.14.1 的程序与运行目录均使用 [managed 布局](../remote-daemon/packaging/README.md)，隔离旧版扫描器。每个运行目录使用私有 Unix socket 和独占锁。`--health` 核验实例和 wire 版本。[自动清理](../remote-daemon/src/retire.rs) 只处理能取得已有独占锁的已退出实例，保留其他服务及安装中的文件。主动排空仅通过显式 `daemon/drain` 触发。每个已启动会话持有独立 CLI 后端，回合结束后复用。无订阅且持续静止时，服务在空列表 30 分钟或保留会话 24 小时后整体退出。
3. [服务](../remote-daemon/src/state.rs) 通过 JSON-RPC 处理会话操作，按 `target_id` 路由到对应适配器。订阅按序号重放近期事件，流式正文与思考增量可走轻量 `text_delta` 并由 Rust 在 [live_cache.rs](../core/src/daemon/live_cache.rs) 原地合并面板与快照（分段、工具切换或淘汰时自动回退整份快照）。Android 仅在前台读取当前对话的新版 [本地快照](../app/src/main/java/io/github/zhengziyi0117/termkite/data/ChatSnapshotRefresh.kt)，低频请求用于恢复缺失的状态。工具进度与 Agent 通过协议发来的思考片段各自更新。进程退出后内存快照消失。
4. [公共会话](../remote-daemon/src/session.rs) 统一消息、工具、用量、提问、审批和有界 FIFO 排队消息数据（`queued_prompts`），`item()` 同时携带原生 `session_id` 及 `running_activities` / `total_activities`，并通过 [后台活动追踪](../remote-daemon/src/activities/mod.rs) 从协议工具事件、回合结束后的 ACP `Event::ActivityTool` 更新、历史回放与系统通知提取 subagent / swarm / workflow / 定时任务与后台命令写入 `activities`。运行中发送普通消息时，Codex 优先走原生 `turn/steer` 并在不支持或非空闲边界时回退到 Daemon 队列；其他协议直接入队并在 `Hub::tick()` 确认上轮结束且无待处理审批/提问后按 FIFO 自动投递，支持 `daemon/cancel_queued_prompt` 取消并退回草稿。`daemon/reload_session` 以 `backend_gen` 代次隔离旧后端迟到事件（如 `Event::Closed`）并在锁外检查 `supports_reload()` 后重启 ACP 子进程、经 `session/resume`（或静默 `session/load`）原地重载会话以使外部 `settings.json` 变更（如 Agy Orchestrator）热生效。各适配器分别处理 [ACP](../remote-daemon/src/provider.rs)、[Codex](../remote-daemon/src/codex.rs) 和 [Claude](../remote-daemon/src/claude.rs)。自动续接必须限定在指定目录，禁止跨项目猜测。打开项目终端会新建 SSH 标签页。
5. 审批只接受当前请求的一次性 ID。并发工具请求按顺序呈现，提交前原子认领，10 分钟后拒绝或取消。ACP 只选明确匹配的 `allow_once` 或 `reject_once`。未知、重复或永久选项不能替代单次选择。Codex 命令和文件变更走单次审批。[额外权限审批](../remote-daemon/src/codex/permissions.rs) 只接受可完整展示的联网及绝对路径读写请求。原始授权范围保留在 Daemon，允许时仅返回本轮授权，未知范围、拒绝和过期返回空授权。
6. [Codex 权限策略](../remote-daemon/src/codex/access.rs) 保留启动回执里的工作区沙箱与审批策略。[能力探测](../remote-daemon/src/codex/setup.rs) 按项目读取 `permissionProfile/list`，结合 `configRequirements/read` 过滤内置选项。仅在当前 thread 的 `experimentalFeature/list` 启用 `guardian_approval` 且策略允许时提供「替我审批」。它保留工作区和 `on-request`，把 `approvalsReviewer` 交给 `auto_review`，切回手动时恢复 `user`。[Android 权限确认](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/CodexAccess.kt) 将完全访问绑定当前连接、目标和原生 thread。选择写入 `session_options`，下一次 `turn/start` 成功应答后更新 `permission_mode`，同一 thread 的 `thread/settings/updated` 校正原生状态。重置时重新探测，不继承自动审查或完全访问。

### 单条回复的协作边界（3.15.0-preview）

从当前连接刷新一次会话列表。用户核对目标、任务和单条引用后，`SessionManager` 在 IO 线程向同一 Daemon 提交一次 `daemon/send_handoff`。Daemon 持锁核对双方的目标 ID、原生会话 ID、工具、目录以及来源的消息 ID 和原文，拒绝截断内容与忙碌目标。确认后按目标权限开启普通回合，已有草稿、附件和原会话不变。客户端只在原会话仍打开时跳转。回传需要用户再次选定回复并确认。按目标会话已有的内存窗口去重，结果不明先核对，不自动重试。

### 通用 ACP（v3.14.1 起）

[命令注册表](../remote-daemon/src/catalog.rs) 是探测和启动共用的唯一命令源。宿主二进制的离线 --probe 不启动供应商进程，仅返回已发现的客户端 ID 和配置错误标志。Android 的 [选择和控制组件](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/AcpSessionControls.kt) 使用本连接的结果；原始 ID 在创建、面板、快照和历史续接中保持不变，不通过品牌字符串猜测工具。远端服务按 ID 重新解析可信命令，不接受手机提供的命令或环境变量。能力协商和消息交互沿用 ACP 适配器，[选择项与历史解析](../remote-daemon/src/provider/options.rs) 只读取本会话实际暴露的结构化字段。

## 接入一个新的 AI CLI

符合标准 ACP v1 stdio 的客户端优先用[主机配置](ACP.md)，不必改代码。新增预设只改命令注册表并同步运行时版本、[回归测试](../remote-daemon/qa/test_acp_history.py)和文档。需要额外原生协议时：

1. 在 [注册表](../core/src/agents/registry.rs) 与探测逻辑中声明可执行文件，并同步 Android 的启动选项和 Rust 主机服务路由。
2. 使用 CLI 的结构化协议，明确支持的操作和失败状态。复用现有适配器或新增独立模块，将文件加入 `daemon_bundle()`。同步更新两端版本号和安装目录说明。
3. 在 [模拟集成测试](../remote-daemon/qa/test_native.py) 提供无外部依赖的进程样例，覆盖打包、断线重放和项目隔离。在[审批测试](../remote-daemon/src/state/queue_race.rs)覆盖错误决定、过期和重复提交。

## 选择状态的生命周期

| 状态 | 当前实现 | 下一次修改时保持的约束 |
| --- | --- | --- |
| 菜单展开、搜索、阅读位置 | Compose 页面局部状态 | 切换目标时重置临时 UI，保留同一对话的阅读位置 |
| 连接与 PTY | SessionManager 持有应用级状态，Rust 持有连接与主机密钥校验 | 页面离开不应断开连接。显式断开时清理所属任务、single-flight 与缓存，丢弃旧连接的迟到结果 |
| 文本草稿 | `ConversationStateStore` + `SecureStore` 按 `hostId::targetId` 持久化 | 旧版无来源草稿不自动附到错误会话；加密不可用时仅留内存不落盘明文 |
| 附件、待发送消息、打开的对话 | `ConversationStateStore` 内存状态，按 `sessionId\|targetId` 隔离 | 区分切 Tab、重连、进程重启；单次提交不自动双发，超时先对账再由用户决定 |
| 远端文件编辑 | 共享 `RemoteFileEditorController`（SFTP 页与聊天文件弹层共用） | 分离读取/保存错误，失败保留编辑器与草稿；编辑器未就绪禁保存，走临时文件与 `posix-rename@openssh.com` 原子替换 |
| 面板与实况通知 | `AiDashboardStore` 按 SSH 连接合并刷新，`LiveIslandSelector` 选择通知目标 | 列表/聊天/后台不叠加轮询；通知保留真实来源主机/会话/对话路由，预览用独立 ID 不影响保活 |

**多主机示例** A 和 B 都可能有名为 `pane-1` 的窗口。v3.10.0 已通过 `ConversationKeys.memoryKey(sessionId, targetId)` 隔离内存操作（附件、发件队列、活动会话），并通过 `ConversationKeys.draftKey(hostId, targetId)` 隔离持久化草稿；旧版无 `hostId::` 前缀的遗留草稿不会自动附着到错误会话。无法核实结构化日志归属时，聊天视图等待记录，用户仍可打开对应窗口的原始终端。

## 模块职责

- `RemoteFileEditorController` 统一处理文件页和聊天链接的读取、草稿、保存与重试。
- `ConversationStateStore` 按来源隔离草稿、附件和发送队列。结果不明时先对账，避免重复发送。
- `AcpConfigMemory` 按 `hostId::harness` 保存 ACP（`agy`、`cursor`、`acp:*`）上次确认的模型、普通权限模式和额外会话选项，仅用于新建对话、`/new` 重置和会话重载，绝不保存或继承危险模式（YOLO）。`agy`（`--dangerously-skip-permissions`）与 `cursor`（`--force`）支持新建或经 `AcpDangerousModeDialog` 确认后调用 `daemon/reload_session` 原地热重载切换危险模式，第三方 `acp:*` 禁止注入绕过参数。
- [DaemonUiPolicy](../app/src/main/java/io/github/zhengziyi0117/termkite/data/DaemonUiPolicy.kt) 从当前连接核实的快照生成 `SessionControls`，供聊天界面和命令共用。模型、普通参数和权限各自校验，ACP 的选项 ID 与值保留原样。重载成功后清除旧的操作依据，忽略重载前发出的读取，保留对话正文。
- [SessionHealth](../app/src/main/java/io/github/zhengziyi0117/termkite/data/SessionHealth.kt) 在已有健康检查循环中读取 SSH 状态。按仍在线的连接 ID 合并延迟和断开结果，若列表并发变化，只重试合并步骤。重连成功后按原主机和连接 ID 替换标签。原标签已关闭或被替换时释放新连接，切到其他标签后保持用户当前选择。
- `SessionManager` 的 IO 作用域持有 [AiDashboardStore](../app/src/main/java/io/github/zhengziyi0117/termkite/data/AiDashboardStore.kt)。普通刷新按 SSH 连接合并，可复用 1.2 秒内的成功结果。切页只取消该页面的等待。创建或关闭会话后强制重读，只有最新请求可以更新面板。失败时保留上次列表供查看，下次刷新直接重读。重连可迁移已有快照，原连接的在途结果随连接失效。通知仍由 `LiveIslandSelector` 路由到来源会话。
- `TerminalSessionHost` 管理终端实例，`termlib` 负责仿真与渲染；`TermlibTerminalSurface` 将 `keyboardEnabled = false` 并挂载 `TerminalImeInputView`（状态机归 `TerminalImeSession`，输入分发与组合缓冲归 [TerminalInputDispatcher](../app/src/main/java/io/github/zhengziyi0117/termkite/data/TerminalInputDispatcher.kt)）以保留中文组合输入并修复软键盘长按退格连续删除。AI 消息不经过这条路径。
- [TerminalKeySequence](../app/src/main/java/io/github/zhengziyi0117/termkite/data/TerminalKeySequence.kt) 在发送前验证整段序列；单行 `ExtraKeysBar`（右侧仅固定键盘按钮）将显式修饰键与字符/功能键依次交给当前会话的 termlib 实例，不经过粘贴或命令执行。


## 对应的回归场景

- [AI 面板刷新测试](../app/src/test/java/io/github/zhengziyi0117/termkite/data/AiDashboardStoreTest.kt) 覆盖多个等待者、切页、缓存边界、强制重读、异常重试和断线迁移。真机回归时在列表加载期间点进聊天再返回，并在断线重连后核对列表和通知。
- 同一台主机开两个窗口，两台主机使用相同窗口 ID。分别输入草稿、附文件、切 Tab、重连、点通知，验证没有跨会话读写。
- 发送后丢失确认，再收到重复或乱序事件。一次点击只提交一次，用户主动重复发送的两条相同文本都保留。
- 在文件列表与聊天链接分别打开测试文件。首次保存失败后重试、用户主动清空、原件被他人更新、传输中断和只读预览都要覆盖。
- 终端在中文输入中切换标签，旋转屏幕、开关键盘并回滚历史。记录尺寸、光标和选中会话。另测预览通知关闭、系统超时和进程恢复。

实现时可参考 [Android 架构建议](https://developer.android.com/topic/architecture/recommendations) 与 [StateFlow 和 SharedFlow](https://developer.android.com/kotlin/flow/stateflow-and-sharedflow)。历史复现条件见 [v3.8 评审](TermKite-v3.8.0-3756e65-review.md)。
