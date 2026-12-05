package com.oukitel.wp56.screenoff

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper

class WidgetActionActivity : Activity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val controlId = intent?.getStringExtra(QuickControlsWidgetProvider.EXTRA_CONTROL_ID)
    if (!controlId.isNullOrBlank()) {
      WidgetControlCatalog.executeControl(this, controlId, fromActivity = true)
      val appCtx = applicationContext
      QuickControlsWidgetProvider.updateAllWidgets(appCtx)
      val handler = Handler(Looper.getMainLooper())
      handler.postDelayed({ QuickControlsWidgetProvider.updateAllWidgets(appCtx) }, 400L)
      handler.postDelayed({ QuickControlsWidgetProvider.updateAllWidgets(appCtx) }, 1600L)
    }

    finish()
    @Suppress("DEPRECATION")
    overridePendingTransition(0, 0)
  }
}
