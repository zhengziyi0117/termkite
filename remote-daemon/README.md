# TermKite 远端 Rust 服务（v3.14.1 起）

这是在远端主机运行的二进制，不是 Android JNI 核心。AI 服务不依赖远端 Python，不安装 Hook，不开 TCP 端口。仅当用户另行启用[远程端口转发](../docs/SSH_ROUTES.md)时，单独的前台辅助进程才会监听所选主机的回环地址；SSH 通道关闭时停止。**自 v3.14.1 起，AI 会话统一使用 Rust 服务**，通过同提交构建的 SSH 主机包部署；已发布版本不因本地改动而变化。详见[构建、校验与首次安装](packaging/README.md)。独立的 wire version 1 刻意不冒充 v7，也不读取、转移或结束 v7 会话。

## 本地试用

请在自己的 Unix 开发主机执行。需要 Rust/Cargo 和要用的原生 CLI；不需要使用真实账号即可跑下面的夹具测试。正文中的请求不会安装或启动任何 AI CLI。

```sh
cd remote-daemon
cargo build --release --locked
TK="$PWD/target/release/termkite-daemon"
"$TK" --serve --daemonize
"$TK" --health
printf '%s\n' '{"jsonrpc":"2.0","id":1,"method":"daemon/discover_providers","params":{}}' | "$TK" --rpc
printf '%s\n' '{"jsonrpc":"2.0","id":2,"method":"daemon/shutdown","params":{}}' | "$TK" --rpc
```

Android 使用签名 APK 内已校验的二进制。上面不带 `--root` 的独立命令使用 `~/.cache/termkite/rust-preview-1`，与手机部署的运行目录隔离。测试可用 `--root /absolute/private/dir` 指定单独的私有目录。各入口使用私有锁和 0600 的 `rust-daemon.sock`，不改动旧 Python v7 目录。

v3.14.1 的手机部署使用 `~/.local/lib/termkite/managed/rust-v1/<sha256>/termkite-daemon` 和 `~/.cache/termkite/managed/r1/<sha256前24位>`。从 Preview #82 首次升级时需在 AI 工作区刷新部署。新旧目录互相隔离，旧服务的内存会话不会迁移到新服务。

每个打开的 AI 会话保留自己的 CLI 子进程。下一轮向原进程发送消息，返回列表或 SSH 断开不会立即关闭它。手动结束会话会关闭对应后端。**服务退出或重启会丢失内存会话**，能否从历史重新续接取决于工具和项目目录。

常驻服务内置以下生命周期控制（`--stdio` 模式不启用空闲退出）：

- 显式调用 `daemon/drain` 会拒绝新会话，无任务时立即退出。有启动、运行、控制、审批、提问、排队或后台任务时，等全部静止后退出，无订阅者等待 2 秒，有订阅者等待 30 秒。`daemon/health` 提供 `busy_count`、`draining` 与 `subscriber_count`。
- `--retire-old` 只清理同一部署目录中已退出的其他版本。必须能独占已有的运行锁，且套接字未在使用。未启动的安装包、临时安装文件、未知文件和正在运行的服务会保留。自动清理不调用 `daemon/drain` 或 `daemon/shutdown`。
- 空闲自动退出兜底：无订阅者且连续无非健康检查 RPC 与状态事件时，0 会话 30 分钟后自动退出；仅保留静止会话时 24 小时后自动退出。

`--stdio` 是独立的单连接开发入口：每行 JSON 一个 RPC，stdin EOF 或 shutdown 时关闭本进程管理的子进程。它和 Unix socket 走同一会话路由；**它不提供跨 SSH 连接持续会话，也不替代 socket 测试**。

## 这版能做什么

