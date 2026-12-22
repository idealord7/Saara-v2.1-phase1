package com.saara.assistant

object UiMarkerSetting {
  const val KEY = "markers_show"
  const val LEGACY_KEY = "f_marker_overlay"

  fun enabled(primary: Boolean, legacy: Boolean): Boolean = primary || legacy
}
