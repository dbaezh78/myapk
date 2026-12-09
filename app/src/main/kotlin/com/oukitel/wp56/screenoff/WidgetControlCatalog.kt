package com.oukitel.wp56.screenoff

import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast

data class BatteryStatus(
  val percent: Int,
  val isCharging: Boolean,
)

data class WidgetControlItem(
  val id: String,
  val shortLabel: String,
  val fullName: String,
  val description: String,
  val iconRes: Int,
  val altIconRes: Int = iconRes,
  val needsActivityLaunch: Boolean = false,
)

object WidgetControlCatalog {
  const val ID_WIFI = "wifi"
  const val ID_BLUETOOTH = "bluetooth"
  const val ID_VOLUME = "volume"
  const val ID_BATTERY_SAVER = "battery_saver"
  const val ID_BATTERY_LEVEL = "battery_level"
  const val ID_RESTART_TOUCH = "restart_touch"
  const val ID_FLASHLIGHT = "flashlight"
  const val ID_MOBILE_DATA = "mobile_data"
  const val ID_AUTO_ROTATE = "auto_rotate"
  const val ID_LOCATION = "location"
  const val ID_AIRPLANE = "airplane"
  const val ID_HOTSPOT = "hotspot"
  const val ID_DND = "dnd"
  const val ID_AUTO_BRIGHTNESS = "auto_brightness"
  const val ID_NFC = "nfc"
  const val ID_SCREEN_OFF = "screen_off"
  const val ID_QUICK_SETTINGS = "quick_settings"

  val DEFAULT_IDS = listOf(
    ID_WIFI,
    ID_BLUETOOTH,
    ID_VOLUME,
    ID_BATTERY_SAVER,
    ID_RESTART_TOUCH,
  )

  val ALL_ITEMS: List<WidgetControlItem> = listOf(
    WidgetControlItem(
      id = ID_WIFI,
      shortLabel = "Wi-Fi",
      fullName = "Wi-Fi",
      description = "Enciende o apaga el Wi-Fi directamente",
      iconRes = R.drawable.ic_qs_wifi,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_BLUETOOTH,
      shortLabel = "Bluetooth",
      fullName = "Bluetooth",
      description = "Enciende o apaga el Bluetooth directamente",
      iconRes = R.drawable.ic_qs_bluetooth,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_VOLUME,
      shortLabel = "Sonido",
      fullName = "Volumen (Sonido / Silencio)",
      description = "Activa o silencia el sonido al instante",
      iconRes = R.drawable.ic_qs_volume_on,
      altIconRes = R.drawable.ic_qs_volume_off,
      needsActivityLaunch = false,
    ),
    WidgetControlItem(
      id = ID_BATTERY_SAVER,
      shortLabel = "Ahorro",
      fullName = "Ahorro de batería",
      description = "Enciende o apaga el ahorro de batería directamente",
      iconRes = R.drawable.ic_qs_battery_saver,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_BATTERY_LEVEL,
      shortLabel = "Batería",
      fullName = "Porcentaje de batería",
      description = "Muestra el % de batería actual (y si está cargando) en el widget",
      iconRes = R.drawable.ic_qs_battery,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_RESTART_TOUCH,
      shortLabel = "Reiniciar",
      fullName = "Reiniciar Doble Touch",
      description = "Reinicia y reactiva el doble toque al instante",
      iconRes = R.drawable.ic_qs_restart,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_FLASHLIGHT,
      shortLabel = "Linterna",
      fullName = "Linterna",
      description = "Enciende o apaga la linterna al instante",
      iconRes = R.drawable.ic_qs_flashlight,
      needsActivityLaunch = false,
    ),
    WidgetControlItem(
      id = ID_MOBILE_DATA,
      shortLabel = "Datos",
      fullName = "Datos móviles",
      description = "Enciende o apaga los datos móviles directamente",
      iconRes = R.drawable.ic_qs_mobile_data,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_AUTO_ROTATE,
      shortLabel = "Rotación",
      fullName = "Rotación automática",
      description = "Activa o desactiva el giro de pantalla",
      iconRes = R.drawable.ic_qs_auto_rotate,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_LOCATION,
      shortLabel = "GPS",
      fullName = "Ubicación (GPS)",
      description = "Activa o desactiva la ubicación GPS",
      iconRes = R.drawable.ic_qs_location,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_AIRPLANE,
      shortLabel = "Avión",
      fullName = "Modo avión",
      description = "Activa o desactiva el modo avión",
      iconRes = R.drawable.ic_qs_airplane,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_HOTSPOT,
      shortLabel = "Hotspot",
      fullName = "Zona Wi-Fi (Hotspot)",
      description = "Enciende o apaga Zona Wi-Fi",
      iconRes = R.drawable.ic_qs_hotspot,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_DND,
      shortLabel = "No mol.",
      fullName = "No molestar",
      description = "Activa o desactiva No molestar",
      iconRes = R.drawable.ic_qs_dnd,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_AUTO_BRIGHTNESS,
      shortLabel = "Brillo",
      fullName = "Brillo automático",
      description = "Activa o desactiva el brillo automático",
      iconRes = R.drawable.ic_qs_brightness,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_NFC,
      shortLabel = "NFC",
      fullName = "NFC",
      description = "Activa o desactiva NFC",
      iconRes = R.drawable.ic_qs_nfc,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_SCREEN_OFF,
      shortLabel = "Apagar",
      fullName = "Apagar pantalla",
      description = "Bloquea y apaga la pantalla en 1 toque",
      iconRes = R.drawable.ic_qs_screen_off,
      needsActivityLaunch = false,
    ),
    WidgetControlItem(
      id = ID_QUICK_SETTINGS,
      shortLabel = "Panel",
      fullName = "Panel superior rápido",
      description = "Baja el panel de botones rápidos de arriba",
      iconRes = R.drawable.ic_qs_quick_settings,
      needsActivityLaunch = false,
    ),
  )

