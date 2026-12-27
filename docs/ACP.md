# 在纸鸢接入 ACP 客户端

## 首次连接

1. 在受支持的 Linux（x86_64 / ARM64）主机上安装并登录你信任的工具；v3.14.1 的 Rust 服务不需要远端 Python。使用 SSH 登录的同一账号，确认工具支持 [ACP v1 stdio](https://agentclientprotocol.com/protocol/v1/transports)。需要专门的适配器时，仅安装底层 CLI 不够，例如 Pi 还需要可执行的 `pi-acp`。
2. 首次进入「AI」点「部署或重新检测」（普通重连只检查已有安装）。点「新建对话 → 此主机的 ACP 客户端」，选工具和项目目录，再点「启动」。检测只查文件和可执行路径，不调用第三方程序、不下载注册表，也不代装或登录。未发现可用命令时不显示下拉菜单。
3. 在对话中点模型或权限入口，查看工具给出的选择项。纸鸢按「主机 + ACP 客户端」记住上次确认的模型、普通权限模式和会话选项，在新建对话、`/new` 重置与重载时自动继承（新建弹窗可一键「恢复默认」）。通用 `acp:*` 客户端不会注入任何绕过权限的启动参数；只有内置的 Agy（`--dangerously-skip-permissions`）与 Grok Build（`--force`）可在新建对话或当前会话确认后开启危险模式，且危险模式绝不跨会话继承。客户端自行执行的操作不会请求纸鸢审批，请先核对远端配置。

## 接入范围

| 入口 | 适用场景 | 验证范围 |
| --- | --- | --- |
| 原有独立入口 | Codex App Server、Claude Code stream-json、Agy ACP、Grok Build ACP | 保留各自协议，失败时不自动切换 |
| 已安装命令预设 | 43 个 [PATH 命令映射](../remote-daemon/src/catalog.rs)，如 `gemini --acp`、`copilot --acp`、`kiro-cli acp`、`kimi acp`、`opencode acp`、`qwen --acp`、`pi-acp` | 仅确认存在同名可执行文件；需要本机版本实际完成 v1 握手，不是 43 个实测兼容承诺 |
| 自定义命令 | 预设外的 v1 stdio 工具、不同安装路径或启动参数 | [模拟进程](../remote-daemon/qa/fixture_acp_standard.py)验证探测、启动、流式事件、配置切换、审批、取消与同项目续接；未登录外部账号 |

v3.14.1 将独立入口 [Cursor 更名为 Grok Build](https://grok.com/news/cursor-is-now-grok-build)。已有会话和配置保留 ID `cursor`，继续使用 `cursor-agent acp` 或 `agent acp`。通用预设 `acp:grok-build` 使用 `grok agent stdio`，保持独立配置，不继承 `--force`。

预设参考 2026-12-17 的 [ACP 官方注册表](https://github.com/agentclientprotocol/registry) 和 [v1 目录](https://cdn.agentclientprotocol.com/registry/v1/latest/registry.json)（当时 46 条，内容 SHA-256：`ab29024daf7a0ddef983d86f62b30ae8a0dbc40b48370beaf4ed7ebc8d1b080d`）。Kimi 的两个包都使用 `kimi`，OpenCode 的两个条目都使用 `opencode`，因此不按文件名猜测安装的是哪一版。不会因检测到同名程序就认定支持 ACP v2。部分发行包带平台后缀，预设使用短名称（例如 `duo`、`pool`、`sigit`）；名称不同请使用下方配置。不会照搬额外实验特性、授予 shell 访问或指定模型的参数。

## 其他可信客户端

在**远端用户目录** `~/.config/termkite/acp.json` 手动创建 UTF-8 JSON 文件。下例仅为示意，请替换为已安装的程序；不是项目工作区配置。

```json
{
  "my-agent": ["/opt/example/bin/my-agent", "acp", "--stdio"],
  "work-assistant": ["example-assistant", "--acp"]
}
```

- 键为 1–48 位小写英文字母、数字或 `.`、`_`、`-`，首位是字母或数字；不可重复、覆盖预设或使用原有独立入口 ID。界面与协议用 `acp:<键>` 标识，配置文件里不写 `acp:`。
- 值是逐项传给进程的字符串数组，不是 Shell 命令。第一个元素是绝对路径或 PATH 中的程序名。不展开变量、通配符或 `~`，不使用项目相对路径查找程序。不要使用 Shell、包管理器、安装命令、绕过权限的参数，或在配置里放密钥。需要特殊环境时请在远端账号中妥善配置。
- 文件最多 32 KiB、32 条；每个命令含程序名最多 32 项，每项最多 1024 个可打印字符。文件和 `.config`、`termkite` 两级目录须归登录用户所有，不能是符号链接，不能允许组或其他用户写入。建议文件权限 `0600`。不符合规则时忽略整个自定义列表，内置预设仍可用。
- 修改后重新检测。启动前服务再次从主机读取配置。仅使用可信的账号配置、程序和目录：程序以远端用户身份运行，命令检查**不是沙箱**。

## 协议边界与排查

- 支持文本对话、增量回复与思考、工具状态、用量、`select` 类型的模型及会话选项（含分组）、取消，以及 [单次审批](https://agentclientprotocol.com/protocol/v1/prompt-turn)。没有匹配的单次选项时取消，不代选「永久允许」。等待审批超过 10 分钟会拒绝或取消。
- 仅在 [session/list](https://agentclientprotocol.com/protocol/v1/session-list) 能确认历史会话属于当前目录、且工具支持 `session/load` 或 `session/resume` 时续接。最多查询 4 页并显示 50 条，优先 `load` 回放；只有 `resume` 时不保证回放。工具不支持或找不到对应记录时请关闭「继续上次会话」再新建。
- [初始化](https://agentclientprotocol.com/protocol/v1/initialization)不声明文件系统、终端、交互式认证、布尔配置等可选客户端能力。需要这些能力、仅提供 HTTP、或只支持 v2 的实现不在本次兼容范围内。需要认证时请在远端终端先完成登录，再重新启动客户端。普通 SSH、文件与终端不依赖 ACP。
- v3.14.1 将程序部署到 `~/.local/lib/termkite/managed/rust-v1/<sha256>/termkite-daemon`，与 Preview #82 的目录隔离。首次升级需在 AI 页刷新部署。旧服务的内存会话和待审批请求不会迁移。

按 [Rust 服务回归](../remote-daemon/README.md#回归测试不使用真实账号) 运行真实二进制与假 CLI 的测试 可直接验证本地模拟协议，不需要外部账号、第三方 CLI 或真实 SSH 主机。
