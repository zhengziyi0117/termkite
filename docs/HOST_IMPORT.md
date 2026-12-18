# 导入已有主机地址（开发树）

首页「主机 → 更多」的两个入口都只生成**新地址草稿**，不会覆盖旧主机、写入认证信息或自动连接。先查看名称、地址、端口、用户名，再在现有编辑器选择登录方式并决定是否保存。新连接仍须验证主机指纹。

**导入 SSH 配置**：用 Android 文件选择器选一个 UTF-8 文件（最多 64 KiB）。只列出明确的 Host 别名；按配置顺序取第一个有效 HostName、User、Port，支持 Host 多别名及通配/否定模式提供默认值。没指定 User 时需自行填写，不猜当前账号。IdentityFile 等本机设置不被读取或导入；不打开密钥文件、不保留原配置、不把文件发给远端、不执行命令。Include 和 Match 可能改变后续范围，含这些指令的文件整体拒绝。匹配到不支持的路由/安全/执行设置（例如 ProxyJump、ProxyCommand、RemoteCommand）的别名跳过，不悄悄改成直连。可另存仅含所需地址的精简配置。此入口不是完整的 OpenSSH 配置解释器。

**发现 Tailscale 设备**：先连接一台已经登录 Tailscale 的可信 SSH 主机，在「发现 Tailscale 设备」中显式点选该来源。只在这一台主机执行固定的 tailscale status --json；不接受命令或额外参数，不扫描网络、不发起登录、没有后台轮询。Rust 服务在远端先丢弃账号、公钥索引、公开 endpoint 等字段，只将合法 tailnet IP、设备标签和上报的在线状态返回手机。仅 SSH 用户有权看到的设备才可能出现。Tailscale 在线不代表 SSH 已开放；点选一项仅预填地址，不会自动建立连接。未安装、未登录或无连接时，可以继续用手动地址入口。

参考：[OpenSSH 配置作用域与优先级](https://man.openbsd.org/ssh_config)、[Tailscale 状态模型](https://github.com/tailscale/tailscale/blob/main/ipn/ipnstate/ipnstate.go)。
