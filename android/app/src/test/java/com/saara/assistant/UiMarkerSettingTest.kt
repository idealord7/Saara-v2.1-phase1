package com.saara.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiMarkerSettingTest {
  @Test
  fun markersShowToggleGate() {
    assertFalse(UiMarkerSetting.enabled(primary = false, legacy = false))
    assertTrue(UiMarkerSetting.enabled(primary = true, legacy = false))
    assertTrue(UiMarkerSetting.enabled(primary = false, legacy = true))
  }
}
