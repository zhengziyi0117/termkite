# TermKite（纸鸢）开发指南

在 Android 手机上通过 SSH 操作远端 AI 会话、文件与终端。优先保证操作发到正确的主机、编辑内容可恢复、交互流畅。保留成熟库带来的体验，避免为了少几 MB 自写通用组件。

## 开始工作

1. 查看 `git status -sb`、`git remote -v` 和 `git log -1 --oneline`。确认目标是 TermKite 原生分支，保留工作区已有修改。历史 RN 代码在 `legacy-rn`。
2. 按任务读下表中的文档，先定位已有入口和测试。以当前代码、构建文件及锁文件判断实现状态，历史评审中的风险要重新核实。
3. 查仓库已有能力，再查平台 API、上游文档和成熟库。选最小可验证的改法，交付时说明实际验证范围、未测场景和新增依赖的理由。

| 任务 | 先读 | 先检查 |
| --- | --- | --- |
| 加功能、重构、排查跨层问题 | [架构与数据流](docs/ARCHITECTURE.md) | 状态归属、会话身份、取消和失败路径 |
| 选库、查 API、排性能问题 | [现成工具与选型](docs/TOOLS.md) | 现有实现、真实解析版本、兼容性与成本 |
| 改交互、评审回归 | [功能清单](docs/FEATURES.md) | 对应入口、受影响的其他入口和异常状态 |
| 排期与历史问题 | [路线图](ROADMAP.md) · [v3.8 评审](docs/TermKite-v3.8.0-3756e65-review.md) | 区分已交付能力、待验证问题与计划 |

## 固定边界

- 仅 Android `arm64-v8a`，固定包名 `io.github.zhengziyi0117.termkite`。保留 Kotlin、Compose Material 3 Expressive、Rust 和直接 JNI。SDK、版本和 ABI 以 [app/build.gradle.kts](app/build.gradle.kts) 为准。
- AI 会话只走 SSH 内的 TermKite Daemon。使用 Codex App Server、Claude Code stream-json 或 ACP 的原生事件。禁止抓屏、模拟按键、匹配会话日志、安装 Hook 或在协议失败时切换后端。普通终端与 SFTP 独立工作。
- 不引入 iOS、RN、Expo、Flutter、UniFFI、Whip 品牌、语音通话、内购或额外中文字体包。系统字体用于界面，终端字体设置仅作用于终端及沿用等宽配置的代码内容。
- 新功能优先复用 Jetpack、M3E、项目依赖和现有组件。需要自写时说明现成方案缺少什么，保留薄封装与最小回归用例。不要为单个页面引入第二套状态管理或渲染框架。

## 架构与数据保护

- Compose 展示状态并发出用户意图。跨页面任务由数据层持有，Rust 负责连接、协议、解析和 PTY 字节流，终端仿真归 Android 端的 ConnectBot `termlib`。新增阻塞式 JNI 调用放在主线程之外。改 DTO 时同时检查 Rust 序列化与 Kotlin 解码。
- 草稿、附件、消息、通知和审批必须绑定来源主机及会话。无法核实会话归属时停止操作，禁止按全局最新记录猜测。状态不明的写操作先核对结果，避免重复发送或覆盖原件。
- 不把凭据、私钥、聊天内容或签名材料写入日志、示例和测试夹具。加密不可用时禁止新增明文回退。远端 Markdown、路径与工具输出按不可信输入处理。
- 相同能力有多个入口时复用底层操作和错误处理。优先提取可独立测试的逻辑，保留调用方接口并逐步迁移。避免同时重写 UI、状态和传输协议。

## 模块边界与可维护性

