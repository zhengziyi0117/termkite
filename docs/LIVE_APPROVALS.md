# 实况通知、厂商胶囊与手机审批（开发树）

Android 标准实况通知与厂商专属卡片是两种能力。标准入口正常不等于 ColorOS 流体云或 OriginOS 原子岛模板已获准或上屏。

| 渠道 | 当前可验证的实现 | 不承诺的部分 |
|---|---|---|
| 标准 Android 通知 | 前台服务通知 → 对应主机/会话；Android 12+ 可开启快捷按钮；Android 16+ 请求 promoted ongoing，尊重系统设置 | 通知是否被提升、折叠卡是否显示全部按钮由系统决定 |
| 小米澎湃 | 保留既有 miui.focus 展示、用户点击后进入原会话；不在厂商 JSON 中传审批参数 | 无相应真机记录时不声称特定系统版本已验收 |
| OPPO / OnePlus / realme | 仅标准通知/系统支持的 Live Update。厂商规范提供 UPK 模板、垂域与调试流程 | 没有项目获准的服务/垂域标识与对应设备，不假冒出行/外卖模板，不把会话数据送至厂商服务器 |
| vivo / iQOO | 仅标准通知/系统支持的 Live Update | 未核实适用于第三方 SSH/AI 会话的公开本地原子岛协议或本项目授权；不注入猜测的私有 extras |

显式开启：**设置 → 系统与灵动岛 → 通知快捷审批**（Android 12+，需同时开实况通知）。默认关闭。只对来自短期内存票据、当前已连接的主机/SSH/目标和确切待审批请求显示动作。通知只支持一次拒绝，不提供允许按钮；过期、换主机、换目标、进程重启、屏幕锁定或回包不确定时不会自动批准或重试。原生 daemon 再做一次原子认领。问答永远不是允许。

为避免将简化展示误作授权依据，所有允许操作都要打开会话查看。在展示及点击拒绝前均直接读取远端状态，不读取通知缓存；重新核对当前连接、目标、原生会话、请求及有效期。在公开锁屏版本不放指令、路径、凭据或审批按钮；快捷 PendingIntent 携带的只是短期随机票据。厂商卡只导航，不代替系统鉴权。

Codex 应用内卡片保留完整原生请求；若字段/授权范围未知、请求扩展网络或持久策略、或完整卡片超过上限，daemon 直接拒绝，不会缩减后再让人批准。

验收时在真实 OEM 设备分别核对：通知权限、提升资格、展示形态、锁屏/解锁、相同工具两条紧邻请求、跨主机同名会话、切换会话、前台服务重启和通知监听后的过期点击。不能从设置页识别到厂商名称推断模板成功。模拟器、JVM 或构建通过不是这些真机验证。

来源：[Android Live Updates](https://developer.android.com/develop/ui/views/notifications/live-update)、[通知动作的系统解锁要求](https://developer.android.com/reference/android/app/Notification.Action.Builder#setAuthenticationRequired(boolean))、[OPPO 流体云介绍](https://open.oppomobile.com/documentation/page/info?id=13270)、[OPPO 模板与真机调试](https://open.oppomobile.com/documentation/page/info?id=12965)、[OPPO 垂域状态](https://open.oppomobile.com/documentation/page/info?id=13568)、[vivo 开放能力文档门户](https://developers.vivo.com/)。以上不是本项目签约或获得资格的证明。
