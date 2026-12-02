package com.dsharnessmobile.shell.deck

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.webkit.*
import android.net.Uri
import android.content.Intent
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.dsharnessmobile.shell.*

internal fun trustedEndpoint(uri: Uri?) = uri != null && uri.scheme == "http" &&
  uri.host == "127.0.0.1" && uri.userInfo == null && uri.port in setOf(3080, 3081)

class DeckPageActivity : Activity() {
  private var page: WebView? = null
  private var overlay: DeckLoadingView? = null
  @Volatile private var currentTrusted=false
  private var syncOnResume=false
  private var painted=false
  internal fun reloadWorkspace() { if(currentTrusted) page?.reload() }
  internal fun openChooser() {
    startActivity(Intent(this,EnvironmentActivity::class.java).putExtra("manageEnvironment",true))
  }
  private fun failure(check:StartupCheck,reason:String) {
    if(isFinishing || isDestroyed || painted)return
    startActivity(Intent(this,EnvironmentActivity::class.java).putExtra("pageError",diagnosticText(reason)).putExtra("pageCheck",check.name))
    finish()
  }
  private fun awaitPaint(view:WebView) {
    if (painted || isFinishing || isDestroyed || !currentTrusted) return
    view.evaluateJavascript("!!(document.querySelector('[data-dsh-frame]') && document.querySelector('button'))") { ready ->
      if (isFinishing || isDestroyed || painted) return@evaluateJavascript
      if(ready=="true") view.postVisualStateCallback(0,object:WebView.VisualStateCallback(){
        override fun onComplete(requestId:Long) {
          if(!currentTrusted || painted || isFinishing || isDestroyed)return
          painted=true; overlay?.dismiss(); overlay=null
          intent.getStringExtra(NotifyCenter.EXTRA_TARGET_SESSION)?.let { openReport(view,it,0) }
          android.util.Log.i("DeckStartup","DSH frame painted; fading loading surface")
        }
      }) else view.postDelayed({awaitPaint(view)},120)
    }
  }
  private fun openReport(view:WebView, session:String, attempt:Int) {
    if (!currentTrusted || isFinishing || isDestroyed) return
    val id = org.json.JSONObject.quote(session)
    view.evaluateJavascript("typeof window.__dshOpenSession === 'function' && window.__dshOpenSession($id)") { result ->
      if (result != "true" && attempt < 20) view.postDelayed({openReport(view,session,attempt+1)},250)
      else if (result != "true") android.widget.Toast.makeText(this,
        UiText.t(this,"无法打开这条汇报的会话","Could not open the reported session"),android.widget.Toast.LENGTH_SHORT).show()
    }
  }
  override fun onStart() { super.onStart(); DeckGuardNotice.activityChanged(this,true) }
  override fun onStop() {
    syncOnResume = currentTrusted && painted
    DeckGuardNotice.activityChanged(this,false)
    super.onStop()
  }
  override fun onResume() {
    super.onResume()
    if(currentTrusted) {
      page?.evaluateJavascript("window.dispatchEvent(new Event('deck-settings-changed'))",null)
      if (syncOnResume) page?.evaluateJavascript("window.dispatchEvent(new Event('deck-workspace-resume'))",null)
    }
    syncOnResume=false
  }
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    configureDeckWindow(true)
    val address = intent.getStringExtra("endpoint")?.let(Uri::parse)
    if (!trustedEndpoint(address)) { failure(StartupCheck.ENDPOINT,"WebView: invalid endpoint"); return }
    if (Build.VERSION.SDK_INT < 28) { failure(StartupCheck.WEBVIEW,"Android 9+"); return }
    val initial = requireNotNull(address)
    if (!configured) { WebView.setDataDirectorySuffix("droiddeck"); configured = true }
    val frame = FrameLayout(this)
    val web = try { WebView(this) } catch (e:RuntimeException) { failure(StartupCheck.WEBVIEW,e.javaClass.simpleName);return }
    page = web.apply {
      settings.userAgentString += " DeepCodeDeck/DroidDeck"
      settings.javaScriptEnabled = true
      settings.domStorageEnabled = true
      settings.allowFileAccess = false
      settings.allowContentAccess = false
      val origin="http://127.0.0.1:${initial.port}"
      if(BridgeOriginGuard.install(this,listOf(origin))) {
        addJavascriptInterface(DeckSettingsBridge(this@DeckPageActivity){currentTrusted},"androidBridge")
      } else {
        failure(StartupCheck.WEBVIEW,UiText.t(this@DeckPageActivity,"当前 Android WebView 无法初始化设置桥，请更新 WebView 后重试。","Update Android WebView to initialize the settings bridge."))
        return
      }
      webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
          return !trustedEndpoint(req.url) || req.url.port != initial.port
        }
        override fun onPageStarted(view:WebView,url:String,icon:android.graphics.Bitmap?) {
          val uri=Uri.parse(url)
          currentTrusted=trustedEndpoint(uri) && uri.port==initial.port
        }
        override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError) {
          if(request.isForMainFrame) failure(StartupCheck.HTTP,error.description.toString())
        }
        override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,error:WebResourceResponse) {
          if(request.isForMainFrame) failure(StartupCheck.http(error.statusCode),"HTTP ${error.statusCode}")
        }
        override fun onPageFinished(view: WebView, url: String) {
          awaitPaint(view)
          ViewCompat.getRootWindowInsets(frame)?.let { pushInsets(view, it) }
        }
      }
      frame.addView(this)
      loadUrl(initial.toString())
    }
    ViewCompat.setOnApplyWindowInsetsListener(frame) { _, insets ->
      page?.let { pushInsets(it, insets) }
      insets
    }
    overlay=DeckLoadingView(this,UiText.t(this,"正在绘制 DSH 工作区","Drawing the DSH workspace")).also {frame.addView(it)}
    setContentView(frame)
    frame.postDelayed({if(!painted) failure(StartupCheck.PAINT,UiText.t(this,"已连接 DSH，但工作区未在 45 秒内绘制。","Connected to DSH, but the workspace did not render within 45 seconds."))},45_000)
  }
  private fun pushInsets(view: WebView, insets: WindowInsetsCompat) {
    val safe = insets.getInsets(deckSafeInsets)
    val density = resources.displayMetrics.density
    fun css(value: Int) = BottomInsetPolicy.pxToCssPx(value, density)
    val bottom = BottomInsetPolicy.channels(safe.bottom,
      insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures()).bottom, density)
    val values = mapOf("system-top" to css(safe.top), "system-left" to css(safe.left),
      "system-right" to css(safe.right), "system-bottom" to bottom.system, "navbar-bottom" to bottom.navBar)
    val script = values.entries.joinToString(";") { (key, value) ->
      "document.documentElement.style.setProperty('--dsh-android-$key','${value}px')"
    }
    view.evaluateJavascript(script, null)
  }
  override fun onDestroy() { currentTrusted=false; page?.stopLoading(); page?.destroy(); super.onDestroy() }
  private companion object { var configured = false }
}
