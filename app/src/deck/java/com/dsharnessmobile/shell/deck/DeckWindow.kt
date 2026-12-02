package com.dsharnessmobile.shell.deck

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.dsharnessmobile.shell.ImmersiveMode

/** Both fork-owned activities draw their surface to the display edge. */
internal fun Activity.configureDeckWindow(chat: Boolean) {
  WindowCompat.setDecorFitsSystemWindows(window, false)
  window.statusBarColor = Color.TRANSPARENT
  window.navigationBarColor = Color.TRANSPARENT
  if (Build.VERSION.SDK_INT >= 29) {
    window.isStatusBarContrastEnforced = false
    window.isNavigationBarContrastEnforced = false
  }
  if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
      WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
  }
  if (chat) {
    // The DD WebView is a separate process. Read the same owner that saves the switch.
    val settings = Uri.parse("content://$packageName.deck-settings")
    val enabled = contentResolver.call(settings, "immersive", null, null)
      ?.getString("result")?.toBooleanStrictOrNull() ?: ImmersiveMode.DEFAULT
    ImmersiveMode.apply(this, enabled)
  }
}

internal val deckSafeInsets get() = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
