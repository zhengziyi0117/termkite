# 轻量总 Daemon 与统一 ACP 架构规划

[路线图](../ROADMAP.md) · [现有架构](ARCHITECTURE.md) · [Herdr 窗口接管（过渡参考）](HERDR_PLAN.md)

**Stage 0–2 远端轻量总 Daemon 与 Rust 客户端接入已完成本地编码与单元测试验证（真机 SSH 实连待测）。** 探测到远端具备 `python3` 与受支持的 AI CLI（`agy`、`cursor-agent`、`codex`、`claude`）时，主链路优先选用远端轻量总 Daemon（`backend = "daemon"`）托管并暴露统一协议；未命中时仍保留 Herdr / `hc` 及普通 SSH 终端、SFTP 回退路径。

## 整体架构

```text
Android UI (Compose M3E)
  ⇄ Rust ACP Client (单套流式渲染 / 会话 / 审批状态机)
  ⇄ 现有加密 SSH 通道
  ⇄ 远端轻量总 Daemon (Unix Socket, 0600, 零 TCP 端口)
      ├── agy acp           (原生 ACP 透传)
      ├── cursor-agent acp  (原生 ACP 透传)
      ├── codex app-server  (原生 JSON-RPC / daemon 适配 → 统一 ACP)
      └── claude            (--bg / agents / stream-json 适配 → 统一 ACP)
```

## 三条核心设计边界

1. **零手动安装、不开公网端口、不改用户配置**
   - 随 SSH 连接按需自动同步到远端 `~/.cache/termkite/` 并校验版本，不要求用户事先装服务或手动维护守护进程。
   - 仅监听本机 Unix Domain Socket（`0600` 权限，如 `~/.cache/termkite/daemon.sock`），不监听任何 TCP 端口、不引入额外鉴权服务。
   - 初期使用零编译、跨平台（Linux/macOS）的单文件 Python 3 实现，方便快速迭代各 CLI 适配；协议与形态稳定后再按需评估编译为 Rust 单二进制。
   - 绝不修改用户原有的 Claude / Codex / Agy 配置文件或 `.claude` / `.codex` / `.cursor` Hook 配置，逐步退出 Hook 注入与终端菜单按键抓取。
2. **进程保活与断线事件缓冲**
   - 远端总 Daemon 通过 `setsid` 等方式脱离 SSH 通道生命周期常驻运行，由它持有子进程或连接各家自有后台服务；手机锁屏、切后台、切换网络或 SSH 断连只关闭前端到 Socket 的传输流，不向正在运行的 AI 会话发送 `EOF` / `SIGHUP`。
   - 总 Daemon 为每个活跃会话维护单调事件序号与有界环形事件缓冲；手机重连后携带上次已确认序号拉取增量事件并核对当前待审批状态，绝不重放上次已提交的用户输入。
3. **不锁死电脑端工作流**
   - 优先复用各家原生会话存储与守护机制（如 Codex 复用 `codex app-server` 共享线程，`agy` / `cursor-agent` / `claude` 复用各自原生会话 ID 与历史存储）。
   - 在手机上发起或接续的任务，回到电脑终端后仍可通过原 CLI 恢复或继续交互，不把用户绑定在单一前端。

## 各 Harness 适配策略

基于本机 CLI 能力实测与待验证运行时行为，明确区分「已探测确认的能力」与「仍需真实并发场景验证的运行时行为」：

| Harness | 实测版本 & 协议接口 | 已确认探测能力 | 内部适配策略 | 待实测验证项 |
| --- | --- | --- | --- | --- |
| **Antigravity (`agy`)** | `1.5.30` · `agy acp`（标准 ACP stdio） | `initialize` 声明支持 `session/list`、`session/load`、`session/resume`、`session/fork`、`session/close`，支持 `image` / `audio` / `embeddedContext`，扩展 `_meta.antigravity`（`turnUsage`、`autoReview`、`tier` 等） | **原生 ACP 透传**：总 Daemon 托管子进程 `stdin`/`stdout` 并提供 Socket 复用与事件缓冲 | `agy acp` 中途断流恢复、权限审批回调载荷格式、与电脑端交互式 `agy` 同会话并发打开时的锁与刷新行为 |
| **Cursor (`cursor-agent`)** | `2026.12.10-bbb5732` · `cursor-agent acp`（标准 ACP stdio） | `initialize` 声明支持 `loadSession`、`session/list`、`image`（不支持 `audio` 与 `embeddedContext`） | **原生 ACP 透传**：与 `agy acp` 共用同一套 ACP 托管管道，按能力声明裁剪附件与恢复选项 | `session/list` / `loadSession` 实测、shell / MCP 权限审批回调以及长输出断线缓冲 |
| **Codex (`codex`)** | `codex-cli 0.177.4` · `codex app-server`（JSON-RPC，支持 `daemon` / `proxy` / `unix://`） | 自带常驻 `app-server` 守护与 `proxy` 传输子命令，支持电脑端 `codex --remote unix://` 共享实例 | **App Server → ACP 适配**：总 Daemon 连接已有或按需拉起的 `codex app-server`，把线程、流式 delta 与审批请求翻译为统一 ACP | 多客户端同时订阅同一线程时的审批撤卡一致性、断线重连后线程状态与待办核对 |
| **Claude Code (`claude`)** | `2.1.280` · 无内置 ACP；支持 `--bg`、`agents --json`、`attach`、`logs`、`stop` 及 `stream-json` | 原生提供后台会话创建、发现、日志查看与终端附着管理 | **后台会话 / `stream-json` → ACP 适配**：优先验证原生后台会话或 `stream-json` 双向通信能否桥接为统一 ACP；若仅终端可控则明确降级只提供终端入口 | `claude --bg` 后台会话与结构化消息 / 权限请求的共享边界、SSH 意外断开后的会话存活与交还电脑体验 |

