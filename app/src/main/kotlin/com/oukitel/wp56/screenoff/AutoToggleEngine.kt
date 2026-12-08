package com.oukitel.wp56.screenoff

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast

data class AutoToggleSpec(
  val controlId: String,
  val displayName: String,
  val initialState: Boolean?,
  val keywords: List<String>,
  val excludeKeywords: List<String> = emptyList(),
  val preferredViewIds: List<String> = emptyList(),
  val navKeywords: List<String> = emptyList(),
  val tryQuickSettingsFirst: Boolean = false,
  val fallbackIntent: Intent? = null,
  val allowSingleSwitchMatch: Boolean = false,
)

class AutoToggleEngine(private val service: AccessibilityService) {

  private val handler = Handler(Looper.getMainLooper())
  private var activeTask: ActiveTask? = null

  private enum class Phase {
    QUICK_SETTINGS,
    SETTINGS_SWITCH,
    CLOSING,
  }

  private class ActiveTask(
    val spec: AutoToggleSpec,
    var phase: Phase,
    val expiresAt: Long,
    var qsAttempts: Int = 0,
    var qsTileClicked: Boolean = false,
    var switchClicked: Boolean = false,
    var navClicks: Int = 0,
    var closeSteps: Int = 0,
  )

  private val pollRunnable = object : Runnable {
    override fun run() {
      val task = activeTask ?: return
      if (SystemClock.uptimeMillis() > task.expiresAt) {
        finishTask(showStatusToast = task.switchClicked || task.qsTileClicked)
        return
      }
      stepTask(task)
    }
  }

  fun isBusy(): Boolean = activeTask != null

  fun start(spec: AutoToggleSpec) {
    cancel()
    DebugLogger.log("AUTO_TGL", "Inicio control=${spec.controlId} qsFirst=${spec.tryQuickSettingsFirst} init=${spec.initialState}")
    val startPhase = if (spec.tryQuickSettingsFirst) {
      Phase.QUICK_SETTINGS
    } else {
      Phase.SETTINGS_SWITCH
    }
    val task = ActiveTask(
      spec = spec,
      phase = startPhase,
      expiresAt = SystemClock.uptimeMillis() + 3600L,
    )
    activeTask = task

    if (startPhase == Phase.QUICK_SETTINGS) {
      service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
      schedulePoll(160L)
    } else {
      launchFallbackSettings(spec.fallbackIntent)
      schedulePoll(180L)
    }
  }

  fun onWindowUpdated() {
    val task = activeTask ?: return
    if (task.phase == Phase.CLOSING) return
    if (SystemClock.uptimeMillis() > task.expiresAt) {
      finishTask(showStatusToast = task.switchClicked || task.qsTileClicked)
      return
    }
    handler.removeCallbacks(pollRunnable)
    handler.postDelayed(pollRunnable, 70L)
  }

  fun cancel() {
    handler.removeCallbacks(pollRunnable)
    activeTask = null
  }

  private fun schedulePoll(delayMs: Long) {
    handler.removeCallbacks(pollRunnable)
    handler.postDelayed(pollRunnable, delayMs)
  }

  private fun stepTask(task: ActiveTask) {
    when (task.phase) {
      Phase.QUICK_SETTINGS -> stepQuickSettings(task)
      Phase.SETTINGS_SWITCH -> stepSettingsSwitch(task)
      Phase.CLOSING -> stepClosing(task)
    }
  }

  private fun stepQuickSettings(task: ActiveTask) {
    val spec = task.spec

    // If we already clicked the Quick Settings tile, check if state changed or a sub-dialog opened
    if (task.qsTileClicked) {
      val initial = spec.initialState
      if (initial != null && WidgetControlCatalog.isControlActive(service, spec.controlId) != initial) {
        task.switchClicked = true
        beginClosing(task)
        return
      }
      // Some Android 14/15 tiles (like Bluetooth) open a floating dialog with a Switch inside
      val subSwitch = findBestSwitch(spec)
      if (subSwitch != null) {
        task.phase = Phase.SETTINGS_SWITCH
        stepSettingsSwitch(task)
        return
      }
      // If we can't read state (initial == null), assume the tile tap worked and collapse shade
      if (initial == null) {
        task.switchClicked = true
        beginClosing(task)
        return
      }
      // Otherwise wait one more beat, then close
      if (task.qsAttempts >= 4) {
        beginClosing(task)
      } else {
        task.qsAttempts++
        schedulePoll(180L)
      }
      return
    }

    // Look for matching Quick Settings tile in SystemUI
    val tileNode = findQuickSettingsTile(spec)
    if (tileNode != null) {
      val clicked = clickNodeOrParent(tileNode)
      if (clicked) {
        task.qsTileClicked = true
        task.qsAttempts = 0
        schedulePoll(240L)
        return
      }
    }

    task.qsAttempts++
    if (task.qsAttempts >= 3) {
      // Tile not visible on page 1 of Quick Settings -> close shade & use fallback Settings screen
      if (spec.fallbackIntent != null) {
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        task.phase = Phase.SETTINGS_SWITCH
        handler.postDelayed({
          if (activeTask === task) {
            launchFallbackSettings(spec.fallbackIntent)
            schedulePoll(220L)
          }
        }, 160L)
      } else {
        beginClosing(task)
      }
    } else {
      schedulePoll(150L)
    }
  }