  val ALL_IDS_SET: Set<String> = ALL_ITEMS.map { it.id }.toSet()

  fun findById(id: String): WidgetControlItem? = ALL_ITEMS.firstOrNull { it.id == id }

  @Volatile
  var isTorchEnabled: Boolean = false

  fun getBatteryStatus(context: Context): BatteryStatus {
    return try {
      val intent = context.applicationContext.registerReceiver(
        null,
        IntentFilter(Intent.ACTION_BATTERY_CHANGED),
      )
      val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
      val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
      var percent = if (level >= 0 && scale > 0) {
        ((level * 100f) / scale).toInt().coerceIn(0, 100)
      } else {
        -1
      }
      if (percent < 0) {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (cap in 0..100) {
          percent = cap
        }
      }
      val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
      val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
      BatteryStatus(percent = percent, isCharging = isCharging)
    } catch (_: Exception) {
      BatteryStatus(percent = -1, isCharging = false)
    }
  }

  fun isControlActive(context: Context, id: String): Boolean {
    return when (id) {
      ID_WIFI -> {
        try {
          val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
          wm?.isWifiEnabled == true
        } catch (_: Exception) {
          false
        }
      }
      ID_BLUETOOTH -> {
        try {
          val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
          bm?.adapter?.isEnabled == true
        } catch (_: Exception) {
          false
        }
      }
      ID_VOLUME -> {
        try {
          val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
          val ringNormal = am?.ringerMode == AudioManager.RINGER_MODE_NORMAL
          val mediaVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 1
          ringNormal && (mediaVol > 0 || !AppPreferences.isVolumeMutedByWidget(context))
        } catch (_: Exception) {
          true
        }
      }
      ID_BATTERY_SAVER -> {
        try {
          val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
          pm?.isPowerSaveMode == true
        } catch (_: Exception) {
          false
        }
      }
      ID_BATTERY_LEVEL -> getBatteryStatus(context).isCharging
      ID_RESTART_TOUCH -> StatusBarScreenOffService.isConnectedNow()
      ID_FLASHLIGHT -> isTorchEnabled
      ID_MOBILE_DATA -> {
        try {
          val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
          val net = cm?.activeNetwork
          val caps = if (net != null) cm.getNetworkCapabilities(net) else null
          caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        } catch (_: Exception) {
          false
        }
      }
      ID_AUTO_ROTATE -> {
        try {
          Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        } catch (_: Exception) {
          false
        }
      }
      ID_LOCATION -> {
        try {
          val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm?.isLocationEnabled == true
          } else {
            @Suppress("DEPRECATION")
            Settings.Secure.getInt(context.contentResolver, Settings.Secure.LOCATION_MODE, 0) != 0
          }
        } catch (_: Exception) {
          false
        }
      }
      ID_AIRPLANE -> {
        try {
          Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        } catch (_: Exception) {
          false
        }
      }
      ID_DND -> {
        try {
          val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
          val filter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
          filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        } catch (_: Exception) {
          false
        }
      }
      ID_AUTO_BRIGHTNESS -> {
        try {
          Settings.System.getInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
          ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        } catch (_: Exception) {
          false
        }
      }
      ID_NFC -> {
        try {
          NfcAdapter.getDefaultAdapter(context)?.isEnabled == true
        } catch (_: Exception) {
          false
        }
      }
      else -> false
    }
  }

  fun getDisplayIconRes(context: Context, item: WidgetControlItem, isActive: Boolean): Int {
    if (item.id == ID_BATTERY_LEVEL) {
      val status = getBatteryStatus(context)
      return when {
        status.isCharging -> R.drawable.ic_qs_battery_charging
        status.percent in 0..20 -> R.drawable.ic_qs_battery_low
        else -> R.drawable.ic_qs_battery
      }
    }
    return if (!isActive && item.altIconRes != item.iconRes) item.altIconRes else item.iconRes
  }

  fun getDisplayLabel(context: Context, item: WidgetControlItem, isActive: Boolean): String {
    return when (item.id) {
      ID_VOLUME -> if (isActive) "Sonido" else "Silencio"
      ID_BATTERY_LEVEL -> {
        val status = getBatteryStatus(context)
        when {
          status.percent < 0 -> "--%"
          status.isCharging -> "⚡${status.percent}%"
          else -> "${status.percent}%"
        }
      }
      ID_RESTART_TOUCH -> if (isActive) "Reiniciar" else "Activar"
      else -> item.shortLabel
    }
  }

  fun executeControl(context: Context, id: String, fromActivity: Boolean) {
    when (id) {
      ID_WIFI -> handleWifi(context)
      ID_BLUETOOTH -> handleBluetooth(context)
      ID_VOLUME -> handleVolumeToggle(context)
      ID_BATTERY_SAVER -> handleBatterySaver(context)
      ID_BATTERY_LEVEL -> handleBatteryLevel(context)
      ID_RESTART_TOUCH -> StatusBarScreenOffService.restartFromUserAction(context, fromActivity)
      ID_FLASHLIGHT -> handleFlashlightToggle(context)
      ID_MOBILE_DATA -> handleMobileData(context)
      ID_AUTO_ROTATE -> handleAutoRotate(context)
      ID_LOCATION -> handleLocation(context)
      ID_AIRPLANE -> handleAirplane(context)
      ID_HOTSPOT -> handleHotspot(context)
      ID_DND -> handleDndToggle(context)
      ID_AUTO_BRIGHTNESS -> handleAutoBrightness(context)
      ID_NFC -> handleNfc(context)
      ID_SCREEN_OFF -> {
        if (!StatusBarScreenOffService.lockScreenNow()) {
          Toast.makeText(context, "Activa o reinicia Doble Touch primero", Toast.LENGTH_SHORT).show()
        }
      }
      ID_QUICK_SETTINGS -> {
        if (!StatusBarScreenOffService.openQuickSettingsNow()) {
          Toast.makeText(context, "Activa o reinicia Doble Touch primero", Toast.LENGTH_SHORT).show()
        }
      }
    }
  }

  private fun resolveFirstIntent(context: Context, vararg intents: Intent): Intent {
    val pm = context.packageManager
    for (intent in intents) {
      if (pm.resolveActivity(intent, 0) != null) return intent
    }
    return intents.last()
  }

  @Suppress("DEPRECATION")
  private fun handleWifi(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
      try {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wm != null) {
          val next = !wm.isWifiEnabled
          if (wm.setWifiEnabled(next)) {
            Toast.makeText(context, if (next) "Wi-Fi activado" else "Wi-Fi desactivado", Toast.LENGTH_SHORT).show()
            return
          }
        }
      } catch (_: Exception) {
        // Fall through
      }
    }

    val panelIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      resolveFirstIntent(
        context,
        Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
        Intent(Settings.Panel.ACTION_WIFI),
        Intent(Settings.ACTION_WIFI_SETTINGS),
      )
    } else {
      Intent(Settings.ACTION_WIFI_SETTINGS)
    }

    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_WIFI,
        displayName = "Wi-Fi",
        initialState = isControlActive(context, ID_WIFI),
        keywords = listOf("wi-fi", "wifi", "usar wi-fi", "use wi-fi"),
        excludeKeywords = listOf(
          "datos",
          "mobile",
          "sim",
          "zona",
          "hotspot",
          "llamadas",
          "automaticamente",
          "automatically",
          "notificar",
          "notify",
        ),
        preferredViewIds = listOf("wifi_toggle"),
        tryQuickSettingsFirst = false,
        fallbackIntent = panelIntent,
        allowSingleSwitchMatch = true,
      ),
    )

    if (!started) {
      Toast.makeText(context, "Activa Doble Touch para alternar Wi-Fi automáticamente", Toast.LENGTH_SHORT).show()
      safeStartActivity(context, panelIntent)
    }
  }

  @Suppress("DEPRECATION")
  private fun handleBluetooth(context: Context) {
    val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter = bm?.adapter
    if (adapter == null) {
      Toast.makeText(context, "Bluetooth no disponible", Toast.LENGTH_SHORT).show()
      return
    }

    val isEnabled = isControlActive(context, ID_BLUETOOTH)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
      try {
        val ok = if (isEnabled) adapter.disable() else adapter.enable()
        if (ok) {
          Toast.makeText(
            context,
            if (isEnabled) "Bluetooth desactivado" else "Bluetooth activado",
            Toast.LENGTH_SHORT,
          ).show()
          return
        }
      } catch (_: Exception) {
        // Fall through
      }
    }

    val fallback = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_BLUETOOTH,
        displayName = "Bluetooth",
        initialState = isEnabled,
        keywords = listOf("bluetooth", "usar bluetooth", "use bluetooth"),
        excludeKeywords = listOf("compartir", "tether", "anclaje", "escaneo", "scanning"),
        navKeywords = listOf("preferencias de conexion", "connection preferences", "bluetooth"),
        tryQuickSettingsFirst = true,
        fallbackIntent = fallback,
        allowSingleSwitchMatch = true,
      ),
    )

    if (!started) {
      Toast.makeText(context, "Activa Doble Touch para alternar Bluetooth automáticamente", Toast.LENGTH_SHORT).show()
      safeStartActivity(context, fallback)
    }
  }

  private fun handleVolumeToggle(context: Context) {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    val canSetSilent = nm?.isNotificationPolicyAccessGranted == true
    val currentlyOn = isControlActive(context, ID_VOLUME)

    try {
      if (currentlyOn) {
        val currentMusic = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (currentMusic > 0) {
          AppPreferences.setSavedMusicVolume(context, currentMusic)
        }
        AppPreferences.setVolumeMutedByWidget(context, true)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        am.ringerMode = if (canSetSilent) {
          AudioManager.RINGER_MODE_SILENT
        } else {
          AudioManager.RINGER_MODE_VIBRATE
        }
        Toast.makeText(
          context,
          if (canSetSilent) "Sonido silenciado" else "Silencio / Vibrar",
          Toast.LENGTH_SHORT,
        ).show()
      } else {
        AppPreferences.setVolumeMutedByWidget(context, false)
        am.ringerMode = AudioManager.RINGER_MODE_NORMAL
        val maxMusic = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val savedMusic = AppPreferences.getSavedMusicVolume(context)
        val restoreMusic = when {
          savedMusic > 0 -> savedMusic.coerceAtMost(maxMusic)
          else -> (maxMusic / 2).coerceAtLeast(1)
        }
        am.setStreamVolume(AudioManager.STREAM_MUSIC, restoreMusic, 0)
        val currentRing = am.getStreamVolume(AudioManager.STREAM_RING)
        if (currentRing == 0) {
          val maxRing = am.getStreamMaxVolume(AudioManager.STREAM_RING)
          am.setStreamVolume(AudioManager.STREAM_RING, (maxRing * 2 / 3).coerceAtLeast(1), 0)
        }
        Toast.makeText(context, "Sonido activado", Toast.LENGTH_SHORT).show()
      }
    } catch (_: Exception) {
      am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
    }
  }

  private fun handleBatterySaver(context: Context) {
    val isCurrentlyOn = isControlActive(context, ID_BATTERY_SAVER)
    try {
      val next = if (isCurrentlyOn) 0 else 1
      if (Settings.Global.putInt(context.contentResolver, "low_power", next)) {
        Toast.makeText(
          context,
          if (next == 1) "Ahorro de batería activado" else "Ahorro de batería desactivado",
          Toast.LENGTH_SHORT,
        ).show()
        return
      }
    } catch (_: Exception) {
      // Expected without WRITE_SECURE_SETTINGS
    }

    val fallback = Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_BATTERY_SAVER,
        displayName = "Ahorro de batería",
        initialState = isCurrentlyOn,
        keywords = listOf(
          "usar ahorro de bateria",
          "ahorro de bateria",
          "use battery saver",
          "battery saver",
        ),
        excludeKeywords = listOf(
          "extremo",
          "extreme",
          "programar",
          "schedule",
          "desactivar",
          "turn off",
          "carga",
          "charge",
          "90%",
        ),
        tryQuickSettingsFirst = false,
        fallbackIntent = fallback,
        allowSingleSwitchMatch = true,
      ),
    )

    if (!started) {
      if (!safeStartActivity(context, fallback)) {
        safeStartActivity(context, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
      }
    }
  }

  private fun handleBatteryLevel(context: Context) {
    val status = getBatteryStatus(context)
    val label = when {
      status.percent < 0 -> "Batería desconocida"
      status.isCharging -> "Batería: ${status.percent}% (Cargando)"
      else -> "Batería: ${status.percent}%"
    }
    Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
    if (!safeStartActivity(context, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))) {
      safeStartActivity(context, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
    }
  }

  private fun handleFlashlightToggle(context: Context) {
    try {
      val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
      val cameraId = cm.cameraIdList.firstOrNull { id ->
        val chars = cm.getCameraCharacteristics(id)
        val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        val facing = chars.get(CameraCharacteristics.LENS_FACING)
        hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
      } ?: cm.cameraIdList.firstOrNull { id ->
        cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
      }

      if (cameraId == null) {
        Toast.makeText(context, "Linterna no disponible", Toast.LENGTH_SHORT).show()
        return
      }

      val next = !isTorchEnabled
      cm.setTorchMode(cameraId, next)
      isTorchEnabled = next
    } catch (_: Exception) {
      Toast.makeText(context, "No se pudo cambiar la linterna", Toast.LENGTH_SHORT).show()
    }
  }

  private fun handleMobileData(context: Context) {
    val panelIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      resolveFirstIntent(
        context,
        Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
        Intent(Settings.ACTION_DATA_ROAMING_SETTINGS),
      )
    } else {
      Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
    }

    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_MOBILE_DATA,
        displayName = "Datos móviles",
        initialState = null,
        keywords = listOf(
          "datos moviles",
          "mobile data",
          "datos",
          "claro",
          "altice",
          "viva",
          "sim",
          "4g",
          "5g",
          "lte",
        ),
        excludeKeywords = listOf("wi-fi", "wifi", "roaming", "itinerancia"),
        preferredViewIds = listOf("mobile_toggle"),
        tryQuickSettingsFirst = false,
        fallbackIntent = panelIntent,
      ),
    )

    if (!started) {
      safeStartActivity(context, panelIntent)
    }
  }

  private fun handleAutoRotate(context: Context) {
    if (Settings.System.canWrite(context)) {
      try {
        val current = Settings.System.getInt(
          context.contentResolver,
          Settings.System.ACCELEROMETER_ROTATION,
          0,
        )
        val next = if (current == 1) 0 else 1
        Settings.System.putInt(
          context.contentResolver,
          Settings.System.ACCELEROMETER_ROTATION,
          next,
        )
        Toast.makeText(
          context,
          if (next == 1) "Rotación activada" else "Rotación desactivada",
          Toast.LENGTH_SHORT,
        ).show()
        return
      } catch (_: Exception) {
        // Fall through
      }
    }

    val fallback = Intent(Settings.ACTION_DISPLAY_SETTINGS)
    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_AUTO_ROTATE,
        displayName = "Rotación automática",
        initialState = isControlActive(context, ID_AUTO_ROTATE),
        keywords = listOf("rotacion", "girar", "auto-rotate", "rotate"),
        tryQuickSettingsFirst = true,
        fallbackIntent = fallback,
      ),
    )
    if (!started) {
      safeStartActivity(context, fallback)
    }
  }

  private fun handleLocation(context: Context) {
    val fallback = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_LOCATION,
        displayName = "Ubicación GPS",
        initialState = isControlActive(context, ID_LOCATION),
        keywords = listOf("usar ubicacion", "ubicacion", "use location", "location"),
        tryQuickSettingsFirst = false,
        fallbackIntent = fallback,
        allowSingleSwitchMatch = true,
      ),
    )
    if (!started) {
      safeStartActivity(context, fallback)
    }
  }

  private fun handleAirplane(context: Context) {
    val fallback = Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_AIRPLANE,
        displayName = "Modo avión",
        initialState = isControlActive(context, ID_AIRPLANE),
        keywords = listOf("modo avion", "avion", "airplane"),
        excludeKeywords = listOf("wi-fi", "wifi", "bluetooth"),
        tryQuickSettingsFirst = true,
        fallbackIntent = fallback,
      ),
    )
    if (!started) {
      safeStartActivity(context, fallback)
    }
  }

  private fun handleHotspot(context: Context) {
    val tetherIntent = Intent().apply {
      component = ComponentName("com.android.settings", "com.android.settings.TetherSettings")
    }
    val fallback = resolveFirstIntent(context, tetherIntent, Intent(Settings.ACTION_WIRELESS_SETTINGS))
    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_HOTSPOT,
        displayName = "Zona Wi-Fi",
        initialState = null,
        keywords = listOf("zona wi-fi", "zona wifi", "hotspot", "punto de acceso"),
        navKeywords = listOf("zona wi-fi", "zona wifi", "wi-fi hotspot", "punto de acceso"),
        excludeKeywords = listOf("usb", "bluetooth", "ethernet", "automaticamente", "automatically"),
        tryQuickSettingsFirst = true,
        fallbackIntent = fallback,
        allowSingleSwitchMatch = true,
      ),
    )
    if (!started) {
      safeStartActivity(context, fallback)
    }
  }

  private fun handleDndToggle(context: Context) {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    if (nm != null && nm.isNotificationPolicyAccessGranted) {
      try {
        val currentlyOn = isControlActive(context, ID_DND)
        nm.setInterruptionFilter(
          if (currentlyOn) {
            NotificationManager.INTERRUPTION_FILTER_ALL
          } else {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
          },
        )
        Toast.makeText(
          context,
          if (currentlyOn) "No molestar desactivado" else "No molestar activado",
          Toast.LENGTH_SHORT,
        ).show()
        return
      } catch (_: Exception) {
        // Fall through
      }
    }

    val fallback = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_DND,
        displayName = "No molestar",
        initialState = isControlActive(context, ID_DND),
        keywords = listOf("no molestar", "do not disturb"),
        tryQuickSettingsFirst = true,
        fallbackIntent = null,
      ),
    )
    if (!started) {
      safeStartActivity(context, fallback)
    }
  }

  private fun handleAutoBrightness(context: Context) {
    if (Settings.System.canWrite(context)) {
      try {
        val current = Settings.System.getInt(
          context.contentResolver,
          Settings.System.SCREEN_BRIGHTNESS_MODE,
          Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        )
        val next = if (current == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
          Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        } else {
          Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        }
        Settings.System.putInt(
          context.contentResolver,
          Settings.System.SCREEN_BRIGHTNESS_MODE,
          next,
        )
        Toast.makeText(
          context,
          if (next == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
            "Brillo automático activado"
          } else {
            "Brillo manual activado"
          },
          Toast.LENGTH_SHORT,
        ).show()
        return
      } catch (_: Exception) {
        // Fall through
      }
    }

    val fallback = Intent(Settings.ACTION_DISPLAY_SETTINGS)
    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_AUTO_BRIGHTNESS,
        displayName = "Brillo automático",
        initialState = isControlActive(context, ID_AUTO_BRIGHTNESS),
        keywords = listOf("brillo adaptable", "brillo automatico", "adaptive brightness", "auto brightness"),
        tryQuickSettingsFirst = false,
        fallbackIntent = fallback,
      ),
    )
    if (!started) {
      safeStartActivity(context, fallback)
    }
  }

  private fun handleNfc(context: Context) {
    val fallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      resolveFirstIntent(context, Intent(Settings.Panel.ACTION_NFC), Intent(Settings.ACTION_NFC_SETTINGS))
    } else {
      Intent(Settings.ACTION_NFC_SETTINGS)
    }

    val started = StatusBarScreenOffService.runAutoToggle(
      AutoToggleSpec(
        controlId = ID_NFC,
        displayName = "NFC",
        initialState = isControlActive(context, ID_NFC),
        keywords = listOf("usar nfc", "nfc", "use nfc"),
        excludeKeywords = listOf("requerir", "require", "desbloquear", "unlock"),
        tryQuickSettingsFirst = false,
        fallbackIntent = fallback,
        allowSingleSwitchMatch = true,
      ),
    )
    if (!started) {
      safeStartActivity(context, fallback)
    }
  }

  private fun safeStartActivity(context: Context, intent: Intent): Boolean {
    return try {
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      context.startActivity(intent)
      true
    } catch (_: Exception) {
      false
    }
  }
}