- 新建会话：`daemon/create_session` 接受 `harness`、绝对 `cwd`（也支持 `~`）、可选 `title`；权限和历史能力必须由对应协议明确支持；不支持的选项返回错误，而不是猜测。返回 `target_id`。不接收手机发来的命令、argv、环境或配置路径。
- **Codex** 固定使用原生 `codex app-server --stdio`：创建 thread/turn、读取回复、处理中断和可明确表示的单次命令/文件审批。不会在失败后改走 ACP。显式安装的第三方 `acp:codex-acp` 是单独的通用条目，不是 Codex 本体或后备路径。
- **Claude Code** 使用原生 stream-json、默认权限和 stdio permission prompt，支持默认权限下的单次审批、结构化提问、原生模型和用量；仅在 `claude agents --json --all --cwd` 可确认已停止的后台会话、项目目录和完整 UUID 时续接，不承诺列出所有本地历史或回放旧聊天；不安装外部 Hook。无法表达的提问或其他请求不会被当作同意。
- **AGY / Grok Build（原 Cursor） / 通用 ACP v1 stdio**：initialize → session/new → prompt；消息和显式的思考增量分开，支持工具更新、取消及 request_permission。只使用准确匹配的单次选项，未知、重复、永久和过期选项不会变成放行。命令名称/固定参数参考 [ACP 配置](../docs/ACP.md)。发现仅表示找到可信可执行文件，**不表示已登录或这 43 个预设都做过真机验证**。
- `daemon/get_snapshot`、`daemon/send_prompt`、`daemon/cancel_turn`、`daemon/close_session` 都要求目标 ID。发送可附 `client_msg_id` 供当前会话短窗口去重；不明确是否成功时先读快照，不自动重发。手机必须传 `target_id` **及** 一次性 `request_id` 给 `daemon/respond_permission`，普通审批只接受 `allow` 或 `deny`；结构化提问单独验证答案，不能用同意替代回答。主机归属由选定的 SSH 连接确定。绝不按“最新会话”批准。
- 订阅：`--subscribe --since N [--instance BOOT_ID] [--target TARGET]` 返回 attached 和之后的有序事件。保存 health/attached 的 `instance_id`；遇到 `reset_required` 请用 attached 的清单和目标快照重建，从 `latest_seq` 继续，不要执行缓存中的旧操作。过滤会话不会泄露其他会话的 attached 清单。事件在内存有界保留（最多 2048 个或 8 MiB），落后过多的连接会断开。
- 超长流式正文和思考按 UTF-8 边界连续分段，不会停在 16 KiB。快照至多保留最近 512 条记录，并限制单帧的大小；截断计数/标记为 `omitted_messages`、`text_truncated`、`thinking_truncated`、`tools_truncated`，不要当作完整历史。当前不持久化聊天，不记录提示词、输出、凭据或工具输入到主机日志。

## 能力与验证边界

ACP、Codex 和 Claude 的模型/配置、历史与提问能力不相同。历史选择必须验证项目目录；没有精确匹配的续接路径就拒绝。应用只应展示协议协商出的操作，不推断模型档位，不读取 CLI 私有令牌以实现配额或诊断。完整的旧版本功能及所有第三方发行版的 CLI 尚未逐项做过真机对照。

Linux x86_64/ARM64 是当前打包目标，不打包 macOS，Windows 的命名管道、ACL 和进程生命周期未实现。真实 SSH 与 Android ARM64 真机 × 四种实际 CLI 仍须记录启动、长对话、审批、断线、恢复和关闭结果。模拟回归或交叉编译不能代替此门禁。不同服务进程互不合并；没有让 Agent 隐式互读会话或共享审批。

## 回归测试（不使用真实账号）

```sh
cd remote-daemon
cargo fmt --check
cargo test --locked
cargo build --locked
export TERMKITE_QA_BIN="$PWD/target/debug/termkite-daemon"
(cd qa && TMPDIR=/tmp python3 -m unittest -v test_native.RustPipes)
(cd qa && TMPDIR=/tmp python3 -m unittest -v test_native.RustQA)
```

第一套跑实际二进制的 stdio 入口和本地假 CLI；第二套从私有 Unix socket 入口测试，包括断线后重放，要求系统允许 AF_UNIX。没有 socket 权限时第二套应失败，不能按通过计。单独的 [Linux 构建测试流程](../.github/workflows/remote-daemon.yml) 本身不发布 APK。仓库现有 Android 工作流可能在合并代码到 main 时另行刷新滚动 Preview；具体发布状态以对应版本的 APK 为准。库依赖限于 JSON、有 OS 熵的会话身份、Unix 系统调用和安全信号通知；未增加 Android 构建依赖。
