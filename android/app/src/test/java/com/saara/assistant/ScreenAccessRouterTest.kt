package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenAccessRouterTest {
  @Test
  fun tier0_whenNoVisualNeedAndNoTreeContent() {
    val d = ScreenAccessRouter.decideForRead(
      explicitVisual = false, ocrOrQr = false,
      tier1HasContent = false, tier1Actionable = false,
      mediaprojectionActive = false, mediaprojectionPermAvailable = false,
      sensitiveBlocked = false
    )
    assertEquals(ScreenAccessRouter.Tier.TIER0_HEADLESS, d.tier)
    assertTrue(d.canProceed)
  }

  @Test
  fun tier1_whenAccessibilityTreeSufficient() {
    val d = ScreenAccessRouter.decideForRead(
      explicitVisual = false, ocrOrQr = false,
      tier1HasContent = true, tier1Actionable = true,
      mediaprojectionActive = false, mediaprojectionPermAvailable = false,
      sensitiveBlocked = false
    )
    assertEquals(ScreenAccessRouter.Tier.TIER1_ACCESSIBILITY, d.tier)
    assertTrue(d.canProceed)
  }

  @Test
  fun tier2_ocrQr_usesActiveProjectionFrame() {
    val d = ScreenAccessRouter.decideForRead(
      explicitVisual = true, ocrOrQr = true,
      tier1HasContent = true, tier1Actionable = true,
      mediaprojectionActive = true, mediaprojectionPermAvailable = true,
      sensitiveBlocked = false
    )
    assertEquals(ScreenAccessRouter.Tier.TIER2_MEDIAPROJECTION_ONDEMAND, d.tier)
    assertTrue(d.canProceed)
    assertEquals("explicit_ocr_qr_active_projection_frame", d.reason)
  }

  @Test
  fun tier2_denial_doesNotLoop() {
    val d = ScreenAccessRouter.decideForRead(
      explicitVisual = true, ocrOrQr = true,
      tier1HasContent = false, tier1Actionable = false,
      mediaprojectionActive = false, mediaprojectionPermAvailable = false,
      sensitiveBlocked = false, userDeniedRecently = true
    )
    assertEquals(ScreenAccessRouter.Tier.TIER2_MEDIAPROJECTION_ONDEMAND, d.tier)
    assertFalse(d.canProceed)
    assertTrue(d.requiresUserHandoff)
    assertTrue(d.handoffMessage?.contains("won't loop prompts") == true)
  }

  @Test
  fun flagSecure_pausesForManualControl() {
    val d = ScreenAccessRouter.decideForRead(
      explicitVisual = true, ocrOrQr = true,
      tier1HasContent = false, tier1Actionable = false,
      mediaprojectionActive = true, mediaprojectionPermAvailable = true,
      sensitiveBlocked = true
    )
    assertFalse(d.canProceed)
    assertTrue(d.requiresUserHandoff)
    assertEquals("flag_secure_or_sensitive", d.reason)
  }

  @Test
  fun releaseReasons_areExplicit() {
    assertTrue(ScreenAccessRouter.shouldReleaseProjection("task_completed"))
    assertTrue(ScreenAccessRouter.shouldReleaseProjection("idle_timeout"))
    assertTrue(ScreenAccessRouter.shouldReleaseProjection("flag_secure"))
    assertFalse(ScreenAccessRouter.shouldReleaseProjection("user_still_working"))
  }
}
