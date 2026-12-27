<p align="center"><img src="website/assets/logo.svg" width="76" height="76" alt="TermKite 图标"></p>

<h1 align="center">TermKite · 纸鸢</h1>

<p align="center">在 Android 上连接开发机，继续 AI 编程会话、编辑远程文件、运行终端命令。</p>

<p align="center">
  <a href="https://github.com/zhengziyi0117/termkite/releases/latest/download/TermKite-arm64.apk"><strong>下载正式版 APK</strong></a> ·
  <a href="https://zhengziyi0117.github.io/termkite/">官网演示</a> ·
  <a href="#快速上手">快速上手</a> ·
  <a href="https://github.com/zhengziyi0117/termkite/releases">发布记录</a> ·
  <a href="https://github.com/zhengziyi0117/termkite/issues">反馈问题</a>
</p>

<p align="center">
  <a href="https://github.com/zhengziyi0117/termkite/releases/latest"><img alt="最新正式版" src="https://img.shields.io/github/v/release/zhengziyi0117/termkite?label=Release&amp;color=386546"></a>
  <img alt="Android 8.0+ ARM64" src="https://img.shields.io/badge/Android-8.0%2B%20%C2%B7%20ARM64-386546">
  <a href="https://github.com/zhengziyi0117/termkite/actions/workflows/android.yml"><img alt="Android CI" src="https://github.com/zhengziyi0117/termkite/actions/workflows/android.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="AGPL-3.0-or-later" src="https://img.shields.io/badge/license-AGPL--3.0--or--later-42576a"></a>
</p>

在 TermKite 启动的 Codex 任务刚刚完成。你可以在手机上展开它的改动，点进对应文件核对那一行，再切到终端跑测试。整个过程用的是同一台远程主机，项目和开发环境都留在原处。

