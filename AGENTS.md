# AGENTS.md — TermKite（纸鸢）开发与协作总纲

本文件是 TermKite 仓库的权威工程与产品规范。所有参与本仓库开发的 AI Agent 与开发者在规划方案、选型依赖、编写代码、审查 UI 及发布版本前，必须先遵循本文件约定。

---

## 1. 产品定位与核心边界

**TermKite（纸鸢）** 是一款纯原生 Android ARM64 客户端，基于 **Kotlin + Jetpack Compose（Material 3 Expressive）+ Rust Core（`russh` / `russh-sftp` / `vt100` + 直接 JNI）** 构建，核心定位为：

> **SSH 连接底座 + 免进终端的原生 Herdr Core AI 对话控制台（类 ChatGPT 体验）+ 原生 SFTP 文件管理与代码编辑器 + 60fps 原生终端。**

### 明确边界（Hard Boundaries）
- **平台唯一**：仅支持 **Android `arm64-v8a`**（`minSdk = 26`，`targetSdk / compileSdk = 35`）。不做 iOS、不引入 React Native / Expo / Flutter 跨端框架。
- **Herdr 协议唯一**：**仅支持新版 Herdr Core（`hc` / `herdr.sock` JSON-RPC）**，不维护也不回退兼容旧版 Herdr Legacy。
- **拒绝历史包袱**：禁止引入 Whip 品牌、语音通话、打赏/应用内购、UniFFI C++ 胶水层、中文字体包（如楷体）等无关内容。
- **字体策略**：App UI 严格使用**系统默认字体**；仅终端区域支持用户自定义字体（内置 `JetBrains Mono`、系统等宽、导入本地 `.ttf` / `.otf`）。
- **固定包名**：`io.github.zhengziyi0117.termkite`（严禁变更，确保滚动 `preview` Release 可直接覆盖安装）。

---

## 2. 第一开发宗旨：有现成的就用现成的（Library-First）

1. **优先采用成熟开源方案，拒绝重复造轮子**
   - 遇到 Markdown 渲染、语法高亮、代码编辑器、公式/图表、图片加载与缩放、骨架屏、下拉刷新、加载动效、加密存储等通用能力，**必须优先选用成熟、维护活跃的现成 Android / Compose / Rust 开源库**，避免手写简陋解析器或半成品控件。
2. **不以牺牲体验为代价硬压 APK 体积**
   - **APK 体积不是当前瓶颈，也无需为了省几 MB 放弃现成成熟库**。呈现质量、交互流畅度、功能完备度与代码可维护性永远优先于极限瘦身。
3. **选型优先级**
   - `Jetpack / Material 3 Expressive 官方组件` → `社区成熟 Android / Compose / Rust 库` → `必要时才编写薄封装或定制组件`。
4. **引入依赖前的强制检查**
   - 本项目当前工具链基线：**AGP `8.7.3` + Kotlin `2.1.21` + Compose BOM `2025.12.00` + `compileSdk = 35` + JDK 17**。
   - 新增或升级任何 Maven 依赖前，必须先核对 `.pom` / `.module` 中的 `kotlin-stdlib` 版本与 `minCompileSdk`，确保兼容 Kotlin `2.1.21` 与 `compileSdk = 35`（禁止盲升需要 Kotlin `2.2+` / `2.3+` 的版本，除非同步完成整套工具链升级）。
   - Release 构建开启了 R8（`isMinifyEnabled = true`），新增反射/JNI/注解驱动库时，必须在 [app/proguard-rules.pro](app/proguard-rules.pro) 补齐对应 `-keep` / `-dontwarn` 规则。

