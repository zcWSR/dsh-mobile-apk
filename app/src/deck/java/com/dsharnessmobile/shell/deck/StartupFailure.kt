package com.dsharnessmobile.shell.deck

import java.io.IOException

internal enum class Recovery { RETRY, DROIDDECK, WEBVIEW, STORAGE, DOWNLOAD }

internal enum class StartupCheck(val zh: String, val en: String, val helpZh: String, val helpEn: String,
                                val recovery: Recovery = Recovery.RETRY) {
  ACCESS("无法读取 DD 调试状态", "Cannot read DD access state", "打开 DroidDeck，确认调试工具已启用，再返回复检。", "Open DroidDeck, check Debugging tools, then return.", Recovery.DROIDDECK),
  PROTOCOL("控制接口返回了无法解析的结果", "Unrecognized control response", "确认 DroidDeck 版本支持 Agent 接口，再重试。", "Check that this DroidDeck version supports the Agent interface.", Recovery.DROIDDECK),
  GUEST("DD 未能执行容器命令", "Guest command failed", "打开 DroidDeck 检查 Linux 初始化状态。具体返回值见下方。", "Check Linux initialization in DroidDeck and inspect the returned error below.", Recovery.DROIDDECK),
  GUEST_TIMEOUT("DD 容器命令超时", "Guest command timed out", "打开 DD 确认容器有响应，返回后复检。", "Open DD and check that the guest responds, then return.", Recovery.DROIDDECK),
  LOCK("另一个启动操作正在进行", "Another startup operation is running", "等当前操作结束，再点重新检查。", "Wait for the current operation to finish, then recheck."),
  NODE("找不到可执行的 DD Node", "DD Node executable unavailable", "在 DD 中核对 /usr/local/bin/node 是否指向已安装的 /opt/node-*/bin/node，再运行 node --version。", "Check the /usr/local/bin/node link to /opt/node-*/bin/node and run node --version in DD.", Recovery.DROIDDECK),
  DSH_INSTALL("无法读取 DSH 安装文件", "Cannot read DSH installation", "在同一套 DD Node 环境运行 dsh --version，检查 DSH 安装目录和文件权限。", "Run dsh --version with the same DD Node installation and check its files and permissions.", Recovery.DROIDDECK),
  STATE("无法读写 DD 启动记录", "Cannot access DD runtime state", "在 DD 中检查 ~/.local/state/dsh-deck-client 的权限和剩余空间。", "Check permissions and free space for ~/.local/state/dsh-deck-client in DD.", Recovery.DROIDDECK),
  WORKSPACE("原工作区映射检查失败", "Workspace mapping check failed", "核对 /root/Storage/Documents/deepseek-harness/default-workspace 与 Android 的 Documents/deepseek-harness/default-workspace 是否可访问且指向同一目录。", "Verify that the DD and Android paths to Documents/deepseek-harness/default-workspace refer to the same directory.", Recovery.DROIDDECK),
  SHM("共享内存目录无法写入", "Shared memory is not writable", "在 DD 中检查 /dev/shm 的映射及写权限。", "Check the /dev/shm mapping and write permissions in DD.", Recovery.DROIDDECK),
  WORKER("DSH 工作进程自检失败", "DSH worker check failed", "路径预检已通过。请在 DD 中核对 Node、DSH 依赖和工作进程返回的错误。", "The path check passed. Inspect the worker error and the Node and DSH dependencies in DD.", Recovery.DROIDDECK),
  PLUGINS("无法准备 DD 的 DSH 插件", "DSH plugin setup failed", "检查 ~/.dsh/profiles/web 的写权限，以及 cordis.patch.yml 是否已有同名自定义项。", "Check write access to ~/.dsh/profiles/web and conflicting entries in cordis.patch.yml.", Recovery.DROIDDECK),
  PAIRING("Android 工具桥初始化失败", "Android tool bridge setup failed", "重新打开 DeepCode 后复检。若仍失败，请保留下方错误以便检查本机工具桥。", "Reopen DeepCode and recheck. Keep the diagnostic below if it recurs."),
  CONFLICT("检测到多个 DSH 实例", "Multiple DSH instances detected", "在原启动器确认正在使用的实例；保存任务后，只保留一个使用该数据目录的服务。", "Identify the active instance in its launcher. Save work before stopping duplicate services.", Recovery.DROIDDECK),
  BINDS("已有实例的路径映射已变化", "Existing instance has different mappings", "在原启动器保存任务并重新启动该实例，再返回复检。", "Save work and restart the instance from its owner to pick up the new mappings.", Recovery.DROIDDECK),
  PORT("DSH 端口被其他服务占用", "DSH port already in use", "在原启动器确认下方端口属于哪个服务，处理冲突后再试。", "Identify the owner of the port below and resolve the conflict in its launcher.", Recovery.DROIDDECK),
  INSTANCE("无法核对 DSH 实例身份", "Cannot verify DSH instance", "已有实例可能正在退出或切换。请重新检查，持续失败时查看原启动器的状态。", "Recheck after the instance settles. If it persists, inspect the original launcher."),
  START("DSH 服务启动失败", "DSH service failed to start", "在 DD 检查 DSH 的启动日志和工作区权限。", "Check DSH startup logs and workspace permissions in DD.", Recovery.DROIDDECK),
  EXITED("DSH 在就绪前退出", "DSH exited before it was ready", "查看 ~/.local/state/dsh-deck-client 的本次启动日志，按首个错误处理后重试。", "Inspect the latest startup log in ~/.local/state/dsh-deck-client, fix the reported error and retry.", Recovery.DROIDDECK),
  READY("等待 DSH 本地服务就绪超时", "DSH readiness timed out", "服务未在限时内同时给出可用链接和端口。可先重新检查，再查看原启动器日志。", "Recheck for the link and listener, then inspect the launcher's log if the timeout persists."),
  ENDPOINT("DSH 返回了意外的服务地址", "Unexpected DSH endpoint", "确认服务使用本机 127.0.0.1 的 3080 或 3081 端口，再重新检查。", "Verify the service uses loopback on port 3080 or 3081, then recheck."),
  HTTP("DSH 本地网页连接失败", "Cannot connect to DSH locally", "复检本地服务是否仍在运行。下方保留连接错误或 HTTP 状态。", "Recheck the local service. The connection error or HTTP status is shown below."),
  AUTH("DSH 拒绝当前会话链接", "DSH rejected the session link", "重新检查以读取当前实例的链接，再次失败时核对原启动器中的实例。", "Recheck to obtain the current link, then verify the instance in its launcher."),
  WEBVIEW("Android WebView 未能初始化", "Android WebView initialization failed", "在系统中启用或更新当前 WebView 提供程序，再回到 DeepCode。", "Enable or update the active Android WebView provider and return.", Recovery.WEBVIEW),
  PAINT("DSH 工作区未完成绘制", "DSH workspace did not render", "重新加载页面。若仍卡住，请检查移动网页插件和 WebView 版本。", "Reload the workspace and check the mobile web plugin and WebView version if it persists.", Recovery.WEBVIEW),
  ARCHIVE_SPACE("内置快照可用空间不足", "Insufficient space for the snapshot", "至少预留 1.1 GiB 内部存储，再下载。", "Free at least 1.1 GiB of internal storage before downloading.", Recovery.STORAGE),
  ARCHIVE_DOWNLOAD("内置快照下载失败", "Snapshot download failed", "确认手机可以访问 GitHub Releases 后重试。下方显示网络错误或 HTTP 状态。", "Check access to GitHub Releases and retry. See the network error or HTTP status below.", Recovery.DOWNLOAD),
  ARCHIVE_VERIFY("内置快照校验失败", "Snapshot verification failed", "下载内容的大小或摘要与当前版本不符。请重新下载完整快照。", "The size or checksum differs from this release. Download the complete archive again.", Recovery.DOWNLOAD),
  ARCHIVE_SAVE("内置快照无法保存", "Cannot save the built-in snapshot", "检查应用内部存储剩余空间后重试。", "Check available internal storage, then retry.", Recovery.STORAGE);

  companion object {
    fun fromWire(code: String, fallback: StartupCheck) = entries.find { it.name == code } ?: fallback
    fun http(status: Int) = if (status == 401 || status == 403) AUTH else HTTP
  }
}

internal class StartupFailure(val check: StartupCheck, detail: String) : IOException(detail)

/** DSH accepts the token with HTTP 303 and lets the WebView follow its session cookie. */
internal fun acceptedSessionResponse(status: Int, endpoint: java.net.URI, location: String?): Boolean {
  if (status in 200..299) return true
  if (status !in setOf(301,302,303,307,308) || location.isNullOrBlank()) return false
  val next = runCatching { endpoint.resolve(location) }.getOrNull() ?: return false
  return next.scheme == endpoint.scheme && next.host == endpoint.host &&
    next.port == endpoint.port && next.rawUserInfo == null
}

internal fun diagnosticText(message: String?): String = message.orEmpty()
  .replace(Regex("(?i)(token=)[^\\s&]+"), "$1…")
  .let { if (it.contains("displayEndpoint") || it.contains("BEGIN CERTIFICATE") || it.contains("\"certificate\"")) "" else it.take(330) }
