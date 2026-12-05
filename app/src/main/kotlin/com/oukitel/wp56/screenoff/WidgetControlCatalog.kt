package com.oukitel.wp56.screenoff

import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast

data class WidgetControlItem(
  val id: String,
  val shortLabel: String,
  val fullName: String,
  val description: String,
  val iconRes: Int,
  val altIconRes: Int = iconRes,
  val activeBgStyle: Int = BG_BLUE,
  val needsActivityLaunch: Boolean = false,
) {
  companion object {
    const val BG_BLUE = 0
    const val BG_ORANGE = 1
    const val BG_GREEN = 2
  }
}

object WidgetControlCatalog {
  const val ID_WIFI = "wifi"
  const val ID_BLUETOOTH = "bluetooth"
  const val ID_VOLUME = "volume"
  const val ID_BATTERY_SAVER = "battery_saver"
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
      description = "Enciende o apaga el Wi-Fi",
      iconRes = R.drawable.ic_qs_wifi,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_BLUETOOTH,
      shortLabel = "Bluetooth",
      fullName = "Bluetooth",
      description = "Enciende o apaga el Bluetooth",
      iconRes = R.drawable.ic_qs_bluetooth,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_VOLUME,
      shortLabel = "Volumen",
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
      description = "Enciende o apaga el ahorro de batería",
      iconRes = R.drawable.ic_qs_battery_saver,
      activeBgStyle = WidgetControlItem.BG_ORANGE,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_RESTART_TOUCH,
      shortLabel = "Reiniciar",
      fullName = "Reiniciar Doble Touch",
      description = "Reinicia y reactiva el doble toque al instante",
      iconRes = R.drawable.ic_qs_restart,
      activeBgStyle = WidgetControlItem.BG_GREEN,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_FLASHLIGHT,
      shortLabel = "Linterna",
      fullName = "Linterna",
      description = "Enciende o apaga la linterna al instante",
      iconRes = R.drawable.ic_qs_flashlight,
      activeBgStyle = WidgetControlItem.BG_ORANGE,
      needsActivityLaunch = false,
    ),
    WidgetControlItem(
      id = ID_MOBILE_DATA,
      shortLabel = "Datos",
      fullName = "Datos móviles",
      description = "Control rápido de datos móviles e internet",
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
      shortLabel = "Ubicación",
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
      activeBgStyle = WidgetControlItem.BG_ORANGE,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_HOTSPOT,
      shortLabel = "Zona Wi-Fi",
      fullName = "Zona Wi-Fi (Hotspot)",
      description = "Compartir internet por Zona Wi-Fi",
      iconRes = R.drawable.ic_qs_hotspot,
      needsActivityLaunch = true,
    ),
    WidgetControlItem(
      id = ID_DND,
      shortLabel = "No molest.",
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
      activeBgStyle = WidgetControlItem.BG_ORANGE,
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

  fun getDisplayLabel(context: Context, item: WidgetControlItem, isActive: Boolean): String {
    return when (item.id) {
      ID_VOLUME -> if (isActive) "Sonido" else "Silencio"
      ID_RESTART_TOUCH -> if (isActive) "Reiniciar" else "Activar"
      else -> item.shortLabel
    }
  }

  /**
   * Executes the control action.
   * @param fromActivity true when called from a foreground Activity (safe to open Settings panels)
   */
  fun executeControl(context: Context, id: String, fromActivity: Boolean) {
    when (id) {
      ID_WIFI -> handleWifi(context, fromActivity)
      ID_BLUETOOTH -> handleBluetooth(context, fromActivity)
      ID_VOLUME -> handleVolumeToggle(context)
      ID_BATTERY_SAVER -> handleBatterySaver(context, fromActivity)
      ID_RESTART_TOUCH -> StatusBarScreenOffService.restartFromUserAction(context, fromActivity)
      ID_FLASHLIGHT -> handleFlashlightToggle(context)
      ID_MOBILE_DATA -> handleMobileData(context)
      ID_AUTO_ROTATE -> handleAutoRotate(context)
      ID_LOCATION -> safeStartActivity(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
      ID_AIRPLANE -> safeStartActivity(context, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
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

  @Suppress("DEPRECATION")
  private fun handleWifi(context: Context, fromActivity: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
      try {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wm != null) {
          val next = !wm.isWifiEnabled
          if (wm.setWifiEnabled(next)) {
            Toast.makeText(context, if (next) "Wi-Fi encendido" else "Wi-Fi apagado", Toast.LENGTH_SHORT).show()
            return
          }
        }
      } catch (_: Exception) {
        // Fall through to panel
      }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      if (safeStartActivity(context, Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))) return
      if (safeStartActivity(context, Intent(Settings.Panel.ACTION_WIFI))) return
    }
    safeStartActivity(context, Intent(Settings.ACTION_WIFI_SETTINGS))
  }

  @Suppress("DEPRECATION")
  private fun handleBluetooth(context: Context, fromActivity: Boolean) {
    val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter = bm?.adapter
    if (adapter == null) {
      Toast.makeText(context, "Bluetooth no disponible", Toast.LENGTH_SHORT).show()
      return
    }

    val isEnabled = try {
      adapter.isEnabled
    } catch (_: Exception) {
      false
    }

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
      try {
        val ok = if (isEnabled) adapter.disable() else adapter.enable()
        if (ok) {
          Toast.makeText(
            context,
            if (isEnabled) "Bluetooth apagado" else "Bluetooth encendido",
            Toast.LENGTH_SHORT,
          ).show()
          return
        }
      } catch (_: SecurityException) {
        // Fall through to settings/dialog
      } catch (_: Exception) {
        // Fall through
      }
    }

    if (!isEnabled && fromActivity) {
      try {
        val enableIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
        if (safeStartActivity(context, enableIntent)) return
      } catch (_: Exception) {
        // Fall through to settings
      }
    }

    safeStartActivity(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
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
          if (canSetSilent) "Sonido silenciado" else "Modo vibrar / multimedia silenciado",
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
        am.setStreamVolume(AudioManager.STREAM_MUSIC, restoreMusic, AudioManager.FLAG_SHOW_UI)
        val currentRing = am.getStreamVolume(AudioManager.STREAM_RING)
        if (currentRing == 0) {
          val maxRing = am.getStreamMaxVolume(AudioManager.STREAM_RING)
          am.setStreamVolume(AudioManager.STREAM_RING, (maxRing * 2 / 3).coerceAtLeast(1), 0)
        }
        Toast.makeText(context, "Sonido activado", Toast.LENGTH_SHORT).show()
      }
    } catch (_: SecurityException) {
      am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
    } catch (_: Exception) {
      am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
    }
  }

  private fun handleBatterySaver(context: Context, fromActivity: Boolean) {
    val isCurrentlyOn = isControlActive(context, ID_BATTERY_SAVER)
    // Direct toggle if user granted WRITE_SECURE_SETTINGS via ADB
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
    } catch (_: SecurityException) {
      // Expected on non-rooted/non-ADB devices
    } catch (_: Exception) {
      // Fall through
    }

    if (!safeStartActivity(context, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))) {
      safeStartActivity(context, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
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
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      if (safeStartActivity(context, Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))) return
    }
    if (!safeStartActivity(context, Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))) {
      safeStartActivity(context, Intent(Settings.ACTION_WIRELESS_SETTINGS))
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
          if (next == 1) "Rotación automática activada" else "Rotación automática desactivada",
          Toast.LENGTH_SHORT,
        ).show()
        return
      } catch (_: Exception) {
        // Fall through
      }
    }
    Toast.makeText(
      context,
      "Permite 'Modificar ajustes del sistema' para cambiar rotación en 1 toque",
      Toast.LENGTH_LONG,
    ).show()
    val intent = Intent(
      Settings.ACTION_MANAGE_WRITE_SETTINGS,
      Uri.parse("package:${context.packageName}"),
    )
    if (!safeStartActivity(context, intent)) {
      safeStartActivity(context, Intent(Settings.ACTION_DISPLAY_SETTINGS))
    }
  }

  private fun handleHotspot(context: Context) {
    val tetherIntent = Intent().apply {
      component = ComponentName("com.android.settings", "com.android.settings.TetherSettings")
    }
    if (!safeStartActivity(context, tetherIntent)) {
      safeStartActivity(context, Intent(Settings.ACTION_WIRELESS_SETTINGS))
    }
  }

  private fun handleDndToggle(context: Context) {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    if (nm.isNotificationPolicyAccessGranted) {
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
    Toast.makeText(
      context,
      "Permite acceso a 'No molestar' para activarlo en 1 toque",
      Toast.LENGTH_LONG,
    ).show()
    safeStartActivity(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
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
    Toast.makeText(
      context,
      "Permite 'Modificar ajustes del sistema' para cambiar brillo en 1 toque",
      Toast.LENGTH_LONG,
    ).show()
    val intent = Intent(
      Settings.ACTION_MANAGE_WRITE_SETTINGS,
      Uri.parse("package:${context.packageName}"),
    )
    if (!safeStartActivity(context, intent)) {
      safeStartActivity(context, Intent(Settings.ACTION_DISPLAY_SETTINGS))
    }
  }

  private fun handleNfc(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      if (safeStartActivity(context, Intent(Settings.Panel.ACTION_NFC))) return
    }
    safeStartActivity(context, Intent(Settings.ACTION_NFC_SETTINGS))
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
