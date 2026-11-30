package com.oukitel.wp56.screenoff

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import kotlin.math.abs

class StatusBarScreenOffService : AccessibilityService(), SensorEventListener {

  private var windowManager: WindowManager? = null
  private var statusBarOverlayView: View? = null
  private var statusBarLayoutParams: WindowManager.LayoutParams? = null
  private var outsideTouchOverlayView: View? = null
  private var outsideTouchLayoutParams: WindowManager.LayoutParams? = null

  private var lastOutsideTapTime: Long = 0L
  private var lastScrollEventTime: Long = 0L
  private var lastHealthCheckTime: Long = 0L
  @Volatile
  private var lastTextInputEventTime: Long = 0L

  private val mainHandler = Handler(Looper.getMainLooper())
  private var pendingLockRunnable: Runnable? = null

  // Home screen (Escritorio) and keyboard state tracked without blocking onTouch IPC
  private val homeLauncherPackages = mutableSetOf<String>()
  private val inputMethodPackages = mutableSetOf<String>()
  @Volatile
  private var isOnHomeScreen: Boolean = true
  @Volatile
  private var isKeyboardOpen: Boolean = false

  // Screen-On (wake via double-tap knock detection while screen is off)
  private var powerManager: PowerManager? = null
  private var sensorManager: SensorManager? = null
  private var accelerometerSensor: Sensor? = null
  private var proximitySensor: Sensor? = null
  private var partialWakeLock: PowerManager.WakeLock? = null
  private var isScreenInteractive: Boolean = true
  private var isProximityNear: Boolean = false
  private var sensorsRegistered: Boolean = false

  // High-pass filter state for accelerometer Z-axis tap detection
  private var gravityZ: Float = 0f
  private var gravityInitialized: Boolean = false
  private var firstKnockTime: Long = 0L
  private var knockSettledAfterFirst: Boolean = false
  private var lastPeakTime: Long = 0L

