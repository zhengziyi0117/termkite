# TermKite 架构与数据流

[开发入口](../AGENTS.md) · [工具选型](TOOLS.md) · [功能清单](FEATURES.md)

## 从用户动作找到实现

当前工程只有 Android `:app` 和 Rust `core` 两个主要构建单元。下图展示运行时调用。界面通过 StateFlow 观察状态，终端高频帧有独立路径。

```text
TermKiteApp 创建 SessionManager
MainShell / 页面 ⇄ SessionManager ──┬── SecureStore
                                   ├── SshForegroundService → 系统通知
                                   └── RustBridge.kt
终端 Canvas ⇄ RustBridge.kt（输入、尺寸、快照）

RustBridge.kt ⇄ JNI lib.rs ⇄ SessionRegistry ──┬── SSH / PTY / vt100
                                              ├── SFTP
                                              └── Herdr RPC / JSONL
```

| 工作内容 | Android 入口 | Rust 入口 |
| --- | --- | --- |
| 连接、主机与密钥 | [SessionManager](../app/src/main/java/io/github/zhengziyi0117/termkite/data/SessionManager.kt)、[SecureStore](../app/src/main/java/io/github/zhengziyi0117/termkite/data/SecureStore.kt) | [ssh.rs](../core/src/ssh.rs)、[keygen.rs](../core/src/keygen.rs) |
| 聊天、工具详情、模型与额度 | [HerdrScreen](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/HerdrScreen.kt)、[HerdrChatSheets](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/HerdrChatSheets.kt) | [探测](../core/src/herdr.rs)、[RPC](../core/src/herdr_client.rs)、[记录解析](../core/src/transcript.rs)、[能力发现](../core/src/agent_meta.rs) |
| 文件浏览、聊天中的文件链接 | [SftpScreen](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/SftpScreen.kt)、[Sora 编辑器](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/SoraCodeEditorView.kt) | [sftp.rs](../core/src/sftp.rs) |
| 键盘、历史回滚、绘制 | [NativeTerminalView](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/NativeTerminalView.kt) | [terminal.rs](../core/src/terminal.rs)、[ssh.rs](../core/src/ssh.rs) |
| 通知和预览 | [SshForegroundService](../app/src/main/java/io/github/zhengziyi0117/termkite/service/SshForegroundService.kt)、[SettingsScreen](../app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/SettingsScreen.kt) | 复用会话状态和面板快照 |

**跨语言变更** 同时核对 [RustBridge.kt](../app/src/main/java/io/github/zhengziyi0117/termkite/nativecore/RustBridge.kt) 的方法签名、DTO、序列化字段名和 [lib.rs](../core/src/lib.rs) 的 JNI 导出、返回值与错误封装。多数操作使用 JSON 响应，终端输入走字节数组，终端快照没有变化时可返回空值。新增字段需测试缺失、空值和未知字段。用同一份脱敏样例覆盖两端。

**协议边界** 先看探测结果的 backend。`herdr_server_rpc` 对 herdr 服务使用逐行 JSON，`core_rpc` 与 `run_hc_framed_rpc` 对 hc 使用握手和分帧，后者还存在 `hc connect` 通道。维护新版 Core 时先用实际报文确认能力，不能只根据可执行文件名或 socket 路径判断。新增事件订阅前先验证服务版本、断线后的续读能力与快照补偿。

## 选择状态的生命周期

| 状态 | 当前实现 | 下一次修改时保持的约束 |
| --- | --- | --- |
| 菜单展开、搜索、阅读位置 | Compose 页面局部状态 | 切换目标时重置临时 UI，保留同一对话的阅读位置 |
| 连接与 PTY | SessionManager 持有应用级状态，Rust 持有连接 | 页面离开不应断开连接。显式断开时清理所属任务和缓存，丢弃旧连接的迟到结果 |
| 文本草稿 | SecureStore 持久化 | 用可跨重连验证的主机和对话身份索引。旧草稿缺少来源时保留待认领，避免自动附到错误会话 |
| 附件、待发送消息、打开的对话 | SessionManager 内存状态 | 区分切 Tab、重连、进程重启。附件仅保存必要元数据，避免持久化 Bitmap 或把队列自动重放到新连接 |
| 面板与实况通知 | 页面和后台都可能请求刷新 | 同一来源共享请求，通知只消费必要摘要。按来源路由审批，预览结束恢复正式通知 |

**多主机示例** A 和 B 都可能有名为 `pane-1` 的窗口。v3.9.0 的草稿、附件与发件队列仍按 `item.id` 或 `targetId` 查找。后续改造应让内存操作携带连接 ID 和目标 ID，持久化则使用稳定主机 ID、后端实例和可核验的对话 ID。重连产生的新连接 ID 不能独自证明会话身份。无法确认来源时，仅展示当前窗口的内容并保留原草稿。

## 逐步拆分的顺序

以下为建议，尚未新增这些模块。先在现有包内提取纯函数和小型状态对象，保持对外接口稳定。每次只迁移一个完整操作，验证通过后再移除重复实现。

1. **统一文件编辑。** 从文件页与聊天文件弹层提取共用的加载、草稿、保存和重试逻辑。读取失败可显示错误页，写入失败保留编辑器。区分编辑器不可用和用户主动清空。保存前核对原件版本、编码和权限，验证服务端替换能力后再选择写入方式。
2. **隔离会话状态。** 让一个数据层对象负责会话身份、草稿和附件索引，另一个负责消息发送与确认。UI 只提交一次用户动作。Kotlin 和 Rust 只保留一处重试决策。区分未发出、已确认、明确拒绝和结果未知，超时后优先对账。
3. **合并面板刷新。** 让页面、聊天和通知共享同一来源的进行中请求。分离查询与有副作用的命令。对已确认归属的 JSONL 记录保存偏移和未完成行，遇到轮转、截断或身份变化就重建。后台只保留有消费者的工作。
4. **隔离终端帧。** 保留现有 generation 检查。用连接 ID 和行列数共同判断是否更新 PTY。先测快照构造、JNI、解码与绘制各自耗时，再决定是否只传变化行。显示可跳过过期帧，输入字节必须保序。

## 对应的回归场景

- 同一台主机开两个窗口，两台主机使用相同窗口 ID。分别输入草稿、附文件、切 Tab、重连、点通知，验证没有跨会话读写。
- 发送后丢失确认，再收到重复或乱序事件。一次点击只提交一次，用户主动重复发送的两条相同文本都保留。
- 在文件列表与聊天链接分别打开测试文件。首次保存失败后重试、用户主动清空、原件被他人更新、传输中断和只读预览都要覆盖。
- 终端在中文输入中切换标签，旋转屏幕、开关键盘并回滚历史。记录尺寸、光标和选中会话。另测预览通知关闭、系统超时和进程恢复。

实现时可参考 [Android 架构建议](https://developer.android.com/topic/architecture/recommendations) 与 [StateFlow 和 SharedFlow](https://developer.android.com/kotlin/flow/stateflow-and-sharedflow)。历史复现条件见 [v3.8 评审](TermKite-v3.8.0-3756e65-review.md)。