- 新功能先明确状态归属、取消时机和回到哪个页面。按主机与会话隔离任务，切换连接后丢弃迟到结果。刷新前查已有循环，避免页面、后台和弹层各起一份轮询。
- `SessionManager` 协调跨页面状态。草稿和发送队列归 `ConversationStateStore`，终端实例由 `TerminalSessionHost` 持有。输入、快捷键、鼠标和路径识别各自维护，页面不直接解析 PTY 数据。
- `AiScreen` 负责会话导航与展示，`AiSessionSetup` 负责创建会话，`ApprovalCard` 展示待审批请求。审批必须绑定当前主机、会话和一次性请求 ID，拒绝、过期或缺少匹配选项时不能授权。保留文件页和聊天链接共用的编辑与保存策略。
- 新增 AI CLI 时同步检查 `agents/registry.rs`、`daemon/probe.rs` 和 `tk_server.py`。适配器只处理本协议，公共状态归 `tk_session.py`。模块须加入 `daemon_bundle()`，更新远端代码时同步递增 Rust 和 Python 的 `DAEMON_VERSION`。用模拟进程验证请求失败、重放、过期和项目隔离。
- 检查和下载更新沿用 `AppUpdateManager` 与 `AppUpdateCoordinator`，更新交互归 `AppUpdateSheet` 和系统安装入口。保持更新流程独立于 SSH，检查版本、下载异常、校验失败、取消和安装授权返回。
- 修改手写文件接近 500 行或函数接近 100 行时复查职责，超过 1,000 行的文件优先抽离本次涉及的独立逻辑。行数仅用来提醒，避免机械分段。新解析规则和状态迁移要有独立测试，拆分后更新[架构索引](docs/ARCHITECTURE.md)。
- README 与官网按实际入口说明前置条件，区分已发布版本、主分支与计划。示例使用虚构数据并注明示意。官网保留静态正式版链接，接口失败时不得降级到 Preview。检查中英文、深浅色、窄屏与安装包校验入口。

## 修改 UI 前

先读仓库内的 [M3E 技能](.agents/skills/material-3-expressive/SKILL.md)、[评审表](.agents/skills/material-3-expressive/review.md)、[M3 技能](.agents/skills/material-3/SKILL.md) 和 [自适应布局](.agents/skills/material-3/layout-and-responsive.md)。

- 沿用 `ExpressiveUi.kt` 的分组圆角、色调层级、加载和刷新组件。默认水平边距 16 dp，顶栏 56 dp。图标动作提供语义标签，关键状态集中展示，避免堆叠延迟读数。
- 保持两级导航（首页「主机 / 设置」，进入主机后「AI / 文件 / 终端」）、键盘避让、长内容折叠、文件链接定位与阅读位置。仅在贴底时跟随新消息，上滑阅读时不抢滚动。覆盖浅色、深色、动态取色、窄屏和中文输入。

## 按改动验证

| 改动 | 在仓库根目录执行 | 补充验证 |
| --- | --- | --- |
| 文档 | `git diff --check`，暂存后再跑 `git diff --cached --check` | 相对链接、示例命令、实际路径和声明 |
| Daemon | `(cd core/tests && TMPDIR=/tmp python3 -m unittest -v test_daemon.DaemonMockIntegrationTests test_approvals)` | 只运行模拟测试。真实 CLI 冒烟会创建会话，按需单独运行。 |
| Rust | `cargo test --locked --manifest-path core/Cargo.toml` | 失败、超时、边界数据及新增编译警告 |
| Kotlin / Compose | `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` | 确认测试实际执行，`NO-SOURCE` 表示没有测试。交互改动按功能清单验证 |
| JNI、依赖、R8 或发布 | 两端检查，加 [ARM64 构建](README.md#本地构建) | 检查 APK 内的原生库、包名、签名及受影响入口 |

## 提交与发布

- 保留 [Google Maven Central 镜像](settings.gradle.kts)。版本升级先检查依赖元数据和实际解析结果。保持 Release 的 R8 与资源压缩，按需添加最小保留规则。
- 打包默认是预览版：`./gradlew :app:assembleRelease` 使用 `3.14.1-preview`（`versionCode` 334，高于当前正式版 333）。只有用户明确说「正式包」时才加 `-Ptermkite.channel=stable`，并先把正式版 `versionCode` 加到高于已经发出的预览包。`main` 推送只更新滚动 Preview；`v*` tag 才发布正式版。面向正式版发布时同步功能清单、README、路线图与网站。提交前核对 `git diff --cached --stat`。
- 按授权推送。先查看 [Android 工作流](.github/workflows/android.yml) 和 [Pages 工作流](.github/workflows/pages.yml) 的路径过滤。根目录 `AGENTS.md` 可能触发预览发布。只在确认纯文档且需要跳过构建时使用 `[skip ci]`，不要混入代码、构建或工作流变更。
- 触发 Android 发布后跟踪该提交的 Actions 至成功，失败时排查失败步骤并修复。核实产物版本、实际字节数和签名，提供对应下载链接。滚动 [Preview APK](https://github.com/zhengziyi0117/termkite/releases/download/preview/TermKite-arm64.apk) 会被后续构建替换。
