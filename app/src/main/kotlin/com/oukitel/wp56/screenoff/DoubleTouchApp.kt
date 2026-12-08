package com.oukitel.wp56.screenoff

import android.app.Application
import android.os.Build
import android.os.PowerManager
import android.os.Process

class DoubleTouchApp : Application() {

  override fun onCreate() {
    super.onCreate()
    DebugLogger.init(this)

    val pm = getSystemService(POWER_SERVICE) as? PowerManager
    val ignoringBat = pm?.isIgnoringBatteryOptimizations(packageName) == true
    val enabledInSettings = StatusBarScreenOffService.isServiceEnabled(this)

    DebugLogger.log(
      "APP_START",
      "Proceso iniciado pid=${Process.myPid()} modelo=${Build.MANUFACTURER} ${Build.MODEL} api=${Build.VERSION.SDK_INT} batLibre=$ignoringBat accEnAjustes=$enabledInSettings",
    )

    val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
      DebugLogger.logException(
        "CRASH",
        "Excepcion no controlada en hilo=${thread.name}",
        throwable,
      )
      previousHandler?.uncaughtException(thread, throwable)
    }
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    if (level >= TRIM_MEMORY_MODERATE) {
      DebugLogger.log("MEM", "onTrimMemory level=$level")
    }
  }

  override fun onLowMemory() {
    super.onLowMemory()
    DebugLogger.log("MEM", "onLowMemory disparado por Android")
  }
}
