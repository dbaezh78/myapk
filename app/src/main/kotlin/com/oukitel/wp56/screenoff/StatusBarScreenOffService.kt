package com.oukitel.wp56.screenoff

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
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
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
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
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import kotlin.math.abs

data class DiagnosticSnapshot(
  val statusBarAttached: String,
  val outsideAttached: String,
  val isOnHomeScreen: Boolean,
  val isKeyboardOpen: Boolean,
  val lastWindowPackage: String,
  val launchers: String,
)

class StatusBarScreenOffService : AccessibilityService(), SensorEventListener {

  private var statusBarOverlayView: View? = null
  private var statusBarLayoutParams: WindowManager.LayoutParams? = null
  private var outsideTouchOverlayView: View? = null
  private var outsideTouchLayoutParams: WindowManager.LayoutParams? = null
  private var tokenInvalidated: Boolean = false

  private var lastOutsideTapTime: Long = 0L
  private var lastIgnoredTapTime: Long = 0L
  private var lastScrollEventTime: Long = 0L
  private var lastHealthCheckTime: Long = 0L
  @Volatile
  private var lastTextInputEventTime: Long = 0L

  private val mainHandler = Handler(Looper.getMainLooper())
  private var pendingLockRunnable: Runnable? = null
  private var autoToggleEngine: AutoToggleEngine? = null

  // Periodic overlay watchdog while screen is interactive
  private val watchdogRunnable = object : Runnable {
    override fun run() {
      if (isRunning && isScreenInteractive && !tokenInvalidated) {
        val sbOk = statusBarOverlayView?.isAttachedToWindow == true
        val needOutside =
          AppPreferences.getTouchZone(this@StatusBarScreenOffService) == AppPreferences.ZONE_ANYWHERE
        val outOk = !needOutside || (outsideTouchOverlayView?.isAttachedToWindow == true)
        if (!sbOk || !outOk) {
          DebugLogger.log("WATCHDOG", "Overlay desprendido! sbOk=$sbOk outOk=$outOk -> restaurando")
          ensureOverlaysHealthy(forceRefresh = false)
        }
        mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
      }
    }
  }

  // Home screen (Escritorio) and keyboard state tracked safely without blocking onTouch IPC
  private val homeLauncherPackages = mutableSetOf<String>()
  private val inputMethodPackages = mutableSetOf<String>()
  @Volatile
  private var isOnHomeScreen: Boolean = true
  @Volatile
  private var isKeyboardOpen: Boolean = false
  @Volatile
  private var lastWindowPackage: String = "(ninguna)"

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

