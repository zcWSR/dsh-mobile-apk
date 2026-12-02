# DeepCode 双环境客户端

本文前半部分保留 2026-12-02 的初始设计和 A–D 验收目标，起点为上游 `1178216`。从「ARM64 验证构建入口」起记录实现与操作。当前变基版本、插件归属及维护路径见[分支差异索引](droiddeck-fork.md)，实际完成的场景见[真机测量记录](droiddeck-test-plan.md)。

## 用户能复用什么

| 功能 | 上游如何工作 | DD 版怎么接 |
| --- | --- | --- |
| 聊天、模型、会话历史、工作区、执行命令 | WebView 展示 DSH 提供的网页，引擎保存数据并执行工具 | 连接 DD 里的 DSH，复用现有配置、工作区和授权。Bash、Git、Node 都从 DD 获取 |
| 手机布局、侧栏、手势、软键盘和返回键 | 原生 Activity 配合网页；响应式布局和部分选择器能力由 DSH 插件提供 | 保留原生界面，将 `dsh-client-ui-responsive`、`dsh-host-web-compat` 接入 DD 端测试 profile。折叠、展开、旋转和输入时分别验收 |
| 手机分享、选文件、拍照、下载和打开文件 | Android 文件选择器及分享入口处理 URI，部分文件会写入壳的私有 home | 保留 Android 入口。对已映射目录校验路径，对其他来源按 URI 授权读取并传到 DD，回传真实 guest 路径。反向打开文件也需传回可读内容 |
| 任务通知、快捷回复、审批、悬浮球、会话实时进度 | 原生界面和操作回调配合本地引擎；通知及部分悬浮状态监听本包 home 里的事件文件 | 复用卡片、手势、通知和操作处理。先核实 rc.5 已有事件/响应接口，缺的部分用 DD 侧小插件补齐。本机通道需认证，断开后可按游标补收，重复投递不能重复提交审批 |
| 内置浏览器、网页操作、截图、设备控制、虚拟屏 | 壳提供 Android 接口，DSH 通过对应插件注册工具，部分能力需用户授权无障碍或 Shizuku | 移植浏览器和设备插件，并验证跨包的截图、返回值及权限。普通聊天和启动 DD 无需打开这些可选权限 |
| 控制台、日志、诊断 | 控制台和部分诊断依赖壳内前缀、PTY 或本地文件 | 保留界面。控制台接 DD 内的交互式 shell，单独测试流式输出、调整终端大小和 Ctrl-C。诊断展示 DD 授权、端口、映射、worker 和后台状态 |
| 插件列表、市场、订阅、会话删除、撤销保存点、配置导入导出 | 分布在原生页面、Cordis 插件、vendor 和快照配置中 | 保留功能目标。涉及配置和数据的动作经 DD 侧执行，逐项验证 rc.5 兼容性。引擎故障回滚与用户对工作区操作的撤销分开处理 |

源码入口：[原生模块职责](AGENTS/ARCHITECTURE.md)、[桥协议](AGENTS/BRIDGE-API.md)、[持久数据](AGENTS/PERSISTENT-DATA.md)、[移动网页适配](../dsh-client-ui-responsive/README.md)、[宿主网页插件](../dsh-host-web-compat/README.md)、[DSH 工具插件](../plugins)。

## 启动和守护

1. 客户端先检查它托管的实例是否可用并确认身份，已就绪就打开 WebView。需要启动时，复用验证壳的 `DeckClient`，经 DroidDeck 0.7.11 的 ContentProvider 调用 `access`、`state`、`native`，启动 DD 内现有的 ARM64 Node 与 DSH。首次由用户在 DD 打开 Debugging tools，并通过 ADB 给新壳包一次性授予 DUMP。此路径已在无 root、未启动 KDE 时验证。
2. 本机 DD 的 native 调用默认带零条绑定。带入验证过的共享存储、`/root/Storage` 和 `/dev/shm` 三条映射后，worker 才能在原工作区执行命令。实现应从 DD 可查询的信息推导运行路径，并用真实 worker 核对。完整 KDE 绑定表自动继承仍待验证。
3. DD 版拟由原壳的 `EngineService` 接手验证壳 `KeepService` 的逻辑，只留一个决定何时重新拉起 DSH 的服务。后台开关默认开，带前台通知和本包省电设置入口。HTTP 超时先用只读 Binder 请求唤醒 DD，再复查。确认实例失效时限频重启，并核对 PID 和启动时间。重拉引擎无法续跑已被系统终止的命令。
4. DD 是 DSH 的 Android 宿主，新壳负责巡检。上次插电实测同一 PID 跨过 620 秒，63 次工作区操作均成功；期间小米仍冻结过验证壳。新包要用自己的包名验证省电设置、熄屏和拔线运行，不能沿用旧包的结果。

