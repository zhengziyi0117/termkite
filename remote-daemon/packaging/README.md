# Rust 主机包：构建、校验与首次安装

以下为 v3.14.1 的部署方式。Android 只构建 ARM64，下表指 **SSH 对端**，与手机架构无关。

| SSH 主机 | APK 内包名 | Rust target | 本次验证 |
|---|---|---|---|
| Linux x86_64 | linux-x86_64 | x86_64-unknown-linux-musl | 静态 release 已构建、在 Linux x86_64 运行；不是所有发行版认证 |
| Linux ARM64 | linux-aarch64 | aarch64-unknown-linux-musl | 静态 release 在 Linux ARM64 runner 构建并测试；不是所有发行版认证 |

不向 macOS、Windows、其他内核或 CPU 投递“最接近”的文件（非 Linux 主机仍可使用终端和 SFTP）。Linux 目标为静态 musl，不需要远端 glibc 动态加载器。

## APK 从哪里取得二进制？

[双平台构建](../../.github/workflows/remote-daemon.yml)在与目标 CPU 匹配的原生 Linux runner 上，从和 Android **同一个 Git 提交**使用 Cargo.lock 构建；先跑本机单测、真实二进制的 stdio/Unix socket 模拟回归和离线探测，再生成二进制与清单。Android 工作流只取**同次运行**的两份产物，验证提交、OS/CPU、格式、大小、SHA-256 和 wire 版本。少一份或不匹配都停止；不借用上一次构建。没有远端包的独立公开签名；信任根是本仓库的受控构建及用户验证的 APK 签名。陌生程序和同处下载的 checksum 不代表已认证。

TERMKITE_HOST_BUNDLE_DIR 指向已校验目录，内含上述两个文件及相应的“包名.sha256”（小写十六进制 + 换行）。Android 目标缺少有效 bundle 时应拒绝构建。可在同一提交的可信原生 runner 上运行 packaging/bundle.py 的 pack 与 stage 子命令复现步骤。不要提供占位或不明 payload 绕过检查。

## SSH 部署、升级与边界

开发 APK 通过现有 SSH 上传包内字节，不会让对端运行 curl、包管理器或联网安装脚本。不要 sudo。安装使用登录账号的私有目录：

~~~text
~/.local/lib/termkite/managed/rust-v1/<完整 SHA-256>/termkite-daemon
~~~

先验证文件权限与完整 SHA，再执行 `--probe` 获取版本、原生 CLI 和 ACP ID。探测不启动服务或 CLI，也不表示已登录。常驻进程使用 `$HOME/.cache/termkite/managed/r1/<SHA 前 24 个字符>`。进入已验证的私有目录后以文件名访问 Unix socket，启动后通过 `--health` 校验身份和协议版本。

从 Preview #82 首次升级需要在 AI 页刷新部署。新增的 `managed` 目录隔开旧版清理器的扫描范围，避免旧客户端关闭新的服务或删除安装中的程序。新服务不会接管旧目录中的会话。跨版本可同时看到多个进程，运行中的实例各自按空闲策略退出。旧版之间的相互影响仍取决于旧程序本身。

部署完成和 SSH 订阅启动时运行的 `--retire-old` 只回收同一布局下已退出的实例。清理期间持有对应的运行锁，未取得锁、没有启动过、存在安装临时文件或路径无法验证时保留对应内容。旧 Python v7 与旧 Rust 目录均不参与自动清理。

## 开发者手动离线验收

以下是开发者排障方式，**不是运行服务要求 Python**。需要可信的本机 Git、Python 3、Rust/Cargo、目标标准库以及已缓存的锁定依赖。先从你信任的发布/评审渠道核对完整 Git 提交，不要把“打印当前 HEAD 再原样填入”当作来源校验。在可信工作副本运行：

~~~sh
python3 remote-daemon/packaging/install_source.py --commit "$REVIEWED_FULL_COMMIT"
~~~

仅从该 Git 对象提取普通 daemon 源码到私有临时目录，通过 cargo build --frozen 编译；不接受二进制路径或下载地址，不覆盖旧文件。工具链或依赖未预装则失败。只安装并验证离线握手，不启动服务。**本地重编译的 SHA 可能不同于 APK**：不能冒充或代替手机指定的哈希。用命令打印的绝对路径执行 --probe 即可看到版本与来源（implementation=termkite-rust-preview，version=1）。需要测试常驻服务时，先给自己的测试实例指定私有 --root；不要关闭其他实例或放宽远端权限来绕过检查。
