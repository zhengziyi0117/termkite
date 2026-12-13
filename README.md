<div align="center">
  <img src="website/assets/logo.svg" alt="TermKite Logo" width="88" height="88" />
  <h1>TermKite · 纸鸢</h1>
  <p><strong>面向手机的原生 SSH 终端 · Rust 核心 · Tailscale 直连 · Material 动态配色</strong></p>

  <p>
    <a href="https://zhengziyi0117.github.io/termkite/">
      <img src="https://img.shields.io/badge/Website-TermKite-5746C4?style=flat-square" alt="Website" />
    </a>
    <a href="https://github.com/zhengziyi0117/termkite/releases">
      <img src="https://img.shields.io/github/v/release/zhengziyi0117/termkite?include_prereleases&style=flat-square&color=148361&label=Release" alt="Release" />
    </a>
    <a href="https://github.com/zhengziyi0117/termkite/actions/workflows/android.yml">
      <img src="https://img.shields.io/github/actions/workflow/status/zhengziyi0117/termkite/android.yml?branch=main&style=flat-square&label=Android%20ARM64" alt="Android Build" />
    </a>
    <a href="LICENSE">
      <img src="https://img.shields.io/badge/License-AGPL--3.0--or--later-blue?style=flat-square" alt="License" />
    </a>
  </p>

  <p>
    <a href="https://zhengziyi0117.github.io/termkite/">官网</a> ·
    <a href="https://github.com/zhengziyi0117/termkite/releases/download/preview/TermKite-arm64.apk">直接下载预览版 APK</a> ·
    <a href="https://github.com/zhengziyi0117/termkite/releases">全部 Releases</a> ·
    <a href="ROADMAP.md">路线图</a> ·
    <a href="README.build.md">本地构建说明</a>
  </p>
</div>

---

## 简介

**TermKite（纸鸢）** 是一款面向 Android 手机打造的开源 SSH 终端，基于 [Whip](https://github.com/kosumic/whip) 开发，在保留高性能 Rust 原生核心的同时，进一步精简了主机导航与终端操控体验，采用系统字体与 Android 动态色彩，并针对移动端的冷启动速度、包体积与 CI 编译效率进行了深度优化。

## 核心特性

- **原生 Rust 核心 + R8 优化**：SSH 传输、终端解析与会话管理运行在 ARM64 原生 Rust 库（`opt-level=2` + `thin-LTO` + `--gc-sections`），配合 Android R8 代码/资源裁剪与非阻塞启动字体加载，兼顾启动速度与运行流畅度。
- **Tailscale & MagicDNS 直连**：直接复用系统已连接的 Tailscale 网络，通过 MagicDNS 名称或私网 IP 接入内网主机，无需公网暴露端口。
- **主机列表一键恢复**：首页直观展示当前连接、延迟与主机清单，一键回到活跃终端，也支持从 Herdr 进入多会话工作区。
- **Material 动态色彩与系统字体**：Android 12+ 自动贴合系统动态主题色，UI 使用清晰锐利的系统字体，终端与代码保持 `JetBrains Mono` 等宽排版。
- **独立包名与离线运行**：内置离线 JS 运行时（无需 Metro），包名 `io.github.zhengziyi0117.termkite` 可与上游 Whip 同机共存。

## 下载与安装（Android ARM64）

### 方式一：通过官网或 GitHub Releases 直接下载（推荐）

- **官网下载页**：https://zhengziyi0117.github.io/termkite/
- **最新预览版直链**：[TermKite-arm64.apk](https://github.com/zhengziyi0117/termkite/releases/download/preview/TermKite-arm64.apk)（[SHA-256 校验文件](https://github.com/zhengziyi0117/termkite/releases/download/preview/TermKite-arm64.apk.sha256)）
- **全部版本**：[GitHub Releases](https://github.com/zhengziyi0117/termkite/releases)

### 方式二：校验安装包与签名

下载 `TermKite-arm64.apk` 和 `TermKite-arm64.apk.sha256` 后可验证文件完整性：

```bash
sha256sum -c TermKite-arm64.apk.sha256
```

- **Android 包名**：`io.github.zhengziyi0117.termkite`
- **签名证书 SHA-256 指纹**：
  ```text
  1C:76:32:AD:DF:C9:ED:96:E6:0A:0E:5F:94:65:81:0C:19:38:5A:04:64:E4:3B:68:4C:B1:2D:4B:09:37:06:86
  ```
- 后续覆盖安装需沿用同一签名证书（由仓库密钥 `TERMKITE_PREVIEW_KEYSTORE` 与 `TERMKITE_PREVIEW_PASSWORD` 签发）。

## 自动构建与发布流程

仓库已配置两条自动化 GitHub Actions 工作流：

1. **Android 自动构建与发布（[`.github/workflows/android.yml`](.github/workflows/android.yml)）**
   - 推送代码到 `main`（自动忽略纯文档/官网变更）：执行类型检查、本地化检查与 UI 单测，编译 Rust + ARM64 原生库 + R8 优化 APK，签名并校验后自动上传 Artifact，并滚动更新 **`preview`** GitHub Release。
   - 推送版本标签 `v*`（例如 `git tag v2.9.0 && git push origin v2.9.0`）：自动编译签名并发布为 **正式版 Latest Release**，自动生成变更日志。
   - 支持从 Actions 页面手动点击 **Run workflow** 触发。
2. **官网自动部署（[`.github/workflows/pages.yml`](.github/workflows/pages.yml)）**
   - 修改 `website/` 下的静态官网文件并推送到 `main` 后，自动部署至 GitHub Pages（`https://zhengziyi0117.github.io/termkite/`）。

## 开发与本地构建

- 本地构建环境与命令说明见 [README.build.md](README.build.md)
- 整体架构说明见 [ARCHITECTURE.md](ARCHITECTURE.md)

## 上游与许可

TermKite 基于开源项目 [Whip](https://github.com/kosumic/whip) 开发，遵守 [GNU AGPL-3.0-or-later](LICENSE) 开源协议。

- [上游项目说明](README.upstream.md)
- [软件许可（LICENSE）](LICENSE)
- [第三方开源声明（THIRD_PARTY_NOTICES.md）](THIRD_PARTY_NOTICES.md)
- [上游品牌与图片使用限制（BRANDING.md）](BRANDING.md)

原上游发布与维护工作流归档在 `.github/upstream-workflows/`。
