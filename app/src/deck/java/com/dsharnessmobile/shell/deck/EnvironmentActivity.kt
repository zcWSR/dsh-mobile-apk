package com.dsharnessmobile.shell.deck

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.ViewGroup
import android.widget.*
import android.view.Gravity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.dsharnessmobile.shell.DeckLoadingView
import com.dsharnessmobile.shell.MainActivity
import com.dsharnessmobile.shell.R
import com.dsharnessmobile.shell.UiText
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.concurrent.Executors

class EnvironmentActivity : Activity() {
  private val prefs by lazy { getSharedPreferences("environment", MODE_PRIVATE) }
  private val worker = Executors.newSingleThreadExecutor()
  private var busy = false
  private var revisit = false
  private var loading: DeckLoadingView? = null
  private var choosingFromDeck = false
  private var endpoint: String? = null
  private var choosingFromBuiltin = false
  private var port = 0
  private var redraw: (() -> Unit)? = null
  private var progressText: TextView? = null
  private var generation = 0
  private val steps get() = listOf(t("查找 DroidDeck","Find DroidDeck"),t("授权 DeepCode","Authorize DeepCode"),
    t("开启 DD 调试工具","Enable DD debugging"),t("确认 DSH 和工作区","Check DSH and workspace"))

  private fun t(zh: String, en: String) = UiText.t(this, zh, en)
  private fun dp(n: Int) = (resources.displayMetrics.density*n+0.5f).toInt()
  private fun color(id: Int) = getColor(id)
  private fun rounded(bg: Int, radius: Int) = GradientDrawable().apply {
    setColor(color(bg)); cornerRadius=dp(radius).toFloat()
    setStroke(dp(1), color(R.color.ds_hairline))
  }
  private fun column() = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
  private fun label(value: String, size: Int, muted: Boolean=false) = TextView(this).apply {
    text=value; textSize=size.toFloat()
    setTextColor(color(if(muted) R.color.ds_text_secondary else R.color.ds_text_primary))
    setPadding(0,dp(4),0,dp(4))
  }
  private fun LinearLayout.action(text: String, primary: Boolean=false, block: () -> Unit) {
    addView(Button(this@EnvironmentActivity).apply {
      this.text=text; isAllCaps=false; minHeight=dp(if(primary) 52 else 48)
      setTextColor(color(if(primary) R.color.ds_text_on_accent else R.color.ds_text_primary))
      background=rounded(if(primary) R.color.ds_accent else R.color.ds_chip,16)
      setOnClickListener { block() }
    },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) })
  }
  private fun screen(title: String, detail: String, step: Int=-1, buttons: LinearLayout.()->Unit={}) {
    loading=null
    redraw={screen(title,detail,step,buttons)}
    val scroll = ScrollView(this).apply { setBackgroundColor(color(R.color.ds_bg)); isFillViewport=true; clipToPadding=false }
    ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
      val safe=insets.getInsets(deckSafeInsets or WindowInsetsCompat.Type.ime())
      scroll.setPadding(safe.left,safe.top,safe.right,safe.bottom)
      insets
    }
    val canvas=FrameLayout(this)
    val width=resources.configuration.screenWidthDp
    val wide=width>=700
    val outer=column().apply { setPadding(dp(if(wide) 28 else 20),dp(if(wide) 28 else 20),dp(if(wide) 28 else 20),dp(24)) }
    canvas.addView(outer,FrameLayout.LayoutParams(if(wide) dp(minOf(width-28,680)) else -1,-2,Gravity.CENTER_HORIZONTAL))
    scroll.addView(canvas)
    val brand=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
    brand.addView(ImageView(this).apply {setImageResource(R.drawable.ic_launcher_foreground)},dp(36),dp(36))
    brand.addView(label("DeepCode",19).apply {setPadding(dp(8),0,0,0);setTypeface(typeface,Typeface.BOLD)})
    outer.addView(brand)
    if(step in steps.indices) {
      val line=LinearLayout(this)
      for(i in steps.indices) line.addView(android.view.View(this).apply {
        background=rounded(if(i<=step) R.color.ds_accent else R.color.ds_chip,2)
      },LinearLayout.LayoutParams(0,dp(3),1f).apply { if(i>0) marginStart=dp(5) })
      outer.addView(line,LinearLayout.LayoutParams(-1,dp(3)).apply {topMargin=dp(22)})
      outer.addView(label(t("启动检查  ${step+1} / 4","Startup check  ${step+1} / 4"),14,true).apply {setPadding(0,dp(14),0,0)})
    }
    outer.addView(label(title,if(wide) 30 else 27).apply {setTypeface(typeface,Typeface.BOLD);setPadding(0,dp(18),0,dp(6))})
    progressText=label(detail,16,true).apply {setLineSpacing(dp(2).toFloat(),1f);setTextIsSelectable(true)}
    outer.addView(progressText)
    val actions=column()
    outer.addView(actions,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(14)})
    actions.buttons()
    setContentView(scroll)
  }

  @Suppress("DEPRECATION")
  override fun onCreate(saved: Bundle?) {
    super.onCreate(saved)
    configureDeckWindow(false)
    if(prefs.getString("backend",null)=="dd" && intent.action in setOf(Intent.ACTION_SEND,Intent.ACTION_VIEW)){
      Toast.makeText(this,t("此测试版尚未接入 DD 附件与外部链接。","DD file sharing and external links are not available in this test build."),Toast.LENGTH_LONG).show()
    }
    if(intent.getBooleanExtra("pickFromBuiltin",false) && callingActivity?.packageName==packageName) {
      choosingFromBuiltin=true;selectMode();return
    }
    intent.getStringExtra("pageError")?.let { reason ->
      showFailure(StartupCheck.fromWire(intent.getStringExtra("pageCheck").orEmpty(), StartupCheck.PAINT),reason,3);return
    }
    when(prefs.getString("backend",null)) {
      "dd" -> if(intent.getBooleanExtra("manageEnvironment",false)) selectFromDeck() else guide()
      "builtin" -> if(intent.getBooleanExtra("manageEnvironment",false) && com.dsharnessmobile.shell.EngineService.isUserShutdownPersisted(this)) selectMode() else builtin()
      else -> selectMode()
    }
  }
  override fun onNewIntent(next: Intent) { super.onNewIntent(next);setIntent(next)
    if(!busy && prefs.getString("backend",null)=="dd") {
      if(next.getBooleanExtra("manageEnvironment",false)) selectFromDeck() else guide()
    }
  }
  override fun onConfigurationChanged(config: Configuration) { super.onConfigurationChanged(config);redraw?.invoke() }
  override fun onStart() { super.onStart(); DeckGuardNotice.activityChanged(this,true) }
  override fun onStop() { DeckGuardNotice.activityChanged(this,false); super.onStop() }
  override fun onResume(){super.onResume();if(revisit && !busy){revisit=false;if(prefs.getString("backend","")=="builtin") builtin() else guide()}}
  override fun onDestroy(){generation++;worker.shutdownNow();super.onDestroy()}
  private fun selectFromDeck() { choosingFromDeck=true; selectMode() }
  private fun selectMode() {
    generation++;revisit=false
    screen(t("选择运行环境","Choose an environment"),t("两个环境分别保存会话、设置和工作区。","Each environment keeps its own sessions, settings and workspace.")) {
      action(t("使用 DroidDeck","Use DroidDeck"),true){
        when {
          choosingFromBuiltin -> {setResult(RESULT_OK);finish()}
          choosingFromDeck -> finish()
          else -> {prefs.edit().putString("backend","dd").apply();guide()}
        }
      }
      action(t("使用内置环境","Use built-in environment")){
        if(choosingFromBuiltin) {finish()} else if(choosingFromDeck) {
          val external=prefs.getBoolean("external",true)
          if(external) leaveDeck(true) else AlertDialog.Builder(this@EnvironmentActivity)
            .setMessage(t("切换会停止本应用托管的 DSH。请先保存进行中的任务。","Switching stops the DSH managed by this app. Save active tasks first."))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(t("继续切换","Continue")){_,_->leaveDeck(false)}.show()
        } else {prefs.edit().putString("backend","builtin").apply();builtin()}
      }
    }
  }
  private fun builtin() {
    val available=try { BuiltinArchive.available(this) } catch(e:Exception) {
      showFailure(StartupCheck.ARCHIVE_SAVE,e.message,-1);return
    }
    if(available) {
      val next=Intent(intent).apply { component=ComponentName(this@EnvironmentActivity,MainActivity::class.java);selector=null }
      startActivity(next);finish();return
    }
    screen(t("准备内置环境","Set up built-in environment"), t("首次需下载 160.4 MiB 的 ARM64 快照。请预留至少 1.1 GiB 可用空间。","Download the 160.4 MiB ARM64 snapshot. Allow at least 1.1 GiB of free space.")){
      action(t("下载并初始化","Download and initialize"),true){download()}
      action(t("返回环境选择","Choose environment")){selectMode()}
    }
  }
  private fun download(){
    if(busy)return
    busy=true;screen(t("正在下载内置环境","Downloading runtime"),"0%")
    worker.execute {
      try {
        BuiltinArchive.download(this) { p->runOnUiThread {progressText?.text="$p%"} }
        runOnUiThread {if(!isDestroyed){busy=false;builtin()}}
      }catch(e:Exception){runOnUiThread {if(!isDestroyed){
        busy=false;showFailure((e as? StartupFailure)?.check ?: StartupCheck.ARCHIVE_DOWNLOAD,e.message,-1)
      }}}
    }
  }
  private fun launchOutside(next: Intent?) {
    if(next==null){Toast.makeText(this,t("请手动打开页面，返回后点重新检查。","Open the page manually, then recheck."),Toast.LENGTH_LONG).show();return}
    try {revisit=true;startActivity(next)} catch (e: RuntimeException){if(e !is ActivityNotFoundException && e !is SecurityException)throw e;revisit=false;Toast.makeText(this,t("请手动打开对应设置。","Open the settings manually."),Toast.LENGTH_LONG).show()}
  }
  private fun openDD()=launchOutside(packageManager.getLaunchIntentForPackage("com.droiddeck.launcher"))
  private fun showProviderUnavailable() {
    val autoStart = Intent("miui.intent.action.OP_AUTO_START").setPackage("com.miui.securitycenter")
    val hasAutoStartSettings = autoStart.resolveActivity(packageManager) != null
    val detail = if (hasAutoStartSettings) t(
      "已检测到控制接口，但系统未建立连接。先打开 DroidDeck，看到主页后返回 DeepCode，会自动重新检查。如果每次退出后都遇到这个问题，请在自启动管理中允许 DroidDeck 自启动。",
      "The control provider is installed, but the connection failed. Open DroidDeck, wait for its home screen, then return here to recheck automatically. If this recurs after closing the app, allow DroidDeck in Autostart settings."
    ) else t(
      "已检测到控制接口，但系统未建立连接。打开 DroidDeck，看到主页后返回 DeepCode，会自动重新检查。",
      "The control provider is installed, but the connection failed. Open DroidDeck, wait for its home screen, then return here to recheck automatically."
    )
    screen(t("无法连接 DroidDeck","Couldn’t connect to DroidDeck"),detail,2){
      action(t("打开 DroidDeck","Open DroidDeck"),true){openDD()}
      if (hasAutoStartSettings) action(t("打开自启动管理","Open Autostart settings")){launchOutside(autoStart)}
      retryRow(this)
    }
  }
  private fun showFailure(check:StartupCheck, raw:String?, step:Int) {
    val detail=diagnosticText(raw)
    val guidance=t(check.helpZh,check.helpEn) + (if(detail.isEmpty()) "" else "\n\n"+detail)
    val archive=step<0
    screen(t(check.zh,check.en),guidance,step){
      when(check.recovery){
        Recovery.DROIDDECK -> action(t("打开 DroidDeck","Open DroidDeck"),true){openDD()}
        Recovery.WEBVIEW -> {
          val pkg=runCatching {android.webkit.WebView.getCurrentWebViewPackage()?.packageName}.getOrNull()
          if(pkg!=null) action(t("查看 WebView 应用信息","WebView app details")){
            launchOutside(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$pkg")))
          }
        }
        Recovery.STORAGE -> action(t("打开存储设置","Storage settings"),true){
          launchOutside(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
        }
        else -> Unit
      }
      if(archive){
        action(t("重新下载","Retry download"),check.recovery!=Recovery.STORAGE){download()}
        action(t("返回环境选择","Choose environment")){selectMode()}
      }else retryRow(this)
    }
  }
  private fun retryRow(row: LinearLayout) {
    row.action(t("重新检查","Recheck")){guide()}
    row.action(t("返回环境选择","Choose environment")){ selectMode() }
  }
  private fun stage(title:String,detail:String,step:Int) {
    if(!prefs.getBoolean("enteredDD",false)){ screen(title,detail,step);return }
    redraw=null
    val overlay=loading ?: DeckLoadingView(this,detail).also { loading=it;setContentView(it) }
    overlay.update(detail)
  }
  private fun guide() {
    if(busy)return
    endpoint=null
    val dd="com.droiddeck.launcher"
    val info=try{packageManager.getPackageInfo(dd,0)}catch(_:PackageManager.NameNotFoundException){null}
    if(info==null || packageManager.resolveContentProvider("$dd.agent",0)==null){
      screen(if(info==null)t("安装 DroidDeck","Install DroidDeck") else t("检查 DroidDeck 版本","Check DroidDeck version"),
        if(info==null)t("设备上未检测到 DroidDeck。安装后打开一次，再回到这里检查。","Install DroidDeck and open it once before returning here.") else t("已安装 DroidDeck ${info.versionName}，但系统未登记其 Agent 控制接口。请核对安装版本。","DroidDeck ${info.versionName} is installed, but its Agent provider is not registered. Check the installed build."),0){
          action(t("查看 DroidDeck 发布页","View DroidDeck releases"),true){launchOutside(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/Droid-Deck/DroidDeck/releases")))}
          retryRow(this)
      };return
    }
    if(checkSelfPermission(Manifest.permission.DUMP)!=PackageManager.PERMISSION_GRANTED){
      val command="adb shell pm grant $packageName android.permission.DUMP"
      screen(t("用电脑为 DeepCode 授权","Authorize DeepCode from your computer"),
        t("连接 USB 调试，在电脑上执行以下命令，再返回或点重新检查。","Connect with USB debugging, run this command on your computer, then recheck."),1){
        addView(label(command,16).apply {setTextIsSelectable(true)})
        action(t("复制授权命令","Copy command"),true){getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ADB",command))}
        action(t("查看电脑操作","Computer instructions")){
          AlertDialog.Builder(this@EnvironmentActivity).setMessage(t("在电脑执行 adb devices。若显示 unauthorized，在手机上确认允许 USB 调试。再执行已复制的命令。","Run adb devices. If unauthorized, approve USB debugging on the phone. Then run the copied command.")).setPositiveButton(android.R.string.ok,null).show()
        };retryRow(this)
      };revisit=true;return
    }
    val round=++generation
    busy=true
    var waiting=StartupCheck.ACCESS
    Handler(Looper.getMainLooper()).postDelayed({
      if(round==generation && busy && !isDestroyed && !isFinishing){
        screen(t("启动检查仍在等待","Startup check is still running"), t(waiting.helpZh,waiting.helpEn),if(waiting==StartupCheck.ACCESS)2 else 3){
          action(t("打开 DroidDeck","Open DroidDeck"),true){openDD()}
          action(t("退出检查","Leave check")){finish()}
        }
      }
    },65_000)
    fun update(block:()->Unit)=runOnUiThread {if(round==generation && !isDestroyed && !isFinishing)block()}
    stage(t("检查 DD 调试接口","Checking DD debugging"),t("正在读取 DroidDeck 的控制状态。","Reading DroidDeck access state."),2)
    worker.execute {
      var failedStep=2
      var current=StartupCheck.ACCESS
      try {
        DeckClient(this).use { client ->
          val access=client.call("access",null)
          if(access.opt("commands") !is Boolean) throw StartupFailure(StartupCheck.PROTOCOL,"access: missing commands")
          if(!access.getBoolean("commands")){
            update {busy=false;screen(t("开启 DD 调试工具","Enable DD debugging"),"DroidDeck → Setup → Developer → Debugging tools",2){
              action(t("打开 DroidDeck","Open DroidDeck"),true){openDD()};retryRow(this)
            }};return@execute
          }
          failedStep=3
          current=StartupCheck.GUEST
          update {waiting=StartupCheck.GUEST;stage(t("检查 DSH 和工作区","Checking DSH and workspace"),t("正在验证路径映射并运行 DSH worker。","Validating mapped storage and running the DSH worker."),3)}
          val r=client.execute("start")
          if(r.optString("worker").isEmpty()) throw StartupFailure(StartupCheck.WORKER,"worker: missing pwd")
          current=StartupCheck.INSTANCE
          val verification=client.execute("status")
          val url=r.optString("url")
          if(url.isEmpty()) throw StartupFailure(StartupCheck.ENDPOINT,"start: missing url")
          if(r.optInt("pid")<=0 || verification.optInt("pid")!=r.optInt("pid") || verification.optString("url")!=url) throw StartupFailure(StartupCheck.INSTANCE,"PID/link changed")
          val uri=Uri.parse(url)
          if(!trustedEndpoint(uri)) throw StartupFailure(StartupCheck.ENDPOINT,"start: invalid endpoint")
          current=StartupCheck.HTTP
          val c=URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
          try {
            c.connectTimeout=3000
            c.readTimeout=5000
            c.instanceFollowRedirects=false
            val status=c.responseCode
            if(!acceptedSessionResponse(status,java.net.URI(url),c.getHeaderField("Location")))
              throw StartupFailure(StartupCheck.http(status),"HTTP $status")
          }
          finally{c.disconnect()}
          update {busy=false;endpoint=url;port=uri.port
            prefs.edit().putBoolean("external",r.optBoolean("external")).apply()
            prefs.edit().putInt("port",port).putString("runtimeInfo",r.optJSONObject("runtime")?.toString()).apply()
            if(prefs.getBoolean("supervise",true)) DeckKeepService.start(this,port)
            openPage()

          }
        }
      }catch(e:DeckClient.ProviderUnavailableException){
        update {busy=false;showProviderUnavailable()}
      }catch(e:Exception){
        if(e is SecurityException && checkSelfPermission(Manifest.permission.DUMP)!=PackageManager.PERMISSION_GRANTED) {
          update {busy=false;guide()}
          return@execute
        }
        val failed=(e as? StartupFailure)?.check ?: current
        update {busy=false;showFailure(failed,e.message ?: e.javaClass.simpleName,failedStep)}
      }
    }
  }
  private fun leaveDeck(external:Boolean) {
    if(busy)return
    stopService(Intent(this,DeckKeepService::class.java))
    endpoint=null;busy=true
    worker.execute {
      try {
        if(!external) DeckClient(this).use { client ->
          val r=client.execute("stop");check(!r.has("error")) {r.optString("error")}
        }
        runOnUiThread { if(!isDestroyed){
          busy=false
          choosingFromDeck=false;prefs.edit().putString("backend","builtin").apply()
          startActivity(Intent(this,EnvironmentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
          finish()
        } }
      } catch(e:Exception){runOnUiThread {if(!isDestroyed){busy=false;guide()}}}
    }
  }
  private fun openPage(){
    val url=endpoint?:return
    if(Build.VERSION.SDK_INT<28){screen(t("当前 Android 版本不支持 DD 网页","Android version unsupported"),t("DD 模式需要 Android 9 或更新版本。可以返回选择其他运行环境。","DD requires Android 9 or newer. Return to choose another runtime."),3){action(t("返回环境选择","Choose environment"),true){selectFromDeck()}};return}
    prefs.edit().putBoolean("enteredDD",true).apply()
    val sessionKey = com.dsharnessmobile.shell.NotifyCenter.EXTRA_TARGET_SESSION
    startActivity(Intent(this,DeckPageActivity::class.java).putExtra("endpoint",url)
      .putExtra(sessionKey,intent.getStringExtra(sessionKey)))
    overridePendingTransition(0,0)
    finish()
  }
}