## 分阶段推进状态

- **Stage 0 · 协议实测与最小原型（已完成，本地实测通过）**
  - 已完成 `agy acp`、`cursor-agent acp`、`codex app-server` schema 与 `claude --print --input-format stream-json --output-format stream-json` 探针。
  - [core/tests/test_daemon.py](../core/tests/test_daemon.py) 已在本机通过 6 项测试（含 4 项 Mock 集成测试与 `agy acp` / `codex app-server` 真进程烟测）：`0600` Socket、流式输出中途断连后按严格连续 `seq` 增量回放、未决权限审批重连恢复与幂等防重。
- **Stage 1 · 总 Daemon 骨架与手机端统一客户端（已完成编码与本地单测）**
  - 已实现 [core/src/daemon/script.py](../core/src/daemon/script.py)（`# TERMKITE_DAEMON_VERSION=1`、`0700` 目录、`0600` Unix Socket、防并发 `flock`、原子写部署、`--serve --daemonize` / `--rpc` / `--subscribe` / `--health`）以及 Rust 侧 [daemon/mod.rs](../core/src/daemon/mod.rs) 和 [daemon/protocol.rs](../core/src/daemon/protocol.rs)（`LiveCache` 单调序号与单连接订阅协程）。
- **Stage 2 · Codex 与 Claude 适配收口（已完成编码与 Mock 集成测试）**
  - 同一总 Daemon 内已实现 `AcpHarnessAdapter`（`agy`、`cursor-agent`）、`CodexAppServerAdapter`（`codex app-server --stdio`）与 `ClaudeStreamAdapter`（`claude stream-json` + `control_request` 审批桥接）；Mock 集成测试已覆盖 4 家适配器的流式输出、工具调用、Token/TPS 与审批流，Android 真机 SSH 实连与多端并发尚待真机验证。
- **Stage 3 · 入口切换与 Herdr 退场（主链路探测已切换，兼容回退保留中）**
  - [herdr.rs](../core/src/herdr.rs)（`TERMKITE_HERDR_PROBE_V5`）与 [ssh.rs](../core/src/ssh.rs) 在探测到 `python3` + 支持的 CLI 时优先走 `backend = "daemon"`，隐藏多余的 Hook 审批桥接入口并调整对话同步节奏；既有 Herdr / `hc` 路径暂作回退保留，待真机多轮验证稳定后再清理。

## 验收标准与安全边界

| 场景 | 验收条件 |
| --- | --- |
| **无 Herdr 的主机** | 仅靠 SSH + 已登录 CLI 即可探测能力并使用统一 ACP 对话；缺少远端运行时或 CLI 未就绪时，保留 SSH 终端与 SFTP，不自动修改系统环境 |
| **多主机与多会话隔离** | 本地与远端均按 `hostId` + `harness` + 原生 `sessionId` 严格隔离，窗口标题与目录仅作展示；重连后丢弃旧连接的迟到响应 |
| **断线与切后台恢复** | 手机断网或切后台期间远端任务继续执行；重连后按序号增量补发缓冲事件并校正当前审批状态，不自动重发用户已提交的输入 |
| **审批幂等与不猜键** | 同一审批请求在两端至多生效一次；提交未获确认时标记为待确认并先核对状态，绝不自动重发或退回模拟终端按键 |
| **与既有终端 / Herdr 共存** | 过渡期保留普通 SSH 终端及既有 Herdr 窗口入口，切换入口不启动重复任务、不抢占另一端已持有的会话锁 |
| **远端安全与隐私约束** | Unix Socket 严格限制 `0600` 属主权限，禁止监听 TCP 端口；守护进程与测试夹具严禁落盘聊天正文、凭据、私钥或签名材料 |
