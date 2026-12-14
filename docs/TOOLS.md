# TermKite 工具与依赖选型

[开发入口](../AGENTS.md) · [架构与数据流](ARCHITECTURE.md)

## 先判断是否需要新依赖

1. 搜索仓库里的调用方、已有组件、测试和锁定版本。先找能直接复用的实现，能用平台 API 解决就不引入第二套框架。
2. 仍有缺口时，查上游文档、源码和发布记录。比较候选方案的维护状态、许可证、离线能力、线程与生命周期、隐私、Android ARM64 兼容性及迁移成本。确认受支持版本，避免只看最新版示例。
3. 用最小真实场景验证，再决定是否接入。交付时简述已有方案的缺口、选定工具、证据和未测项。仅在权衡会长期影响架构时记录到架构文档。

## 已有能力与可选方案

左列场景优先复用中列。右列为有明确缺口时再验证的工具，未承诺已安装或兼容当前工程。

| 场景 | 工程已有能力 | 何时再选工具 |
| --- | --- | --- |
| 页面状态与后台任务 | Kotlin 协程、StateFlow、Lifecycle、现有 SessionManager | 页面业务状态复杂时评估 [ViewModel](https://developer.android.com/topic/architecture/recommendations)，保持跨页面发送任务独立于页面生命周期 |
| 交互与加载 | Material 3 Expressive、`ExpressiveUi.kt`、`compose-shimmer` | 优先组合现有分组、刷新、空态和进度组件。页面回归可用 [Compose 测试](https://developer.android.com/develop/ui/compose/testing) |
| Markdown 与媒体 | Mike Penz Markdown Renderer、Coil 3、Zoomable、JLaTeXMath、离线 Mermaid | Mermaid 的 WebView 可评估 [WebViewAssetLoader](https://developer.android.com/develop/ui/views/layout/webapps/load-local-content)。资源加载、导航限制和脚本策略分别验证 |
| 代码与高亮 | Sora Editor、项目自定义分析器和代码卡片 | 复杂语法先试 [Sora 的 TextMate 或 Tree-sitter 支持](https://github.com/Rosemoe/sora-editor)。用中文、长行、大文件和暗色主题比较效果，核对语法包许可 |
| SSH 和文件传输 | russh、russh-sftp、Android Keystore | 主机信任优先查 [known_hosts](https://docs.rs/russh/latest/russh/keys/known_hosts/index.html) 的显式路径 API。文件替换先查 [SftpSession](https://docs.rs/russh-sftp/latest/russh_sftp/client/struct.SftpSession.html) 与服务端能力，不能假定普通 rename 能原子覆盖 |
| RPC 与终端 | Tokio、Serde、vt100、JNI | 用 [tokio::io::duplex](https://docs.rs/tokio/latest/tokio/io/fn.duplex.html) 模拟握手、分帧、断流与慢读。用 vt100 现有状态测试 CJK、ANSI、光标、回滚，避免再写一个终端解析器 |

## 查清构建实际选用的版本

从仓库根目录执行。插件看 [根构建文件](../build.gradle.kts)，SDK、BOM 和直接依赖看 [应用构建文件](../app/build.gradle.kts)，仓库顺序看 [settings.gradle.kts](../settings.gradle.kts)。Rust 同时看 [Cargo.toml](../core/Cargo.toml) 和 [Cargo.lock](../core/Cargo.lock)。发布工具链以 [Android CI](../.github/workflows/android.yml) 为准。

```sh
./gradlew :app:dependencies --configuration debugRuntimeClasspath
./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency androidx.compose.material3:material3
./gradlew :app:checkDebugAarMetadata :app:compileDebugKotlin
cargo tree --locked --manifest-path core/Cargo.toml -d
cargo tree --locked --manifest-path core/Cargo.toml -e features -i russh
```

- **Gradle** 用 [dependencyInsight](https://docs.gradle.org/current/userguide/viewing_debugging_dependencies.html) 查看直接依赖、BOM 约束与最终解析原因。发布差异换用 `releaseRuntimeClasspath`。例如 v3.9.0 的 Material 3 同时涉及 1.4.0 和 1.5.0-alpha08，本次 Debug 解析选中了后者。
- **Android** 核对 POM、Gradle Module Metadata、Kotlin 二进制元数据和 AAR 的 [minCompileSdk](https://developer.android.com/build/publish-library/prep-lib-release)。依赖声明无法单独证明二进制兼容，实际编译并检查 R8 Release。反射与 JNI 先检查库自带规则，再向 [项目规则](../app/proguard-rules.pro) 添加[最小保留范围](https://developer.android.com/topic/performance/app-optimization/add-keep-rules)，避免用全局忽略警告掩盖缺失类。
- **Rust** 用 [cargo tree](https://doc.rust-lang.org/cargo/commands/cargo-tree.html) 查重复版本和启用的特性。交叉构建排查时加 `--target aarch64-linux-android`。核对实际锁定版本的源码，尤其是 docs.rs 的 latest 页面和本地版本不一致时。

遇到 Kotlin 调用 Java API 的属性或重载歧义，可用 JDK 自带的 javap 检查实际 AAR。下面以 Sora 为例，将 AAR 指向 Gradle 已解析的本地文件。

```sh
(
  set -eu
  : "${AAR:?请先设置 AAR 为本地 editor 的 .aar 文件路径}"
  tmp=$(mktemp -d)
  trap 'rm "$tmp/classes.jar" && rmdir "$tmp"' EXIT
  unzip -p "$AAR" META-INF/com/android/build/gradle/aar-metadata.properties
  unzip -p "$AAR" classes.jar > "$tmp/classes.jar"
  javap -classpath "$tmp/classes.jar" io.github.rosemoe.sora.widget.CodeEditor
)
```

## 按问题选择诊断工具

| 问题 | 先用 | 需要进一步证据时 |
| --- | --- | --- |
| 时序、重试和取消 | 用可替换的数据源模拟成功、异常、超时和迟到回复 | [kotlinx-coroutines-test](https://developer.android.com/kotlin/coroutines/test) 控制虚拟时间，[Turbine](https://github.com/cashapp/turbine) 断言 Flow 事件。有测试源集和依赖后再统计测试结果 |
| 输入或滚动卡顿 | 用 [Perfetto](https://perfetto.dev/docs/) 区分主线程、JNI、绘制与 GC | 用 [Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) 在同一设备、同一数据集比较帧耗时。报告分位数与设备条件 |
| APK 大小和内容 | [apkanalyzer](https://developer.android.com/tools/apkanalyzer) 的 `manifest`、`files`、`apk` 子命令，配合 apksigner 核验签名 | 区分下载包、解压后资源与运行时内存。比较同一 ABI、同一构建类型 |
| Android 静态检查 | [Android Lint](https://developer.android.com/studio/write/lint) 与 `./gradlew :app:lintDebug` | 当前构建关闭了 Release lint 检查并禁用一条规则，打包成功不能替代 lint 结果 |
| 依赖膨胀或许可证 | Gradle 依赖图、cargo tree | 可选 [Gradle Dependency Analysis](https://github.com/autonomousapps/dependency-analysis-gradle-plugin)、[cargo-machete](https://github.com/bnjbvr/cargo-machete)、[cargo-deny](https://github.com/EmbarkStudios/cargo-deny)。删除前核实反射、JNI、特性开关和平台差异 |
| 工作流和文档 | git diff、相对路径与锚点检查 | [actionlint](https://github.com/rhysd/actionlint) 检查 Actions，[markdownlint-cli2](https://github.com/DavidAnson/markdownlint-cli2) 检查 Markdown，[lychee](https://github.com/lycheeverse/lychee) 检查链接。纯文档提交按需使用 [GitHub 跳过工作流标记](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/skip-workflow-runs) |

不要为一次排查把诊断工具打进应用。准备接入 CI 时固定工具版本，先在目标环境试跑并检查误报。只用合成会话、脱敏日志和测试文件做复现。
