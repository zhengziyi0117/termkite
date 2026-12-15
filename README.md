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

离开电脑时，Codex 刚好改完了代码。你可以在手机上展开它的改动，点进对应文件核对那一行，再切到终端跑测试。整个过程用的是同一台远程主机，项目和开发环境都留在原处。

[![工作区示意图。左侧在 Codex 对话里查看超时参数的改动，中间打开 config.ts，右侧运行测试。](website/assets/workspace.png)](https://zhengziyi0117.github.io/termkite/)

<p align="center"><sub>AI 对话、远程文件与终端的界面示意，使用虚构项目。可在官网切换查看。</sub></p>

## 快速上手

先在 [GitHub Releases](https://github.com/zhengziyi0117/termkite/releases/latest) 下载 `TermKite-arm64.apk`，用 Android 8.0 及以上的 ARM64 设备安装。按使用场景准备远端环境。

| 想做什么 | 远端需要什么 |
| --- | --- |
| 登录服务器、查日志、跑命令 | 一台手机能访问的 SSH 主机，以及密码或 SSH 私钥 |
| 收发文件、在线改代码 | 同一账号可使用 SFTP，编辑时还要有目标目录的写入权限 |
| 在手机上继续 AI 对话 | 远端已安装 [Herdr](https://herdr.dev/) 和要使用的 AI 命令行工具，并完成工具登录 |

1. **添加主机。** 在「主机」点 ＋，填写 IP 或域名、端口（通常是 `22`）和用户名。选择密码或私钥，点「保存并连接」。如果已经在用 Tailscale，也可以填手机能访问的 MagicDNS 名称或地址。
2. **确认连接的是自己的机器。** 首次连接时，把应用显示的 SSH 主机指纹与可信控制台或管理员提供的指纹核对。以后遇到指纹变化提示时，先查清原因。
3. **打开工作区。** 检测到 Herdr 后会进入「AI」，普通 SSH 主机直接进入「终端」。输入 `pwd` 确认当前目录。工作区底部可以切换「AI」「文件」「终端」，返回主机列表后还能切换到其他在线主机。

## 在手机上完成一次改动

### 1. 从已有的 AI 会话接着做

进入「AI」，打开一个正在运行的会话。需要从头开始时，点「新建对话」，选择工具和远端项目目录，再点「启动」。如果漏选目录，新会话可能从主目录开始，先确认工具看到的是正确的项目。

- **选择工具。** 支持 Codex、Claude Code、Antigravity（`agy`）和 Cursor（`cursor-agent`）。其他 CLI 可以填写自定义启动命令。可用模型、推理强度、配额与续接选项取决于远端工具版本和账号。
- **补充上下文。** 从远端目录选文件，或从手机相册选图。手机图片会通过 SFTP 上传到远端，再把路径附到对话。
- **核对执行过程。** 展开工具调用查看命令、输出和错误。代码块可以复制或全屏阅读，Diff 用颜色区分增删行，长表格可以横向滚动。还支持 Mermaid 图表和数学公式。
- **处理确认请求。** 遇到可识别的选择或审批菜单，可以在对话中操作。先查看目标与命令，信息不完整时回到对应终端核对。

> **主分支功能**　可选的 Hook 审批桥接支持 Claude Code、Codex 和 Antigravity，需要远端 Python 3，并会修改对应工具的 Hook 配置。仅在信任的主机上按需启用。此功能未包含在 v3.13.1 正式版中。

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

## 连接、隐私与更新

**凭据与数据。** 可在密钥库生成 Ed25519 密钥对，把公钥添加到远端账号。保存的 SSH 凭据使用 Android Keystore 保护。对话草稿会保存在手机上，远端 AI 工具向模型服务发送的内容取决于它的配置。反馈问题时请遮盖主机地址、私钥、令牌与私有代码。

**后台连接。** 前台服务帮助维持 SSH 连接，通知可以带你回到对应会话。Android 16 实况通知和小米澎湃 OS 焦点通知的展示取决于设备和权限。切换网络或系统回收进程仍可能中断连接，长任务建议在远端的 tmux 等持久会话中运行。

**更新渠道。** 日常使用选[正式版](https://github.com/zhengziyi0117/termkite/releases/latest)。在「设置 → 应用更新」里可手动检查、跳过某个版本，或关闭默认开启的启动检查。自动检查只看正式版，最短间隔 6 小时。先保存工作，再点「下载并安装」，按系统提示确认。没有此入口的旧版请手动升级。

[滚动预览版](https://github.com/zhengziyi0117/termkite/releases/tag/preview) 用于体验主分支的新改动，需手动下载。两个渠道共用包名和签名，不能并排安装。如果预览版版本号更高，建议等正式版追上后再切回，避免卸载导致本地数据丢失。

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

确认 Herdr 安装在远端，并且当前 SSH 用户能找到 `hc` 或 `herdr`，也能运行对应 CLI。回到「AI」点「重测」或刷新会话列表。未安装时可从「安装 Herdr」查看安装方式。

**SSH 登录成功，文件页却打不开？**

用同一个账号在电脑上试一次 `sftp -P 22 用户名@主机`，将端口和账号换成实际值。若同样失败，请检查服务端是否开启 SFTP 以及账号的目录访问权限。

**审批或消息发送后没有立即更新？**

先在对应会话或终端确认请求是否已执行。遇到网络中断时，反复点击可能重复提交同一条命令。

## 本地构建

Android 界面采用 Kotlin 和 Jetpack Compose Material 3，终端仿真使用 ConnectBot `termlib`（libvterm）。Rust 通过 JNI 提供 SSH、PTY 数据流、SFTP 和 Herdr 协议支持。

按 [Android CI](.github/workflows/android.yml) 准备 JDK 21、Android SDK 37.1、Build Tools 36.0.0、NDK 27.1.12297006 和 Rust stable。将 `ANDROID_HOME` 指向 SDK 根目录，在 Linux x86_64 或 macOS 的仓库根目录运行以下命令。

```bash
rustup target add aarch64-linux-android
cargo test --locked --manifest-path core/Cargo.toml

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

产物位于 `app/build/outputs/apk/release/app-release.apk`。本地默认使用调试签名，不能直接覆盖官方包。只修改官网时，可运行 `python3 -m http.server 8000 --directory website --bind 127.0.0.1`，访问 [本地预览](http://127.0.0.1:8000/)。

## 参与项目

- [报告问题](https://github.com/zhengziyi0117/termkite/issues)时请附应用版本、Android 版本、复现步骤、实际结果和期望结果。涉及 AI 会话时，请同时提供 Herdr 与 CLI 版本。
- 开发前先看 [开发约定](AGENTS.md)、[架构与数据流](docs/ARCHITECTURE.md)、[工具选型](docs/TOOLS.md)和[功能回归清单](docs/FEATURES.md)。后续计划见[路线图](ROADMAP.md)。
- 项目采用 [AGPL-3.0-or-later](LICENSE) 许可证。