[![工作区示意图。左侧在 Codex 对话里查看超时参数的改动，中间打开 config.ts，右侧运行测试。](website/assets/workspace.png)](https://zhengziyi0117.github.io/termkite/)

<p align="center"><sub>AI 对话、远程文件与终端的界面示意，使用虚构项目。可在官网切换查看。</sub></p>

## 快速上手

[v3.14.1 正式版](https://github.com/zhengziyi0117/termkite/releases/tag/v3.14.1) 使用 Rust 主机服务，改进了会话恢复、消息排队、设置分组和聊天文件预览。**升级前请先处理旧会话里的任务和审批**。新版使用独立的运行目录，旧服务的内存会话不会自动迁移。

先在 [GitHub Releases](https://github.com/zhengziyi0117/termkite/releases/latest) 下载 `TermKite-arm64.apk`，用 Android 8.0 及以上的 ARM64 设备安装。按使用场景准备远端环境。

| 想做什么 | 远端需要什么 |
| --- | --- |
| 登录服务器、查日志、跑命令 | 一台手机能访问的 SSH 主机，以及密码或 SSH 私钥 |
| 收发文件、在线改代码 | 同一账号可使用 SFTP，编辑时还要有目标目录的写入权限 |
| 在手机上继续 AI 对话 | 远端 Linux（x86_64 / ARM64）主机，适配的 Rust 主机服务，以及已安装并登录的 Codex、Claude Code、Antigravity 或 Grok Build（原 Cursor）CLI，也可接入 [ACP v1 stdio](docs/ACP.md) |

1. **添加主机。** 在「主机」点 ＋，填写 IP 或域名、端口（通常是 `22`）和用户名。选择密码或私钥，点「保存并连接」。如果已经在用 Tailscale，也可以填手机能访问的 MagicDNS 名称或地址。
2. **确认连接的是自己的机器。** 首次连接时，把应用显示的 SSH 主机指纹与可信控制台或管理员提供的指纹核对。以后遇到指纹变化提示时，先查清原因。
3. **打开工作区。** 检测到支持的 AI 环境 后会进入「AI」，普通 SSH 主机直接进入「终端」。输入 `pwd` 确认当前目录。工作区底部可以切换「AI」「文件」「终端」，返回主机列表后还能切换到其他在线主机。

## 在手机上完成一次改动

### 1. 新建或继续 AI 会话

进入「AI」，点「新建对话」，选择工具和项目目录，再点「启动」。TermKite 通过 SSH 在远端用户目录部署会话服务。Rust 服务使用按二进制摘要隔离的私有目录，不会删除、迁移或接管旧版本服务里的会话。手机断开后，只要远端进程仍在运行，重新连接同一账号即可回到会话。

列表显示当前版本服务管理的会话。电脑上单独打开的终端窗口不会出现在这里。要查文件或运行测试，点「打开项目终端」即可在同一目录新开一个 SSH 标签页。

- **选择工具。** Codex 通过 App Server 接入，Claude Code 使用 stream-json，Antigravity（`agy`）和 Grok Build（`cursor-agent` 或 `agent`）使用 ACP。可用模型、配额与历史会话取决于工具版本和账号。其他 CLI 可在「终端」中运行。
- **其他 ACP 工具。** 先在远端安装并登录，再到「AI → 新建对话 → 此主机的 ACP 客户端」选择。内置 43 个命令预设（如 Gemini CLI、OpenCode、Kimi、Kiro、Copilot、Pi ACP）；其他工具可在远端按 [ACP 配置和验证范围](docs/ACP.md) 添加。检测到命令不等于已通过协议验证，当前用模拟进程验证了通用链路，未逐一实测第三方工具。
- **补充上下文。** 从远端目录选文件，或从手机相册选图。手机图片会通过 SFTP 上传到远端，再把路径附到对话。
- **核对执行过程。** 展开工具调用查看命令、输出和错误。代码块可以复制或全屏阅读，Diff 用颜色区分增删行，长表格可以横向滚动。还支持 Mermaid 图表和数学公式。
- **处理确认请求。** 工具发来审批时，先核对具体命令和目录，再点「允许一次」或「拒绝」。不提供对应单次选项的 ACP 请求会取消。审批超过 10 分钟会拒绝或取消。工具直接执行的操作不会触发卡片，使用自动模式前请确认权限范围。

#### 在预览版试用多 Bot

1. 安装 [3.15.0-preview](https://github.com/zhengziyi0117/termkite/releases/tag/preview)，在 AI 页按提示部署对应服务。请先处理好旧版本的任务，两个版本的内存会话相互独立。
2. 在同一台主机打开两个 AI 会话，可以使用不同目录和工具。确保都已有原生会话 ID，必要时先各完成一次对话。
3. 在一条回复旁点「协作」，选空闲会话，核对目录和要引用的正文。选「检查」或「继续」，也可自己写任务。点「确认发送」后进入目标会话，在那里处理审批。
4. 选中目标的一条回复点「回传」，核对后再发。只有你选中的正文和任务会被转交。工具输出、思考、附件和草稿不会自动带过去。若提示结果未知，先到目标会话核对。

### 2. 打开文件，核对具体修改

点回复里的远端文件路径，有行号时可直接跳到对应位置。也可以去「文件」通过面包屑进入目录，在当前目录筛选、排序或刷新。

- **改代码。** 在编辑器里搜索、撤销和重做，切换自动换行，双指调整字号。Markdown 可以在源码和预览之间切换。
- **传文件。** 上传手机里的文件、下载远端文件、预览图片，也可以新建目录、重命名和删除。
- **遇到只读或保存失败。** 符号链接、非 UTF-8 内容和不支持安全替换的服务器都可能限制写入。先保留本地修改，再核对真实路径、目录权限和远端最新内容。

### 3. 在终端里验证

一个标签页运行测试，另一个跟踪日志。比如上图的 Node.js 示例项目，可以先执行 `git diff -- src/config.ts` 核对改动，再执行项目自己的测试命令 `npm test`。

- **少切键盘。** 在「终端工具 → 自定义快捷键栏」把常用组合键、符号或命令放到手边。单击 Ctrl、Alt、Shift 作用于下一次输入，双击或长按可以锁定。
- **读输出。** 长按拖选文本，打开识别到的 URL，或从选区和最近一次命令输出里提取文件路径。多行粘贴前可以先检查内容。
- **操作全屏程序。** 在支持鼠标事件的 tmux、Vim 等程序里，可开启触摸鼠标上报，点按定位、滑动滚动。
- **按习惯调整。** 内置 JetBrains Mono，也可以使用系统等宽字体或导入 `.ttf`、`.otf`。界面支持深浅主题和 Android 12+ 动态取色。

**平板与中英文。** 宽窗口使用侧边导航，展开后可并排查看主机；窄屏和分屏缩小时恢复底部导航。Android 13+ 可在「设置 → 外观 → 应用语言」选择简体中文、English 或跟随系统，Android 8–12 跟随系统。

## 连接、隐私与更新

**凭据与数据。** 可在密钥库生成 Ed25519 密钥对，把公钥添加到远端账号。保存的 SSH 凭据使用 Android Keystore 保护。对话草稿会保存在手机上，远端 AI 工具向模型服务发送的内容取决于它的配置。反馈问题时请遮盖主机地址、私钥、令牌与私有代码。

**后台连接。** 前台服务帮助维持 SSH 连接，通知可以带你回到对应会话。Android 16 实况通知和小米澎湃 OS 焦点通知的展示取决于设备和权限。切换网络或系统回收进程仍可能中断连接，长任务建议在远端的 tmux 等持久会话中运行。

**更新渠道。** 日常使用选[正式版](https://github.com/zhengziyi0117/termkite/releases/latest)。在「设置 → 应用更新」里可手动检查、跳过某个版本，或关闭默认开启的启动检查。默认检查正式版，开启预览版更新后检查滚动预览版。自动检查最短间隔 6 小时。先保存工作，再点「下载并安装」，按系统提示确认。没有此入口的旧版请手动升级。

[滚动预览版](https://github.com/zhengziyi0117/termkite/releases/tag/preview) 用于体验主分支的新改动，可在「设置 → 应用更新」选择。两个渠道共用包名和签名，不能并排安装。如果预览版版本号更高，建议等正式版追上后再切回，避免卸载导致本地数据丢失。

<details>
<summary>如何校验 APK 文件和发布者签名？</summary>

下载同一次发布的 APK 和 `TermKite-arm64.apk.sha256`，放在同一目录。校验文件摘要可检查文件是否与该次发布一致。

```sh
# Linux
sha256sum -c TermKite-arm64.apk.sha256
# macOS
shasum -a 256 -c TermKite-arm64.apk.sha256
```

用 Android SDK Build Tools 核对证书。下方是固定的发布证书指纹，和每次构建都会变化的 APK 文件摘要用途不同。

```sh
apksigner verify --print-certs TermKite-arm64.apk
```

- 包名 `io.github.zhengziyi0117.termkite`
- 证书 SHA-256 `1C:76:32:AD:DF:C9:ED:96:E6:0A:0E:5F:94:65:81:0C:19:38:5A:04:64:E4:3B:68:4C:B1:2D:4B:09:37:06:86`

</details>

## 常见问题

**能打开终端，为什么看不到 AI 会话？**

用同一个 SSH 账号检查远端 OS/CPU 是否受支持 和目标 CLI，例如 `command -v codex`，确认工具已登录，再到「AI」点「重测」。如果使用过旧版本，请在原来的环境中完成旧任务。新版不会接管旧进程，也不会修改已有的 CLI Hook 配置。

**SSH 登录成功，文件页却打不开？**

用同一个账号在电脑上试一次 `sftp -P 22 用户名@主机`，将端口和账号换成实际值。若同样失败，请检查服务端是否开启 SFTP 以及账号的目录访问权限。

**审批或消息发送后没有立即更新？**

先刷新当前会话，核对消息和任务状态。网络中断时重复提交可能让命令执行两次。

## 本地构建

Android 界面使用 Kotlin 和 Jetpack Compose Material 3，终端仿真使用 ConnectBot `termlib`（libvterm）。Rust 通过 JNI 提供 SSH、PTY、SFTP 和 AI 会话通信。远端服务为 Rust 二进制，不依赖 Python，首次进入 AI 工作区主动部署，详见[数据流与模块边界](docs/ARCHITECTURE.md)。

按 [Android CI](.github/workflows/android.yml) 准备 JDK 21、Android SDK 37.1、Build Tools 36.0.0、NDK 27.1.12297006 和 Rust stable。将 `ANDROID_HOME` 指向 SDK 根目录，在 Linux x86_64 或 macOS 的仓库根目录运行以下命令。

```bash
rustup target add aarch64-linux-android
cargo test --locked --manifest-path core/Cargo.toml
cargo test --locked --manifest-path remote-daemon/Cargo.toml
# Android 本地构建还须设置 TERMKITE_HOST_BUNDLE_DIR，见 remote-daemon/packaging/README.md

export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.1.12297006"
export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"
host=linux-x86_64
if [ "$(uname -s)" = Darwin ]; then host=darwin-x86_64; fi
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/aarch64-linux-android26-clang"
export CC_aarch64_linux_android="$CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER"
export AR_aarch64_linux_android="$bin/llvm-ar"
export CFLAGS_aarch64_linux_android=--target=aarch64-none-linux-android26

cargo build --locked --manifest-path core/Cargo.toml --target aarch64-linux-android --release
mkdir -p app/src/main/jniLibs/arm64-v8a
cp core/target/aarch64-linux-android/release/libtermkite_core.so app/src/main/jniLibs/arm64-v8a/
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

这条命令打出的是预览版（版本名带 `-preview`，`versionCode` 高于当前正式版）。正式包需要明确指定渠道：

```bash
./gradlew :app:assembleRelease -Ptermkite.channel=stable
```

产物位于 `app/build/outputs/apk/release/app-release.apk`。本地默认使用调试签名，不能直接覆盖官方包。只修改官网时，可运行 `python3 -m http.server 8000 --directory website --bind 127.0.0.1`，访问 [本地预览](http://127.0.0.1:8000/)。

## 参与项目

- [报告问题](https://github.com/zhengziyi0117/termkite/issues)时请附应用版本、Android 版本、复现步骤、实际结果和期望结果。涉及 AI 会话时，请同时提供远端 OS/CPU、TermKite 构建和 CLI 版本。
- 开发前先看 [开发约定](AGENTS.md)、[架构与数据流](docs/ARCHITECTURE.md)、[工具选型](docs/TOOLS.md)和[功能回归清单](docs/FEATURES.md)。后续计划见[路线图](ROADMAP.md)。
- 项目采用 [AGPL-3.0-or-later](LICENSE) 许可证。
