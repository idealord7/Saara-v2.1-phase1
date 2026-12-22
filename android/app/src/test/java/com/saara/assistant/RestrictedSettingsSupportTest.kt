package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictedSettingsSupportTest {
  @Test
  fun statusReportsLikelyBlockedOnModernAndroidWhenAccessibilityOff() {
    val st = RestrictedSettingsSupport.status(accessibilityEnabled = false, overlayGranted = true, sdkInt = 34)
    assertFalse(st.accessibilityEnabled)
    assertTrue(st.overlayGranted)
    assertTrue(st.restrictedSettingsLikelyBlocked)
    assertTrue(st.summary.contains("Allow restricted settings", ignoreCase = true))
  }

  @Test
  fun statusReportsReadyWhenAccessibilityEnabled() {
    val st = RestrictedSettingsSupport.status(accessibilityEnabled = true, overlayGranted = true, sdkInt = 34)
    assertFalse(st.restrictedSettingsLikelyBlocked)
    assertTrue(st.summary.contains("already allowed", ignoreCase = true))
  }

  @Test
  fun statusReportsOverlayMissingWhenAccessibilityEnabled() {
    val st = RestrictedSettingsSupport.status(accessibilityEnabled = true, overlayGranted = false, sdkInt = 34)
    assertFalse(st.restrictedSettingsLikelyBlocked)
    assertTrue(st.summary.contains("overlay", ignoreCase = true))
  }

  @Test
  fun statusDoesNotFlagOldAndroidAsRestrictedSettingsBlock() {
    val st = RestrictedSettingsSupport.status(accessibilityEnabled = false, overlayGranted = false, sdkInt = 31)
    assertFalse(st.restrictedSettingsLikelyBlocked)
    assertTrue(st.summary.contains("Accessibility is OFF", ignoreCase = true))
  }

  @Test
  fun intentRoutingHelpersTargetAppInfoAndAccessibilitySettings() {
    assertEquals("android.settings.APPLICATION_DETAILS_SETTINGS", RestrictedSettingsSupport.appDetailsAction())
    assertEquals("package:com.saara.assistant", RestrictedSettingsSupport.appDetailsUri("com.saara.assistant"))
    assertEquals("android.settings.ACCESSIBILITY_SETTINGS", RestrictedSettingsSupport.accessibilityAction())
  }

  @Test
  fun adbHelperContainsSafeDebugCommands() {
    val txt = RestrictedSettingsSupport.adbHelperText("com.saara.assistant")
    assertTrue(txt.contains("ACCESS_RESTRICTED_SETTINGS allow"))
    assertTrue(txt.contains("enabled_accessibility_services"))
    assertTrue(txt.contains("com.saara.assistant/com.saara.assistant.SaaraAccessibility"))
  }
}