### 当前已选型的成熟库与版本基线
| 能力领域 | 采用方案 | 当前固定版本 | 备注 |
| :--- | :--- | :--- | :--- |
| UI 体系 & 官方 M3E 动效 | `androidx.compose.material3:material3` | `1.5.0-alpha08` | 提供官方 `LoadingIndicator`、`LinearWavyProgressIndicator`、`PullToRefreshDefaults.LoadingIndicator`（升级 1.5 正式版需同步升级 Kotlin 2.2+） |
| GFM Markdown 渲染 | `com.mikepenz:multiplatform-markdown-renderer-{m3,code,coil3}` | `0.35.0` | JetBrains Markdown AST + 代码高亮 + Coil 3 图片 |
| 代码查看与编辑 | `io.github.rosemoe:editor` (Sora Editor) | `0.23.7` | VS Code 级移动端代码视图/编辑器（`0.24+` 需 Kotlin `2.2.21`） |
| 骨架屏 | `com.valentinilk.shimmer:compose-shimmer` | `1.3.3` | 列表/对话加载骨架屏（`1.5.0` 需 Kotlin `2.3.20`） |
| LaTeX 数学公式 | `ru.noties:jlatexmath-android` | `0.2.0` | 原生渲染 `$$...$$` 与 `latex/math/tex` 代码块 |
| Mermaid 图表 | 离线 `mermaid@11`（`assets/web/mermaid.min.js`） | `11.x` | 沙箱 WebView 离线渲染、深浅色同步、全屏缩放 |
| 图片加载与缩放 | `io.coil-kt.coil3:coil-network-okhttp` + `net.engawapg.lib:zoomable` | `3.1.0` / `2.8.0` | 图片异步加载 + 双指缩放查看 |
| Rust SSH / SFTP / 终端核心 | `russh` + `russh-sftp` + `vt100` + 直接 JNI | 见 `core/Cargo.toml` | 零中间胶水层，纯原生高性能 |

---

## 3. UI / UX 设计规范（Material 3 Expressive）

修改或新增任何页面/组件前，**必须参考**仓库内置的 Material 3 设计技能文档：
- `.agents/skills/material-3-expressive/SKILL.md` 与 `review.md`
- `.agents/skills/material-3/SKILL.md` 与 `layout-and-responsive.md`

### 核心视觉与交互准则
- **图标优先、精简文字**：状态、快捷动作、工具类型优先使用语义清晰的图标、角标或紧凑 Chip 表达，减少大段提示文案。
- **严格对齐与层级**：统一 `16.dp` 水平边距、`56.dp` 顶栏高度；优先使用无边框 Tonal 表面层级（`surfaceContainerLow` / `surfaceContainer` / `surfaceContainerHigh`）与 M3E 分组列表圆角（首/中/尾），避免杂乱描边和错位排版。
- **一屏信息聚合**：一页能完整展示的信息不要强行拆成多层跳转；关键上下文（连接状态、模型、模式、上下文占用、用量额度）应清晰紧凑呈现。
- **原生 M3E 动效与过渡**：加载状态统一使用 `ExpressiveLoadingIndicator`、`ExpressiveWavyProgress` 或 `Shimmer` 骨架屏，刷新统一使用 `ExpressivePullToRefreshBox`。
- **对话阅读体验**：
  - 新消息到达时若用户处于底部则自动跟随滚动；若用户主动上滑翻看历史，禁止强行拉回底部。
  - 消息内的 `file://` 与远程文件路径超链接必须可直接点击，通过 SFTP 打开 Sora Editor 查看/编辑并跳转到对应行号。
  - 长代码块、Diff 卡片、思考过程、连续多个工具调用默认提供折叠与清晰的摘要信息。

---

## 4. 完整功能矩阵与需求规划

> 以下功能清单既是**产品需求规格**，也是**防回归基线**：改动相关模块时不得破坏已勾选能力。

### 4.1 信息架构与五 Tab 导航（`MainShell`）
- [x] **底部 5 Tab 导航**：`主机`、`AI`（带在线会话/Herdr 数量角标）、`文件`（SFTP）、`终端`（带活跃连接角标）、`设置`；在 AI 与终端页面弹出输入法时自动隐藏底栏释放可视空间。
- [x] **多主机多会话管理**：支持同时保持多个 SSH 会话在线、主机卡片一键直达 AI / 文件 / 终端（界面精简，不堆砌无意义的延迟 ms 数值）。

### 4.2 原生 Herdr Core AI 对话控制台（核心主场景，`HerdrScreen` + `HerdrChatSheets`）
- [x] **Herdr Core 探测与零终端接入**：
  - 仅对接新版 Herdr Core（`hc` / `herdr.sock` JSON-RPC），自动探测远端安装与运行状态；未安装时提供清晰引导卡片。
  - 免进终端直接展示全部 AI 会话列表（下拉刷新 + Shimmer 骨架屏）、支持新建会话与关闭/销毁会话。