  private val screenStateReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      when (intent?.action) {
        Intent.ACTION_SCREEN_OFF -> {
          isScreenInteractive = false
          isKeyboardOpen = false
          lastOutsideTapTime = 0L
          updateScreenOffWakeMonitor()
        }
        Intent.ACTION_SCREEN_ON -> {
          isScreenInteractive = true
          lastOutsideTapTime = 0L
          stopScreenOffWakeMonitor()
          ensureOverlaysHealthy(forceRefresh = false)
        }
        Intent.ACTION_USER_PRESENT -> {
          isScreenInteractive = true
          lastOutsideTapTime = 0L
          ensureOverlaysHealthy(forceRefresh = true)
        }
      }
    }
  }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    isRunning = true

    powerManager = getSystemService(POWER_SERVICE) as? PowerManager
    sensorManager = getSystemService(SENSOR_SERVICE) as? SensorManager
    accelerometerSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    proximitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    isScreenInteractive = powerManager?.isInteractive ?: true

    startPersistentForeground()
    refreshHomeLauncherPackages(this)

    val filter = IntentFilter().apply {
      addAction(Intent.ACTION_SCREEN_OFF)
      addAction(Intent.ACTION_SCREEN_ON)
      addAction(Intent.ACTION_USER_PRESENT)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      registerReceiver(screenStateReceiver, filter, RECEIVER_NOT_EXPORTED)
    } else {
      registerReceiver(screenStateReceiver, filter)
    }

    applyConfiguration()
    onStateChanged?.invoke(true)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    startPersistentForeground()
    ensureOverlaysHealthy(forceRefresh = false)
    return START_STICKY
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    super.onTaskRemoved(rootIntent)
    ensureOverlaysHealthy(forceRefresh = true)
  }

  private fun startPersistentForeground() {
    try {
      val channelId = "dtouchoff_persistent_service"
      val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
      if (nm != null) {
        val channel = NotificationChannel(
          channelId,
          getString(R.string.app_name),
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = "Mantiene activo el doble toque para apagar la pantalla"
          setShowBadge(false)
          enableVibration(false)
          setSound(null, null)
        }
        nm.createNotificationChannel(channel)
      }

      val pendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )

      val notification = Notification.Builder(this, channelId)
        .setContentTitle(getString(R.string.app_name))
        .setContentText("Doble toque activo")
        .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
        .setContentIntent(pendingIntent)
        .setOngoing(true)
        .build()

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        startForeground(
          NOTIFICATION_ID,
          notification,
          ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
      } else {
        startForeground(NOTIFICATION_ID, notification)
      }
    } catch (_: Exception) {
      // Ignored if foreground promotion is restricted in specific context
    }
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    val ev = event ?: return
    when (ev.eventType) {
      AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
        lastScrollEventTime = SystemClock.uptimeMillis()
        lastOutsideTapTime = 0L
        cancelPendingLock()
      }
      AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
        lastTextInputEventTime = SystemClock.uptimeMillis()
        lastOutsideTapTime = 0L
        cancelPendingLock()
      }
      AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
        updateKeyboardVisibilityFromWindows()
      }
      AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
        val pkg = ev.packageName?.toString() ?: return
        if (isLauncherPackage(pkg)) {
          if (!isOnHomeScreen) {
            isOnHomeScreen = true
            lastOutsideTapTime = 0L
          }
        }
      }
      AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
        lastOutsideTapTime = 0L
        val pkg = ev.packageName?.toString() ?: return
        val cls = ev.className?.toString().orEmpty()

        val now = SystemClock.uptimeMillis()
        if (now - lastHealthCheckTime > 15_000L) {
          lastHealthCheckTime = now
          ensureOverlaysHealthy(forceRefresh = false)
        }

        // Ignore our own overlay View windows; only count our package if MainActivity itself opened
        if (pkg == packageName) {
          if (cls.contains("MainActivity")) {
            isOnHomeScreen = false
            lastOutsideTapTime = 0L
          }
          return
        }

        if (pkg in inputMethodPackages) {
          updateKeyboardVisibilityFromWindows()
          return
        }

        // Ignore system UI overlays, volume bars, toasts, and permission dialogs
        if (pkg == "com.android.systemui" ||
          pkg == "android" ||
          pkg == "com.android.permissioncontroller" ||
          pkg == "com.google.android.permissioncontroller" ||
          cls.startsWith("android.widget.Toast")
        ) {
          return
        }

        val nowOnHome = isLauncherPackage(pkg)
        if (nowOnHome) {
          if (!isOnHomeScreen) {
            isOnHomeScreen = true
            lastOutsideTapTime = 0L
          }
        } else {
          val actuallyOnHome = isCurrentWindowLauncher()
          if (isOnHomeScreen != actuallyOnHome) {
            isOnHomeScreen = actuallyOnHome
            lastOutsideTapTime = 0L
          }
        }
        updateKeyboardVisibilityFromWindows()
      }
    }
  }

  private fun updateKeyboardVisibilityFromWindows() {
    isKeyboardOpen = isKeyboardReallyOpen()
  }

  private fun isCurrentWindowLauncher(): Boolean {
    try {
      val rootNode = rootInActiveWindow
      if (rootNode != null) {
        val pkg = rootNode.packageName?.toString()
        if (!pkg.isNullOrEmpty() && pkg != packageName && pkg != "com.android.systemui" && pkg != "android") {
          val onHome = isLauncherPackage(pkg)
          isOnHomeScreen = onHome
          return onHome
        }
      }
    } catch (_: Exception) {
      // Ignored
    }

    try {
      val winList = windows
      if (!winList.isNullOrEmpty()) {
        val appWin = winList.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
          ?: winList.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
          ?: winList.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val pkg = appWin?.root?.packageName?.toString()
        if (!pkg.isNullOrEmpty() && pkg != packageName && pkg != "com.android.systemui" && pkg != "android") {
          val onHome = isLauncherPackage(pkg)
          isOnHomeScreen = onHome
          return onHome
        }
      }
    } catch (_: Exception) {
      // Ignored
    }

    return isOnHomeScreen
  }

  private fun isKeyboardReallyOpen(): Boolean {
    try {
      val winList = windows
      if (winList.isNullOrEmpty()) return false
      val imeWin = winList.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } ?: return false
      val rect = android.graphics.Rect()
      imeWin.getBoundsInScreen(rect)
      val displayHeight = resources.displayMetrics.heightPixels
      return rect.height() >= 150 && rect.bottom >= (displayHeight - 200)
    } catch (_: Exception) {
      return false
    }
  }

  private fun isTypingOrKeyboardActive(): Boolean {
    val now = SystemClock.uptimeMillis()
    if (now - lastTextInputEventTime < 1500L) {
      return true
    }
    if (isKeyboardOpen || isKeyboardReallyOpen()) {
      return true
    }
    return false
  }

  override fun onInterrupt() {
    // No-op
  }

  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    updateStatusBarOverlayHeight()
    ensureOverlaysHealthy(forceRefresh = false)
  }

  override fun onDestroy() {
    cancelPendingLock()
    try {
      unregisterReceiver(screenStateReceiver)
    } catch (_: Exception) {
      // Ignored
    }
    stopScreenOffWakeMonitor()
    removeStatusBarOverlay()
    removeOutsideTouchOverlay()
    if (instance === this) {
      instance = null
    }
    isRunning = false
    onStateChanged?.invoke(false)
    super.onDestroy()
  }

  private fun refreshHomeLauncherPackages(context: Context) {
    homeLauncherPackages.clear()
    homeLauncherPackages.addAll(detectLauncherPackages(context))

    inputMethodPackages.clear()
    try {
      val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
      imm?.inputMethodList?.forEach { imi ->
        inputMethodPackages.add(imi.packageName)
      }
    } catch (_: Exception) {
      // Ignored
    }
  }

  private fun isLauncherPackage(pkg: String): Boolean {
    if (pkg == packageName) return false
    if (pkg in homeLauncherPackages) return true
    val lower = pkg.lowercase()
    if ((lower.contains("launcher") ||
        lower.contains("trebuchet") ||
        lower.contains("quickstep") ||
        lower.contains("desktop") ||
        lower.endsWith(".home")) &&
      !lower.contains("settings")
    ) {
      return true
    }
    return false
  }

  private fun applyConfiguration() {
    refreshHomeLauncherPackages(this)
    ensureOverlaysHealthy(forceRefresh = true)
    updateScreenOffWakeMonitor()
  }

  private fun ensureOverlaysHealthy(forceRefresh: Boolean) {
    val sbView = statusBarOverlayView
    if (forceRefresh || sbView == null || !sbView.isAttachedToWindow) {
      removeStatusBarOverlay()
      setupStatusBarOverlay()
    }

    val zone = AppPreferences.getTouchZone(this)
    if (zone == AppPreferences.ZONE_ANYWHERE) {
      val outView = outsideTouchOverlayView
      if (forceRefresh || outView == null || !outView.isAttachedToWindow) {
        removeOutsideTouchOverlay()
        setupOutsideTouchOverlay()
      }
    } else {
      removeOutsideTouchOverlay()
    }
  }

  private fun lockScreenIfEnabled() {
    if (!AppPreferences.isTurnOffEnabled(this)) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun setupStatusBarOverlay() {
    if (statusBarOverlayView != null) return

    val wm = (windowManager ?: (getSystemService(WINDOW_SERVICE) as WindowManager)).also {
      windowManager = it
    }

    val swipeThresholdPx = dpToPx(24f)
    var touchDownRawX = 0f
    var touchDownRawY = 0f
    var shadeOpenedForCurrentGesture = false

    val gestureDetector = GestureDetector(
      this,
      object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
          touchDownRawX = e.rawX
          touchDownRawY = e.rawY
          shadeOpenedForCurrentGesture = false
          return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
          lockScreenIfEnabled()
          return true
        }

        override fun onScroll(
          e1: MotionEvent?,
          e2: MotionEvent,
          distanceX: Float,
          distanceY: Float,
        ): Boolean {
          val deltaY = e2.rawY - touchDownRawY
          val deltaX = abs(e2.rawX - touchDownRawX)
          if (!shadeOpenedForCurrentGesture && deltaY > swipeThresholdPx && deltaY > deltaX) {
            shadeOpenedForCurrentGesture = true
            performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            return true
          }
          return false
        }

        override fun onFling(
          e1: MotionEvent?,
          e2: MotionEvent,
          velocityX: Float,
          velocityY: Float,
        ): Boolean {
          val deltaY = e2.rawY - touchDownRawY
          if (!shadeOpenedForCurrentGesture && deltaY > swipeThresholdPx / 2 && velocityY > 200f) {
            shadeOpenedForCurrentGesture = true
            performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            return true
          }
          return false
        }
      },
    )

    val overlay = View(this).apply {
      setBackgroundColor(Color.TRANSPARENT)
      setOnTouchListener { _, event ->
        gestureDetector.onTouchEvent(event)
        true
      }
    }

    val params = WindowManager.LayoutParams(
      WindowManager.LayoutParams.MATCH_PARENT,
      getTouchZoneHeightPx(),
      WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
      PixelFormat.TRANSLUCENT,
    ).apply {
      gravity = Gravity.TOP or Gravity.START
      x = 0
      y = 0
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
      } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        layoutInDisplayCutoutMode =
          WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
      }
    }

    try {
      wm.addView(overlay, params)
      statusBarOverlayView = overlay
      statusBarLayoutParams = params
    } catch (_: Exception) {
      // Ignored
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun setupOutsideTouchOverlay() {
    if (outsideTouchOverlayView != null) return

    val wm = (windowManager ?: (getSystemService(WINDOW_SERVICE) as WindowManager)).also {
      windowManager = it
    }

    val watcherView = View(this).apply {
      setBackgroundColor(Color.TRANSPARENT)
      setOnTouchListener { _, event ->
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE ||
          event.actionMasked == MotionEvent.ACTION_DOWN
        ) {
          handleDesktopTouch()
        }
        false
      }
    }

    val params = WindowManager.LayoutParams(
      1,
      1,
      WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
      PixelFormat.TRANSLUCENT,
    ).apply {
      gravity = Gravity.TOP or Gravity.START
      x = 0
      y = 0
    }

    try {
      wm.addView(watcherView, params)
      outsideTouchOverlayView = watcherView
      outsideTouchLayoutParams = params
    } catch (_: Exception) {
      // Ignored
    }
  }

  private fun cancelPendingLock() {
    pendingLockRunnable?.let { mainHandler.removeCallbacks(it) }
    pendingLockRunnable = null
  }

  private fun scheduleDesktopLock() {
    cancelPendingLock()
    val runnable = Runnable {
      pendingLockRunnable = null
      lockScreenIfEnabled()
    }
    pendingLockRunnable = runnable
    mainHandler.postDelayed(runnable, 135L)
  }

  private fun handleDesktopTouch() {
    if (!isCurrentWindowLauncher()) {
      lastOutsideTapTime = 0L
      cancelPendingLock()
      return
    }
    if (!AppPreferences.isTurnOffEnabled(this)) return
    if (AppPreferences.getTouchZone(this) != AppPreferences.ZONE_ANYWHERE) return

    val now = SystemClock.uptimeMillis()
    if (now - lastScrollEventTime < 700L) {
      lastOutsideTapTime = 0L
      cancelPendingLock()
      return
    }

    if (isTypingOrKeyboardActive()) {
      lastOutsideTapTime = 0L
      cancelPendingLock()
      return
    }

    val delta = now - lastOutsideTapTime
    if (delta in 65L..400L) {
      lastOutsideTapTime = 0L
      scheduleDesktopLock()
    } else {
      lastOutsideTapTime = now
    }
  }

  private fun updateStatusBarOverlayHeight() {
    val wm = windowManager ?: return
    val view = statusBarOverlayView ?: return
    val params = statusBarLayoutParams ?: return
    params.height = getTouchZoneHeightPx()
    try {
      wm.updateViewLayout(view, params)
    } catch (_: Exception) {
      // Ignored
    }
  }

  private fun removeStatusBarOverlay() {
    val wm = windowManager
    val view = statusBarOverlayView
    if (wm != null && view != null) {
      try {
        wm.removeView(view)
      } catch (_: Exception) {
        // Ignored
      }
    }
    statusBarOverlayView = null
    statusBarLayoutParams = null
  }

  private fun removeOutsideTouchOverlay() {
    val wm = windowManager
    val view = outsideTouchOverlayView
    if (wm != null && view != null) {
      try {
        wm.removeView(view)
      } catch (_: Exception) {
        // Ignored
      }
    }
    outsideTouchOverlayView = null
    outsideTouchLayoutParams = null
  }

  private fun updateScreenOffWakeMonitor() {
    if (!isScreenInteractive && AppPreferences.isTurnOnEnabled(this)) {
      startScreenOffWakeMonitor()
    } else {
      stopScreenOffWakeMonitor()
    }
  }

  private fun startScreenOffWakeMonitor() {
    if (sensorsRegistered) return
    val sm = sensorManager ?: return
    val accel = accelerometerSensor ?: return

    try {
      if (partialWakeLock == null) {
        partialWakeLock = powerManager?.newWakeLock(
          PowerManager.PARTIAL_WAKE_LOCK,
          "dTouchoff:ScreenOffKnockMonitor",
        )?.apply {
          setReferenceCounted(false)
        }
      }
      if (partialWakeLock?.isHeld == false) {
        // Bounded 30-minute timeout so Android watchdog never kills the process
        partialWakeLock?.acquire(30 * 60 * 1000L)
      }
    } catch (_: Exception) {
      // Ignored
    }

    gravityInitialized = false
    firstKnockTime = 0L
    knockSettledAfterFirst = false
    isProximityNear = false

    sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
    proximitySensor?.let {
      sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
    }
    sensorsRegistered = true
  }

  private fun stopScreenOffWakeMonitor() {
    if (sensorsRegistered) {
      try {
        sensorManager?.unregisterListener(this)
      } catch (_: Exception) {
        // Ignored
      }
      sensorsRegistered = false
    }
    try {
      if (partialWakeLock?.isHeld == true) {
        partialWakeLock?.release()
      }
    } catch (_: Exception) {
      // Ignored
    }
  }

  override fun onSensorChanged(event: SensorEvent?) {
    val ev = event ?: return
    when (ev.sensor.type) {
      Sensor.TYPE_PROXIMITY -> {
        val maxRange = ev.sensor.maximumRange
        val distance = ev.values.firstOrNull() ?: maxRange
        isProximityNear = distance < minOf(maxRange, 3f)
      }
      Sensor.TYPE_ACCELEROMETER -> {
        if (isScreenInteractive || isProximityNear) return
        val z = ev.values[2]
        if (!gravityInitialized) {
          gravityZ = z
          gravityInitialized = true
          return
        }
        gravityZ = 0.8f * gravityZ + 0.2f * z
        val linearZ = abs(z - gravityZ)
        val now = SystemClock.uptimeMillis()

        val spikeThreshold = 1.65f
        val quietThreshold = 0.65f

        if (firstKnockTime > 0L && now - firstKnockTime > 520L) {
          firstKnockTime = 0L
          knockSettledAfterFirst = false
        }

        if (firstKnockTime > 0L && !knockSettledAfterFirst) {
          if (now - lastPeakTime > 45L && linearZ < quietThreshold) {
            knockSettledAfterFirst = true
          }
        }

        if (linearZ > spikeThreshold) {
          lastPeakTime = now
          if (firstKnockTime == 0L) {
            firstKnockTime = now
            knockSettledAfterFirst = false
          } else if (knockSettledAfterFirst && (now - firstKnockTime) in 90L..500L) {
            firstKnockTime = 0L
            knockSettledAfterFirst = false
            wakeUpScreen()
          }
        }
      }
    }
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    // No-op
  }

  @Suppress("DEPRECATION")
  private fun wakeUpScreen() {
    if (!AppPreferences.isTurnOnEnabled(this)) return
    try {
      val pm = powerManager ?: return
      val wakeLock = pm.newWakeLock(
        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
          PowerManager.ACQUIRE_CAUSES_WAKEUP or
          PowerManager.ON_AFTER_RELEASE,
        "dTouchoff:WakeUpScreen",
      )
      wakeLock.acquire(3000L)
    } catch (_: Exception) {
      // Ignored
    }
  }

  private fun getTouchZoneHeightPx(): Int {
    val resourceId = resources.getIdentifier("status_bar_height", "dimen", "android")
    val systemStatusBarHeight = if (resourceId > 0) {
      resources.getDimensionPixelSize(resourceId)
    } else {
      0
    }
    val minTouchHeight = dpToPx(38f)
    return maxOf(systemStatusBarHeight, minTouchHeight)
  }

  private fun dpToPx(dp: Float): Int {
    return TypedValue.applyDimension(
      TypedValue.COMPLEX_UNIT_DIP,
      dp,
      resources.displayMetrics,
    ).toInt()
  }

  companion object {
    private const val NOTIFICATION_ID = 1001

    @Volatile
    private var instance: StatusBarScreenOffService? = null

    @Volatile
    var isRunning: Boolean = false
      private set

    var onStateChanged: ((Boolean) -> Unit)? = null

    fun reloadConfiguration() {
      instance?.applyConfiguration()
    }

    fun lockScreenNow(): Boolean {
      val service = instance ?: return false
      return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
      } else {
        false
      }
    }

    fun detectLauncherPackages(context: Context): Set<String> {
      val result = mutableSetOf<String>()
      try {
        val pm = context.packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

        pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
          ?.activityInfo?.packageName?.let { pkg ->
            if (pkg != "android" && pkg != "com.android.settings") result.add(pkg)
          }

        pm.resolveActivity(homeIntent, 0)
          ?.activityInfo?.packageName?.let { pkg ->
            if (pkg != "android" && pkg != "com.android.settings") result.add(pkg)
          }

        for (flags in intArrayOf(0, PackageManager.MATCH_DEFAULT_ONLY, PackageManager.MATCH_ALL)) {
          val list = pm.queryIntentActivities(homeIntent, flags)
          for (info in list) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg != "android" && pkg != "com.android.settings") {
              result.add(pkg)
            }
          }
        }
      } catch (_: Exception) {
        // Ignored
      }

      result.addAll(
        listOf(
          "com.android.launcher3",
          "com.android.launcher",
          "com.google.android.apps.nexuslauncher",
          "com.mediatek.launcher3",
          "com.doke.launcher",
          "com.oukitel.launcher",
          "com.prize.launcher",
          "com.freeme.launcher",
        ),
      )
      return result
    }

    fun isServiceEnabled(context: Context): Boolean {
      if (isRunning && instance != null) return true

      val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
      val enabledServices =
        am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
          .orEmpty()
      val expectedComponent = ComponentName(context, StatusBarScreenOffService::class.java)

      if (enabledServices.any {
          ComponentName.unflattenFromString(it.id) == expectedComponent
        }
      ) {
        return true
      }

      val settingValue = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
      ) ?: return false

      return settingValue.split(':').any {
        ComponentName.unflattenFromString(it) == expectedComponent
      }
    }
  }
}
