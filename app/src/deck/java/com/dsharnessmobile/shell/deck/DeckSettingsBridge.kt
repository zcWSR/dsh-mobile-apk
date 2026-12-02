package com.dsharnessmobile.shell.deck

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.webkit.JavascriptInterface
import com.dsharnessmobile.shell.*

/** The upstream bridge implements common calls. Only callbacks wired for the DD backend are published. */
internal class DeckSettingsBridge(private val activity:DeckPageActivity, private val trusted:()->Boolean) {
  private fun call(method:String, arg:String?=null,value:Boolean=false):String {
    check(trusted())
    val uri=Uri.parse("content://"+activity.packageName+".deck-settings")
    return requireNotNull(activity.contentResolver.call(uri,method,arg,Bundle().apply {putBoolean("value",value)})?.getString("result"))
  }
  private fun launch(intent:Intent):Boolean {
    if(intent.resolveActivity(activity.packageManager)==null)return false
    activity.runOnUiThread { activity.startActivity(intent) }
    return true
  }
  private val upstream=AndroidBridge(onPickRequest={},onKeepScreen={},onNotify={_,_->},
    isTrustedTopFrame=trusted,onGetSystemDark={activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES},
    onGetUiLanguage={call("language")},onSetUiLanguage={call("setLanguage",it)},
    onGetImmersiveMode={call("immersive").toBoolean()},onSetImmersiveRequest={
      val on=call("setImmersive",value=it).toBoolean()
      activity.runOnUiThread { ImmersiveMode.apply(activity,on) }
    },
    onGetNotifySetting={call("notifications",it)},onSetNotifySetting={k,v->call("setNotification",k,v)},
    onNotifySelfCheck={call("notificationCheck")},onNotifySendTest={call("testNotifications").toInt()},
    onOpenNotifyAppSettings={launch(NotifyCenter.appSettingsIntent(activity))},
    onOpenNotifyChannelSettings={launch(NotifyCenter.channelSettingsIntent(activity,it))},
    onOpenExternalLink={ExternalLinks.open(activity,it)},onOpenShizukuManager={ExternalLinks.openShizukuManager(activity)},
    onReloadWebUI={activity.runOnUiThread {activity.reloadWorkspace()}},
    onGetScreenScope={call("deviceScope")},onA11yStatus={call("deviceAccessibility")},
    onRequestShizukuPermission={call("requestShizuku")},onResetShizukuConnection={call("resetShizuku")},
    onVdisplayStatus={call("deviceDisplay")},onShizukuStatus={call("deviceShizuku")},
    onOpenA11ySettings={launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));Unit},
    onRuntimeEnvironment={call("state")},onOpenRuntimeEnvironment={activity.runOnUiThread { activity.openChooser() }})
  @JavascriptInterface fun version()=upstream.version()
  @JavascriptInterface fun getSystemDark()=upstream.getSystemDark()
  @JavascriptInterface fun getUiLanguage()=upstream.getUiLanguage()
  @JavascriptInterface fun setUiLanguage(mode:String)=upstream.setUiLanguage(mode)
  @JavascriptInterface fun getImmersiveMode()=upstream.getImmersiveMode()
  @JavascriptInterface fun setImmersiveMode(on:Boolean)=upstream.setImmersiveMode(on)
  @JavascriptInterface fun getNotifySetting(key:String)=upstream.getNotifySetting(key)
  @JavascriptInterface fun setNotifySetting(key:String,on:Boolean)=upstream.setNotifySetting(key,on)
  @JavascriptInterface fun notifySelfCheck()=upstream.notifySelfCheck()
  @JavascriptInterface fun notifySendTest()=upstream.notifySendTest()
  @JavascriptInterface fun openNotifyAppSettings()=upstream.openNotifyAppSettings()
  @JavascriptInterface fun openNotifyChannelSettings(id:String)=upstream.openNotifyChannelSettings(id)
  @JavascriptInterface fun runtimeEnvironment()=upstream.runtimeEnvironment()
  @JavascriptInterface fun openRuntimeEnvironment()=upstream.openRuntimeEnvironment()
  @JavascriptInterface fun hasAllFilesAccess()=upstream.hasAllFilesAccess()
  @JavascriptInterface fun reloadWebUI()=upstream.reloadWebUI()
  @JavascriptInterface fun getDevLogEnabled()=call("getLog").toBoolean()
  @JavascriptInterface fun setDevLogEnabled(on:Boolean){call(if(on) "enableLog" else "disableLog")}
  @JavascriptInterface fun openExternalLink(key:String)=upstream.openExternalLink(key)
  @JavascriptInterface fun openShizukuManager()=upstream.openShizukuManager()
  @JavascriptInterface fun getScreenScope()=upstream.getScreenScope()
  @JavascriptInterface fun a11yStatus()=upstream.a11yStatus()
  @JavascriptInterface fun shizukuStatus()=upstream.shizukuStatus()
  @JavascriptInterface fun requestShizukuPermission()=upstream.requestShizukuPermission()
  @JavascriptInterface fun resetShizukuConnection()=upstream.resetShizukuConnection()
  @JavascriptInterface fun vdisplayStatus()=upstream.vdisplayStatus()
  @JavascriptInterface fun rootGrantState()=call("deviceRoot")
  @JavascriptInterface fun openA11ySettings()=upstream.openA11ySettings()
  @JavascriptInterface fun deckRuntimeInfo()=call("runtimeInfo")
  @JavascriptInterface fun setDeckSupervision(on:Boolean)=call(if(on) "enable" else "disable")
  @JavascriptInterface fun openDeckPowerSettings(deck:Boolean):Boolean {
    check(trusted())
    val pkg=if(deck) "com.droiddeck.launcher" else activity.packageName
    val uri=Uri.fromParts("package",pkg,null)
    if(!deck && !activity.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(pkg) &&
        launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,uri))) return true
    return launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri))
  }
}
