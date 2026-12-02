package com.dsharnessmobile.shell.deck

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.*
import com.dsharnessmobile.shell.R
import com.dsharnessmobile.shell.UiText
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DeckKeepService : Service() {
  private val executor=Executors.newSingleThreadScheduledExecutor()
  @Volatile private var stopped=false
  private val client by lazy { DeckClient(this) }
  private lateinit var wake: PowerManager.WakeLock
  private var paired=false
  private var nextRecovery=0L
  override fun onBind(intent:Intent?)=null
  override fun onCreate(){
    super.onCreate()
    val mgr=getSystemService(NotificationManager::class.java)
    val title=UiText.t(this,"DroidDeck 后台运行","DroidDeck supervision")
    mgr.createNotificationChannel(NotificationChannel(DeckGuardNotice.channel,title,NotificationManager.IMPORTANCE_LOW))
    DeckGuardNotice.attached(this)
    wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"DeepCode:DD")
    wake.setReferenceCounted(false)
    executor.scheduleWithFixedDelay(::tick,1,10,TimeUnit.SECONDS)
  }
  override fun onStartCommand(intent:Intent?,flags:Int,id:Int):Int{
    if(intent?.action=="stop"){
      getSharedPreferences("environment",MODE_PRIVATE).edit().putBoolean("supervise",false).apply()
      stopSelf();return START_NOT_STICKY
    }
    DeckGuardNotice.serviceStarted(intent?.action=="foreground-start",intent==null)
    return START_STICKY
  }
  private fun responds(port:Int):Boolean{
    val c=URL("http://127.0.0.1:$port/").openConnection(Proxy.NO_PROXY) as HttpURLConnection
    return try{c.connectTimeout=1500;c.readTimeout=1500;c.instanceFollowRedirects=false;c.responseCode==401}
    catch(_:java.io.IOException){false}finally{c.disconnect()}
  }
  private fun tick(){
    val pref=getSharedPreferences("environment",MODE_PRIVATE)
    if(stopped || !pref.getBoolean("supervise",true) || pref.getString("backend","")!="dd"){stopSelf();return}
    val port=pref.getInt("port",0);if(port !in setOf(3080,3081)){stopSelf();return}
    try {
      wake.acquire(90_000L)
      if(responds(port)){
        if (!paired) paired=client.execute("pair").optBoolean("paired")
        return
      }
      client.call("state",null)
      if(!responds(port) && !pref.getBoolean("external",true) && SystemClock.elapsedRealtime()>=nextRecovery){
        nextRecovery=SystemClock.elapsedRealtime()+60_000
        val result=client.execute("start")
        if(result.has("url") && !result.optBoolean("external"))pref.edit().putInt("port",result.getInt("port")).apply()
      }
    }catch(_:Exception){client.close()}
  }
  override fun onTaskRemoved(rootIntent:Intent?) { DeckGuardNotice.taskRemoved(); super.onTaskRemoved(rootIntent) }
  override fun onDestroy(){
    DeckGuardNotice.detached(this)
    stopped=true;executor.execute {client.close();if(wake.isHeld)wake.release()};executor.shutdown()
    stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()
  }
  companion object {
    fun start(context:Context,port:Int){
      context.getSharedPreferences("environment",MODE_PRIVATE).edit().putInt("port",port).apply()
      val service = Intent(context,DeckKeepService::class.java)
      if (DeckGuardNotice.background) context.startForegroundService(service.setAction("foreground-start"))
      else context.startService(service)
    }
  }
}