- [x] **多 AI CLI 适配、品牌图标与启动控制**：
  - 原生支持 **`agy`（Antigravity）**、**`claude`（Claude Code）**、**`codex`**、**`gemini`**、**`opencode`**、**`deepseek`** 及自定义命令启动，全链路配备专属矢量品牌图标（会话列表、对话顶栏、AI 回复头像、新建对话、模型列表、设置页与灵动岛通知徽章统一一致）。
  - **4 种权限/运行模式**：`标准安全审批 (DEFAULT)`、`自动放行安全操作 (AUTO)`、`规划模式 (PLAN)`、`权限全放开 (YOLO)`（自动拼装 `--dangerously-skip-permissions` / `--dangerously-bypass-approvals-and-sandbox` / `--permission-mode` / `-s read-only` 等原生参数）。
  - 支持开启「续接上次会话（`--continue` / `resume --last`）」、自定义默认 Agent / 默认权限模式 / 默认模型（持久化在设置页）。
- [x] **远端真实能力自动发现（`core/src/agent_meta.rs`）**：
  - 自动探测远端真实可用模型列表与默认配置（`agy` / `claude` / `codex`）。
  - 自动扫描远端项目级与用户级自定义斜杠命令及 Skills，与内置斜杠命令智能合并（`SlashCommandSheet`）。
  - 自动拉取并展示模型配额/用量额度（`QuotaBucket`，含剩余百分比、5h/weekly 窗口与重置时间，支持按当前模型高亮展示）。
- [x] **类 ChatGPT 原生富文本对话流**：
  - **GFM Markdown 渲染**：标题、列表、引用、行内代码、链接，以及**横向可滚动宽表**（`ScrollableMarkdownTable`）。
  - **增强代码块**：35+ 语言语法高亮、固定行号栏、行数徽章、超长自动折叠、一键复制、**全屏 Rosemoe Sora Editor 视图**。
  - **离线 Mermaid 图表**：深浅色主题同步、高度自适应、图表 ↔ 源码切换、全屏双指缩放查看。
  - **原生 LaTeX 数学公式**：支持 `$$...$$` 块级公式及 `latex`/`math`/`tex` 代码块原生渲染。
  - **GitHub 风格 Diff 卡片**：`diff`/`patch` 按 `+`（绿）/ `-`（红）/ `@@`（靛蓝）着色并统计 `+N / -M`，超长自动折叠。
  - **思考过程 & 可点击工具调用详情**：思考过程带字数统计与左侧强调条可折叠展示；连续 `>=2` 个工具调用自动收起为「已执行 N 步」时间线卡片并按 Bash/Edit/Read/Search/Web/MCP 分类配图标；**每一步工具调用均可点击展开详情 Sheet**，查看完整调用参数/指令、执行输出、异常状态与一键复制/直达打开文件。
  - **草稿持久化与防丢消息发送**：输入框草稿、待发附件与当前打开的会话状态托管于 `SessionManager` + `SecureStore`，切 Tab/返回/重连均不丢失打字内容；消息发送运行在独立长生命周期协程并自动重试，支持「发送中 / 已发送 / 失败重试」状态展示，Rust 侧在 fallback 提交时插入 150ms 间隔防止 TUI 吞回车。
  - **回复操作栏 & 智能贴底**：每条 AI 回复支持一键复制；新消息到达时处于底部自动跟随，上滑翻阅历史时不抢滚动。
