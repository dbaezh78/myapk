package com.oukitel.wp56.screenoff

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews

class QuickControlsWidgetProvider : AppWidgetProvider() {

  override fun onUpdate(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray,
  ) {
    for (widgetId in appWidgetIds) {
      updateSingleWidget(context, appWidgetManager, widgetId)
    }
  }

  override fun onReceive(context: Context, intent: Intent) {
    super.onReceive(context, intent)
    when (intent.action) {
      ACTION_WIDGET_CLICK -> {
        val controlId = intent.getStringExtra(EXTRA_CONTROL_ID)
        if (!controlId.isNullOrBlank()) {
          WidgetControlCatalog.executeControl(context, controlId, fromActivity = false)
          val appCtx = context.applicationContext
          updateAllWidgets(appCtx)
          Handler(Looper.getMainLooper()).postDelayed(
            { updateAllWidgets(appCtx) },
            350L,
          )
        }
      }
      Intent.ACTION_BOOT_COMPLETED,
      Intent.ACTION_MY_PACKAGE_REPLACED,
      ACTION_REFRESH_WIDGETS,
      -> {
        updateAllWidgets(context.applicationContext)
      }
    }
  }

  companion object {
    const val ACTION_WIDGET_CLICK = "com.oukitel.wp56.screenoff.ACTION_WIDGET_CLICK"
    const val ACTION_REFRESH_WIDGETS = "com.oukitel.wp56.screenoff.ACTION_REFRESH_WIDGETS"
    const val EXTRA_CONTROL_ID = "extra_control_id"

    private val ROW_IDS = intArrayOf(
      R.id.widget_row_0,
      R.id.widget_row_1,
      R.id.widget_row_2,
      R.id.widget_row_3,
    )

    private val SLOT_CONTAINER_IDS = intArrayOf(
      R.id.slot_0, R.id.slot_1, R.id.slot_2, R.id.slot_3, R.id.slot_4,
      R.id.slot_5, R.id.slot_6, R.id.slot_7, R.id.slot_8, R.id.slot_9,
      R.id.slot_10, R.id.slot_11, R.id.slot_12, R.id.slot_13, R.id.slot_14,
      R.id.slot_15, R.id.slot_16, R.id.slot_17, R.id.slot_18, R.id.slot_19,
    )

    private val SLOT_ICON_IDS = intArrayOf(
      R.id.slot_icon_0, R.id.slot_icon_1, R.id.slot_icon_2, R.id.slot_icon_3, R.id.slot_icon_4,
      R.id.slot_icon_5, R.id.slot_icon_6, R.id.slot_icon_7, R.id.slot_icon_8, R.id.slot_icon_9,
      R.id.slot_icon_10, R.id.slot_icon_11, R.id.slot_icon_12, R.id.slot_icon_13, R.id.slot_icon_14,
      R.id.slot_icon_15, R.id.slot_icon_16, R.id.slot_icon_17, R.id.slot_icon_18, R.id.slot_icon_19,
    )

    private val SLOT_LABEL_IDS = intArrayOf(
      R.id.slot_label_0, R.id.slot_label_1, R.id.slot_label_2, R.id.slot_label_3, R.id.slot_label_4,
      R.id.slot_label_5, R.id.slot_label_6, R.id.slot_label_7, R.id.slot_label_8, R.id.slot_label_9,
      R.id.slot_label_10, R.id.slot_label_11, R.id.slot_label_12, R.id.slot_label_13, R.id.slot_label_14,
      R.id.slot_label_15, R.id.slot_label_16, R.id.slot_label_17, R.id.slot_label_18, R.id.slot_label_19,
    )

    fun updateAllWidgets(context: Context) {
      try {
        val manager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, QuickControlsWidgetProvider::class.java)
        val ids = manager.getAppWidgetIds(component)
        if (ids.isEmpty()) return
        for (widgetId in ids) {
          updateSingleWidget(context, manager, widgetId)
        }
      } catch (_: Exception) {
        // Ignored
      }
    }

