# TermKite · 纸鸢

面向手机的 SSH 终端。可以从主机列表恢复会话，通过系统已连接的 Tailscale 网络使用 MagicDNS 名称或 IP，也可以从 Herdr 进入工作区。

## Android 预览版

1. 打开 [TermKite Android](https://github.com/zhengziyi0117/termkite/actions/workflows/android.yml)，选择最近一次成功的构建。
2. 从 **Artifacts** 下载 `TermKite-arm64-<构建号>`，解压后得到 `TermKite-arm64.apk` 和 SHA-256 校验文件。
3. 在 ARM64 Android 手机上安装 APK。应用包含离线 JS 包，无需启动 Metro。包名为 `io.github.zhengziyi0117.termkite`，可以和 Whip 共存。

推送到 `main` 时会自动检查类型、本地化和相关测试，编译原生库，打包并验证 APK。也可以从工作流页面选择 **Run workflow**，分支选 `main`。产物保留 14 天，仅供内部测试。

工作流使用 GitHub Actions 仓库密钥 `TERMKITE_PREVIEW_KEYSTORE`（Base64 编码的 PKCS#12，别名为 `termkite`）和 `TERMKITE_PREVIEW_PASSWORD`。后续覆盖安装需要沿用同一签名。预览签名证书的 SHA-256 指纹为 `1C:76:32:AD:DF:C9:ED:96:E6:0A:0E:5F:94:65:81:0C:19:38:5A:04:64:E4:3B:68:4C:B1:2D:4B:09:37:06:86`。

## 上游与许可

TermKite 基于 [Whip](https://github.com/kosumic/whip) 开发。保留[上游说明](README.upstream.md)、[软件许可](LICENSE)、[第三方声明](THIRD_PARTY_NOTICES.md)及[上游品牌与图片使用限制](BRANDING.md)。原发布和维护工作流归档在 `.github/upstream-workflows/`。
