package com.saara.assistant

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DualBrainCoordinatorTest {
  @Test
  fun mismatch_highRisk_requiresUserConfirmation() {
    val args = JSONObject().put("op", "type").put("text", "pay 5000")
    val r = DualBrainCoordinator.localFallbackReview("pay invoice", "ui_action", args)
    assertFalse(r.approved)
    assertTrue(r.needsUser)
  }

  @Test
  fun mismatch_missingTarget_caught() {
    val args = JSONObject() // missing op
    val r = DualBrainCoordinator.localFallbackReview("fill form", "ui_action", args)
    assertFalse(r.approved)
    assertTrue(r.needsUser)
    assertTrue(r.message.lowercase().contains("missing"))
  }

  @Test
  fun looksLikeFailure_detectsMismatch() {
    assertTrue(DualBrainCoordinator.looksLikeFailure("error: not found"))
    assertTrue(DualBrainCoordinator.looksLikeFailure("ACTION_BLOCKED: something"))
    assertFalse(DualBrainCoordinator.looksLikeFailure("typed OK"))
  }

  @Test
  fun repairPlan_haltsBlindRetry() {
    val plan = DualBrainCoordinator.localRepairPlan("send money", "ui_action", JSONObject().put("op", "type").put("text", "5000"), "error: wrong field")
    assertTrue(plan.lowercase().contains("halt retry"))
    assertTrue(plan.lowercase().contains("verify"))
  }

  @Test
  fun maxRounds_cappedAtTwo() {
    assertEquals(1, DualBrainCoordinator.capRounds(0))
    assertEquals(2, DualBrainCoordinator.capRounds(99))
    assertEquals(2, DualBrainCoordinator.capRounds(2))
  }

  @Test
  fun nonRisky_localFallback_allowsWithExplicitReviewer() {
    val r = DualBrainCoordinator.localFallbackReview("open settings", "ui_action", JSONObject().put("op", "tap_text").put("text", "Settings"))
    assertTrue(r.approved)
    assertEquals("local", r.reviewer)
  }
}
