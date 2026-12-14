# TermKite · 纸鸢 (v3 Native)

> 纯原生轻量级 Android SSH & Herdr 移动终端 —— **Kotlin Jetpack Compose Material 3 + Rust (`russh` + `vt100`)**。

[![Android CI](https://github.com/zhengziyi0117/termkite/actions/workflows/android.yml/badge.svg)](https://github.com/zhengziyi0117/termkite/actions/workflows/android.yml)
[![Latest Release](https://img.shields.io/github/v/release/zhengziyi0117/termkite?label=Release&color=2257d6)](https://github.com/zhengziyi0117/termkite/releases/latest)
[![Preview APK](https://img.shields.io/badge/Download-Preview%20APK-3b5bdb)](https://github.com/zhengziyi0117/termkite/releases/tag/preview)
[![Website](https://img.shields.io/badge/Website-termkite-0e8a61)](https://zhengziyi0117.github.io/termkite/)

## 为什么彻底重写为 v3 原生架构？

从 `v3.0.0` 开始，TermKite 使用 **Jetpack Compose Material 3 + Rust** 重写 Android 客户端。终端通过原生 Canvas 绘制，Mermaid 图表使用内置脚本和 WebView 渲染。历史 RN 代码保留在 [`legacy-rn`](https://github.com/zhengziyi0117/termkite/tree/legacy-rn) 分支。

| 指标 | 旧版 RN 架构 | TermKite v3 原生重写 |
| --- | --- | --- |
| 安装包体积 (arm64-v8a) | 128 MB（瘦身后 54 MB） | **~5–10 MB** |
| CI 全量编译耗时 | ~15–20 分钟 | **~2–4 分钟** |
| 终端渲染引擎 | WebView + xterm.js | **原生硬件加速 `Canvas` + Rust `vt100`（目标 60 fps）** |
| UI 字体与设计 | 割裂杂糅 + 16 MB 楷体 | **纯 Material 3 + 动态取色 + 系统默认字体** |
| 终端字体 | 固定写死 | **JetBrains Mono / 系统等宽 / 导入本地 `.ttf` / `.otf`** |

## 核心特性

- **原生 Material 3 & Material You**：支持深色、浅色与 Android 12+ 壁纸动态取色，界面采用系统默认字体。v3.12.1 起，普通桌面图标的箭头跟随 Android 12+ 系统配色，光标保持白色。启用主题图标后，桌面会统一为箭头和光标着色。
- **Rust 原生 SSH2 + VT100 引擎**：基于 `russh`（纯 Rust + `ring`）与 `vt100`，通过直接 JNI 零胶水层通信，支持密码与 Ed25519 / PEM 私钥认证、Android Keystore AES-256-GCM 加密存储、内置一键生成 Ed25519 密钥对。
- **原生 Canvas 终端**：支持 TrueColor / 256 色 / ANSI 样式、CJK 宽字符对齐、2000 行滚动历史、双指捏合缩放字号、Android 输入法完整支持与快捷功能键栏（`ESC` / `TAB` / `CTRL` / `ALT` / 方向键 / `Ctrl+C` / 剪贴板粘贴）。
- **终端字体完全可定制**：内置 `JetBrains Mono`，可随时切换系统等宽或导入手机本地任意 `.ttf` / `.otf` 字体，并实时预览字号、行高倍率与光标样式（竖线 / 方块 / 下划线）。
- **可靠的 Herdr 自动探测**：自动同时检测远端 **Herdr Core (`hc`)** 与 **Herdr 服务端 (`herdr`)**，覆盖 `~/.local/bin`、`~/.cargo/bin`、`~/.herdr/bin`、`~/bin`、`/opt/homebrew/bin`、`/usr/local/bin`、`~/.nix-profile/bin`、`/snap/bin` 等非交互 SSH 常见路径，一键直连活跃会话或在终端安装。
- **后台保活与灵动岛 / 实况通知**：内置 Foreground Service 保持长连接活跃，已接入 Android 16 Live Updates（`requestPromotedOngoing`）与小米澎湃 OS 焦点通知元数据，支持查看 Agent 状态与一键断开。

## 下载安装

- **最新正式版（`v*` 标签构建）**：[GitHub Releases · Latest](https://github.com/zhengziyi0117/termkite/releases/latest)
- **最新滚动预览版（`main` 自动构建）**：[GitHub Releases · Preview](https://github.com/zhengziyi0117/termkite/releases/tag/preview)
- **官网介绍页**：[https://zhengziyi0117.github.io/termkite/](https://zhengziyi0117.github.io/termkite/)
- **包名**：`io.github.zhengziyi0117.termkite`
- **签名证书 SHA-256**：`1C:76:32:AD:DF:C9:ED:96:E6:0A:0E:5F:94:65:81:0C:19:38:5A:04:64:E4:3B:68:4C:B1:2D:4B:09:37:06:86`

## 项目结构

开发前阅读 [AGENTS.md](AGENTS.md)。按任务查阅[架构与数据流](docs/ARCHITECTURE.md)、[工具选型](docs/TOOLS.md)和[功能回归清单](docs/FEATURES.md)。

```text
termkite/
├── core/                  # 极简 Rust 核心（russh + vt100 + Herdr 探测 + Ed25519 + JNI）
├── app/                   # 纯原生 Android 应用（Kotlin + Jetpack Compose Material 3）
│   └── src/main/
│       ├── assets/fonts/  # 仅内置轻量 JetBrainsMono-Regular.ttf (267 KB)
│       └── java/.../termkite/
│           ├── nativecore/# RustBridge JNI 绑定与 DTO
│           ├── data/      # EncryptedSharedPreferences 密钥库与 SessionManager
│           ├── service/   # SshForegroundService（保活 + 实况通知 / 灵动岛）
│           └── ui/        # Material 3 主题、原生 Canvas 终端、主机/终端/Herdr/设置页面
├── website/               # GitHub Pages 静态官网
└── .github/workflows/     # Android 自动构建发布 & Pages 部署
```

## 本地构建

需要安装 **JDK 17**、**Android SDK (API 35) & NDK r27** 以及 **Rust (`aarch64-linux-android` target)**：

```bash
# 1. 运行 Rust 单元测试
cargo test --manifest-path core/Cargo.toml

# 2. 交叉编译 arm64-v8a 原生库（配置 NDK clang linker 后）
cargo build --manifest-path core/Cargo.toml --target aarch64-linux-android --release
mkdir -p app/src/main/jniLibs/arm64-v8a
cp core/target/aarch64-linux-android/release/libtermkite_core.so app/src/main/jniLibs/arm64-v8a/

# 3. 编译 Android Release APK
./gradlew :app:assembleRelease
```

## 开源协议

基于 [AGPL-3.0-or-later](./LICENSE) 协议开源。
