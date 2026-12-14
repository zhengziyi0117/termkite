# TermKite v3.8.0 评审与回归清单

评审基线为 [zhengziyi0117/termkite 的 3756e65](https://github.com/zhengziyi0117/termkite/commit/3756e65309d5f33c0b6d4219926057ebe5854313)，时间为 2026-12-14。以下位置均指向固定提交。检查在临时副本完成，未变更项目。先处理可能丢文件、发错会话和凭据保护的问题，再优化终端与后台刷新。

## 一、发布前优先处理

### 1. SFTP 保存失败后重试可能清空远端文件

[SftpScreen.kt 第 963–985 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/SftpScreen.kt#L963-L985) · [SftpScreen.kt 第 1024–1032 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/SftpScreen.kt#L1024-L1032) · [SoraCodeEditorView.kt 第 60–65 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/SoraCodeEditorView.kt#L60-L65) · [SoraCodeEditorView.kt 第 162–167 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/SoraCodeEditorView.kt#L162-L167) · [sftp.rs 第 169–183 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/sftp.rs#L169-L183)

根据代码路径，第一次写入报错后，错误提示替换了编辑器，销毁回调将编辑器引用置空。工具栏仍在编辑模式，再次保存会从空引用读到空字符串。Rust 又以 TRUNCATE 打开原文件。即使没有重试，写到一半断网也可能破坏原件。

- 将读取错误、保存错误分开，保存失败只显示提示，保留编辑器和草稿。编辑器不可用时禁止保存，允许用户有意清空文件。
- 同目录写临时文件，校验传输与原件版本，保留权限，服务端支持原子覆盖时再替换。遇到符号链接、无目录写权限或缺少替换能力时明确提示，避免静默截断。[sftp.rs 第 152–165 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/sftp.rs#L152-L165) 对非法 UTF-8 使用有损解码，这类文件宜只读或保留原编码。
- **验收** 在测试目录模拟首次写失败、第二次成功、传输中断和有意清空。重试应发送相同草稿，传输中断时原件内容应保持完整。

### 2. Codex 多会话可能显示错误项目，操作仍发往当前窗口

[transcript.rs 第 183–204 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/transcript.rs#L183-L204) · [transcript.rs 第 277–319 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/transcript.rs#L277-L319) · [HerdrScreen.kt 第 692–716 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/HerdrScreen.kt#L692-L716)

**已用模拟数据复现文件选择错误。** 临时 HOME 中创建 A、B 两份 Codex 记录，B 的修改时间较新。执行源码中无会话 ID 的查找命令，两次均返回 B 的 session_meta 和消息。UI 提交时仍按当前 item.id 发送。Agy 也会取全局最新记录，Claude 在项目目录无记录时会扩大到全部项目。

- 按 SSH 会话、pane ID、Agent 会话 ID 或明确路径绑定记录。缺少可靠映射就展示当前 pane 的终端解析结果，显示来源。相同目录也可能有多个会话，不能只靠 cwd。
- **验收** 两个不同项目及同一项目内各开两组会话，交替写入，检查聊天、附件、审批卡片和发送目标始终一致。

### 3. SSH 未验证服务端身份，加密存储失败时凭据会以明文保存

[ssh.rs 第 74–82 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/ssh.rs#L74-L82) · [SecureStore.kt 第 19–52 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/data/SecureStore.kt#L19-L52) · [Models.kt 第 14–45 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/data/Models.kt#L14-L45)

- 服务端密钥回调无条件接受。首次连接展示 SHA-256 指纹供核对，确认后按主机与端口记录可信密钥。密钥变化时在发送凭据前阻止连接，提供明确的重新核验入口。参见 [RFC 4251 §4.1](https://www.rfc-editor.org/rfc/rfc4251.html#section-4.1)。
- 加密偏好初始化异常会切到普通私有 SharedPreferences，主机密码、内联私钥和私钥口令都会原样序列化。加密不可用时只允许临时使用凭据并告知用户。已有降级数据应在加密迁移成功并读回校验后再清理。参见 [OWASP 关于 SharedPreferences 的说明](https://mas.owasp.org/MASTG/knowledge/android/MASVS-STORAGE/MASTG-KNOW-0036/)。
- **验收** 覆盖首次信任、可信重连、密钥变化、Keystore 暂时不可用及恢复。检查降级期间未写入任何新凭据。

## 二、AI 对话的准确性与响应速度

### 4. 记录重复和指令重复要分别处理

[transcript.rs 第 569–634 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/transcript.rs#L569-L634) · [herdr_client.rs 第 490–524 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/herdr_client.rs#L490-L524) · [ssh.rs 第 546–569 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/ssh.rs#L546-L569) · [HerdrScreen.kt 第 1540–1544 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/HerdrScreen.kt#L1540-L1544)

**解析器已复现。** 在副本中加入合成用例，同一问答先出现 response_item.message，再出现对应 event_msg。预期一问一答，实际得到两条同样的用户消息，另有一条内容重复两遍的回答。去重逻辑只覆盖部分顺序。建议按事件身份或同一轮内的成对事件合并，保留用户主动重复发送的独立消息。

**发送风险来自代码审查。** Herdr RPC 超时后仍可能已经执行，当前会继续尝试另一 RPC 和 CLI。CLI 只收集 stdout，忽略退出码。输入框和附件在成功确认前清空。只在明确不支持或确认未提交时切换发送方式。请求结果未知时先对账，保存草稿并让用户决定是否重发。单独为需要成功状态的 CLI 调用校验退出码。

**验收** 测试两种事件顺序、连续两次相同提问、服务端已接收但响应超时、CLI 非零退出。一次点击最多产生一次有效提交。

### 5. 合并三处刷新，减少 SSH 流量和后台耗电

[HerdrScreen.kt 第 206–215 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/HerdrScreen.kt#L206-L215) · [HerdrScreen.kt 第 764–770 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/HerdrScreen.kt#L764-L770) · [SessionManager.kt 第 89–120 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/data/SessionManager.kt#L89-L120) · [herdr_client.rs 第 396–406 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/herdr_client.rs#L396-L406) · [transcript.rs 第 87–129 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/transcript.rs#L87-L129)

聊天页约每 1.5 秒刷新，外层列表约每 3 秒刷新，开启实况通知时另有约 8 秒一次的后台刷新。实际间隔还包括请求耗时。herdr 服务端分支会为单个会话再次读取完整面板。结构化记录每次最多重读 400,000 字节，Codex 无 ID 时还会扫描整个会话目录。

- 每台主机共享同一次面板请求，前台聊天和通知订阅同一份状态。后台只保留通知需要的摘要。支持事件订阅时优先使用，重连后补一次快照。
- 缓存已核验的路径和读取偏移，只解析追加的完整 JSONL 行。文件轮转、截断和会话重启时重建缓存。手动刷新与定时刷新共用同一请求，避免较旧结果晚到覆盖新结果。
- **验收** 记录前台聊天、后台待机各 10 分钟的 SSH 请求数和接收字节，确认空闲时不重复传输历史。检查切换主机、断线重连和日志轮转。

## 三、v3.8 新增实况通知

### 6. 预览会覆盖正式通知，关闭预览会停掉保活服务

[SettingsScreen.kt 第 435–483 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/screens/SettingsScreen.kt#L435-L483) · [SshForegroundService.kt 第 64–104 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/service/SshForegroundService.kt#L64-L104) · [SessionManager.kt 第 591–601 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/data/SessionManager.kt#L591-L601)

预览与真实会话共用服务和通知 ID，设置页第三次点击直接 stop，通知里的关闭预览也走 stopSelf。普通 SSH 会话可能要等到后续状态变化才恢复保活。建议预览使用独立通知 ID 并定时取消，或让两个关闭入口都恢复真实状态。

**验收** 只连接一台未安装 Herdr 的主机，连续切换两种预览，再分别从设置和通知栏关闭。正式通知与前台服务应全程保留。

### 7. 待审批任务需要保留来源，进度含义要清楚

[SessionManager.kt 第 603–687 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/data/SessionManager.kt#L603-L687) · [SshForegroundService.kt 第 129–141 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/service/SshForegroundService.kt#L129-L141) · [SshForegroundService.kt 第 269–287 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/service/SshForegroundService.kt#L269-L287) · [SshForegroundService.kt 第 331–335 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/service/SshForegroundService.kt#L331-L335)

所有主机的 Agent 合并后失去所属会话，选出的待审批任务可能来自 B，主机信息和延迟却取当前 A。立即审批操作只打开 MainActivity。通知应携带来源主机、SSH 会话和 pane，点击后校验目标仍存在并跳到对应对话。锁屏默认使用简短摘要，避免公开工作内容。

上下文用量和任务完成度应分开。没有进度数据时，HyperIsland 会填入固定值 65，建议改为不确定进度或仅显示运行状态。

### 8. Android 15 后台超时需要收尾

[AndroidManifest.xml 第 34–37 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/AndroidManifest.xml#L34-L37) · [SshForegroundService.kt 第 95–105 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/service/SshForegroundService.kt#L95-L105) · [SshForegroundService.kt 第 476–505 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/service/SshForegroundService.kt#L476-L505)

项目 targetSdk 35，服务使用 dataSync，未覆盖 onTimeout。Android 15 起，此类后台服务在 24 小时窗口内共享 6 小时配额，用户将应用带回前台会重置计时。超时后要及时停止服务，避免系统报错。建议实现超时清理、保留可恢复的会话信息，回到前台提示重连。参见 [Android 前台服务超时与测试说明](https://developer.android.com/develop/background-work/services/fgs/timeout)。

## 四、终端与富文本

### 9. 中文终端优先优化快照传输，切换标签时重新同步尺寸

[terminal.rs 第 114–140 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/core/src/terminal.rs#L114-L140) · [NativeTerminalView.kt 第 194–202 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/NativeTerminalView.kt#L194-L202) · [NativeTerminalView.kt 第 225–237 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/NativeTerminalView.kt#L225-L237) · [NativeTerminalView.kt 第 516–523 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/NativeTerminalView.kt#L516-L523) · [RustBridge.kt 第 354–357 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/nativecore/RustBridge.kt#L354-L357)

本地用相同 32 行 × 80 列的 Rust 终端填满屏幕，序列化单次变化快照。

| 输入 | 样式片段数 | JSON 字节数 |
| --- | ---: | ---: |
| 每行 80 个 A | 32 | 4,190 |
| 每行 40 个「中」 | 1,280 | 61,502 |
| 每行 20 组「a中 」 | 1,280 | 60,798 |

中文样本约为 ASCII 的 14.7 倍。空闲时已有 generation 检查，数据只代表发生变化的整屏快照，不代表手机帧率或网络流量。建议把快照获取与解码移出主线程，仅提交最新一帧，按变化行传输并保留准确字符列位置。用真机测高频输出下的帧耗时和分配量。

切换会话时 View 复用旧行列缓存，尺寸相同就跳过 resize。将 sessionId 纳入尺寸缓存键，测试 A、B 切换期间旋转屏幕、开关键盘和缩放字号。

### 10. 收紧 Mermaid 离线渲染边界

[RichMarkdownBlocks.kt 第 619–669 行](https://github.com/zhengziyi0117/termkite/blob/3756e65309d5f33c0b6d4219926057ebe5854313/app/src/main/java/io/github/zhengziyi0117/termkite/ui/components/RichMarkdownBlocks.kt#L619-L669)

目前使用 loose 模式，允许文件访问，失败时把文本重新拼成 HTML。建议改为严格模式，错误回退通过 textContent 显示，静态资源限定在应用内并拒绝外部请求和导航。参见 [Android WebView 文件访问建议](https://developer.android.com/privacy-and-security/risks/webview-unsafe-file-inclusion)。

## 五、工程建议

- 先把两套文件编辑页的草稿与保存逻辑合并成可测试的状态管理，再将 Herdr 的记录获取、发送状态、通知选择拆成独立模块。无需改动 Kotlin + Rust 技术路线。
- 将多会话绑定与事件去重纳入 Rust 测试。Android 侧增加保存重试、跨主机审批导航和预览关闭的回归测试。现有 CI 通过不能说明这些交互已经验证。

## 验证范围

- [Android CI 第 26 次运行](https://github.com/zhengziyi0117/termkite/actions/runs/49217758324)通过。本地 compileDebugKotlin 通过，编译器输出 18 条警告。Rust 原有测试 16/16 通过。
- 下载了本次滚动预览包，确认 versionName 3.8.0、versionCode 311、大小 5,550,938 字节（5.29 MiB）。SHA-256 校验通过，签名证书指纹与 README 一致。
- 会话记录查找使用临时 HOME 和两份合成日志。重复消息及快照大小使用独立 Rust 副本验证。没有连接真实主机、修改远端文件或在 Android 真机上测试。其余问题为代码路径分析，实际设备的通知展示、耗电和渲染性能仍需测量。