## 空间与代码基线

以 GitHub Release `v0.15.0-preview` 的 ARM64 产物计。APK ZIP 中央目录显示整包 174,073,701 字节（166.0 MiB），其中 `assets/snapshot.tar.xz` 原样存储 168,206,700 字节（160.4 MiB，占 96.6%），其余共 5.6 MiB。独立发布的 ARM64 快照的 XZ 索引记录 tar 展开流为 924,887,040 字节（882.0 MiB）。这包含 tar 头、对齐等；APK 加展开环境约为 1 GiB 量级。实际设备占用与安装峰值还取决于文件系统、缓存和更新暂存。Debian/Bionilux 是用户从设置或侧栏另行选装的一层，不包含在这些体积内。源码仓三份基础归档共 186.7 MiB，包含两个 ABI 和一份 DSH 基础包，不应加到单台手机的安装量中。[上游发布](https://github.com/kelai141/dsh-mobile-apk/releases/tag/v0.15.0-preview)

按 fork 基线 `1178216` 的生产源文件物理行数（含空行和注释）计。壳中 `Snapshot*.kt` 和 `PrefixRelocation.kt` 共 12 文件、4,920 行；同目录 `Linux*.kt/java` 共 9 文件、2,030 行；两个 Linux 插件、Termux shell 和两项 Linux 原生组件的 src 共 22 文件、5,345 行（JS/TS/Rust/C 系源码，排除测试、lib 与 dist）。合计 43 文件、12,295 行。EngineManager、EngineStartFlow、EngineService、WatchdogV2、UpdateManager、UndoGate 等六个混合职责文件另有 9,605 行。未计镜像内的第三方源码、CI 和构建脚本。此统计用于判断维护范围。

## 环境选择与隔离

- 新装首次显示「使用 DroidDeck」和「使用内置环境」。检测到 DD 时优先展示 DD。未选择时，Activity、分享入口、开机接收器和后台服务等待，分享内容在选择后投递。若旧版同包已有可识别的内置数据但没有模式记录，升级后沿用内置。
- 选 DD 走下文完整 DD 流程。选内置则显示下载量和空间需求，按 ABI 下载与该 APK 配套的基础快照，校验长度和 APK 预置 SHA-256 后，交给原快照安装、更新、修复和守护流程。保留 Termux、控制台及可选 Debian。内置不需 DD 或 DUMP。下载可取消、重试；空间不足或校验失败保留上个可用环境。安装完成后支持离线重开。
- 默认私有工作区、DSH_HOME、会话、模型凭据分开，用户显式选择同一公共目录时可以共享文件。内置采用上游端点发现（默认 4145），DD 一般使用经身份验证的 3080。WebView 选用环境专属数据目录或独立进程，分开 cookie、缓存及站点存储；仅分端口无法隔离 cookie。配对、审批、守护、开机、分享及通知动作按环境和实例代次路由。系统相机、悬浮窗等权限仍按 Android 包共享，壳分别检查各环境的使用开关。
- 设置内可切换，一次只连接并守护一套。有任务、审批或升级时提示等待完成或放弃切换；空闲后撤旧订阅和守护，只停自己托管的实例，外部 DD 实例只断开。切换成功才提交选择，中断后恢复一致状态。切回看得到原会话。清理环境前显示其影响范围。

## 构建与上游同步

采用一个双模式轻量 APK。保留上游镜像配方、构建流水线、内置实现及必需的 APK 原生加载器。将新增逻辑集中在环境选择/生命周期分派、DD 适配和快照来源。让原安装、指纹、修复与回滚共用一个可信快照描述，支持来自原 APK 资源或已校验下载文件。每个轻量 APK 锁定 ABI、快照版本、摘要及配套插件清单。上游快照有原包名的绝对前缀，须验证重定位、PTY 与原生执行；若无法直接复用，以原配方为 fork 包名构建匹配快照。DD 模式跳过内置下载、解包、更新、自动修复。切换到 DD 保留已有内置数据，设置里可查看占用。APK 使用 fork 的签名渠道，内置运行时只更新到壳声明兼容的版本。

同步 upstream 时重点审阅启动入口、快照来源、WebView/权限/通知。上游离线完整 APK 用于对照原内置行为；轻量包首次初始化内置环境需要联网。DD 上的 rc.5 与上游内置 rc.3 各自使用配套插件。[引擎清单](../scripts/snapshot-config/engine-overlay.json)

## 安装与日常使用

Android 包名拟用 `my.phone.dshdeck`，可和原版 DeepCode、验证壳并存。选择 DroidDeck 后，引导页依次显示 DD 可见性、调试开关、DUMP 授权、guest 引擎版本、原工作区和后台开关。缺哪项就显示该项的处理入口或可复制命令。用户第一次授权使用 `adb shell pm grant my.phone.dshdeck android.permission.DUMP`。之后打开、分享进来、后台任务和连接恢复都由手机处理。手机控制、悬浮窗、拍照按使用场景授权。

### DroidDeck 分步启动检查

选 DD 后立即显示原生检查页，尚无 DSH 和 WebView 时也能工作。上游在 MainActivity 中明确记录已移除旧的首次向导，保留 GuideChrome 的品牌区、状态卡、提示、主次按钮与诊断。复用 DsUi、颜色、间距、深浅色和按钮组件；DD 使用独立状态渲染，避免触发上游内置运行时的自动修复。[上游说明](../app/src/main/java/com/dsharnessmobile/shell/MainActivity.kt) · [原生界面](../app/src/main/java/com/dsharnessmobile/shell/GuideChrome.kt) · [可交互界面稿](droiddeck-guide.html)

| 顺序 | 实际通过条件 | 未通过时的界面与下一步 |
| --- | --- | --- |
| 1 查找 DroidDeck | 当前 Android 用户可见 DD 包与 agent authority | 缺包显示「安装 DroidDeck」及「查看 DroidDeck 发布页」按钮；已安装但没有兼容接口时展示版本与「查看支持版本」。未作选择时仍可返回环境选择 |
| 2 授权 DeepCode | 对当前包检查 DUMP 为 granted | 显示「用电脑为 DeepCode 授权」，提供可复制的单条 ADB 命令、电脑端操作说明和「重新检查」。命令由运行中的 applicationId 生成。先用 adb devices 确认设备，若显示 unauthorized，在手机确认电脑调试授权。复制命令本身不会改变检查状态 |
| 3 开启 DD 调试工具 | 经 DD Provider 读取 access.commands 为 true | 读到 false 才提示 Setup → Developer → Debugging tools；「打开 DroidDeck」跳到经验证的 DD 入口并保留文字路径。当前未验证直达该开关的深链。若没有可用 Activity 就展示手工路径；Binder 限时无响应提示「连接超时」和重试 |
| 4 确认 DSH 和工作区 | 依次检查 guest 与 ARM64 Node/DSH、实例身份和认证、三条映射及所选路径，让真实 worker 在目标目录执行 pwd；工作区读写能力按现有授权报告 | 按具体失败项展示操作。依赖缺失显示缺的组件、期望版本和「查看安装步骤」（使用版本匹配的本机安装说明）；guest 尚未初始化显示「打开 DroidDeck」及完成 Linux 环境初始化的说明。端口被占用给「查看实例详情」与「重新连接」。映射失效给「重新检查映射」与脱敏诊断。仅当目录本身不可用才给「选择工作区」，确认后再切换，不把目录丢失当成同名新目录 |
| 就绪与后台选项 | 四项通过即可进入 DSH | 首次提供「进入 DSH」与「后台运行设置」；已配置的再次启动自动检查并直进上次会话。后台开关默认开，通知与两包省电设置均可稍后处理，分别读取本包可查询的权限/豁免状态。不能读取的厂商策略显示「需到系统查看」，点击某项只打开对应包的可用设置页 |

每一步只有一个当前待处理项。自动检查时显示当前动作，如「正在确认 DSH 身份」；已通过的步骤自动推进，待用户操作时取消转圈，提供主操作和「重新检查」。从 DD、安装器或系统设置返回用 onResume 重新读取实际状态；用户在应用前台从电脑完成授权时也可主动复检。完成标志只缓存上次展示位置；权限撤销、进程重建或工作区变更后以当前结果为准。并发复检共用一次检查，新轮次忽略旧回调，折叠/旋转不重复启动或授权。超时提供重试或诊断，错误路径始终可返回环境选择。设置里可再次打开「DroidDeck 启动检查」。

外屏按品牌、当前步骤、主操作、进度列表纵向排布；展开且宽度充足时左侧操作、右侧进度。原生实现按当前可用窗口宽度与系统栏、挖孔和折痕 inset 布局，旋转 180° 后重新计算。使用上游 18dp 卡片、52dp 主按钮、48dp 次按钮，支持系统字号和读屏。颜色同时配文字状态。HTML 原型的「原型演示设置」用来切换检查条件，弹窗模拟从外部页面返回；正式版绑定真实探针与系统入口。[界面稿](droiddeck-guide.html)

正常入口直接进入上次会话。设置中有三个不同动作。「允许后台运行」默认开，控制前台服务、巡检和唤醒锁；关掉后前台仍可使用。「停止托管实例」只结束本壳创建且身份仍匹配的 DSH，并记住手动停止，直至下一次显式启动。「系统省电设置」打开对应包的系统页面，返回时分别显示可查询的设置和实测巡检状态。开机恢复沿用上游语义，只在先前允许、未手动停止、用户已解锁且系统允许启动服务时尝试。被系统阻止时，下次打开壳再恢复。应用的最近任务划走、Android 强行停止和设备重启在测试里分别处理。[Android 前台服务启动条件](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)

## 运行环境与实例归属

- 通过已知 authority 查询 DD，取 Android 当前用户的外部存储路径和 DD 的 dataDir，构造已验证的三个绑定。沿用 DD 已安装的 Node、DSH 和 shell，执行正常会话时遵守它自己的权限模式。工作区从 DSH 当前选择读取，启动诊断用相同环境检查 worker 和共享目录。不存在的目录向用户报告原路径。用户选择 guest 私有目录时按 guest 路径使用，不假定每个工作区在 Android 文件管理器里可见。
- 一个数据目录同一时间只有一个受支持的引擎写入者。生产优先复用用户已在 3080 启动、经 DD 验证身份且可认证的兼容实例，归属标记为“外部”，壳只能连接、巡检和提示。未运行才由 DD 启动壳自管的 3080 实例。已有实例缺配套能力时列出缺项，在空闲时让用户选择切换。未知服务占用端口时显示冲突；不会换个端口再对同一个 home 启动第二个写入者。开发用 3081 加独立 DSH_HOME 和专用测试目录；原验证壳正在用 3081 时同样先报占用。
- Guest 内用同一个文件锁串行化本壳的启动与停止。记录本次启动标识、PID、进程启动时刻、命令身份、端口、home 和映射指纹。启动前在 DD 内复核现有服务和数据目录占用，启动后复核认证、监听和 worker；发现外部启动竞争或无法确认归属就停止接管。状态文件用私有权限原子替换。Activity、通知和开机入口共享单一服务。原验证壳与第三方启动器没有共同锁，兼容性验收须包含同时启动和冲突可见性。
- 状态依次为“检查环境 → 发现或启动 → 已认证 → 工作区可用”。回环 HTTP 返回 401 只说明端口能应答。运行中超时先检查 DD 状态、重连 Binder 后重试；引擎还活着时复用原进程；只有自管实例确认死亡后才限频重启。新一代引擎使旧审批失效。认证失败、协议不兼容、端口冲突或映射失效分别报错，不进入重启循环。
- 以验证壳的十秒巡检和有时限的唤醒锁作为活跃任务基线。已认证的任务事件优先用于判活。引擎就绪且确认空闲时释放持续唤醒锁并放宽巡检；有活跃任务或任务状态尚未同步时恢复活跃策略。关开关时立即释放。以锁屏任务和空闲耗电 A/B 验证该变化，小米对 DD 与新壳的策略按包记录。[Android Doze 说明](https://developer.android.com/training/monitoring-device-state/doze-standby)

## 跨应用接口与数据归属

| 通道 | 实施约定 | 失败处理 |
| --- | --- | --- |
| 启动控制 | 仅原生受控代码持有 DD Provider；只执行随包发布、动作固定的启动、诊断、停止与插件部署流程。进程控制继承 DeckClient 的稳定引用与 guest 文件锁 | 区分找不到 DD、授权撤销、Binder 断开、guest 依赖缺失；重连后重新确认实例 |
| 网页和审批 | WebView 只加载经 DD 验证的回环端点。先在 rc.5 验证上游 NotifyBridge 的 `/api/remote.mux`、pending 重放、取消和结算，再接原通知与悬浮球。审批关联引擎代次、会话和事件 ID | 回复仅在服务端确认后显示成功；进程重启后查 pending，对已过期事件撤通知；通知被拒仍可在会话中处理 |
| 进度与附件 | DD 插件补现有协议缺少的事件及文件传递，复用已有路由语义。进度用按会话游标的快照加增量，过期游标重取快照。文件用 Android URI 流传输，按传输 ID 写临时文件，完成后校验长度、摘要并原子发布。反向使用 Android 可读的 URI | 断线后重新订阅；重复事件去重；取消或超时清理残片，重名文件分配不同标识。界面只在 guest 已落盘后显示附件可用 |
| 浏览器与手机控制 | 上游插件依赖壳私有 `.native-control/control-v1.sock`。保留原生私有 socket、Rust 策略和执行点授权。由新壳向已配对的 guest 插件建立经单独认证的回环长连接，接收限定操作并在壳内转给原分发器。沿用会话、屏幕范围、取消和超时校验 | 每次新实例重新配对，断链取消在途操作。普通网页无原生桥，匿名浏览器隔离凭据。虚拟屏、真实屏各自核对授权 |
| 交互终端 | 复用 Console UI；会话在 DD 内分配 PTY，经认证通道收发字节、窗口尺寸、退出与信号。终端权限与该会话实际授权一致 | 断线可报告原终端状态，过期终端显示退出状态；Ctrl-C 仅影响前台作业 |

配对材料由原生壳通过已授权的 DD Provider 与 guest 私有目录交换。网页登录凭据与原生伴随通道凭据分开；后者限当前实例和用途。新壳只在私有存储保存必要状态，WebView 只对精确受信来源提供原生能力。调试导出过滤 token、模型密钥、聊天正文和附件内容。DD 持有会话、模型凭据、工作区和用户插件；壳持有系统授权、后台偏好和短期传输状态。卸载壳后可继续用原来的 DD 客户端。[上游桥边界](AGENTS/BRIDGE-API.md)

## 插件交付、升级与恢复

DD 模式随 APK 提供经过版本锁定的配套插件及清单，包含包名、版本、适配的 DSH/Cordis 范围和摘要。先在隔离的 rc.5 profile 验证插件加载、工具注册及真实调用，再启用到现有环境。通过 DD 的固定原生调用分块暂存插件包（单次载荷低于已测 Binder 限额），核对全部摘要后在 guest 私有目录安装到版本化目录。仅合并本壳管理的 profile 条目，写前记录原值，原子切换并保留上一代。需要重启 DSH 加载插件时等待任务空闲，经实例所有者操作。插件加载失败回退本壳的条目和目录；用户并发改动的条目显示差异，保留现场。安全模式禁用本壳插件，已有会话和用户插件保留。上游修复助手、配置导入导出适配这一范围，导入先预览影响项。在设置中提供“移除手机集成”，按清单恢复受管条目，再卸载 APK。用户若直接卸载 APK，DD 中的插件仍可能留存；伴随连接缺失时释放资源、允许普通 DSH 继续启动，另提供可在 DD 内执行的同清单移除入口。

更新应用 ID 时逐一核对 provider authority、文件分享、通知 PendingIntent、OAuth 回跳、Shizuku 和升级下载来源。自有签名放在仓库外；上游分发说明与第三方许可证随保留模块分发。

## 交付顺序

| 阶段 | 可独立体验的交付物 | 进入下一阶段的依据 |
| --- | --- | --- |
| A 无头客户端 | 双模式引导、按需快照、DD 冷启动、连接已有实例、原 WebView、工作区、后台设置、冲突诊断 | 无 root、KDE 空闲、自管与外部实例归属正确，真实 worker 操作原工作区；内置模式独立运行 |
| B 手机上完整完成任务 | rc.5 移动 UI、事件、审批、分享与文件回传、悬浮状态 | 拔线锁屏任务按时推进，通知回来只结算一次，Android 能打开最终产物 |
| C 功能对齐 | 浏览器、设备控制、虚拟屏、PTY、插件管理、撤销、修复、升级与回滚 | 对照上表逐项验收，拒绝可选权限时基础会话可用；内外屏与旋转通过 |
| D 可发布版本 | 独立签名的 ARM64 构建、脱敏诊断、升级与恢复说明 | 使用同一候选 APK 完成[测试计划](droiddeck-test-plan.md)，记录遗留限制和可复现证据 |

实施先在共享启动入口加入环境选择，再验证轻量包内置快照获取及安装，并在 DD 模式用隔离 3081 跑通原 WebView 和真实 worker。

### ARM64 验证构建入口（2026-12-02）

首次本地构建使用上游 v0.15.0-preview 的 ARM64 APK。设置 JAVA_HOME 为 JDK 17，并将 ANDROID_NDK_HOME 指向 27.0.12077973 的 NDK 根目录。prepare 脚本核对上游发布文件的 SHA-256，提取辅助库、快照元数据和手机控制插件。手机控制的 Rust 核心必须与本仓的 Kotlin 分发器一起构建。Android SDK 使用 Platform 36、Build Tools 35.0.0，以及完整 JDK 17。为 local.properties 设置 SDK 路径后执行：

```sh
mkdir -p artifacts
gh release download v0.15.0-preview -R kelai141/dsh-mobile-apk -p dsh-mobile-apk-v0.15.0-preview-arm64.apk -O artifacts/upstream-arm64.apk
python3 scripts/prepare-deck-inputs.py artifacts/upstream-arm64.apk
export RUSTUP_TOOLCHAIN=1.99.0
rustup toolchain install "$RUSTUP_TOOLCHAIN" --target aarch64-linux-android
node scripts/build-phone-control-native.mjs --abis arm64-v8a --ndk "$ANDROID_NDK_HOME" --out artifacts/deck-control-native
./gradlew -PdeckEdition=true :app:assembleDeckDebug :app:testDeckDebugUnitTest
```

调试包位于 `app/build/outputs/apk/deck/debug/app-deck-debug.apk`，使用本机 Android 调试签名，与旧验证壳独立。标准构建继续使用上游原有的 Rust 和快照流水线。DD 页进行 Provider 权限检查、原工作区 worker 检查、实例身份复核及回环 HTTP 检查，单独的 WebView 进程使用独立站点存储。此构建仍以 18 Fold 已验证的默认共享工作区为检查目标。当前守护复用探针的有限时长唤醒锁，空闲节电和完整上游插件桥继续按 B/C 阶段验证。

### 手装 DSH 的移动网页插件

18 Fold 上的独立 Node ARM64 安装使用 DSH 0.2.2-rc.5。与上游 v0.15.0-preview 内置环境共用移动布局的编译产物。从该版本 GitHub Release 的独立附件下载 `dsh-android-dsh-client-ui-responsive-0.3.3.tgz` 和 `dsh-android-dsh-host-web-compat-0.1.16.tgz`，在电脑用 `python3 scripts/deck-plugins/prepare.py <两个包所在目录>` 校验固定摘要并生成 `deck-web-plugins.tar.gz`。布局包原来只允许 rc.3，此适配版本针对 rc.5。网页兼容包仅注入浏览器兼容和剪贴板回退脚本，沿用 DSH 原有的目录浏览器。Android 原生附件、手机控制和系统通知另需原生桥。

在 guest 中用现有 DSH 的 HOME、PATH 和 DSH_HOME 执行 `bash install.sh /路径/deck-web-plugins.tar.gz /路径/mount.cjs`（两个脚本在 `scripts/deck-plugins/`）。安装器检查版本、备份当前两个配置文件，把包放在 guest 私有目录，同时登记 web profile 的依赖和 Cordis 插件。安装作用于使用该 profile 的 DSH 实例。只刷新页面前先保存未发送的输入。确认页面中的 `#dsh-deck-web-compat`、`style[data-plugin="snapshot-panels"]` 以及根节点 `data-dsh-incoming-draft-consumer="active"`。单有包文件不足以确认客户端已经加载。

撤销时，若安装后没有调整 profile，可从安装器打印的那个私有备份还原 `package.json` 和 `cordis.patch.yml`。若后来改过模型、主题或插件，先比较备份，只撤销两个 `@dsh-android` 依赖和带 `# DeepCode DroidDeck mobile UI` 注释的插入块。最后核对并移除这两个包的 profile 符号链接，重新打开网页检查工作区。备份可能包含原有用户配置，留在 guest 私有目录。

### 会话内的运行环境入口

逐项差异、隐藏原因与仓库归属见[移动插件的 DD 设置对照](../dsh-client-ui-responsive/README.zh.md#droiddeck-模式的设置项)。

打开侧栏里的账号菜单 → 设置 → 运行环境。此项属于 DSH 的一级 `settings.section`，位于「关于」与「通知」之间。「切换环境」打开原生环境选择，进入选择器时仍保留当前服务。切到另一环境时再处理受托管进程；外部进程由其所有者管理。

DD 引擎在原 profile 加载随 APK 交付的 `@dsh-android/deck-environment`。组件复用上游的设置行、Button 和 Switch。共用入口显示当前环境和切换按钮。DD 分支另有后台守护、本应用和 DroidDeck 的电池优化入口。Android 按应用设置电池策略，两个按钮分别打开对应设置。通知权限、系统通知设置和自检统一使用原版「通知」页。通用、通知、手机控制和开发者选项保留上游组件。在受管的移动布局 0.3.3 包内，对 DD 缺少后端的嵌套 Linux、原版 APK 更新、物理屏范围与部分虚拟屏设置、Root 控制和内置维护操作按能力隐藏；普通浏览器与内置模式仍走原注册路径。DD WebView 遵循上游 `window.androidBridge` 和来源校验，通过同 UID 私有 provider 访问主进程的偏好与系统状态。DSH Agent 调用手机控制工具所用的私有 socket 是另一条路径。

首次打开检查环境。再次启动时，底部显示当前检查；工作区框架绘制并通过 WebView 的 visual-state 回调后淡出。工作区、权限或页面启动错误回到相应引导步骤。内置沿用自己的引擎与存储，成功使用后再开复用轻量加载层。折叠屏按窗口宽度与系统 inset 排版。


### DD 会话中的 Android 工具

在 ARM64 的 web profile，DeepCode 用 `@dsh-android/deck-display-tools` 注册从锁定的上游 APK 提取的工具定义。DSH 会话权限仍由原插件核对，普通 shell 在 DD 运行。Android 侧通过 Shizuku 提供受支持的调用。主进程只监听回环地址，通过 Android Keystore 证书和独立随机凭据配对，转入同 UID 的原生控制 socket。DSH 在每次调用时读取当前配对，守护服务在进程重建后可重新配对。公开的浏览器地址只用于打开 DSH。

恢复时先在 DeepCode 中选择 DD 并启动一次。它负责更新 guest 的 Cordis 条目、工具代码与配对。原生库用 Android NDK r27（27.0.12077973）和本仓 Rust 代码构建。直接使用上游 APK 的旧控制库会导致建屏和毁屏已执行、回执却报错。切换包名后，Shizuku 服务校验自身路径时须使用实际 applicationId。配对文件在 guest 私有目录，备份说明和共享存储中都无需保存其内容。

设置、工具清单和支持范围见[设置与工具对照](../dsh-client-ui-responsive/README.zh.md#droiddeck-模式的设置项)。验收时区分 DSH 已注册、当前会话可用、设备真正执行三个层次，按[真机记录](droiddeck-test-plan.md)核对。

### 启动失败时从哪里恢复

引导按第一个失败的检查显示处理方法。以下为双环境启动器负责的范围，内置快照交给上游初始化后的步骤继续使用上游引导。

| 检查位置 | 失败的证据 | 给用户的动作 |
|---|---|---|
| DD 安装和版本 | 包不可见，或已安装但系统未登记 Agent Provider | 安装并打开一次 DD，或核对显示的版本和发布页。 |
| 系统授权 | 当前 DeepCode 包缺少 DUMP | 复制适用于当前包名的 ADB 授权命令，返回复检。 |
| 连接 DD | 已解析 Provider，获取连接却返回空 | 打开 DD，看到主页后返回；有小米自启动管理的机型另提供该页入口。此时应用无法仅凭空值确定厂商拒绝原因。 |
| DD 调试与协议 | commands 明确为 false；缺字段、类型错误、拒绝请求分别处理 | 前者打开 DD 的 Debugging tools，协议错误核对版本，服务明确拒绝时保留其返回信息。 |
| 容器命令 | DD 返回超时、非零退出，或启动锁正在使用 | 超时到 DD 核对响应，锁冲突稍等后重试，其他退出显示错误与退出码。 |
| Node 与 DSH 安装 | Node 路径无可执行文件或符号链接不匹配；DSH 入口或包信息不可读 | 在 DD 分别核对 Node 路径、node --version 和 dsh --version。 |
| 工作区与 worker | 工作区两侧路径缺失或指向不同目录、/dev/shm 不可写、worker 自检失败 | 显示对应目录或 worker 错误；保留用户的原工作区。 |
| 运行记录与插件 | 私有状态目录不可用、Android 工具桥初始化异常、插件文件/条目写入失败 | 检查对应目录、空间和同名配置；工具桥错误可重新进入应用。 |
| 实例与端口 | 多个实例、已有实例映射不同、端口被占、身份记录发生变化 | 核对原启动器、具体端口与实例归属，保存任务后处理冲突。 |
| 服务与 HTTP | 服务提前退出、等待链接超时、地址异常、HTTP 拒绝、连接异常 | 按错误读日志或复检当前链接。401/403 单列；DSH 正常的同源 303 可通过。 |
| WebView 与绘制 | WebView 初始化或桥失败、主页面网络错误、框架在时限内没有画出 | 显示 HTTP/加载错误，或提供当前 WebView 应用信息入口与重新检查。 |
| 内置快照 | 空间不足、网络或 HTTP 失败、长度或摘要不符、落盘失败 | 打开存储设置、检查 GitHub 网络或重新下载；完成校验才保存快照。 |

原生错误在页面上保留简短诊断，并隐藏会话 token 和工具配对材料。新增未知错误按正在执行的步骤归类，不从一条空值推断“应用未安装”或“权限未开”。

### DD 工作汇报

启动器把固定上游快照的会话事件与汇报投影模块装入 DD web profile。工作汇报携带会话、工具数、用时和最终回答摘要。guest 先将报告写入私有目录 ~/.local/state/dsh-deck-client/reports/，通过既有配对连接交给 DeepCode 的 NotifyStore 和 NotifyCenter。在 Android 处理并返回确认后移除待发送项；短暂断连使用退避重试。分类设置、前台抑制及脱敏使用内置模式的实现。更换运行中的 DSH 的插件后，在任务保存完成后重启受管 DSH 以加载。Android 工作汇报使用 dsh-report 渠道，守护服务使用 deck-agent 渠道。

18 Fold 上，系统冻结 DeepCode 时任务可以继续在 DD 内运行，工作汇报可能等到 DeepCode 解冻才发布。在 DSH 设置 → 运行环境 可查看两个应用各自的电池优化状态；在通知页和小米系统设置可分别检查工作汇报分类与锁屏展示。真机时间记录见 droiddeck-test-plan.md。

「DroidDeck 后台运行」由 DeepCode 前台服务发布，使用独立渠道 deck-agent 和固定 ID 3080。DeepCode 界面可见时以普通服务监护；退到后台或锁屏后升为前台服务并显示守护通知，返回应用时自动收起。已在后台时划掉，同一后台期间最多主动补发一次。第二次划掉会保留这个选择，直到重新进入应用再退出。划掉最近任务若触发小米清理进程，Android 重建前台服务时会要求重新挂出通知，这次也计入后台补发。补发使用静默标记，DSH 的十秒服务巡检不检查通知。通知里的「关闭后台运行」会关闭守护。

### 锁屏返回后当前对话的同步

DD WebView 从不可见回到前台时，运行环境插件在页面可见后调用 DSH 的 `connection.reconnect()`。DSH 替换原 WebSocket，重新订阅会话与任务状态，并从服务端补齐后台期间漏掉的记录。恢复发生在当前页面内，保留会话选择和输入框。此路径只在 DD 页面返回时触发；设置页的普通焦点刷新仍走原来的事件。
