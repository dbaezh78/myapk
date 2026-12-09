package com.oukitel.wp56.screenoff

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

  private lateinit var tabConfigButton: Button
  private lateinit var tabLogButton: Button
  private lateinit var configTabView: ScrollView
  private lateinit var logTabView: LinearLayout

  private lateinit var statusDotView: View
  private lateinit var statusTitleText: TextView
  private lateinit var statusDetailText: TextView
  private lateinit var restartButton: Button
  private lateinit var shortcutWarningCard: LinearLayout
  private lateinit var batteryButton: Button
  private lateinit var zoneSpinner: Spinner
  private lateinit var actionSpinner: Spinner
  private lateinit var actionButton: Button
  private lateinit var updateButton: Button
  private lateinit var testDoubleTapBox: LinearLayout
  private val widgetCheckBoxes = mutableMapOf<String, CheckBox>()
  private var isUpdatingWidgetCheckBoxes = false

  // Log tab views
  private lateinit var diagSummaryText: TextView
  private lateinit var logContentText: TextView
  private lateinit var logScrollView: ScrollView
  private var currentTab: Int = TAB_CONFIG

  private val zoneOptions = arrayOf(
    "En el escritorio y barra superior",
    "Solo en la barra superior",
  )

  private val actionOptions = arrayOf(
    "Apagar pantalla",
    "Encender pantalla",
    "Apagar y Encender pantalla",
  )

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    DebugLogger.init(this)
    setContentView(buildRootView())

    StatusBarScreenOffService.onStateChanged = {
      runOnUiThread {
        refreshUiState()
        if (currentTab == TAB_LOG) refreshLogView(scrollToBottom = false)
      }
    }

    DebugLogger.onLogUpdated = {
      runOnUiThread {
        if (currentTab == TAB_LOG) refreshLogView(scrollToBottom = false)
      }
    }

    selectTab(TAB_CONFIG)
    requestIgnoreBatteryOptimizationsIfNeeded()
  }

  override fun onResume() {
    super.onResume()
    DebugLogger.recordProcessExitHistory(this)
    StatusBarScreenOffService.ensureHealthyIfNeeded()
    QuickControlsWidgetProvider.updateAllWidgets(this)
    refreshUiState()
    if (currentTab == TAB_LOG) {
      refreshLogView(scrollToBottom = true)
    }
  }

  override fun onDestroy() {
    StatusBarScreenOffService.onStateChanged = null
    DebugLogger.onLogUpdated = null
    super.onDestroy()
  }

  private fun selectTab(tab: Int) {
    currentTab = tab
    val isConfig = tab == TAB_CONFIG

    configTabView.visibility = if (isConfig) View.VISIBLE else View.GONE
    logTabView.visibility = if (isConfig) View.GONE else View.VISIBLE

    tabConfigButton.background = roundedRect(
      if (isConfig) Color.parseColor("#1A73E8") else Color.parseColor("#E8EDF5"),
      dp(10).toFloat(),
    )
    tabConfigButton.setTextColor(if (isConfig) Color.WHITE else Color.parseColor("#3C4043"))

    tabLogButton.background = roundedRect(
      if (!isConfig) Color.parseColor("#1A73E8") else Color.parseColor("#E8EDF5"),
      dp(10).toFloat(),
    )
    tabLogButton.setTextColor(if (!isConfig) Color.WHITE else Color.parseColor("#3C4043"))

    if (!isConfig) {
      DebugLogger.recordProcessExitHistory(this)
      refreshLogView(scrollToBottom = true)
    }
  }

  private fun refreshLogView(scrollToBottom: Boolean) {
    diagSummaryText.text = DebugLogger.buildDiagnosticHeader(this).trimEnd()
    logContentText.text = DebugLogger.readAllLogs(this)
    if (scrollToBottom) {
      logScrollView.post {
        logScrollView.fullScroll(View.FOCUS_DOWN)
      }
    }
  }

  private fun buildFullExportText(): String {
    return buildString {
      append(DebugLogger.buildDiagnosticHeader(this@MainActivity))
      appendLine()
      append(DebugLogger.readRecentLogs(this@MainActivity, maxLines = 100))
    }
  }

  private fun copyLogsToClipboard() {
    try {
      val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return
      val clip = ClipData.newPlainText("DoubleTouch Log", buildFullExportText())
      cm.setPrimaryClip(clip)
      Toast.makeText(this, "Log copiado al portapapeles ✓", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
      Toast.makeText(this, "No se pudo copiar: ${e.message}", Toast.LENGTH_SHORT).show()
    }
  }

  private fun shareLogs() {
    try {
      val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Registro Double Touch (v2.6)")
        putExtra(Intent.EXTRA_TEXT, buildFullExportText())
      }
      startActivity(Intent.createChooser(shareIntent, "Enviar registro (Log)"))
    } catch (e: Exception) {
      Toast.makeText(this, "No se pudo compartir: ${e.message}", Toast.LENGTH_SHORT).show()
    }
  }

  private fun isIgnoringBatteryOptimizations(): Boolean {
    val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(packageName)
  }

  @SuppressLint("BatteryLife")
  private fun requestIgnoreBatteryOptimizationsIfNeeded() {
    if (!isIgnoringBatteryOptimizations()) {
      try {
        val intent = Intent(
          Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
          Uri.parse("package:$packageName"),
        )
        startActivity(intent)
      } catch (_: Exception) {
        // Fallback if OEM blocks direct dialog
      }
    }
  }

  private fun refreshUiState() {
    val connected = StatusBarScreenOffService.isConnectedNow()
    val enabledInSettings = StatusBarScreenOffService.isServiceEnabled(this)

    val dotColor = when {
      connected -> Color.parseColor("#2E7D32")
      enabledInSettings -> Color.parseColor("#EF6C00")
      else -> Color.parseColor("#C62828")
    }
    statusDotView.background = GradientDrawable().apply {
      shape = GradientDrawable.OVAL
      setColor(dotColor)
    }

    val selectedZone = zoneOptions.getOrElse(AppPreferences.getTouchZone(this)) { zoneOptions[0] }
    val selectedAction =
      actionOptions.getOrElse(AppPreferences.getActionMode(this)) { actionOptions[0] }

    when {
      connected -> {
        statusTitleText.text = "Servicio Activo (v2.6)"
        statusDetailText.text = "ACTIVO — $selectedAction • $selectedZone"
        actionButton.text = "Abrir Ajustes de Accesibilidad"
        testDoubleTapBox.visibility = View.VISIBLE
      }
      enabledInSettings -> {
        statusTitleText.text = "Servicio Pausado por Android"
        statusDetailText.text = "Toca «Reiniciar Doble Touch» o revisa la pestaña «Registro (Log)»"
        actionButton.text = "Abrir Ajustes de Accesibilidad"
        testDoubleTapBox.visibility = View.GONE
      }
      else -> {
        statusTitleText.text = "Servicio Inactivo"
        statusDetailText.text = "INACTIVO — Activa el servicio de accesibilidad para empezar"
        actionButton.text = "Activar en Accesibilidad"
        testDoubleTapBox.visibility = View.GONE
      }
    }

    shortcutWarningCard.visibility =
      if (DebugLogger.isAccessibilityShortcutEnabledForUs(this)) View.VISIBLE else View.GONE

    if (isIgnoringBatteryOptimizations()) {
      batteryButton.visibility = View.GONE
    } else {
      batteryButton.visibility = View.VISIBLE
      batteryButton.text = "Evitar que Android cierre la app (Permitir 2do plano)"
    }

    syncWidgetCheckBoxesFromPrefs()
  }

  private fun syncWidgetCheckBoxesFromPrefs() {
    isUpdatingWidgetCheckBoxes = true
    val selected = AppPreferences.getWidgetButtons(this).toSet()
    for ((id, cb) in widgetCheckBoxes) {
      cb.isChecked = id in selected
    }
    isUpdatingWidgetCheckBoxes = false
  }

  private fun saveWidgetSelectionFromCheckBoxes() {
    if (isUpdatingWidgetCheckBoxes) return
    val selected = WidgetControlCatalog.ALL_ITEMS
      .map { it.id }
      .filter { id -> widgetCheckBoxes[id]?.isChecked == true }

    if (selected.isEmpty()) {
      Toast.makeText(this, "Debe quedar al menos 1 botón en el widget", Toast.LENGTH_SHORT).show()
      syncWidgetCheckBoxesFromPrefs()
      return
    }

    AppPreferences.setWidgetButtons(this, selected)
    QuickControlsWidgetProvider.updateAllWidgets(this)
  }

  private fun requestPinQuickControlsWidget() {
    try {
      val manager = AppWidgetManager.getInstance(this)
      val provider = ComponentName(this, QuickControlsWidgetProvider::class.java)
      if (manager.isRequestPinAppWidgetSupported) {
        manager.requestPinAppWidget(provider, null, null)
        Toast.makeText(
          this,
          "Confirma para colocar el widget en tu escritorio",
          Toast.LENGTH_SHORT,
        ).show()
      } else {
        Toast.makeText(
          this,
          "Mantén presionado el escritorio → Widgets → Controles Rápidos Double Touch",
          Toast.LENGTH_LONG,
        ).show()
      }
    } catch (_: Exception) {
      Toast.makeText(
        this,
        "Mantén presionado el escritorio → Widgets → Controles Rápidos Double Touch",
        Toast.LENGTH_LONG,
      ).show()
    }
  }

  private fun buildRootView(): View {
    val root = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(Color.parseColor("#F5F7FA"))
    }

    // Header + Tab Bar
    val topBar = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(Color.WHITE)
      setPadding(dp(16), dp(34), dp(16), dp(12))
      elevation = dp(2).toFloat()
    }

    val headerText = TextView(this).apply {
      text = getString(R.string.app_name)
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
      setTypeface(typeface, Typeface.BOLD)
      setTextColor(Color.parseColor("#1A1C1E"))
      gravity = Gravity.CENTER
      setPadding(0, dp(4), 0, dp(12))
    }
    topBar.addView(headerText, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    val tabRow = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
    }

    tabConfigButton = Button(this).apply {
      isAllCaps = false
      text = "Configuración"
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
      setTypeface(typeface, Typeface.BOLD)
      setPadding(dp(10), dp(10), dp(10), dp(10))
      setOnClickListener { selectTab(TAB_CONFIG) }
    }
    val tabParamsLeft = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
      marginEnd = dp(6)
    }
    tabRow.addView(tabConfigButton, tabParamsLeft)

    tabLogButton = Button(this).apply {
      isAllCaps = false
      text = "Registro (Log)"
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
      setTypeface(typeface, Typeface.BOLD)
      setPadding(dp(10), dp(10), dp(10), dp(10))
      setOnClickListener { selectTab(TAB_LOG) }
    }
    val tabParamsRight = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
      marginStart = dp(6)
    }
    tabRow.addView(tabLogButton, tabParamsRight)

    topBar.addView(tabRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    root.addView(topBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    // Tab 1: Config
    configTabView = buildConfigTabView()
    root.addView(configTabView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

    // Tab 2: Log
    logTabView = buildLogTabView()
    logTabView.visibility = View.GONE
    root.addView(logTabView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

    return root
  }

  private fun buildLogTabView(): LinearLayout {
    val tab = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(14), dp(12), dp(14), dp(14))
    }

    // Live diagnostic card
    diagSummaryText = TextView(this).apply {
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
      typeface = Typeface.MONOSPACE
      setTextColor(Color.parseColor("#1A1C1E"))
      setPadding(dp(12), dp(10), dp(12), dp(10))
      setTextIsSelectable(true)
      background = roundedRect(Color.WHITE, dp(12).toFloat(), Color.parseColor("#D6DCE6"), dp(1))
    }
    val diagParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(10)
    }
    tab.addView(diagSummaryText, diagParams)

    // Action Buttons Row (Copiar, Compartir, Actualizar, Limpiar)
    val actionsRow = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
    }

    val copyBtn = buildSmallActionBtn("Copiar Log", "#1A73E8") { copyLogsToClipboard() }
    val shareBtn = buildSmallActionBtn("Compartir", "#0F9D58") { shareLogs() }
    val refreshBtn = buildSmallActionBtn("Actualizar", "#455A64") {
      DebugLogger.recordProcessExitHistory(this)
      refreshLogView(scrollToBottom = true)
      Toast.makeText(this, "Registro actualizado", Toast.LENGTH_SHORT).show()
    }
    val clearBtn = buildSmallActionBtn("Limpiar", "#C62828") {
      DebugLogger.clearLogs(this)
      refreshLogView(scrollToBottom = true)
    }

    val btnP1 = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.15f).apply { marginEnd = dp(4) }
    val btnP2 = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.1f).apply { marginEnd = dp(4) }
    val btnP3 = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.0f).apply { marginEnd = dp(4) }
    val btnP4 = LinearLayout.LayoutParams(0, WRAP_CONTENT, 0.9f)

    actionsRow.addView(copyBtn, btnP1)
    actionsRow.addView(shareBtn, btnP2)
    actionsRow.addView(refreshBtn, btnP3)
    actionsRow.addView(clearBtn, btnP4)

    val actionsParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(10)
    }
    tab.addView(actionsRow, actionsParams)

    // Dark monospace scrollable log console
    logScrollView = ScrollView(this).apply {
      background = roundedRect(Color.parseColor("#11151D"), dp(12).toFloat(), Color.parseColor("#2A3241"), dp(1))
      setPadding(dp(10), dp(10), dp(10), dp(10))
      isFillViewport = true
    }

    logContentText = TextView(this).apply {
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
      typeface = Typeface.MONOSPACE
      setTextColor(Color.parseColor("#E6EDF3"))
      setTextIsSelectable(true)
      setLineSpacing(dp(2).toFloat(), 1f)
    }
    logScrollView.addView(logContentText, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    tab.addView(logScrollView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

    return tab
  }

  private fun buildSmallActionBtn(label: String, colorHex: String, onClick: () -> Unit): Button {
    return Button(this).apply {
      isAllCaps = false
      text = label
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
      setTypeface(typeface, Typeface.BOLD)
      setTextColor(Color.WHITE)
      background = roundedRect(Color.parseColor(colorHex), dp(9).toFloat())
      setPadding(dp(4), dp(10), dp(4), dp(10))
      minHeight = 0
      minimumHeight = 0
      setOnClickListener { onClick() }
    }
  }

  @SuppressLint("ClickableViewAccessibility", "BatteryLife")
  private fun buildConfigTabView(): ScrollView {
    val rootScroll = ScrollView(this).apply {
      isFillViewport = true
    }

    val container = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(18), dp(16), dp(18), dp(28))
    }

    // Status Card
    val statusCard = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(18), dp(18), dp(18), dp(18))
      background = roundedRect(Color.WHITE, dp(14).toFloat(), Color.parseColor("#E0E4EB"), dp(1))
    }

    val statusHeaderRow = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER_VERTICAL
    }

    statusDotView = View(this)
    val dotParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply {
      marginEnd = dp(10)
    }
    statusHeaderRow.addView(statusDotView, dotParams)

    statusTitleText = TextView(this).apply {
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
      setTypeface(typeface, Typeface.BOLD)
      setTextColor(Color.parseColor("#1A1C1E"))
    }
    statusHeaderRow.addView(statusTitleText, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    statusCard.addView(statusHeaderRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    statusDetailText = TextView(this).apply {
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
      setTextColor(Color.parseColor("#44474E"))
      setPadding(0, dp(10), 0, 0)
    }
    statusCard.addView(statusDetailText, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    val cardParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(12)
    }
    container.addView(statusCard, cardParams)

    // Restart Double Touch Button
    restartButton = Button(this).apply {
      isAllCaps = false
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
      setTypeface(typeface, Typeface.BOLD)
      setTextColor(Color.WHITE)
      background = roundedRect(Color.parseColor("#00796B"), dp(12).toFloat())
      setPadding(dp(16), dp(14), dp(16), dp(14))
      text = "↻  Reiniciar Doble Touch"
      setOnClickListener {
        StatusBarScreenOffService.restartFromUserAction(this@MainActivity, canOpenSettings = true)
        Handler(Looper.getMainLooper()).postDelayed({ refreshUiState() }, 450L)
      }
    }
    val restartParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(14)
    }
    container.addView(restartButton, restartParams)

    // Warning card if the bottom-right Accessibility Shortcut (person icon) is turned ON for this app
    shortcutWarningCard = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(16), dp(14), dp(16), dp(14))
      background = roundedRect(
        Color.parseColor("#FFF3E0"),
        dp(12).toFloat(),
        Color.parseColor("#FB8C00"),
        dp(1),
      )
      visibility = View.GONE

      val warnTitle = TextView(this@MainActivity).apply {
        text = "⚠️ Desactiva el «Acceso directo» (muñequito 🧍)"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#E65100"))
      }
      val warnDesc = TextView(this@MainActivity).apply {
        text = "Tienes activado el botón de acceso directo junto a Atrás (◁). Al rozarlo sin querer, Android apaga el servicio. Toca aquí → Apagar Pantalla Double Touch → apaga SOLO «Acceso directo»."
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTextColor(Color.parseColor("#4E342E"))
        setPadding(0, dp(4), 0, 0)
      }
      addView(warnTitle)
      addView(warnDesc)
      setOnClickListener {
        startActivity(
          Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          },
        )
      }
    }
    val warnParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(14)
    }
    container.addView(shortcutWarningCard, warnParams)

    // Battery Optimization Exemption Button
    batteryButton = Button(this).apply {
      isAllCaps = false
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
      setTextColor(Color.WHITE)
      background = roundedRect(Color.parseColor("#E65100"), dp(12).toFloat())
      setPadding(dp(16), dp(14), dp(16), dp(14))
      setOnClickListener {
        try {
          val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName"),
          )
          startActivity(intent)
        } catch (_: Exception) {
          startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
      }
    }
    val batteryBtnParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(16)
    }
    container.addView(batteryButton, batteryBtnParams)

    // Widget Customization Card
    val widgetCard = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(18), dp(18), dp(18), dp(18))
      background = roundedRect(Color.WHITE, dp(14).toFloat(), Color.parseColor("#E0E4EB"), dp(1))
    }

    val widgetTitle = TextView(this).apply {
      text = "Widget de Controles Rápidos"
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
      setTypeface(typeface, Typeface.BOLD)
      setTextColor(Color.parseColor("#1A1C1E"))
    }
    widgetCard.addView(widgetTitle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    val widgetSubtitle = TextView(this).apply {
      text = "Selecciona los botones que quieres mostrar en tu widget del escritorio (los cambios se aplican al instante):"
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
      setTextColor(Color.parseColor("#5F6368"))
      setPadding(0, dp(4), 0, dp(12))
    }
    widgetCard.addView(widgetSubtitle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    val addWidgetBtn = Button(this).apply {
      isAllCaps = false
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
      setTypeface(typeface, Typeface.BOLD)
      setTextColor(Color.WHITE)
      background = roundedRect(Color.parseColor("#3949AB"), dp(10).toFloat())
      setPadding(dp(14), dp(12), dp(14), dp(12))
      text = "+  Añadir Widget al escritorio"
      setOnClickListener { requestPinQuickControlsWidget() }
    }
    val addWidgetParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(12)
    }
    widgetCard.addView(addWidgetBtn, addWidgetParams)

    val selectedSet = AppPreferences.getWidgetButtons(this).toSet()
    widgetCheckBoxes.clear()
    for (item in WidgetControlCatalog.ALL_ITEMS) {
      val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(6), dp(4), dp(6))
      }

      val checkBox = CheckBox(this).apply {
        isChecked = item.id in selectedSet
        setOnCheckedChangeListener { _, _ ->
          saveWidgetSelectionFromCheckBoxes()
        }
      }
      widgetCheckBoxes[item.id] = checkBox

      val textCol = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(6), 0, 0, 0)
      }

      val nameTv = TextView(this).apply {
        text = item.fullName
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#1A1C1E"))
      }
      val descTv = TextView(this).apply {
        text = item.description
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(Color.parseColor("#5F6368"))
      }
      textCol.addView(nameTv)
      textCol.addView(descTv)

      row.addView(checkBox, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
      row.addView(textCol, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
      row.setOnClickListener {
        checkBox.isChecked = !checkBox.isChecked
      }

      widgetCard.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    val resetDefaultsBtn = Button(this).apply {
      isAllCaps = false
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
      setTextColor(Color.parseColor("#1A73E8"))
      background = roundedRect(
        Color.parseColor("#F1F5FD"),
        dp(10).toFloat(),
        Color.parseColor("#C6DAF9"),
        dp(1),
      )
      setPadding(dp(12), dp(10), dp(12), dp(10))
      text = "Restaurar botones por defecto (Wi-Fi, BT, Volumen, Ahorro, Reiniciar)"
      setOnClickListener {
        AppPreferences.setWidgetButtons(this@MainActivity, WidgetControlCatalog.DEFAULT_IDS)
        syncWidgetCheckBoxesFromPrefs()
        QuickControlsWidgetProvider.updateAllWidgets(this@MainActivity)
        Toast.makeText(this@MainActivity, "Botones por defecto restaurados", Toast.LENGTH_SHORT).show()
      }
    }
    val resetParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      topMargin = dp(10)
    }
    widgetCard.addView(resetDefaultsBtn, resetParams)

    val widgetCardParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(16)
    }
    container.addView(widgetCard, widgetCardParams)

    // Settings Card with the two Selects (Spinners)
    val settingsCard = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(18), dp(18), dp(18), dp(18))
      background = roundedRect(Color.WHITE, dp(14).toFloat(), Color.parseColor("#E0E4EB"), dp(1))
    }

    val zoneLabel = TextView(this).apply {
      text = "¿Dónde hacer el doble toque?"
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
      setTypeface(typeface, Typeface.BOLD)
      setTextColor(Color.parseColor("#1A1C1E"))
      setPadding(0, 0, 0, dp(8))
    }
    settingsCard.addView(zoneLabel, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    zoneSpinner = buildStyledSpinner(zoneOptions).apply {
      setSelection(AppPreferences.getTouchZone(this@MainActivity).coerceIn(0, zoneOptions.lastIndex))
      onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
          AppPreferences.setTouchZone(this@MainActivity, position)
          StatusBarScreenOffService.reloadConfiguration()
          refreshUiState()
        }

        override fun onNothingSelected(parent: AdapterView<*>?) {}
      }
    }
    val spinnerParams1 = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(16)
    }
    settingsCard.addView(zoneSpinner, spinnerParams1)

    val actionLabel = TextView(this).apply {
      text = "¿Qué acción realizar con el doble toque?"
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
      setTypeface(typeface, Typeface.BOLD)
      setTextColor(Color.parseColor("#1A1C1E"))
      setPadding(0, 0, 0, dp(8))
    }
    settingsCard.addView(actionLabel, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    actionSpinner = buildStyledSpinner(actionOptions).apply {
      setSelection(
        AppPreferences.getActionMode(this@MainActivity).coerceIn(0, actionOptions.lastIndex),
      )
      onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
          AppPreferences.setActionMode(this@MainActivity, position)
          StatusBarScreenOffService.reloadConfiguration()
          refreshUiState()
        }

        override fun onNothingSelected(parent: AdapterView<*>?) {}
      }
    }
    settingsCard.addView(actionSpinner, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    val settingsCardParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(16)
    }
    container.addView(settingsCard, settingsCardParams)

    // Double-Tap Test Box
    val gestureDetector = GestureDetector(
      this,
      object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onDoubleTap(e: MotionEvent): Boolean {
          StatusBarScreenOffService.lockScreenNow()
          return true
        }
      },
    )

    testDoubleTapBox = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      gravity = Gravity.CENTER
      setPadding(dp(18), dp(22), dp(18), dp(22))
      background = roundedRect(
        Color.parseColor("#E8F0FE"),
        dp(16).toFloat(),
        Color.parseColor("#1A73E8"),
        dp(2),
      )
      setOnTouchListener { _, event ->
        gestureDetector.onTouchEvent(event)
        true
      }

      val title = TextView(this@MainActivity).apply {
        text = "Zona de prueba: Haz doble toque aquí"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#174EA6"))
        gravity = Gravity.CENTER
      }
      val subtitle = TextView(this@MainActivity).apply {
        text = "Funciona en el escritorio o en la barra superior (no dentro de juegos ni otras apps)"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(Color.parseColor("#1A73E8"))
        gravity = Gravity.CENTER
        setPadding(0, dp(6), 0, 0)
      }
      addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
      addView(subtitle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    val testBoxParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(16)
    }
    container.addView(testDoubleTapBox, testBoxParams)

    // Accessibility Action Button
    actionButton = Button(this).apply {
      isAllCaps = false
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
      setTextColor(Color.WHITE)
      background = roundedRect(Color.parseColor("#1A73E8"), dp(12).toFloat())
      setPadding(dp(16), dp(14), dp(16), dp(14))
      setOnClickListener {
        startActivity(
          Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          },
        )
      }
    }
    val buttonParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(14)
    }
    container.addView(actionButton, buttonParams)

    // Update Button
    updateButton = Button(this).apply {
      isAllCaps = false
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
      setTypeface(typeface, Typeface.BOLD)
      setTextColor(Color.WHITE)
      background = roundedRect(Color.parseColor("#0F9D58"), dp(12).toFloat())
      setPadding(dp(16), dp(14), dp(16), dp(14))
      text = "Actualizar APK desde GitHub"
      setOnClickListener {
        triggerAppUpdate()
      }
    }
    val updateParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
      bottomMargin = dp(16)
    }
    container.addView(updateButton, updateParams)

    rootScroll.addView(container, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    return rootScroll
  }

  private fun buildStyledSpinner(items: Array<String>): Spinner {
    val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
      override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = super.getView(position, convertView, parent) as TextView
        view.setTextColor(Color.parseColor("#1A1C1E"))
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        view.setPadding(dp(12), dp(12), dp(12), dp(12))
        return view
      }

      override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = super.getDropDownView(position, convertView, parent) as TextView
        view.setTextColor(Color.parseColor("#1A1C1E"))
        view.setBackgroundColor(Color.WHITE)
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        view.setPadding(dp(16), dp(14), dp(16), dp(14))
        return view
      }
    }

    return Spinner(this, Spinner.MODE_DROPDOWN).apply {
      this.adapter = adapter
      background = roundedRect(
        Color.parseColor("#F8FAFD"),
        dp(10).toFloat(),
        Color.parseColor("#C4C7D0"),
        dp(1),
      )
    }
  }

  private fun roundedRect(
    fillColor: Int,
    radiusPx: Float,
    strokeColor: Int = Color.TRANSPARENT,
    strokeWidthPx: Int = 0,
  ): GradientDrawable {
    return GradientDrawable().apply {
      shape = GradientDrawable.RECTANGLE
      cornerRadius = radiusPx
      setColor(fillColor)
      if (strokeWidthPx > 0) {
        setStroke(strokeWidthPx, strokeColor)
      }
    }
  }

  private fun dp(value: Int): Int {
    return TypedValue.applyDimension(
      TypedValue.COMPLEX_UNIT_DIP,
      value.toFloat(),
      resources.displayMetrics,
    ).toInt()
  }

  private fun triggerAppUpdate() {
    try {
      val downloadManager = getSystemService(DOWNLOAD_SERVICE) as? DownloadManager
      if (downloadManager == null) {
        openUpdateInBrowser()
        return
      }

      val uri = Uri.parse(UPDATE_URL)
      val request = DownloadManager.Request(uri).apply {
        setTitle("dTouchoff.apk")
        setDescription("Descargando actualización desde GitHub Pages...")
        setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "dTouchoff.apk")
        setMimeType("application/vnd.android.package-archive")
      }

      val downloadId = downloadManager.enqueue(request)

      val onCompleteReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
          val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) ?: -1L
          if (id == downloadId) {
            try {
              context?.unregisterReceiver(this)
            } catch (_: Exception) {
              // Ignored
            }

            val downloadedUri = downloadManager.getUriForDownloadedFile(downloadId)
            if (downloadedUri != null) {
              val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(downloadedUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
              }
              try {
                context?.startActivity(installIntent)
              } catch (_: Exception) {
                Toast.makeText(
                  context,
                  "Descarga completada en la carpeta Descargas. Toca para instalar.",
                  Toast.LENGTH_LONG,
                ).show()
              }
            }
          }
        }
      }

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        registerReceiver(
          onCompleteReceiver,
          IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
          RECEIVER_EXPORTED,
        )
      } else {
        registerReceiver(
          onCompleteReceiver,
          IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
        )
      }

      Toast.makeText(
        this,
        "Descargando dTouchoff.apk... Al finalizar se abrirá el instalador.",
        Toast.LENGTH_LONG,
      ).show()
    } catch (_: Exception) {
      openUpdateInBrowser()
    }
  }

  private fun openUpdateInBrowser() {
    try {
      val intent = Intent(Intent.ACTION_VIEW, Uri.parse(UPDATE_URL)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      startActivity(intent)
      Toast.makeText(this, "Abriendo enlace de descarga en el navegador...", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
      Toast.makeText(this, "Error al abrir enlace: ${e.message}", Toast.LENGTH_SHORT).show()
    }
  }

  companion object {
    private const val TAB_CONFIG = 0
    private const val TAB_LOG = 1
    private const val UPDATE_URL = "http://dbaezh78.github.io/myapk/dTouchoff.apk"
  }
}
