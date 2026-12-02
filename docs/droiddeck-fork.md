# DeepCode DroidDeck 版维护入口

这个分支用同一个 ARM64 APK 提供 DroidDeck（DD）和内置环境。18 Fold 的日用组合是 DroidDeck 0.7.11、guest 里的 DSH 0.2.2-rc.5、Android 包 `my.phone.dshdeck`。在 DSH 侧栏账号菜单打开「设置 → 运行环境」可以切换。选择 DD 后，普通命令和工作区由 DD 提供，手机控制权限由 Android 上的 DeepCode 持有。

## 与主线的差异

2026-12-02 从最初实测的 `1178216` 变基到上游 [b3198b5](https://github.com/kelai141/dsh-mobile-apk/commit/b3198b5b4f5ced38785915c385f05183e13acbf3)，包含上游对 ARM64 目录打开标志和本应用属主 socket/FIFO 的修复。以下是本分支在该提交之上的改动。

| 范围 | 分支行为 | 维护入口 |
| --- | --- | --- |
| 构建与更新 | `-PdeckEdition=true` 启用独立包名、ARM64 flavor 和本机调试签名，原生控制库从本仓 Rust 源码构建。APK 只携带所需辅助库、元数据和插件。选择内置时按固定摘要获取快照，关闭原版 APK 自动更新入口以免覆盖错包。 | [Gradle](../app/build.gradle.kts)、[素材准备](../scripts/prepare-deck-inputs.py)、[内置快照](../app/src/deck/java/com/dsharnessmobile/shell/deck/BuiltinArchive.kt) |
| 选择与启动 | 首次选择后端，按项检查 DD 可见性、DUMP、DD 调试开关及 guest 中的 DSH 和工作区。通过 DD Provider 无头启动或复用受支持的实例。按已选模式路由开机、服务和下次启动。启动失败回到对应检查步骤。 | [Android 接入代码](../app/src/deck/java/com/dsharnessmobile/shell/deck/)、[guest 启动逻辑](../app/src/deck/assets/deck-engine.js) |
| 界面与设置 | 正常启动时加载层等到 DSH 工作区绘制才淡出。DD 使用单独的 WebView 进程和受信页面桥，沿用上游设置组件。内外屏按窗口 inset 布局，从主进程恢复沉浸式状态栏偏好。解锁后补齐同一会话的完成状态并保留草稿。 | [网页 Activity](../app/src/deck/java/com/dsharnessmobile/shell/deck/DeckPageActivity.kt)、[设置及工具逐项对照](../dsh-client-ui-responsive/README.zh.md#droiddeck-模式的设置项) |
| 后台与通知 | DeepCode 守护 DD 中的 DSH，前台收起守护通知，退后台静默显示，同一轮划掉后最多主动补一次。真实工作汇报沿用上游投影、通知分类及前台偏好，冻结后可补投。 | [守护服务](../app/src/deck/java/com/dsharnessmobile/shell/deck/DeckKeepService.kt)、[守护通知](../app/src/deck/java/com/dsharnessmobile/shell/deck/DeckGuardNotice.kt)、[报告插件](../app/src/deck/assets/deck-work-reports.js) |
| Android 能力 | guest 中的 DSH 工具经配对通道调用 DeepCode 的 Android 控制后端。实际包名用于私有目录属主校验，修复 Shizuku 申请回执和虚拟屏定位。DD 支持的建屏、启动、控件、截图操作及限制列在工具对照中。 | [原生适配](../app/src/deck/java/com/dsharnessmobile/shell/deck/DeckDisplayTools.kt)、[桥协议](AGENTS/BRIDGE-API.md)、[执行地图](AGENTS/EXECUTION-MAP.md) |

## DSH 里的插件改哪里

**DD 适配的源码与安装配方都在这个 APK fork。** 设置按钮和 Android 桥随同一版壳更新。换机或重置时从下面的文件重建；guest 中已安装的 JS 和配置是运行副本。

| DSH 加载的包（均在 `@dsh-android` 下） | 来源以及修改位置 | 何时进入环境 |
| --- | --- | --- |
| `deck-environment` | [设置组件](../app/src/deck/assets/environment-tab.js)和[包生成、Cordis 注册及菜单适配](../app/src/deck/assets/install-environment-tab.cjs) | DD 和内置共用切换入口，DD 增加守护、电池选项及网页连接恢复 |
| `deck-display-tools` | [准备脚本](../scripts/prepare-deck-inputs.py)从锁定的上游 APK 取手机控制工具定义，接入[本机配对传输](../app/src/deck/assets/display-connector.js) | DD 启动时写入 web profile，执行时由 Android 端检查能力 |
| `deck-work-reports` | 同一准备脚本取上游通知投影，[DD 报告插件](../app/src/deck/assets/deck-work-reports.js)负责在 guest 保存待投递项 | DD 启动时注册，交给 DeepCode 的工作汇报渠道投递 |
| `dsh-client-ui-responsive`、`dsh-host-web-compat` | 上游 Release 的两个固定版本包，由[适配与安装脚本](../scripts/deck-plugins/)校验、适配并挂到 rc.5。DD 菜单的条件显示写在上表的注册脚本中；本仓[移动插件目录](../dsh-client-ui-responsive/)保存上游源码镜像、桥类型和设置文档。 | 新建或重置的 DD profile 需单独安装一次，然后启动 DD 模式；日常覆盖安装沿用原 profile |

默认 guest profile 为 `~/.dsh/profiles/web`。先看 `cordis.patch.yml` 的插件条目，再看 `node_modules/@dsh-android/` 下的包。两个手装插件链接至 `~/.local/share/dsh-deck/plugins/` 内按内容摘要存放的版本；安装器把原 profile 配置备份为 `profile-before.*`。配对和待发报告由 guest 私有目录 `~/.local/state/dsh-deck-client/` 管理，恢复后由壳重新配对。

## 重建和同步

1. 按[ARM64 构建步骤](droiddeck-integration.md#arm64-验证构建入口2026-12-02)准备固定的 APK 输入、JDK、Rust 和 NDK。日用 Release 用 `./gradlew -PdeckEdition=true :app:assembleDeckRelease :app:testDeckReleaseUnitTest` 构建，然后执行 `adb install -r app/build/outputs/apk/deck/release/app-deck-release.apk`。Deck 的 Release 与 Debug 使用同一个本机 Android 签名，以便保留原应用数据覆盖安装。请在换电脑时保管并迁移原密钥。Release 关闭应用调试，版本名沿用上游。
2. 新建 guest 时，按[手装移动网页插件](droiddeck-integration.md#手装-dsh-的移动网页插件)准备两个 release 包并在 guest 注册，随后从 DeepCode 启动 DD。原有 DSH、工作区、模型配置由 DD 管理。
3. 以后同步，在干净的本地分支执行 `git fetch upstream main`、`git rebase upstream/main`。复查属主修复、启动和设置桥、上游手机工具和通知投影。更换 APK 或插件输入版本时，同时复核固定摘要、适配脚本的源码匹配及 DSH 版本。
4. 按构建类型跑 `:app:testDeckReleaseUnitTest` 或 `:app:testDeckDebugUnitTest`、`node scripts/check-bridge-symmetry.mjs`、`node scripts/check-code-map.mjs` 和 `node --test scripts/deck-plugins/resume.test.cjs`。在手机覆盖安装后核对签名、APK 摘要、DD 工作区绘制和设置桥。测试引擎、通知或网页恢复的改动时再跑相应的[真机用例](droiddeck-test-plan.md)。

[接入设计与故障引导](droiddeck-integration.md)保留最初的目标和阶段划分。[设备验收记录](droiddeck-test-plan.md)按时间记载已验证的行为。小米冻结 DeepCode 时，已有任务能在 DD 中完成，工作汇报可能延迟到解锁后补投。十分钟锁屏、通知、会话恢复和折叠屏的测量条件均可在记录中查到。