    private fun updateSingleWidget(
      context: Context,
      manager: AppWidgetManager,
      widgetId: Int,
    ) {
      val selectedIds = AppPreferences.getWidgetButtons(context).take(SLOT_CONTAINER_IDS.size)
      val items = selectedIds.mapNotNull { WidgetControlCatalog.findById(it) }
      val views = RemoteViews(context.packageName, R.layout.widget_quick_controls)

      val rowsData = distributeIntoRows(items)

      for (rowIdx in ROW_IDS.indices) {
        val rowItems = rowsData.getOrNull(rowIdx).orEmpty()
        if (rowItems.isEmpty()) {
          views.setViewVisibility(ROW_IDS[rowIdx], View.GONE)
          continue
        }
        views.setViewVisibility(ROW_IDS[rowIdx], View.VISIBLE)

        for (colIdx in 0 until 5) {
          val slotIndex = rowIdx * 5 + colIdx
          val item = rowItems.getOrNull(colIdx)
          if (item == null) {
            views.setViewVisibility(SLOT_CONTAINER_IDS[slotIndex], View.GONE)
          } else {
            views.setViewVisibility(SLOT_CONTAINER_IDS[slotIndex], View.VISIBLE)
            bindSlot(context, views, slotIndex, item)
          }
        }
      }

      manager.updateAppWidget(widgetId, views)
    }

    private fun distributeIntoRows(items: List<WidgetControlItem>): List<List<WidgetControlItem>> {
      val n = items.size
      if (n <= 5) return listOf(items)
      if (n <= 10) {
        val firstRowCount = (n + 1) / 2
        return listOf(items.subList(0, firstRowCount), items.subList(firstRowCount, n))
      }
      return items.chunked(5)
    }

    private fun bindSlot(
      context: Context,
      views: RemoteViews,
      slotIndex: Int,
      item: WidgetControlItem,
    ) {
      val isActive = WidgetControlCatalog.isControlActive(context, item.id)
      val bgRes = if (isActive) R.drawable.widget_btn_on else R.drawable.widget_btn_off
      val iconRes = WidgetControlCatalog.getDisplayIconRes(context, item, isActive)
      val label = WidgetControlCatalog.getDisplayLabel(context, item, isActive)

      val iconAlpha: Int
      val textColor: Int
      if (item.id == WidgetControlCatalog.ID_BATTERY_LEVEL) {
        val status = WidgetControlCatalog.getBatteryStatus(context)
        iconAlpha = 255
        textColor = when {
          !status.isCharging && status.percent in 0..15 -> Color.parseColor("#FFAB91")
          else -> Color.WHITE
        }
      } else {
        iconAlpha = if (isActive) 255 else 145
        textColor = if (isActive) Color.WHITE else Color.parseColor("#B8FFFFFF")
      }

      views.setInt(SLOT_CONTAINER_IDS[slotIndex], "setBackgroundResource", bgRes)
      views.setImageViewResource(SLOT_ICON_IDS[slotIndex], iconRes)
      views.setInt(SLOT_ICON_IDS[slotIndex], "setImageAlpha", iconAlpha)
      views.setTextViewText(SLOT_LABEL_IDS[slotIndex], label)
      views.setTextColor(SLOT_LABEL_IDS[slotIndex], textColor)

      val pendingIntent = buildPendingIntent(context, slotIndex, item)
      views.setOnClickPendingIntent(SLOT_CONTAINER_IDS[slotIndex], pendingIntent)
    }

    private fun buildPendingIntent(
      context: Context,
      slotIndex: Int,
      item: WidgetControlItem,
    ): PendingIntent {
      val requestCode = 5000 + slotIndex * 31 + item.id.hashCode()
      val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

      return if (item.needsActivityLaunch) {
        val activityIntent = Intent(context, WidgetActionActivity::class.java).apply {
          action = "$ACTION_WIDGET_CLICK.${item.id}"
          putExtra(EXTRA_CONTROL_ID, item.id)
          addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
              Intent.FLAG_ACTIVITY_CLEAR_TOP or
              Intent.FLAG_ACTIVITY_NO_ANIMATION,
          )
        }
        PendingIntent.getActivity(context, requestCode, activityIntent, flags)
      } else {
        val broadcastIntent = Intent(context, QuickControlsWidgetProvider::class.java).apply {
          action = ACTION_WIDGET_CLICK
          putExtra(EXTRA_CONTROL_ID, item.id)
        }
        PendingIntent.getBroadcast(context, requestCode, broadcastIntent, flags)
      }
    }
  }
}
