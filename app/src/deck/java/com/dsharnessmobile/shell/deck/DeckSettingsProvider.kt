package com.dsharnessmobile.shell.deck

import android.content.*
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.app.NotificationManager
import com.dsharnessmobile.shell.*
import org.json.JSONObject

/** The main process owns preferences. The isolated WebView asks the same UID for state. */
class DeckSettingsProvider : ContentProvider() {
  override fun onCreate() = true
  override fun call(method:String, arg:String?, extras:Bundle?):Bundle {
    val app=requireNotNull(context)
    if (method == "guardVisibility") {
      DeckGuardNotice.visibility(requireNotNull(arg),requireNotNull(extras?.getString("instance")),extras.getBoolean("started"))
      return Bundle.EMPTY
    }
    val prefs=app.getSharedPreferences("environment",Context.MODE_PRIVATE)
    check(prefs.getString("backend","")=="dd")
    val power=app.getSystemService(PowerManager::class.java)
    val result=when(method){
      "state","enable","disable" -> {
        if(method!="state") {
          val enabled=method=="enable"
          val port=prefs.getInt("port",0)
          require(port in 3080..3081)
          prefs.edit().putBoolean("supervise",enabled).apply()
          if(enabled) DeckKeepService.start(app,port) else app.stopService(Intent(app,DeckKeepService::class.java))
        }
        JSONObject().put("mode","dd").put("supervise",prefs.getBoolean("supervise",true))
          .put("notifications",app.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
          .put("battery",power.isIgnoringBatteryOptimizations(app.packageName))
          .put("ddBattery",power.isIgnoringBatteryOptimizations("com.droiddeck.launcher")).toString()
      }
      "getLog","enableLog","disableLog" -> {
        if(method!="getLog") DevLogControl.setEnabled(app,method=="enableLog")
        DevLogControl.isEnabled(app).toString()
      }
      "deviceAccessibility" -> DeviceControlService.statusJson(app)
      "deviceScope" -> ScreenScopePrefs.current(app).wire
      "deviceDisplay" -> VdisplayController.status(app).apply {
        if (optString("state") == "ready") {
          put("guidance", UiText.t(app,
            "Android 端已具备建屏条件。DD 的完全访问会话可通过 android_vdisplay_create 创建虚拟屏。",
            "Android is ready. A DD session with full access can create a virtual screen with android_vdisplay_create."))
        }
      }.toString()
      "deviceShizuku" -> {
        ShizukuTransport.kickBind(app)
        ShizukuTransport.status(app).toString()
      }
      "requestShizuku" -> ShizukuTransport.requestPermission(app).toString()
      "resetShizuku" -> ShizukuTransport.resetConnection(app).toString()
      "deviceRoot" -> RootGrant.state(app, RootGrant.channelUidNow(app)).put("ok",true).toString()
      "runtimeInfo" -> prefs.getString("runtimeInfo","{}") ?: "{}"
      "notifications" -> NotifyCenter.settingsSnapshot(app).put("key",arg.orEmpty()).toString()
      "setNotification" -> NotifyCenter.applySetting(app,arg.orEmpty(),extras?.getBoolean("value")==true).toString()
      "notificationCheck" -> NotifyCenter.selfCheck(app).toString()
      "testNotifications" -> NotifyCenter.sendTestAll(app).toString()
      "language" -> AppLanguage.mode(app)
      "setLanguage" -> AppLanguage.setMode(app,arg.orEmpty())
      "immersive" -> ImmersiveMode.isEnabled(app).toString()
      "setImmersive" -> {
        val on=extras?.getBoolean("value")==true
        app.getSharedPreferences(ImmersiveMode.PREFS,Context.MODE_PRIVATE).edit().putBoolean(ImmersiveMode.KEY_IMMERSIVE,on).apply()
        on.toString()
      }
      else -> throw IllegalArgumentException("Unknown preference")
    }
    return Bundle().apply { putString("result",result) }
  }
  override fun query(uri:Uri,projection:Array<out String>?,selection:String?,args:Array<out String>?,order:String?):Cursor?=null
  override fun getType(uri:Uri):String?=null
  override fun insert(uri:Uri,values:ContentValues?):Uri?=null
  override fun update(uri:Uri,values:ContentValues?,selection:String?,args:Array<out String>?):Int=0
  override fun delete(uri:Uri,selection:String?,args:Array<out String>?):Int=0
}