  private fun stepSettingsSwitch(task: ActiveTask) {
    val spec = task.spec
    if (task.switchClicked) {
      beginClosing(task)
      return
    }

    val switchNode = findBestSwitch(spec)
    if (switchNode != null) {
      val clicked = clickSwitchSafely(switchNode)
      if (clicked) {
        task.switchClicked = true
        handler.postDelayed({
          if (activeTask === task) {
            beginClosing(task)
          }
        }, 210L)
        return
      }
    }

    // If no switch yet, check if we need 1 intermediate click (e.g. "Preferencias de conexión" -> "Bluetooth")
    if (spec.navKeywords.isNotEmpty() && task.navClicks < 2) {
      val navNode = findNavigationRow(spec.navKeywords)
      if (navNode != null && clickNodeOrParent(navNode)) {
        task.navClicks++
        schedulePoll(280L)
        return
      }
    }

    schedulePoll(160L)
  }

  private fun beginClosing(task: ActiveTask) {
    task.phase = Phase.CLOSING
    task.closeSteps = 0
    stepClosing(task)
  }

  private fun stepClosing(task: ActiveTask) {
    // First try clicking a "Listo" / "Done" button if inside a floating Settings Panel
    if (task.closeSteps == 0) {
      val doneBtn = findDoneButton()
      if (doneBtn != null && clickNodeOrParent(doneBtn)) {
        task.closeSteps++
        schedulePoll(220L)
        return
      }
    }

    val fgPkg = getCurrentForegroundPackage()
    val stillInSettingsOrShade =
      fgPkg == "com.android.settings" ||
        fgPkg == "com.android.systemui" ||
        isSystemUiDialogOpen()

    if (!stillInSettingsOrShade || task.closeSteps >= 3) {
      finishTask(showStatusToast = task.switchClicked || task.qsTileClicked)
      return
    }

    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    task.closeSteps++
    schedulePoll(220L)
  }

  private fun finishTask(showStatusToast: Boolean) {
    val finished = activeTask
    cancel()
    val appCtx = service.applicationContext
    QuickControlsWidgetProvider.updateAllWidgets(appCtx)
    handler.postDelayed({ QuickControlsWidgetProvider.updateAllWidgets(appCtx) }, 450L)
    handler.postDelayed({ QuickControlsWidgetProvider.updateAllWidgets(appCtx) }, 1200L)

    if (finished != null && showStatusToast) {
      DebugLogger.log("AUTO_TGL", "Fin OK control=${finished.spec.controlId} clicked=${finished.switchClicked || finished.qsTileClicked}")
      val spec = finished.spec
      handler.postDelayed({
        val nowActive = WidgetControlCatalog.isControlActive(appCtx, spec.controlId)
        val msg = if (spec.initialState != null) {
          if (nowActive) "${spec.displayName} activado" else "${spec.displayName} desactivado"
        } else {
          "${spec.displayName} actualizado"
        }
        Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
        QuickControlsWidgetProvider.updateAllWidgets(appCtx)
      }, 280L)
    }
  }

  private fun launchFallbackSettings(intent: Intent?) {
    if (intent == null) return
    try {
      val copy = Intent(intent).apply {
        addFlags(
          Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_NO_ANIMATION,
        )
      }
      service.startActivity(copy)
    } catch (_: Exception) {
      // Ignored
    }
  }

