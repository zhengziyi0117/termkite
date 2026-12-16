# TermKite 架构与数据流

[开发入口](../AGENTS.md) · [工具选型](TOOLS.md) · [功能清单](FEATURES.md)

## 从用户动作找到实现

当前工程只有 Android `:app` 和 Rust `core` 两个主要构建单元。下图展示运行时调用。界面通过 StateFlow 观察状态，终端高频帧有独立路径。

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
                                              ├── 轻量总 Daemon（Unix Socket + 事件订阅）
                                              ├── Hook 审批桥接（Herdr 回退）
                                              └── Herdr RPC / JSONL（回退）
```

| 工作内容 | Android 入口 | Rust 入口 |
| --- | --- | --- |
| 连接、主机与密钥 | [SessionManager](../app/src/main/java/io/github/zhengziyi0117/termkite/data/SessionManager.kt)、[SecureStore](../app/src/main/java/io/github/zhengziyi0117/termkite/data/SecureStore.kt) | [ssh.rs](../core/src/ssh.rs)、[keygen.rs](../core/src/keygen.rs) |
| 聊天、工具详情、模型与额度 | [HerdrScreen](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/HerdrScreen.kt)、[HerdrChatSheets](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/HerdrChatSheets.kt) | [探测](../core/src/herdr.rs)、[轻量总 Daemon](../core/src/daemon/mod.rs)、[Daemon 脚本](../core/src/daemon/script.py)、[RPC](../core/src/herdr_client.rs)、[记录解析](../core/src/agents/mod.rs)、[能力发现](../core/src/agent_meta.rs) |
| 文件浏览、聊天中的文件链接 | [SftpScreen](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/SftpScreen.kt)、[Sora 编辑器](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/SoraCodeEditorView.kt) | [sftp.rs](../core/src/sftp.rs) |
| 终端、快捷键栏、修饰键与链接识别 | [TermlibTerminalSurface](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/NativeTerminalView.kt)、[TerminalSessionHost](../app/src/main/java/io/github/zhengziyi0117/termkite/data/TerminalSessionHost.kt)、[ExtraKeysBar](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/ExtraKeysBar.kt) | [ssh.rs](../core/src/ssh.rs) |
| Hook 审批桥接 | [审批卡片和配置](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/HerdrChatSheets.kt) | [approval_bridge.rs](../core/src/approval_bridge.rs) |
| 应用更新 | [AppUpdateManager](../app/src/main/java/io/github/zhengziyi0117/termkite/data/AppUpdateManager.kt)、[AppUpdateSheet](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/AppUpdateSheet.kt) | 仅 Android 端 |
| 实况通知 | [SshForegroundService](../app/src/main/java/io/github/zhengziyi0117/termkite/service/SshForegroundService.kt)、[SettingsScreen](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/SettingsScreen.kt) | 复用会话状态和面板快照 |

**跨语言变更** 同时核对 [RustBridge.kt](../app/src/main/java/io/github/zhengziyi0117/termkite/nativecore/RustBridge.kt) 的方法签名、DTO、序列化字段名和 [lib.rs](../core/src/lib.rs) 的 JNI 导出、返回值与错误封装。多数操作使用 JSON 响应，终端输入与 PTY 原始输出走字节数组（`drainOutput` 无输出时返回空值）。新增字段需测试缺失、空值和未知字段。用同一份脱敏样例覆盖两端。

**协议边界** 先看探测结果的 backend。当远端存在 `python3` 与受支持的 AI CLI 时，`V5` 探测优先选中 `daemon`（通过 SSH stdin 向 `~/.cache/termkite/termkite_daemon.py` 发送 JSON-RPC 并维持单条 `--subscribe` 事件流，对外统一归一化 `agy` / `cursor-agent` / `codex` / `claude`）；未命中时回退 `herdr`（逐行 JSON）或 `core`（握手分帧 + `hc connect`）。新增事件订阅前先核对断线序号续读与快照校验。

**演进说明** [轻量总 Daemon 与统一 ACP 架构规划](DIRECT_AGENT_PLAN.md) 已完成本地编码与单元测试验证，待 Android 真机 SSH 实连验证；过渡期已有 Herdr 窗口接管参考见 [Herdr 跨端会话与审批试验](HERDR_PLAN.md)。

## 接入一个新的 AI CLI

1. 在 [registry.rs](../core/src/agents/registry.rs) 登记可执行文件名、别名和能力。日志读取与 Hook 审批分别启用。Android 的 [HarnessCommandAdapter](../app/src/main/java/io/github/zhengziyi0117/termkite/data/HarnessCommandAdapter.kt) 负责启动命令和界面入口，两端用相同的正反例验证别名。
2. 在 [session.rs](../core/src/agents/session.rs) 指定如何根据路径或会话 ID 定位日志。Claude 还允许当前项目目录下仅有一个候选文件的情况，每次读取都重新检查。匹配有歧义时等待绑定，禁止按修改时间猜测。
3. 在 [adapters](../core/src/agents/adapters) 实现专用解码器。Claude、Codex、Agy 和 Cursor 分别处理自己的 JSONL 字段，把消息、工具结果和上下文压缩转换为 [事件](../core/src/agents/events.rs)。[Reducer](../core/src/agents/reducer.rs) 负责合并消息并关联调用和结果。退出码和失败标志优先，缺少可信结果时保留未知状态。用脱敏日志覆盖乱序、重复、失败、半行与会话切换。
4. Gemini、Pi 和未注册的工具可走[终端文本解析](../core/src/agents/fallback/terminal.rs)。结构化提问（`pending_question`）统一经远端 Daemon（ACP `ask_question`、Codex `requestUserInput`、Claude `AskUserQuestion`）透出到 [AcpQuestionCard](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/AcpQuestionCard.kt)；非 Daemon 会话遇到未支持的交互等待时，交给用户在终端确认。

## 选择状态的生命周期

| 状态 | 当前实现 | 下一次修改时保持的约束 |
| --- | --- | --- |
| 菜单展开、搜索、阅读位置 | Compose 页面局部状态 | 切换目标时重置临时 UI，保留同一对话的阅读位置 |
| 连接与 PTY | SessionManager 持有应用级状态，Rust 持有连接与主机密钥校验 | 页面离开不应断开连接。显式断开时清理所属任务、single-flight 与缓存，丢弃旧连接的迟到结果 |
| 文本草稿 | `ConversationStateStore` + `SecureStore` 按 `hostId::targetId` 持久化 | 旧版无来源草稿不自动附到错误会话；加密不可用时仅留内存不落盘明文 |
| 附件、待发送消息、打开的对话 | `ConversationStateStore` 内存状态，按 `sessionId\|targetId` 隔离 | 区分切 Tab、重连、进程重启；单次提交不自动双发，超时先对账再由用户决定 |
| 远端文件编辑 | 共享 `RemoteFileEditorController`（SFTP 页与聊天文件弹层共用） | 分离读取/保存错误，失败保留编辑器与草稿；编辑器未就绪禁保存，走临时文件与 `posix-rename@openssh.com` 原子替换 |
| 面板与实况通知 | `SessionManager` single-flight 共享请求 + `LiveIslandSelector` | 列表/聊天/后台不叠加轮询；通知保留真实来源主机/会话/对话路由，预览用独立 ID 不影响保活 |

**多主机示例** A 和 B 都可能有名为 `pane-1` 的窗口。v3.10.0 已通过 `ConversationKeys.memoryKey(sessionId, targetId)` 隔离内存操作（附件、发件队列、活动会话），并通过 `ConversationKeys.draftKey(hostId, targetId)` 隔离持久化草稿；旧版无 `hostId::` 前缀的遗留草稿不会自动附着到错误会话。无法核实结构化日志归属时，聊天视图等待记录，用户仍可打开对应窗口的原始终端。

## 模块拆分进度

v3.10.0 已完成下列 4 个核心可单测模块的提取与迁移（覆盖 `app/src/test` JVM 回归测试与 `core` Rust 单元测试）：

1. **统一文件编辑（已完成）。** 提取 `RemoteFileEditorController`，合并 `SftpScreen` 与 `ChatRemoteFileViewerSheet` 的加载、草稿、保存和失败重试逻辑，分离 `readError`/`saveError`，Rust 侧实现临时文件写入 + 完整性校验 + 权限保留 + `posix-rename@openssh.com` 原子替换及符号链接/非 UTF-8 只读保护。
2. **隔离会话状态（已完成）。** 提取 `ConversationStateStore` 与 `SecureStorageCoordinator`，隔离多主机草稿/附件/发件队列，单次提交并在超时返回 `SEND_AMBIGUOUS` 时先对账不双发；凭据存储禁止明文降级回退并支持 SSH 主机指纹 TOFU/变更拦截。
3. **合并面板刷新与通知路由（已完成）。** `SessionManager` 实现每主机 single-flight 面板请求去重与单调序号防覆盖，Rust `agents/session.rs` 实现按 inode/offset 的增量读取缓存；提取 `LiveIslandSelector` 保留跨主机真实来源、分离真实任务进度与上下文占用，预览改用独立通知 ID 并覆盖 Android 15 `onTimeout`。
4. **隔离终端帧与收紧富文本沙箱（已完成）。** Rust `terminal.rs` 合并相邻同样式中文/宽字符 span（32×80 满屏中文由 1,280 降至 32 个 span），`NativeTerminalView` 将快照获取与 JSON 解码移出主线程并将 `sessionId` 纳入 PTY 尺寸缓存键；Mermaid 迁移至官方 `WebViewAssetLoader` + `securityLevel: 'strict'` 并禁止外部请求与导航。

## 对应的回归场景

- 同一台主机开两个窗口，两台主机使用相同窗口 ID。分别输入草稿、附文件、切 Tab、重连、点通知，验证没有跨会话读写。
- 发送后丢失确认，再收到重复或乱序事件。一次点击只提交一次，用户主动重复发送的两条相同文本都保留。
- 在文件列表与聊天链接分别打开测试文件。首次保存失败后重试、用户主动清空、原件被他人更新、传输中断和只读预览都要覆盖。
- 终端在中文输入中切换标签，旋转屏幕、开关键盘并回滚历史。记录尺寸、光标和选中会话。另测预览通知关闭、系统超时和进程恢复。

实现时可参考 [Android 架构建议](https://developer.android.com/topic/architecture/recommendations) 与 [StateFlow 和 SharedFlow](https://developer.android.com/kotlin/flow/stateflow-and-sharedflow)。历史复现条件见 [v3.8 评审](TermKite-v3.8.0-3756e65-review.md)。