  // Torch callback for live flashlight state on widgets
  private var cameraManager: CameraManager? = null
  private val torchCallback = object : CameraManager.TorchCallback() {
    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
      if (WidgetControlCatalog.isTorchEnabled != enabled) {
        WidgetControlCatalog.isTorchEnabled = enabled
        QuickControlsWidgetProvider.updateAllWidgets(applicationContext)
      }
    }
  }

  private val screenStateReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      when (intent?.action) {
        Intent.ACTION_SCREEN_OFF -> {
          isScreenInteractive = false
          isKeyboardOpen = false
          lastOutsideTapTime = 0L
          cancelPendingLock()
          stopOverlayWatchdog()
          updateScreenOffWakeMonitor()
          DebugLogger.log("SCREEN", "ACTION_SCREEN_OFF")
        }
        Intent.ACTION_SCREEN_ON -> {
          isScreenInteractive = true
          lastOutsideTapTime = 0L
          stopScreenOffWakeMonitor()
          ensureOverlaysHealthy(forceRefresh = false)
          startOverlayWatchdog()
          QuickControlsWidgetProvider.updateAllWidgets(applicationContext)
          DebugLogger.log(
            "SCREEN",
            "ACTION_SCREEN_ON sbAtt=${statusBarOverlayView?.isAttachedToWindow} outAtt=${outsideTouchOverlayView?.isAttachedToWindow}",
          )
        }
        Intent.ACTION_USER_PRESENT -> {
          isScreenInteractive = true
          isKeyboardOpen = false
          lastOutsideTapTime = 0L
          // Only re-add overlays if detached — never tear down healthy overlays unnecessarily
          ensureOverlaysHealthy(forceRefresh = false)
          startOverlayWatchdog()
          mainHandler.postDelayed({ refreshHomeStateSafely() }, 250L)
          QuickControlsWidgetProvider.updateAllWidgets(applicationContext)
          DebugLogger.log("SCREEN", "ACTION_USER_PRESENT (desbloqueado)")
        }
      }
    }
  }

  private var lastWidgetBatteryPercent: Int = -1
  private var lastWidgetBatteryCharging: Boolean = false

  private val systemStateReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) {
          ((level * 100f) / scale).toInt().coerceIn(0, 100)
        } else {
          -1
        }
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
        if (percent == lastWidgetBatteryPercent && isCharging == lastWidgetBatteryCharging) {
          return
        }
        lastWidgetBatteryPercent = percent
        lastWidgetBatteryCharging = isCharging
        if (!isScreenInteractive) return
        if (WidgetControlCatalog.ID_BATTERY_LEVEL !in AppPreferences.getWidgetButtons(applicationContext)) {
          return
        }
      }
      QuickControlsWidgetProvider.updateAllWidgets(applicationContext)
    }
  }

  override fun onServiceConnected() {
    super.onServiceConnected()
    DebugLogger.init(this)
    tokenInvalidated = false
    instance = this
    isRunning = true
    autoToggleEngine = AutoToggleEngine(this)

    powerManager = getSystemService(POWER_SERVICE) as? PowerManager
    sensorManager = getSystemService(SENSOR_SERVICE) as? SensorManager
    accelerometerSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    proximitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    isScreenInteractive = powerManager?.isInteractive ?: true

    DebugLogger.log(
      "SVC_CONN",
      "onServiceConnected interactive=$isScreenInteractive zone=${AppPreferences.getTouchZone(this)} action=${AppPreferences.getActionMode(this)}",
    )

    startPersistentForeground()
    refreshHomeLauncherPackages(this)

    val screenFilter = IntentFilter().apply {
      addAction(Intent.ACTION_SCREEN_OFF)
      addAction(Intent.ACTION_SCREEN_ON)
      addAction(Intent.ACTION_USER_PRESENT)
    }
    registerReceiverCompat(screenStateReceiver, screenFilter)

    val systemFilter = IntentFilter().apply {
      addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
      addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
      addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
      addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
      addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
      addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
      addAction(LocationManager.MODE_CHANGED_ACTION)
      addAction(Intent.ACTION_BATTERY_CHANGED)
      addAction(Intent.ACTION_POWER_CONNECTED)
      addAction(Intent.ACTION_POWER_DISCONNECTED)
    }
    registerReceiverCompat(systemStateReceiver, systemFilter)

    try {
      cameraManager = getSystemService(CAMERA_SERVICE) as? CameraManager
      cameraManager?.registerTorchCallback(torchCallback, mainHandler)
    } catch (_: Exception) {
      // Ignored
    }

    applyConfiguration(forceRefresh = true)
    if (isScreenInteractive) {
      startOverlayWatchdog()
    }
    onStateChanged?.invoke(true)
    QuickControlsWidgetProvider.updateAllWidgets(applicationContext)
  }

  private fun registerReceiverCompat(receiver: BroadcastReceiver, filter: IntentFilter) {
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
      } else {
        registerReceiver(receiver, filter)
      }
    } catch (e: Exception) {
      DebugLogger.log("RCV_ERR", "Error registrando receiver: ${e.javaClass.simpleName}: ${e.message}")
    }
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    super.onTaskRemoved(rootIntent)
    DebugLogger.log("SVC_TASK", "onTaskRemoved (usuario cerro tarea reciente)")
    ensureOverlaysHealthy(forceRefresh = false)
  }

  override fun onUnbind(intent: Intent?): Boolean {
    val stillInSettings = isServiceEnabled(this)
    val shortcutOn = DebugLogger.isAccessibilityShortcutEnabledForUs(this)
    DebugLogger.log(
      "SVC_UNBIND",
      "ATENCION: Android desenlazo (onUnbind) Accesibilidad! enAjustes=$stillInSettings accesoDirecto=$shortcutOn",
    )
    // CRITICAL: Clean up foreground mode & stopSelf so Android NEVER keeps a zombie
    // started instance with an invalidated (null) window token!
    tokenInvalidated = true
    cleanupServiceState()
    try {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } catch (_: Exception) {
      // Ignored
    }
    stopSelf()
    return false
  }

  private fun startOverlayWatchdog() {
    mainHandler.removeCallbacks(watchdogRunnable)
    mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
  }

  private fun stopOverlayWatchdog() {
    mainHandler.removeCallbacks(watchdogRunnable)
  }

  private fun performInternalRestart() {
    if (tokenInvalidated) {
      DebugLogger.log("RESTART", "Token de accesibilidad invalidado; se requiere reactivar en Ajustes")
      return
    }
    DebugLogger.log("RESTART", "Ejecutando reinicio interno de overlays y estado")
    cancelPendingLock()
    lastOutsideTapTime = 0L
    lastScrollEventTime = 0L
    lastTextInputEventTime = 0L
    isKeyboardOpen = false
    isScreenInteractive = powerManager?.isInteractive ?: true

    refreshHomeLauncherPackages(this)
    removeStatusBarOverlay()
    removeOutsideTouchOverlay()

    mainHandler.post {
      if (tokenInvalidated || !isRunning) return@post
      setupStatusBarOverlay()
      if (AppPreferences.getTouchZone(this) == AppPreferences.ZONE_ANYWHERE) {
        setupOutsideTouchOverlay()
      }
      refreshHomeStateSafely()
      updateScreenOffWakeMonitor()
      if (isScreenInteractive) {
        startOverlayWatchdog()
      }
      onStateChanged?.invoke(true)
      QuickControlsWidgetProvider.updateAllWidgets(applicationContext)
    }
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
      DebugLogger.log("FGS", "startForeground OK")
    } catch (e: Exception) {
      DebugLogger.log("FGS_ERR", "startForeground FALLO: ${e.javaClass.simpleName}: ${e.message}")
    }
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    val ev = event ?: return
    if (autoToggleEngine?.isBusy() == true &&
      (ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
        ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
        ev.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED)
    ) {
      autoToggleEngine?.onWindowUpdated()
    }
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
            lastWindowPackage = pkg
            lastOutsideTapTime = 0L
            DebugLogger.log("WIN", "Volvio a escritorio (content): pkg=$pkg")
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

        // Ignore our own overlay View windows and transparent WidgetActionActivity
        if (pkg == packageName) {
          if (cls.contains("MainActivity")) {
            isOnHomeScreen = false
            lastWindowPackage = pkg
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

        // Google Search widget / Discover overlay on Oukitel WP56 launcher3 fires ~100-400ms
        // after EVERY screen-on or return to desktop. Do NOT let it clear isOnHomeScreen
        // when launcher3 is visible behind it!
        if (pkg == "com.google.android.googlequicksearchbox") {
          if (isLauncherVisibleInWindows() && !isKeyboardOpen) {
            isOnHomeScreen = true
            return
          }
          val isExplicitActivity = cls.contains("Activity", ignoreCase = true)
          if (!isExplicitActivity && isOnHomeScreen) {
            return
          }
        }

        val prevOnHome = isOnHomeScreen
        val prevPkg = lastWindowPackage
        val nowOnHome = isLauncherPackage(pkg)
        isOnHomeScreen = nowOnHome
        lastWindowPackage = pkg
        if (prevOnHome != nowOnHome || prevPkg != pkg) {
          DebugLogger.log("WIN", "Cambio ventana: pkg=$pkg enEscritorio=$nowOnHome")
        }
        updateKeyboardVisibilityFromWindows()
      }
    }
  }

  private fun isLauncherVisibleInWindows(): Boolean {
    return try {
      val winList = windows ?: return false
      winList.any { win ->
        if (win.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@any false
        val pkg = win.root?.packageName?.toString() ?: return@any false
        isLauncherPackage(pkg)
      }
    } catch (_: Exception) {
      false
    }
  }

  private fun refreshHomeStateSafely() {
    try {
      val winList = windows
      if (!winList.isNullOrEmpty()) {
        val appWindows = winList.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val activeWin = appWindows.firstOrNull { it.isFocused }
          ?: appWindows.firstOrNull { it.isActive }
          ?: appWindows.firstOrNull()
        val activePkg = activeWin?.root?.packageName?.toString()

        if (!activePkg.isNullOrEmpty() &&
          activePkg != packageName &&
          activePkg != "com.android.systemui" &&
          activePkg != "android"
        ) {
          if (activePkg == "com.google.android.googlequicksearchbox" &&
            !isKeyboardOpen &&
            appWindows.any { w ->
              val p = w.root?.packageName?.toString()
              p != null && isLauncherPackage(p)
            }
          ) {
            isOnHomeScreen = true
            return
          }
          isOnHomeScreen = isLauncherPackage(activePkg)
          lastWindowPackage = activePkg
          return
        }
      }
    } catch (_: Exception) {
      // Ignored
    }

    try {
      val rootNode = rootInActiveWindow
      if (rootNode != null) {
        val pkg = rootNode.packageName?.toString()
        if (!pkg.isNullOrEmpty() &&
          pkg != packageName &&
          pkg != "com.android.systemui" &&
          pkg != "android" &&
          pkg != "com.google.android.googlequicksearchbox"
        ) {
          isOnHomeScreen = isLauncherPackage(pkg)
          lastWindowPackage = pkg
        }
      }
    } catch (_: Exception) {
      // Ignored
    }
  }

  private fun updateKeyboardVisibilityFromWindows() {
    try {
      val winList = windows
      if (winList.isNullOrEmpty()) {
        isKeyboardOpen = false
        return
      }
      val imeWin = winList.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
      if (imeWin == null) {
        isKeyboardOpen = false
        return
      }
      val rect = android.graphics.Rect()
      imeWin.getBoundsInScreen(rect)
      val displayHeight = resources.displayMetrics.heightPixels
      isKeyboardOpen = rect.height() >= 150 && rect.bottom >= (displayHeight - 200)
    } catch (_: Exception) {
      isKeyboardOpen = false
    }
  }

  override fun onInterrupt() {
    DebugLogger.log("SVC_INT", "onInterrupt disparado por Android")
  }

  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    updateStatusBarOverlayHeight()
    ensureOverlaysHealthy(forceRefresh = false)
  }

  private fun cleanupServiceState() {
    autoToggleEngine?.cancel()
    autoToggleEngine = null
    cancelPendingLock()
    stopOverlayWatchdog()
    try {
      unregisterReceiver(screenStateReceiver)
    } catch (_: Exception) {
      // Ignored
    }
    try {
      unregisterReceiver(systemStateReceiver)
    } catch (_: Exception) {
      // Ignored
    }
    try {
      cameraManager?.unregisterTorchCallback(torchCallback)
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
    QuickControlsWidgetProvider.updateAllWidgets(applicationContext)
  }

  override fun onDestroy() {
    DebugLogger.log("SVC_DESTROY", "onDestroy() llamado.")
    cleanupServiceState()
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

  private fun applyConfiguration(forceRefresh: Boolean) {
    refreshHomeLauncherPackages(this)
    ensureOverlaysHealthy(forceRefresh = forceRefresh)
    updateScreenOffWakeMonitor()
  }

  private fun ensureOverlaysHealthy(forceRefresh: Boolean) {
    if (tokenInvalidated || !isRunning) return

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

  private fun lockScreenIfEnabled(source: String) {
    if (!AppPreferences.isTurnOffEnabled(this)) {
      DebugLogger.log("LOCK_IGN", "Apagado desactivado en ajustes (origen=$source)")
      return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val ok = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
      DebugLogger.log("LOCK", "origen=$source resultado=$ok")
    }
  }

  private fun freshWindowManager(): WindowManager {
    return getSystemService(WINDOW_SERVICE) as WindowManager
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun setupStatusBarOverlay() {
    if (statusBarOverlayView != null || tokenInvalidated) return

    val wm = freshWindowManager()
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
          lockScreenIfEnabled("BARRA_SUPERIOR")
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
      addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) {
          if (v.tag != TAG_INTENTIONAL_REMOVE) {
            DebugLogger.log("OVL_WARN", "Overlay BARRA fue desprendido inesperadamente por el sistema!")
          }
        }
      })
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
    } catch (e: WindowManager.BadTokenException) {
      tokenInvalidated = true
      DebugLogger.log("OVL_ERR", "BadTokenException BARRA (token invalidado): ${e.message}")
      onStateChanged?.invoke(false)
    } catch (e: Exception) {
      DebugLogger.log("OVL_ERR", "Error agregando overlay BARRA: ${e.javaClass.simpleName}: ${e.message}")
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun setupOutsideTouchOverlay() {
    if (outsideTouchOverlayView != null || tokenInvalidated) return

    val wm = freshWindowManager()
    val watcherView = View(this).apply {
      setBackgroundColor(Color.TRANSPARENT)
      addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) {
          if (v.tag != TAG_INTENTIONAL_REMOVE) {
            DebugLogger.log("OVL_WARN", "Overlay ESCRITORIO fue desprendido inesperadamente por el sistema!")
          }
        }
      })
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
    } catch (e: WindowManager.BadTokenException) {
      tokenInvalidated = true
      DebugLogger.log("OVL_ERR", "BadTokenException ESCRITORIO (token invalidado): ${e.message}")
      onStateChanged?.invoke(false)
    } catch (e: Exception) {
      DebugLogger.log("OVL_ERR", "Error agregando overlay ESCRITORIO: ${e.javaClass.simpleName}: ${e.message}")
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
      refreshHomeStateSafely()
      if (isOnHomeScreen && !isKeyboardOpen) {
        lockScreenIfEnabled("ESCRITORIO")
      } else {
        DebugLogger.log(
          "TOUCH_IGN",
          "Bloqueo escritorio cancelado al verificar: enEscritorio=$isOnHomeScreen teclado=$isKeyboardOpen pkg=$lastWindowPackage",
        )
      }
    }
    pendingLockRunnable = runnable
    mainHandler.postDelayed(runnable, 130L)
  }

  private fun handleDesktopTouch() {
    if (autoToggleEngine?.isBusy() == true) {
      lastOutsideTapTime = 0L
      cancelPendingLock()
      return
    }
    if (!AppPreferences.isTurnOffEnabled(this)) return
    if (AppPreferences.getTouchZone(this) != AppPreferences.ZONE_ANYWHERE) return

    val now = SystemClock.uptimeMillis()

    if (!isOnHomeScreen || isKeyboardOpen) {
      val ignDelta = now - lastIgnoredTapTime
      if (ignDelta in 65L..400L) {
        DebugLogger.log(
          "TOUCH_IGN",
          "Doble toque ignorado: enEscritorio=$isOnHomeScreen teclado=$isKeyboardOpen ultimaApp=$lastWindowPackage",
        )
        lastIgnoredTapTime = 0L
      } else {
        lastIgnoredTapTime = now
      }
      lastOutsideTapTime = 0L
      cancelPendingLock()
      return
    }

    if (now - lastScrollEventTime < 650L || now - lastTextInputEventTime < 1500L) {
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
    val view = statusBarOverlayView ?: return
    val params = statusBarLayoutParams ?: return
    params.height = getTouchZoneHeightPx()
    try {
      freshWindowManager().updateViewLayout(view, params)
    } catch (_: Exception) {
      // Ignored
    }
  }

  private fun removeStatusBarOverlay() {
    val view = statusBarOverlayView
    if (view != null) {
      view.tag = TAG_INTENTIONAL_REMOVE
      try {
        freshWindowManager().removeView(view)
      } catch (_: Exception) {
        // Ignored
      }
    }
    statusBarOverlayView = null
    statusBarLayoutParams = null
  }

  private fun removeOutsideTouchOverlay() {
    val view = outsideTouchOverlayView
    if (view != null) {
      view.tag = TAG_INTENTIONAL_REMOVE
      try {
        freshWindowManager().removeView(view)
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
    private const val WATCHDOG_INTERVAL_MS = 60_000L
    private const val TAG_INTENTIONAL_REMOVE = "intentional_remove"

    @Volatile
    private var instance: StatusBarScreenOffService? = null

    @Volatile
    var isRunning: Boolean = false
      private set

    var onStateChanged: ((Boolean) -> Unit)? = null

    fun isConnectedNow(): Boolean {
      val svc = instance ?: return false
      return isRunning && !svc.tokenInvalidated
    }

    fun getDiagnosticSnapshot(): DiagnosticSnapshot {
      val svc = instance
      return if (svc == null) {
        DiagnosticSnapshot(
          statusBarAttached = "NO (servicio null)",
          outsideAttached = "NO (servicio null)",
          isOnHomeScreen = false,
          isKeyboardOpen = false,
          lastWindowPackage = "(servicio desconectado)",
          launchers = "(sin servicio)",
        )
      } else {
        DiagnosticSnapshot(
          statusBarAttached = if (svc.statusBarOverlayView?.isAttachedToWindow == true) "SI" else "NO",
          outsideAttached = if (svc.outsideTouchOverlayView?.isAttachedToWindow == true) "SI" else "NO",
          isOnHomeScreen = svc.isOnHomeScreen,
          isKeyboardOpen = svc.isKeyboardOpen,
          lastWindowPackage = svc.lastWindowPackage,
          launchers = svc.homeLauncherPackages.take(5).joinToString(", "),
        )
      }
    }

    fun ensureHealthyIfNeeded() {
      instance?.applyConfiguration(forceRefresh = false)
    }

    fun reloadConfiguration() {
      instance?.applyConfiguration(forceRefresh = true)
    }

    fun lockScreenNow(): Boolean {
      val service = instance ?: return false
      return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val ok = service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        DebugLogger.log("LOCK", "origen=PRUEBA_O_WIDGET resultado=$ok")
        ok
      } else {
        false
      }
    }

    fun openQuickSettingsNow(): Boolean {
      val service = instance ?: return false
      return service.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    }

    fun runAutoToggle(spec: AutoToggleSpec): Boolean {
      val service = instance ?: return false
      val engine = service.autoToggleEngine ?: return false
      service.mainHandler.post { engine.start(spec) }
      return true
    }

    fun restartFromUserAction(context: Context, canOpenSettings: Boolean) {
      DebugLogger.init(context)
      val service = instance
      val healthy = service != null && !service.tokenInvalidated
      DebugLogger.log(
        "RESTART_BTN",
        "Usuario pulso Reiniciar: conectado=$healthy accEnAjustes=${isServiceEnabled(context)}",
      )
      if (healthy && service != null) {
        service.performInternalRestart()
        Toast.makeText(context, "Doble Touch reiniciado ✓", Toast.LENGTH_SHORT).show()
        return
      }

      // NEVER call startService() on AccessibilityService (that creates a zombie service
      // with null window token and BadTokenException). Instead, open Accessibility Settings
      // directly so Android cleanly binds a fresh AccessibilityService with a valid token.
      Toast.makeText(
        context,
        "Reactiva 'Apagar Pantalla Double Touch' en Accesibilidad.",
        Toast.LENGTH_LONG,
      ).show()
      if (canOpenSettings) {
        try {
          val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          }
          context.startActivity(settingsIntent)
        } catch (_: Exception) {
          // Ignored
        }
      }
      QuickControlsWidgetProvider.updateAllWidgets(context.applicationContext)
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
      if (isConnectedNow()) return true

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