  private fun getRelevantRoots(): List<AccessibilityNodeInfo> {
    val roots = mutableListOf<AccessibilityNodeInfo>()
    try {
      val winList = service.windows
      if (!winList.isNullOrEmpty()) {
        // Prioritize highest layer (topmost dialogs / panels / Quick Settings) first
        val sorted = winList.sortedByDescending { it.layer }
        for (win in sorted) {
          if (win.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
            win.type != AccessibilityWindowInfo.TYPE_SYSTEM
          ) {
            continue
          }
          val root = win.root ?: continue
          val pkg = root.packageName?.toString().orEmpty()
          if (pkg == service.packageName) continue
          if (pkg == "com.android.settings" || pkg == "com.android.systemui" || pkg == "android") {
            roots.add(root)
          }
        }
      }
    } catch (_: Exception) {
      // Ignored
    }

    try {
      val activeRoot = service.rootInActiveWindow
      if (activeRoot != null) {
        val pkg = activeRoot.packageName?.toString().orEmpty()
        if (pkg == "com.android.settings" || pkg == "com.android.systemui" || pkg == "android") {
          if (roots.none { it == activeRoot }) {
            roots.add(activeRoot)
          }
        }
      }
    } catch (_: Exception) {
      // Ignored
    }
    return roots
  }

  private fun findQuickSettingsTile(spec: AutoToggleSpec): AccessibilityNodeInfo? {
    val roots = getRelevantRoots().filter { it.packageName?.toString() == "com.android.systemui" }
    for (root in roots) {
      val candidates = mutableListOf<AccessibilityNodeInfo>()
      collectNodes(root, candidates, maxDepth = 10)
      for (node in candidates) {
        if (!node.isVisibleToUser) continue
        val label = collectNodeText(node, includeDescendants = true)
        if (label.isEmpty()) continue
        if (matchesExclude(label, spec.excludeKeywords)) continue
        if (matchesAny(label, spec.keywords)) {
          val clickable = findClickableAncestorOrSelf(node)
          if (clickable != null) return clickable
        }
      }
    }
    return null
  }

  private fun findBestSwitch(spec: AutoToggleSpec): AccessibilityNodeInfo? {
    val roots = getRelevantRoots()
    val allSwitches = mutableListOf<AccessibilityNodeInfo>()
    for (root in roots) {
      val nodes = mutableListOf<AccessibilityNodeInfo>()
      collectNodes(root, nodes, maxDepth = 12)
      for (node in nodes) {
        if (!node.isVisibleToUser || !node.isEnabled) continue
        if (isSwitchLike(node)) {
          allSwitches.add(node)
        }
      }
    }
    if (allSwitches.isEmpty()) return null

    var bestNode: AccessibilityNodeInfo? = null
    var bestScore = 0

    for (sw in allSwitches) {
      val viewId = sw.viewIdResourceName?.lowercase().orEmpty()
      val rowContext = collectRowContextText(sw)

      if (matchesExclude(rowContext, spec.excludeKeywords)) {
        continue
      }

      var score = 0
      if (spec.preferredViewIds.any { viewId.contains(it) }) {
        score += 100
      }
      if (matchesAny(rowContext, spec.keywords)) {
        score += 65
      }
      if (spec.initialState != null && sw.isChecked == spec.initialState) {
        score += 20
      }
      if (spec.allowSingleSwitchMatch && allSwitches.size == 1) {
        score += 45
      }
      // On dedicated Settings pages like Battery Saver / Location, the topmost MainSwitchBar has id "switch_widget" or "switch_text"
      if (spec.allowSingleSwitchMatch && viewId.contains("switch_widget") && sw == allSwitches.first()) {
        score += 40
      }

      if (score > bestScore) {
        bestScore = score
        bestNode = sw
      }
    }

    return if (bestScore >= 40) bestNode else null
  }

  private fun findNavigationRow(navKeywords: List<String>): AccessibilityNodeInfo? {
    val roots = getRelevantRoots().filter { it.packageName?.toString() == "com.android.settings" }
    for (root in roots) {
      val nodes = mutableListOf<AccessibilityNodeInfo>()
      collectNodes(root, nodes, maxDepth = 12)
      for (node in nodes) {
        if (!node.isVisibleToUser) continue
        val ownText = normalize("${node.text ?: ""} ${node.contentDescription ?: ""}")
        if (ownText.isEmpty()) continue
        if (matchesAny(ownText, navKeywords)) {
          val clickable = findClickableAncestorOrSelf(node)
          if (clickable != null) return clickable
        }
      }
    }
    return null
  }

  private fun findDoneButton(): AccessibilityNodeInfo? {
    val doneKeywords = listOf("listo", "done", "cerrar", "close")
    val roots = getRelevantRoots()
    for (root in roots) {
      val nodes = mutableListOf<AccessibilityNodeInfo>()
      collectNodes(root, nodes, maxDepth = 10)
      for (node in nodes) {
        if (!node.isVisibleToUser || !node.isClickable) continue
        val cls = node.className?.toString().orEmpty()
        if (!cls.contains("Button", ignoreCase = true)) continue
        val txt = normalize(node.text?.toString().orEmpty())
        if (txt in doneKeywords) {
          return node
        }
      }
    }
    return null
  }

