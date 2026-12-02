# dsh-client-ui-responsive

[English README](README.md)

> **dsh-mobile 生态** · [dsh-mobile-apk](https://github.com/kelai141/dsh-mobile-apk)（壳 APK）· [dsh-shell-termux](https://github.com/kelai141/dsh-shell-termux)（shell）· [dsh-host-web-compat](https://github.com/kelai141/dsh-host-web-compat)（浏览器兼容）· [dsh-mobile](https://github.com/kelai141/dsh-mobile)（协调仓库，private）

DeepSeek Harness Web UI 的 **Android 移动适配层**。

**0.2.0 起「去 fork」**：0.1.14 之前本插件用自研的移动版 AppFrame 替换上游
`ui-layout`；上游 0.1.5 把 `ui-layout` 变成了布局服务中枢（`ctx.layout`、键控
`main` 面板槽、右栏 track/fullscreen 汇报），ui-conversation / ui-sidebar /
ui-sidebar-right 都挂在它上面——继续 fork 就得每个版本复刻一遍 API 面。现在改为
保留上游框架，只补手机需要的那一层。

## 做什么

| 面 | 内容 |
|---|---|
| 手机形态（<768px） | 纯 CSS 覆盖上游框架：左栏变离屏抽屉、中栏占满框架、右栏沿用上游自带的全屏滑入（同一 768px 阈值）、拖拽手柄让位 |
| 抽屉入口 | `shell.overlay` 顶栏一个开关（手机上 rail 已离屏；不往 composer 行加控件） |
| 原生「打开方式」 | `extension` 带的压缩包/二进制标签类型；文档预览的「暂时无法预览」提示下补「在外部应用打开」药丸按钮（含音频），横竖屏共用。预览所有者提供已解析路径，经既有壳桥唤起 Android 系统选择器。旧会话头部目录入口已退役。 |
| 输入区 | 系统栏/输入法 inset、窄屏控件行宽度上限、弹出面板宽高与水平钳制、手机 Enter 守卫，以及回形针上拉来源菜单。菜单只复用上游已有的隐藏多选 file input：“上传附件”临时设为 `*/*`，“上传图片”临时设为 `image/*`；同步 input focus 不会抢先还原 filter，SAF 结算后才还原，仍走上游 draft/upload 链路。 |
| 浏览器与范围 | 「文件」右栏把原生 BrowserHost 工作台注册为与工作区文件同级的入口；开发者选项卡片「屏幕与 Shizuku 控制」拥有 `virtual-only` / `real-only` / `all` 的开放屏幕范围选择器，模型没有写入面。 |
| 外部打开/分享 | 消费端创建空白临时会话，仅在 Session scope 已在场后 claim opaque 来件元数据，并通过上游 composer/upload 链路加入一个未发送的通用 file attachment。绝不生成 `@路径` 消息，进程重启后不恢复草稿。 |
| 壳侧界面 | 开发者选项页、Android 显示设置行、导出结果弹窗、主题桥、键盘边界 |
| 0.1.5 一并退役 | 框架 fork、重复的 ThemePresenter、注入的「上传图片」「导出调试日志」菜单项、图片选择桥、以及遮蔽上游附件按钮的 CSS |

## DroidDeck 模式的设置项

适用于 DeepCode 双环境套壳的 DD 版本。本次基线为 ARM64 DSH 0.2.2-rc.5 和移动插件 0.3.3。打开侧栏的账号菜单，进入「设置」。下表记录 2026-12-02 的适配，以手机安装包的行为为准。

| 设置位置 | DD 版的改动 | 实际作用或尚缺的接口 |
|---|---|---|
| 运行环境 → 切换环境 | 新增一级入口，与「通知」「手机控制」同级，取代早期「内置插件」下的页签 | 打开原生选择器，可选 DroidDeck 或内置环境。此项两个模式共用。 |
| 运行环境 → 后台守护 | DD 专属开关 | DeepCode 定期检查 DSH，仅恢复自己托管的实例。打开应用时收起守护通知，退后台或锁屏时静默显示。同一轮后台划掉后最多主动补发一次。小米划掉最近任务导致服务重建时，会重新显示一条。关闭守护后 DSH 可继续运行。 |
| 运行环境 → 本应用电池优化、DroidDeck 电池优化 | 两条 DD 专属入口，原名「套壳电池优化」「DroidDeck 电池设置」 | 分别读取两个包的 Android 电池优化豁免状态并打开对应系统页。小米的「无限制」由用户在系统中设置。 |
| 通知 | 复用原版。移除「运行环境」里重复的「系统通知」行 | 通知分类、前台提醒策略、系统通知设置、自检、测试通知沿用 Android 通知桥。DD 的任务完成事件使用同一「工作汇报」分类、内容格式和前台提醒策略。DD 守护的常驻通知使用另一渠道，可分别设置。 |
| 通用设置 | 保留原页 | 语言、沉浸模式走套壳设置桥；网页布局及侧栏手势沿用移动插件。 |
| 手机控制 → 无障碍通道、Shizuku 授权 | 保留原版系统入口与状态，恢复 Shizuku 的显式「请求授权」和「重置链接」 | 主进程持有 Shizuku 连接，授权由系统管理器确认；用户未授权时可以查看状态。无障碍的「解锁受限设置」仍未接 DD。 |
| 手机控制 → 高级设置与诊断 | 恢复原版子页中的虚拟屏状态、Shizuku 状态、刷新和连接维护 | 可单独读取 Android 端状态。Agent 已有销毁工具。此页的画面入口、手动销毁按钮与调用审计另行接入。 |
| 开发者选项 → 刷新界面、日志 | 保留原版按钮及开关 | 刷新当前 DD WebView；日志开关读写套壳的真实偏好。 |
| 开发者选项 → 重启、关闭、打开控制台 | DD 当前隐藏 | DD 启动器已有受托管实例的启停接口。仍需对接页面确认、停机后守护行为，以及外部实例的归属。原控制台启动内置快照的 shell；DD 控制台需连接 guest 终端。 |
| 开发者选项 → 悬浮球、新悬浮入口形态 | DD 当前隐藏 | 原面板需要接入 DD 的任务事件、审批和停止操作。Android 悬浮权限本身不能提供这些数据。 |
| 开发者选项 → 配置导入导出、运行时缓存、文件直达临时工作区 | DD 当前隐藏 | 要分别定位 DD 的活动 profile、可清理的缓存，以及分享到 DD 的临时文件。原版按钮面向内置环境的路径和文件接口。 |
| 手机控制 → 屏幕访问范围、虚拟屏设置、Root 权限 | DD 当前隐藏 | DD 工具当前接受 virtual-1，创建时可指定大小与密度。浮窗设置、物理屏范围选择和独立 Root 授权仍未接入。 |
| 应用更新、Linux 环境 | DD 隐藏原版入口 | 原更新器获取上游 APK。此 fork 如需自更新，要使用自己的发布产物和签名。原 Linux 入口安装套壳内的另一套 Linux；DD 容器由 DroidDeck 管理。 |

**Shizuku 首次授权**

先在 Shizuku 确认服务已运行，再到 DeepCode 的「设置 → 手机控制 → Shizuku 授权 → 请求 Shizuku 授权」。系统管理器会询问「要允许 DeepCode 使用 Shizuku 吗？」。选择「始终允许」后，回到套壳查看状态，必要时点「刷新状态」。申请由 DeepCode 发起，首次操作无需从 Shizuku 空列表中添加应用。

DSH 终端和 Agent 的普通 Bash 命令在 DroidDeck 的 Linux 环境执行。Shizuku 授权由 Android 端的 DeepCode 使用。完全访问会话通过原插件工具名调用；具体操作还要满足 Android 上当前测出的能力，建屏后首次探测约需一个 10 秒周期。

| 上游手机控制工具 | DD 模式 |
|---|---|
| `android_screen_list`、`android_device_info`、`android_privilege_status` | 查询设备、屏幕和授权。 |
| `android_vdisplay_create`、`android_vdisplay_status`、`android_vdisplay_destroy`、`android_app_launch` | 在本壳创建的 virtual-1 上运行，按屏幕代次检查目标。 |
| `android_ui_dump`、`android_ui_detail`、`android_ui_click`、`android_ui_input`、`android_ui_scroll`、`android_ui_swipe`、`android_ui_global` | 控件和手势以虚拟屏的实时支持为准。global 在这里提供 back。 |
| `android_screenshot`、`android_read_region` | 作用于 virtual-1。要在对话中交付图片，需要 DSH 附件服务和支持图片输入的模型。 |
| `android_shell_exec`、`android_env_prepare` | 前者只接受工具说明列出的九条 Android 只读查询。后者使用上游的动画准备及还原机制。 |
| `android_root_exec`、`android_termux_channel_exec`、`android_web_dump` | DD 未接入。依次属于独立 Root 授权、内置 Termux 和宿主自有 WebView 的 DOM。 |

这里统计的是手机控制插件的 21 个工具。独立的 `dsh-android-browser`、`dsh-android-file-open` 和 `dsh-android-linux-env` 有各自的宿主协议；DD 手机控制插件的安装不会自动注册这些包。

早期版本点击申请后可能同时出现官方授权框和“请求 Shizuku 授权失败”。按钮现在按管理器是否收到请求返回结果，授权与连接另行回读。已显示授权且连接的设备无需重置或重新授权。

**源码与维护位置**

- 原版设置界面属于 [kelai141/dsh-client-ui-responsive](https://github.com/kelai141/dsh-client-ui-responsive)。上游 [kelai141/dsh-mobile-apk](https://github.com/kelai141/dsh-mobile-apk) 是 Android 套壳仓，也包含该插件的源码副本。本文件就在 APK 仓的副本中。
- 本项目的 DD 改动维护在 [zcWSR/dsh-mobile-apk](https://github.com/zcWSR/dsh-mobile-apk) 工作区。独立的小插件 `@dsh-android/deck-environment` 注册「运行环境」，通知和手机控制等页仍属于原移动插件。对应实现见[运行环境页](../app/src/deck/assets/environment-tab.js)、[版本校验与显示条件](../app/src/deck/assets/install-environment-tab.cjs)、[DD 网页桥](../app/src/deck/java/com/dsharnessmobile/shell/deck/DeckSettingsBridge.kt)和[主进程设置接口](../app/src/deck/java/com/dsharnessmobile/shell/deck/DeckSettingsProvider.kt)。
- DD 启动时对受管的 0.3.3 浏览器产物做摘要校验后再适配。更新移动插件时，应对照新版组件、桥方法和安装路径重新验收。设备验证记录见[双环境测试计划](../docs/droiddeck-test-plan.md)。

## 右侧面板气泡标签

可用窗口小于 768 CSS 像素时，右侧面板以当前标题和右上角三点按钮替代常驻横向标签。展开后的胶囊标签沿用原标签的顺序、名称、图标、状态和关闭入口。点击标签后自动收起；直接上下滑动滚动列表，长按 400ms 后拖动在原分栏内排序。Alt 加上下方向键也能排序，方向键/Home/End 移动焦点，Delete 关闭标签，Escape 或 Android 返回先收起气泡。

宽窗口保留上游横向标签和主副面板并排能力。跨越断点只撤换导航节点，不移动或卸载原标签内容。列表高度受面板、安全区和可视视口限制；原生 BrowserHost 在气泡展开及收起动画期间仅隐藏显示层，结束后恢复同一页面。

排序依赖移动端补丁链 `sidebar-bubble-reorder-B1` 提供的 `sidebarRight.reorderIn(session, tab, before)`。它复用原 `placeTab`/`focusTab` 动作，保留活动标签，拒绝失效会话、浮动页和跨分栏目标。补丁随协调仓及 APK 镜像一起交付；开发热推须同时更新它和本插件。

验证入口：[气泡交互测试](tests/sidebar-bubbles.spec.ts)、[原生浏览器显示层测试](tests/native-browser-presentation.spec.ts)；设备端使用 APK 仓的 `scripts/verify-sidebar-bubbles.mjs`。

## 安装与挂载

**1. 打包**进 web profile 的 `node_modules`（模式见 dsh-shell-termux）。

**2. 在 profile 的 `cordis.patch.yml` 里 insert**——`ui-layout` 保持启用：

```yaml
- insert:
    - id: ui-responsive
      name: '@dsh-android/dsh-client-ui-responsive'
- id: open-in-app
  disabled: true
- id: ui-open-in-app
  disabled: true
```

**3. 重启**并核对名册（`window.__DSH_BOOT__` 同时含 `ui-layout` 与本插件）。

## 契约锚点

手机形态只锚定 DOM 事实，不锚 CSS Module 哈希类名；事实由本插件自己发布：

| 事实 | 写入方 | 消费方 |
|---|---|---|
| `html[data-dsh-mobile-form]` | `mobile/form-marker.ts`（镜像 `(max-width: 767px)`） | 所有注入样式表 |
| `[data-dsh-frame]` | 同上（由上游 `[data-rightbar-col]` 反查） | `mobile-form.css.ts`、键盘边界 |
| `html[data-dsh-modal-open]`、`[data-dsh-settings-dialog]` | 同上 | 设置页重排 |
| `[data-dsh-mobile-topbar]` | `mobile/MobileChrome.tsx` | 弹出面板几何守卫 |

样式依赖的上游属性：`data-sidebar-collapsed`、`data-rightbar-col`、
`data-rightbar-panel="fullscreen"`、`data-sidebar-right-toggle`、
`data-conversation-header-corner`。

## 构建

```sh
npm install          # @deepseek-ai/* 固定版本以 package.json 为准
npm run typecheck
npm run build        # tsc（lib/types）+ tsdown（lib/client.js 浏览器包）
npx vitest run
```

浏览器包走 `__ModuleLoader__.load` 契约；对活服务器做探活前必须重新构建
（注册表提供的是 `lib/client.js`，不是源码）。

## 许可

MIT。派生自 `@deepseek-ai/dsh-client-ui-layout`（MIT，© 2026 DeepSeek）——见 NOTICE。
设计说明：`docs/design.md`。
