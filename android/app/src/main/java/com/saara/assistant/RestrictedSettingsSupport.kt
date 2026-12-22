package com.saara.assistant

data class RestrictedSettingsStatus(
  val accessibilityEnabled: Boolean,
  val overlayGranted: Boolean,
  val restrictedSettingsLikelyBlocked: Boolean,
  val summary: String
)

object RestrictedSettingsSupport {
  fun status(accessibilityEnabled: Boolean, overlayGranted: Boolean, sdkInt: Int = 33): RestrictedSettingsStatus {
    val likelyBlocked = !accessibilityEnabled && sdkInt >= 33
    val summary = when {
      accessibilityEnabled && overlayGranted -> "Accessibility is enabled. Restricted settings are already allowed for this app."
      accessibilityEnabled && !overlayGranted -> "Accessibility is enabled, but overlay permission is still missing."
      likelyBlocked -> "Accessibility is OFF. On Android 13+ sideloaded builds, Android may block enabling it until you allow restricted settings for Saara in App Info."
      else -> "Accessibility is OFF. Enable it from Accessibility Settings. If Android blocks it, allow restricted settings from App Info first."
    }
    return RestrictedSettingsStatus(accessibilityEnabled, overlayGranted, likelyBlocked, summary)
  }

  fun appDetailsAction(): String = "android.settings.APPLICATION_DETAILS_SETTINGS"
  fun appDetailsUri(packageName: String): String = "package:$packageName"
  fun accessibilityAction(): String = "android.settings.ACCESSIBILITY_SETTINGS"

  fun adbHelperText(packageName: String): String {
    return buildString {
      appendLine("Saara restricted-settings helper (debug/power-user)")
      appendLine("Package: $packageName")
      appendLine()
      appendLine("1) Android UI path (recommended):")
      appendLine("Settings > Apps > Saara Assistant > (3-dot menu) > Allow restricted settings")
      appendLine("Then open Accessibility and enable Saara Assistant.")
      appendLine()
      appendLine("2) ADB (if available):")
      appendLine("adb shell appops set $packageName ACCESS_RESTRICTED_SETTINGS allow")
      appendLine("adb shell cmd settings put secure enabled_accessibility_services $packageName/com.saara.assistant.SaaraAccessibility")
      appendLine("adb shell cmd settings put secure accessibility_enabled 1")
      appendLine()
      appendLine("3) Shizuku/rish (if installed):")
      appendLine("appops set $packageName ACCESS_RESTRICTED_SETTINGS allow")
      appendLine("cmd settings put secure enabled_accessibility_services $packageName/com.saara.assistant.SaaraAccessibility")
      appendLine("cmd settings put secure accessibility_enabled 1")
      appendLine()
      append("Note: use only for your own device debugging. Android may still require manual confirmation on some ROMs.")
    }.trim()
  }
}