- [x] **交互菜单、附件与远程文件联动**：
  - **原生交互式菜单捕捉（`NativeInteractiveMenuCard`）**：自动识别远端 CLI 弹出的交互选择/审批菜单，转化为原生卡片点选交互（替代进终端按上下键）。
  - **运行模式实时切换（`ModeControlSheet`）**：对话中随时切换审批模式、中断运行（`Ctrl+C`）或发送快捷控制键。
  - **会话上下文与额度面板（`ChatContextSheet`）**：以官方 M3E `LinearWavyProgressIndicator` 展示上下文 Token 占比、模型/工作目录元信息、各配额池剩余额度。
  - **多类型附件（`AttachmentActionSheet`）**：支持从手机相册选图经 SFTP 上传并自动附加路径（对话气泡中内联加载可点击全屏缩放的缩略图），也支持直接浏览远端目录选取远程文件（`RemoteFilePickerSheet`）引用到对话中。
  - **文件超链接直达编辑器（`ChatRemoteFileViewerSheet`）**：点击消息中的 `file://` 或远程文件路径，直接经 SFTP 用 Rosemoe Sora Editor 打开并跳转高亮指定行号，支持在线编辑保存及 `.md` 预览切换。
- [ ] **实时事件流升级（规划）**：由定时轮询升级为订阅 `herdr.sock` 的 `events.subscribe` 实时推送，降低延迟与耗电。
- [ ] **通知栏快捷审批（规划）**：Agent 等待确认时在实况通知/灵动岛直接提供快捷批准/拒绝操作。

### 4.3 原生 SFTP 文件管理与代码编辑器（`SftpScreen`）
- [x] 复用已建立的加密 SSH 通道，零二次认证，支持多主机切换。
- [x] 面包屑路径导航、目录搜索与排序、下拉刷新与 Shimmer 骨架屏。
- [x] 文件上传（手机 → 远端）、下载（远端 → 手机）、新建文件夹、重命名、删除。
- [x] **Rosemoe Sora Editor 在线查看与编辑**：支持行号、双指缩放字号、自动换行开关、文件内搜索定位、Undo/Redo、修改后直接 SFTP 写回保存。
- [x] **多格式预览**：`.md` 支持 Markdown 预览 ↔ 源码编辑切换；常见图片格式支持原图加载与双指缩放查看。
- [ ] 批量多选操作（批量下载/删除）与大文件传输进度通知增强（规划）。

### 4.4 原生 60fps 终端（`TerminalScreen` + `NativeTerminalView`）
- [x] Rust `vt100` 完整终端状态机 + Compose 原生 Canvas 60fps 渲染，支持多会话 Tab 切换与历史回滚（Scrollback）。
- [x] 完整兼容 Android 系统默认输入法键盘（中文/英文/粘贴）+ 底部扩展快捷键栏（`ExtraKeysBar`：`Esc`、`Tab`、`Ctrl`、`Alt`、方向键、常用符号等）。
- [x] 终端视觉深度定制：多套内置配色主题（如 Tokyo Night 等）、内置 `JetBrains Mono` / 系统等宽 / 导入本地 `.ttf` `.otf` 自定义字体、字号/行高/光标样式（竖线/方块/下划线）实时调节。
- [ ] 长按拖选文本复制、自动识别终端内 URL 点击打开、鼠标上报模式 SGR 1006（规划）。

### 4.5 后台保活、实况通知与灵动岛（`SshForegroundService`）
- [x] 前台服务维持 SSH 长连接不断线，支持保持屏幕常亮开关。
- [x] 已接入 **Android 16 Live Updates**（`POST_PROMOTED_NOTIFICATIONS`、`setRequestPromotedOngoing`、`setShortCriticalText`）与 **小米澎湃超级岛 / 焦点通知（`miui.focus.param` protocol v3 + `miui.focus.pics` + `miui.focus.actions`）**，实时联动当前 AI Agent 品牌图标、运行/思考进度与等待审批状态。
- [x] 设置页内置设备灵动岛能力诊断、一键「测试灵动岛效果」（预览 `Agy 运行中` / `Claude 待审批`）及通知/超级岛权限直达入口。
- [ ] 进一步适配 OPPO ColorOS 流体云、vivo OriginOS 原子岛专属扩展模板与通知栏直接发送审批指令（规划）。

