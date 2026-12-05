package com.oukitel.wp56.screenoff

import android.content.Context

object AppPreferences {
  private const val PREFS_NAME = "dtouchoff_prefs"
  private const val KEY_TOUCH_ZONE = "touch_zone"
  private const val KEY_ACTION_MODE = "action_mode"
  private const val KEY_WIDGET_BUTTONS = "widget_buttons"
  private const val KEY_VOLUME_PREV_MUSIC = "volume_prev_music"
  private const val KEY_VOLUME_MUTED = "volume_muted"

  // Touch zone options
  const val ZONE_ANYWHERE = 0
  const val ZONE_STATUS_BAR_ONLY = 1

  // Action mode options
  const val ACTION_TURN_OFF = 0
  const val ACTION_TURN_ON = 1
  const val ACTION_TURN_OFF_AND_ON = 2

  fun getTouchZone(context: Context): Int {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getInt(KEY_TOUCH_ZONE, ZONE_ANYWHERE)
  }

  fun setTouchZone(context: Context, zone: Int) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().putInt(KEY_TOUCH_ZONE, zone).apply()
  }

  fun getActionMode(context: Context): Int {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getInt(KEY_ACTION_MODE, ACTION_TURN_OFF)
  }

  fun setActionMode(context: Context, mode: Int) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().putInt(KEY_ACTION_MODE, mode).apply()
  }

  fun isTurnOffEnabled(context: Context): Boolean {
    val mode = getActionMode(context)
    return mode == ACTION_TURN_OFF || mode == ACTION_TURN_OFF_AND_ON
  }

  fun isTurnOnEnabled(context: Context): Boolean {
    val mode = getActionMode(context)
    return mode == ACTION_TURN_ON || mode == ACTION_TURN_OFF_AND_ON
  }

  fun getWidgetButtons(context: Context): List<String> {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val raw = prefs.getString(KEY_WIDGET_BUTTONS, null)
    if (raw.isNullOrBlank()) {
      return WidgetControlCatalog.DEFAULT_IDS
    }
    val validIds = WidgetControlCatalog.ALL_IDS_SET
    val parsed = raw.split(',').map { it.trim() }.filter { it in validIds }.distinct()
    return if (parsed.isEmpty()) WidgetControlCatalog.DEFAULT_IDS else parsed
  }

  fun setWidgetButtons(context: Context, ids: List<String>) {
    val validIds = WidgetControlCatalog.ALL_IDS_SET
    val cleaned = ids.filter { it in validIds }.distinct()
    val finalList = if (cleaned.isEmpty()) listOf(WidgetControlCatalog.ID_RESTART_TOUCH) else cleaned
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().putString(KEY_WIDGET_BUTTONS, finalList.joinToString(",")).apply()
  }

  fun getSavedMusicVolume(context: Context): Int {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getInt(KEY_VOLUME_PREV_MUSIC, -1)
  }

  fun setSavedMusicVolume(context: Context, vol: Int) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().putInt(KEY_VOLUME_PREV_MUSIC, vol).apply()
  }

  fun isVolumeMutedByWidget(context: Context): Boolean {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getBoolean(KEY_VOLUME_MUTED, false)
  }

  fun setVolumeMutedByWidget(context: Context, muted: Boolean) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().putBoolean(KEY_VOLUME_MUTED, muted).apply()
  }
}
