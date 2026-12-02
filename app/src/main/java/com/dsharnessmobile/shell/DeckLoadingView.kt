package com.dsharnessmobile.shell

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

internal class DeckLoadingView(context:Context, message:String) : FrameLayout(context) {
  private fun dp(n:Int)=(resources.displayMetrics.density*n+.5f).toInt()
  private val caption=TextView(context).apply {
    text=message; textSize=14f; gravity=Gravity.CENTER
    setTextColor(context.getColor(R.color.ds_text_secondary))
    accessibilityLiveRegion=ACCESSIBILITY_LIVE_REGION_POLITE
  }
  init {
    setBackgroundColor(context.getColor(R.color.ds_bg))
    isClickable=true
    addView(ImageView(context).apply {setImageResource(R.drawable.ic_launcher_foreground);contentDescription="DeepCode"},
      LayoutParams(dp(88),dp(88),Gravity.CENTER))
    addView(caption,LayoutParams(-1,-2,Gravity.BOTTOM).apply {bottomMargin=dp(28)})
    ViewCompat.setOnApplyWindowInsetsListener(this) { _,i ->
      val s=i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
      setPadding(s.left,s.top,s.right,s.bottom); i
    }
  }
  fun update(message:String){caption.text=message}
  fun dismiss(){ animate().alpha(0f).setDuration(200).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start() }
}