  private fun isSystemUiDialogOpen(): Boolean {
    return try {
      service.windows?.any { win ->
        val pkg = win.root?.packageName?.toString()
        pkg == "com.android.systemui" && win.type == AccessibilityWindowInfo.TYPE_APPLICATION
      } == true
    } catch (_: Exception) {
      false
    }
  }

  private fun getCurrentForegroundPackage(): String? {
    try {
      val pkg = service.rootInActiveWindow?.packageName?.toString()
      if (!pkg.isNullOrEmpty() && pkg != service.packageName) return pkg
    } catch (_: Exception) {
      // Ignored
    }
    try {
      val winList = service.windows ?: return null
      val appWin = winList.firstOrNull {
        it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isActive || it.isFocused)
      }
      return appWin?.root?.packageName?.toString()
    } catch (_: Exception) {
      return null
    }
  }

  private fun isSwitchLike(node: AccessibilityNodeInfo): Boolean {
    if (node.isCheckable) return true
    val cls = node.className?.toString().orEmpty()
    return cls.contains("Switch", ignoreCase = true) ||
      cls.contains("ToggleButton", ignoreCase = true) ||
      cls.contains("CheckBox", ignoreCase = true)
  }

  private fun clickSwitchSafely(switchNode: AccessibilityNodeInfo): Boolean {
    if (switchNode.isClickable) {
      if (switchNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
        return true
      }
    }
    val parentClickable = findClickableAncestorOrSelf(switchNode.parent)
    if (parentClickable != null && parentClickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
      return true
    }
    return switchNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
  }

  private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
    val target = findClickableAncestorOrSelf(node) ?: node
    return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
  }

  private fun findClickableAncestorOrSelf(start: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
    var cur = start
    var hops = 0
    while (cur != null && hops < 5) {
      if (cur.isClickable && cur.isEnabled) return cur
      cur = cur.parent
      hops++
    }
    return null
  }

  private fun collectRowContextText(node: AccessibilityNodeInfo): String {
    val sb = StringBuilder()
    sb.append(collectNodeText(node, includeDescendants = false)).append(' ')
    var parent = node.parent
    var hops = 0
    while (parent != null && hops < 3) {
      val parentText = collectNodeText(parent, includeDescendants = true)
      if (parentText.isNotEmpty() && parentText.length < 180) {
        sb.append(parentText).append(' ')
        if (parent.isClickable) break
      }
      parent = parent.parent
      hops++
    }
    return normalize(sb.toString())
  }

  private fun collectNodeText(node: AccessibilityNodeInfo, includeDescendants: Boolean): String {
    val sb = StringBuilder()
    node.text?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
    node.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
    if (includeDescendants) {
      val count = node.childCount.coerceAtMost(8)
      for (i in 0 until count) {
        val child = node.getChild(i) ?: continue
        child.text?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
        child.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
        val subCount = child.childCount.coerceAtMost(4)
        for (j in 0 until subCount) {
          val grand = child.getChild(j) ?: continue
          grand.text?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
          grand.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
        }
      }
    }
    return normalize(sb.toString())
  }

  private fun collectNodes(
    node: AccessibilityNodeInfo,
    out: MutableList<AccessibilityNodeInfo>,
    depth: Int = 0,
    maxDepth: Int = 12,
  ) {
    if (depth > maxDepth || out.size > 250) return
    out.add(node)
    val count = node.childCount
    for (i in 0 until count) {
      val child = node.getChild(i) ?: continue
      collectNodes(child, out, depth + 1, maxDepth)
    }
  }

  private fun matchesAny(text: String, keywords: List<String>): Boolean {
    if (text.isEmpty() || keywords.isEmpty()) return false
    return keywords.any { kw -> text.contains(normalize(kw)) }
  }

  private fun matchesExclude(text: String, excludes: List<String>): Boolean {
    if (text.isEmpty() || excludes.isEmpty()) return false
    return excludes.any { kw -> text.contains(normalize(kw)) }
  }

  private fun normalize(raw: String): String {
    return raw.lowercase()
      .replace('á', 'a')
      .replace('é', 'e')
      .replace('í', 'i')
      .replace('ó', 'o')
      .replace('ú', 'u')
      .replace('ü', 'u')
      .replace('ñ', 'n')
      .trim()
  }
}
