package com.oukitel.wp56.screenoff

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DebugLogger {
  private const val LOG_FILE_NAME = "dtouchoff_debug.log"
  private const val PREFS_NAME = "dtouchoff_log_meta"
  private const val KEY_LAST_EXIT_TS = "last_logged_exit_ts"
  private const val MAX_LOG_LINES = 650

  private val lock = Any()
  private val dateFormat = SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.US)

  @Volatile
  private var appContext: Context? = null

  @Volatile
  var onLogUpdated: (() -> Unit)? = null

  fun init(context: Context) {
    appContext = context.applicationContext
    recordProcessExitHistory(context.applicationContext)
  }

  fun log(tag: String, message: String) {
    val ctx = appContext ?: return
    val ts = synchronized(dateFormat) { dateFormat.format(Date()) }
    val line = "$ts [$tag] $message"
    appendRawLine(ctx, line)
  }

  fun logException(tag: String, message: String, throwable: Throwable) {
    val sw = StringWriter()
    throwable.printStackTrace(PrintWriter(sw))
    val trace = sw.toString().lines().take(12).joinToString("\n")
    log(tag, "$message\n$trace")
  }

  fun recordProcessExitHistory(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    try {
      val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
      val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 8)
      if (exits.isEmpty()) return

      val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      var lastLoggedTs = prefs.getLong(KEY_LAST_EXIT_TS, 0L)
      var newestTs = lastLoggedTs

      // Log in chronological order (oldest -> newest)
      val unseen = exits.filter { it.timestamp > lastLoggedTs }.sortedBy { it.timestamp }
      for (info in unseen) {
        val exitTime = synchronized(dateFormat) { dateFormat.format(Date(info.timestamp)) }
        val reasonName = exitReasonToString(info.reason)
        val desc = info.description?.take(180) ?: "sin descripcion"
        val pssMb = info.pss / 1024L
        val msg =
          "MUERTE_PROCESO_ANTERIOR hora=$exitTime pid=${info.pid} motivo=$reasonName(${info.reason}) status=${info.status} imp=${info.importance} ram=${pssMb}MB desc=$desc"
        log("SYS_EXIT", msg)
        if (info.timestamp > newestTs) {
          newestTs = info.timestamp
        }
      }

      if (newestTs > lastLoggedTs) {
        prefs.edit().putLong(KEY_LAST_EXIT_TS, newestTs).apply()
      }
    } catch (e: Exception) {
      log("SYS_EXIT", "No se pudo leer historial de cierres: ${e.javaClass.simpleName}: ${e.message}")
    }
  }

  fun readAllLogs(context: Context): String {
    synchronized(lock) {
      return try {
        val file = File(context.filesDir, LOG_FILE_NAME)
        if (!file.exists()) {
          "(Sin eventos registrados todavia)"
        } else {
          val text = file.readText()
          if (text.isBlank()) "(Sin eventos registrados todavia)" else text
        }
      } catch (e: Exception) {
        "Error leyendo log: ${e.message}"
      }
    }
  }

  fun readRecentLogs(context: Context, maxLines: Int = 120): String {
    synchronized(lock) {
      return try {
        val file = File(context.filesDir, LOG_FILE_NAME)
        if (!file.exists()) {
          "(Sin eventos registrados todavia)"
        } else {
          val lines = file.readLines()
          if (lines.isEmpty()) {
            "(Sin eventos registrados todavia)"
          } else {
            lines.takeLast(maxLines).joinToString("\n")
          }
        }
      } catch (e: Exception) {
        "Error leyendo log: ${e.message}"
      }
    }
  }

  fun clearLogs(context: Context) {
    synchronized(lock) {
      try {
        val file = File(context.filesDir, LOG_FILE_NAME)
        if (file.exists()) {
          file.writeText("")
        }
      } catch (_: Exception) {
        // Ignored
      }
    }
    log("LOG", "Registro limpiado por el usuario")
  }

  fun isAccessibilityShortcutEnabledForUs(context: Context): Boolean {
    return try {
      val cr = context.contentResolver
      val pkg = context.packageName
      val btnTargets = android.provider.Settings.Secure.getString(cr, "accessibility_button_targets").orEmpty()
      val shortcutTargets = android.provider.Settings.Secure.getString(cr, "accessibility_shortcut_target_service").orEmpty()
      btnTargets.contains(pkg) || shortcutTargets.contains(pkg)
    } catch (_: Exception) {
      false
    }
  }

  fun buildDiagnosticHeader(context: Context): String {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val ignoringBat = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    val connected = StatusBarScreenOffService.isConnectedNow()
    val enabledSettings = StatusBarScreenOffService.isServiceEnabled(context)
    val shortcutOn = isAccessibilityShortcutEnabledForUs(context)
    val snap = StatusBarScreenOffService.getDiagnosticSnapshot()

    return buildString {
      appendLine("=== DIAGNOSTICO DOUBLE TOUCH (v2.5) ===")
      appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
      appendLine("PID actual: ${Process.myPid()} | Bateria sin restriccion: ${if (ignoringBat) "SI" else "NO"}")
      appendLine("Servicio conectado: ${if (connected) "SI" else "NO"} | Activo en Ajustes: ${if (enabledSettings) "SI" else "NO"}")
      appendLine("Acceso directo (boton muñequito): ${if (shortcutOn) "ACTIVO (DESACTIVAR!)" else "NO"}")
      appendLine("Overlay barra: ${snap.statusBarAttached} | Overlay escritorio: ${snap.outsideAttached}")
      appendLine("En escritorio: ${snap.isOnHomeScreen} | Teclado abierto: ${snap.isKeyboardOpen} | Ultima app: ${snap.lastWindowPackage}")
      appendLine("Launchers detectados: ${snap.launchers}")
      appendLine("=======================================")
    }
  }

  private fun appendRawLine(context: Context, line: String) {
    synchronized(lock) {
      try {
        val file = File(context.filesDir, LOG_FILE_NAME)
        file.appendText(line + "\n")
        if (file.length() > 70_000L) {
          val lines = file.readLines()
          if (lines.size > MAX_LOG_LINES) {
            val trimmed = lines.takeLast(MAX_LOG_LINES - 100)
            file.writeText(trimmed.joinToString("\n") + "\n")
          }
        }
      } catch (_: Exception) {
        // Ignored
      }
    }
    onLogUpdated?.invoke()
  }

  private fun exitReasonToString(reason: Int): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return reason.toString()
    return when (reason) {
      ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
      ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
      ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY(LMK)"
      ApplicationExitInfo.REASON_CRASH -> "CRASH_JAVA"
      ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
      ApplicationExitInfo.REASON_ANR -> "ANR"
      ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INIT_FAILURE"
      ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
      ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE"
      ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
      ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
      ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
      ApplicationExitInfo.REASON_OTHER -> "OTHER(OEM/SYSTEM)"
      ApplicationExitInfo.REASON_FREEZER -> "FREEZER"
      15 -> "PACKAGE_STATE_CHANGE"
      16 -> "PACKAGE_UPDATED"
      else -> "UNKNOWN"
    }
  }
}