### 4.6 主机、密钥、设置与网络能力（`HostsScreen` / `HostEditorSheet` / `KeychainSheet` / `SettingsScreen`）
- [x] 主机配置增删改查：支持密码认证 / SSH 私钥认证（密钥库关联或内联私钥 + 口令）、自定义端口、启动命令、Tailscale 标记与最近连接记录。
- [x] 本地加密存储（`EncryptedSharedPreferences` / Android Keystore），支持客户端本地生成 Ed25519 密钥对、一键复制公钥、指纹展示与密钥管理。
- [x] 外观与偏好设置：跟随系统 / 深色 / 浅色主题、Android 12+ Material You 动态取色、终端字体与配色预览、AI 默认 Agent / 默认权限模式 / 默认续接会话配置。
- [ ] SSH 本地/远程端口转发（`-L` / `-R`）与跳板机（ProxyJump）（规划）。
- [ ] Tailscale 设备自动发现 & 导入 `~/.ssh/config` 一键同步多台主机（规划）。

---

## 5. 代码架构速览

```text
termkite/
├── core/src/                        # Rust 原生核心 (cdylib -> libtermkite_core.so)
│   ├── lib.rs                       # JNI 导出入口
│   ├── ssh.rs                       # russh 会话连接与通道管理
│   ├── sftp.rs                      # russh-sftp 文件操作与流式读写
│   ├── terminal.rs                  # vt100 终端仿真状态机
│   ├── herdr.rs / herdr_client.rs   # Herdr Core JSON-RPC 探测与通信
│   ├── transcript.rs / agent_meta.rs# 会话消息、工具调用、上下文与额度解析
│   └── keygen.rs                    # SSH 密钥生成
├── app/src/main/java/io/github/zhengziyi0117/termkite/
│   ├── data/                        # Models.kt / SecureStore.kt / SessionManager.kt
│   ├── nativecore/                  # RustBridge.kt (JNI 绑定)
│   ├── service/                     # SshForegroundService.kt (保活与实况通知)
│   ├── ui/components/               # ExpressiveUi / MarkdownMessage / RichMarkdownBlocks /
│   │                                # SoraCodeEditorView / CodeHighlight / HerdrChatSheets /
│   │                                # NativeTerminalView / ExtraKeysBar
│   ├── ui/screens/                  # MainShell / HostsScreen / HerdrScreen / SftpScreen /
│   │                                # TerminalScreen / SettingsScreen / HostEditorSheet / KeychainSheet
│   └── ui/theme/                    # Theme.kt / TerminalThemes.kt
├── app/src/main/assets/web/         # 离线前端资源（mermaid.min.js）
├── website/                         # GitHub Pages 官网（https://zhengziyi0117.github.io/termkite/）
└── .github/workflows/               # android.yml（自动构建签名发布 preview）& pages.yml
```

---

## 6. 开发、验证与发布工作流

1. **本地验证**
   - 修改 `core/` 下任何 Rust 代码后，必须执行 `cargo test --manifest-path core/Cargo.toml` 确保全部单测通过且无新增编译警告。
   - 修改依赖或调用第三方 Java/Kotlin API 时，应核对真实 AAR 字节码/签名，避免 Kotlin 属性与 Java getter/setter 冲突导致 CI 编译失败。
2. **仓库镜像配置**
   - [settings.gradle.kts](settings.gradle.kts) 已配置 Google Maven Central GCS 镜像（`https://maven-central.storage-download.googleapis.com/maven2`），**禁止移除**，防止 GitHub Actions 触发 Maven Central 429 限流。
3. **版本与 CI 发布**
   - 每次面向用户的功能发布需递增 [app/build.gradle.kts](app/build.gradle.kts) 中的 `versionCode` 与 `versionName`。
   - 推送到 `main` 后会自动触发 `.github/workflows/android.yml`，构建 `arm64-v8a` Release APK，使用 Secrets（`TERMKITE_PREVIEW_KEYSTORE` / `TERMKITE_PREVIEW_PASSWORD`）签名并更新滚动 `preview` Release。
   - **推送 `main` 后必须跟踪 GitHub Actions 至构建成功**；若失败立即拉取 `--log-failed` 修复；成功后向用户汇报准确的 APK 大小与下载链接：
     - `https://github.com/zhengziyi0117/termkite/releases/download/preview/TermKite-arm64.apk`
4. **文档同步**
   - 里程碑版本完成后，按需同步更新 [README.md](README.md)、[ROADMAP.md](ROADMAP.md) 与 `website/`，确保对外说明与当前能力一致。
