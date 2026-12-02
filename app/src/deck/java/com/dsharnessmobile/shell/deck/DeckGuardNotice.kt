package com.dsharnessmobile.shell.deck

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.dsharnessmobile.shell.UiText

/** State is owned by the main process. Both DD Activities report their visibility here. */
internal object DeckGuardNotice {
  const val id = 3080
  const val channel = "deck-agent"
  private val main = Handler(Looper.getMainLooper())
  private val visible = mutableMapOf<String,String>()
  private var owner: DeckKeepService? = null
  @Volatile var background = true
    private set
  private var promoted = false
  private var used = false
  private val enteredBackground = Runnable {
    if (visible.isEmpty()) {
      background = true
      showBackground()
    }
  }

  fun activityChanged(activity:Activity, started:Boolean) {
    val key = activity.javaClass.simpleName
    val instance = System.identityHashCode(activity).toString()
    val data = android.os.Bundle().apply { putBoolean("started",started); putString("instance",instance) }
    activity.contentResolver.call(Uri.parse("content://"+activity.packageName+".deck-settings"),"guardVisibility",key,data)
  }

  fun visibility(key:String, instance:String, started:Boolean) {
    main.post {
      if (started) {
        main.removeCallbacks(enteredBackground)
        if (background) used = false
        visible[key] = instance
        background = false
        hideInForeground()
      } else if (visible[key] == instance) {
        visible.remove(key)
        // Activity handoff and rotation can stop one DD screen before the next starts.
        if (visible.isEmpty()) main.postDelayed(enteredBackground,400)
      }
    }
  }

  fun attached(service:DeckKeepService) {
    owner = service
    promoted = false
    used = false
  }
  fun serviceStarted(foregroundRequired:Boolean, restarted:Boolean) {
    if (background || foregroundRequired) showBackground()
    if (background && restarted) used = true
    if (!background) hideInForeground()
  }
  private fun showBackground() {
    val service = owner ?: return
    if (!promoted) {
      service.startForeground(id,build(service))
      promoted = true
    }
  }
  private fun hideInForeground() {
    val service = owner ?: return
    if (promoted) {
      service.stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE)
      promoted = false
    }
  }
  fun detached(service:DeckKeepService) {
    if (owner===service) { owner=null; promoted=false }
  }
  fun taskRemoved() {
    main.removeCallbacks(enteredBackground)
    visible.clear()
    background = true
    if (promoted) restore("task-removed") else showBackground()
  }
  fun dismissed() {
    // Let NotificationManager finish removing the old record before querying it.
    main.postDelayed({ restore("swipe") },250)
  }
  private fun restore(reason:String) {
    val service = owner ?: return
    val prefs = service.getSharedPreferences("environment",Context.MODE_PRIVATE)
    if (!background || !promoted || used || prefs.getString("backend","")!="dd" || !prefs.getBoolean("supervise",true)) return
    val manager = service.getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return
    if (manager.activeNotifications.any { it.id == id && it.tag == null }) return
    service.startForeground(id, build(service))
    used = true
    Log.i("DeckGuardNotice","restored reason=$reason id=$id")
  }
  fun build(context:Context):Notification {
    val flags = PendingIntent.FLAG_IMMUTABLE
    val open = PendingIntent.getActivity(context,0,Intent(context,EnvironmentActivity::class.java),flags)
    val off = PendingIntent.getService(context,1,Intent(context,DeckKeepService::class.java).setAction("stop"),flags)
    val swipe = PendingIntent.getBroadcast(context,2,Intent(context,DeckGuardDismissReceiver::class.java),flags)
    return NotificationCompat.Builder(context,channel).setSmallIcon(android.R.drawable.stat_notify_sync)
      .setContentTitle(UiText.t(context,"DroidDeck 后台运行","DroidDeck supervision"))
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setContentIntent(open).setDeleteIntent(swipe).setOnlyAlertOnce(true).setSilent(true).setOngoing(true)
      .addAction(0,UiText.t(context,"关闭后台运行","Stop supervision"),off).build()
  }
}

class DeckGuardDismissReceiver : BroadcastReceiver() {
  override fun onReceive(context:Context,intent:Intent) { DeckGuardNotice.dismissed() }
}
