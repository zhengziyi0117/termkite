# TermKite · 纸鸢 Roadmap

本文档记录 TermKite 的演进计划与重构路线。

## Phase 1 · 体验修复与基础瘦身（进行中 / 已落地）

- [x] **CI 编译加速与内存稳定性优化**：消除新架构重复 CMake 编译、优化 `whip_ssh.cpp` 编译参数、引入 `ccache`、按阶段分配 Gradle JVM 内存，杜绝 16 GB Runner OOM 失联。
- [x] **自动发布与官网**：推送 `main` 自动滚动更新 `preview` Release，推送 `v*` 标签自动发布正式版，GitHub Pages 自动部署官网。
- [x] **修复 Herdr 自动检测失败**：新建主机默认后端改为 `auto`（同时兼容 Herdr Core `hc` 与 Legacy `herdr`），扩展远端非交互 SSH 探测路径（`~/.local/bin`、`~/.cargo/bin`、`~/.herdr/bin`、`~/bin`、`/opt/homebrew/bin`、`/usr/local/bin`、`~/.nix-profile/bin`）。
- [x] **移除 16 MB 文鼎楷体，回归系统默认字体**：UI、聊天、Markdown 与预览全部优先使用系统默认字体，终端英文与图标保留轻量 `JetBrains Mono` + `SymbolsNerdFontMono`。
- [x] **UI 统一与精简重构**：移除与主题割裂的紫底大 Hero 卡和厚重实心底栏，回归与 Tokyo Night / GitHub Light 一致的克制现代设计；首页直接聚焦主机列表并外显 Herdr / Agent 状态。
- [x] **APK 体积减半+瘦身**：移除 16 MB 楷体与未用字体、启用 `.so` 压缩打包、Rust `opt-level="s"` 与链接器 `--icf=safe`，将 128 MB APK 压缩至 ~45–55 MB 区间。

## Phase 2 · 灵动岛 / 实况通知与终端定制（计划中）

- [ ] **Android 实况通知 / 灵动岛适配**
  - **Android 16 原生 Live Updates**：基于 `Notification.ProgressStyle` 与 `requestPromotedOngoing()`，在状态栏胶囊和锁屏实时展示活跃 SSH 会话、连接延迟与后台 Agent 状态（运行中 / 等待确认 / 已完成）。
  - **国产 ROM 灵动岛扩展适配**：
    - 小米澎湃 OS 超级岛（HyperIsland）
    - OPPO ColorOS 流体云
    - vivo OriginOS 原子岛
    - 华为鸿蒙实况窗
  - **交互能力**：支持在胶囊/展开态直接查看当前会话摘要、一键跳回对应终端 Tab，以及对 Agent 审批/长任务执行快捷操作。
- [ ] **终端自定义字体配置**
  - 在设置中提供终端字体选择器（内置 `JetBrains Mono`、系统默认等宽、以及导入本地 `.ttf` / `.woff2` 字体文件）。
  - 支持自定义行高、字重、Nerd Font 图标开关与 CJK 字体回退策略。

## Phase 3 · 轻量化彻底重构（长期规划）

当前代码库继承了上游 Whip 的大量重型功能与跨端包袱（实时语音通话 + Opus 编解码、内置应用内购 SDK、200+ 语言全量静态语法高亮词库、LaTeX 数学公式原生渲染库等），导致单个 Rust 原生库裸体积即达 70 MB，构建链路复杂。

中长期重构方向：
- [ ] **按需裁剪原生核心**：将 `whip-ssh` 拆分为极简 SSH + SFTP + Herdr 协议核心，移除非核心的语音通话、内购和重型离线高亮词库，目标将核心 `.so` 压至 **10 MB 以内**。
- [ ] **评估纯原生 Android / 极简前端架构**：减少 React Native 新架构 C++ 胶水层（`whip_ssh.cpp`）和重复框架开销，目标达成 **< 15–20 MB 超轻量安装包**、毫秒级冷启动与原生级滚动/输入响应。
