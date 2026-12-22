# TermKite 远端 Rust 服务（独立开发预览）

这是在远端主机运行的二进制，不是 Android JNI 核心。AI 服务不依赖远端 Python，不安装 Hook，不开 TCP 端口。仅当用户另行启用[远程端口转发](../docs/SSH_ROUTES.md)时，单独的前台辅助进程才会监听所选主机的回环地址；SSH 通道关闭时停止。**本开发树以 Rust 为唯一远端服务**，通过同提交构建的 SSH 主机包部署；已发布版本不因本地改动而变化。详见[构建、校验与首次安装](packaging/README.md)。独立的 wire version 1 刻意不冒充 v7，也不读取、转移或结束 v7 会话。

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

Android 集成使用包内已校验二进制和按哈希隔离的目录，不下载可执行文件。以下不带 --root 的命令仅用于独立验收，不会选中 app 的运行目录。没有公开监听地址。常驻服务使用私有目录 `~/.cache/termkite/rust-preview-1`、独立锁、0600 的 `rust-daemon.sock`，不碰 `~/.cache/termkite/v7`。手机自动安装另用 `~/.local/lib/termkite/rust-v1/<sha256>/termkite-daemon`，运行目录为 `~/.cache/termkite/r1/<sha256前24位>`。可用 `--root /absolute/private/dir` 指定单独的测试目录（调用每条 CLI 时保持一致）。SSH 断开不会立即关闭正在运行的会话；**服务进程退出或重启会丢失内存会话**。不要把重要任务迁到这个预览。

常驻服务内置以下生命周期控制（`--stdio` 模式不启用空闲退出）：

- `daemon/drain`：将实例标记为排空模式，拒绝 `daemon/create_session`。若当前无忙碌会话（`starting` / `working` / `controlling` / 待审批 / 待提问 / 排队消息 / 运行中后台活动）且无在途启动，立即返回 `shutting_down: true` 并退出；否则等全部任务静止且过缓冲期（无订阅者 2 秒、有订阅者 30 秒）后自动退出。`daemon/health` 额外返回 `busy_count`、`draining` 与 `subscriber_count`。
- `--retire-old --root <r1/当前SHA前24位>`：仅扫描同级受信任的 `r1/<24位十六进制>` 与对应的 `rust-v1/<64位十六进制>`（忽略自定义 `--root`、符号链接和旧 Python 目录）。对无忙碌任务的旧 Rust 实例直接关闭（兼容尚无 `daemon/drain` 的旧版），对忙碌实例发送 `daemon/drain`；确认 `flock` 已释放后再清理对应的旧运行目录与旧二进制目录。
- 空闲自动退出兜底：无订阅者且连续无非健康检查 RPC 与状态事件时，0 会话 30 分钟后自动退出；仅保留静止会话时 24 小时后自动退出。

`--stdio` 是独立的单连接开发入口：每行 JSON 一个 RPC，stdin EOF 或 shutdown 时关闭本进程管理的子进程。它和 Unix socket 走同一会话路由；**它不提供跨 SSH 连接持续会话，也不替代 socket 测试**。

## 这版能做什么

- 新建会话：`daemon/create_session` 接受 `harness`、绝对 `cwd`（也支持 `~`）、可选 `title`；权限和历史能力必须由对应协议明确支持；不支持的选项返回错误，而不是猜测。返回 `target_id`。不接收手机发来的命令、argv、环境或配置路径。
- **Codex** 固定使用原生 `codex app-server --stdio`：创建 thread/turn、读取回复、处理中断和可明确表示的单次命令/文件审批。不会在失败后改走 ACP。显式安装的第三方 `acp:codex-acp` 是单独的通用条目，不是 Codex 本体或后备路径。
- **Claude Code** 使用原生 stream-json、默认权限和 stdio permission prompt，支持默认权限下的单次审批、结构化提问、原生模型和用量；仅在 `claude agents --json --all --cwd` 可确认已停止的后台会话、项目目录和完整 UUID 时续接，不承诺列出所有本地历史或回放旧聊天；不安装外部 Hook。无法表达的提问或其他请求不会被当作同意。
- **AGY / Cursor / 通用 ACP v1 stdio**：initialize → session/new → prompt；消息和显式的思考增量分开，支持工具更新、取消及 request_permission。只使用准确匹配的单次选项，未知、重复、永久和过期选项不会变成放行。命令名称/固定参数参考 [ACP 配置](../docs/ACP.md)。发现仅表示找到可信可执行文件，**不表示已登录或这 43 个预设都做过真机验证**。
- `daemon/get_snapshot`、`daemon/send_prompt`、`daemon/cancel_turn`、`daemon/close_session` 都要求目标 ID。发送可附 `client_msg_id` 供当前会话短窗口去重；不明确是否成功时先读快照，不自动重发。手机必须传 `target_id` **及** 一次性 `request_id` 给 `daemon/respond_permission`，普通审批只接受 `allow` 或 `deny`；结构化提问单独验证答案，不能用同意替代回答。主机归属由选定的 SSH 连接确定。绝不按“最新会话”批准。
- 订阅：`--subscribe --since N [--instance BOOT_ID] [--target TARGET]` 返回 attached 和之后的有序事件。保存 health/attached 的 `instance_id`；遇到 `reset_required` 请用 attached 的清单和目标快照重建，从 `latest_seq` 继续，不要执行缓存中的旧操作。过滤会话不会泄露其他会话的 attached 清单。事件在内存有界保留（最多 2048 个或 8 MiB），落后过多的连接会断开。
- 超长流式正文和思考按 UTF-8 边界连续分段，不会停在 16 KiB。快照至多保留最近 512 条记录，并限制单帧的大小；截断计数/标记为 `omitted_messages`、`text_truncated`、`thinking_truncated`、`tools_truncated`，不要当作完整历史。当前不持久化聊天，不记录提示词、输出、凭据或工具输入到主机日志。

## 能力与验证边界

ACP、Codex 和 Claude 的模型/配置、历史与提问能力不相同。历史选择必须验证项目目录；没有精确匹配的续接路径就拒绝。应用只应展示协议协商出的操作，不推断模型档位，不读取 CLI 私有令牌以实现配额或诊断。完整的旧版本功能及所有第三方发行版的 CLI 尚未逐项做过真机对照。

Linux x86_64/ARM64、macOS Intel/Apple Silicon 是当前打包目标，Windows 的命名管道、ACL 和进程生命周期未实现。真实 SSH 与 Android ARM64 真机 × 四种实际 CLI 仍须记录启动、长对话、审批、断线、恢复和关闭结果。模拟回归或交叉编译不能代替此门禁。不同服务进程互不合并；没有让 Agent 隐式互读会话或共享审批。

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

第一套跑实际二进制的 stdio 入口和本地假 CLI；第二套从私有 Unix socket 入口测试，包括断线后重放，要求系统允许 AF_UNIX。没有 socket 权限时第二套应失败，不能按通过计。单独的 [Linux/macOS 测试流程](../.github/workflows/remote-daemon.yml) 本身不发布 APK。仓库现有 Android 工作流可能在合并代码到 main 时另行刷新滚动 Preview；请在独立分支验证，不要把这个 host 预览当作已经发布的手机功能。库依赖限于 JSON、有 OS 熵的会话身份、Unix 系统调用和安全信号通知；未增加 Android 构建依赖。
