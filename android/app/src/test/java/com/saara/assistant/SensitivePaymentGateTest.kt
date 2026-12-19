package com.saara.assistant

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SensitivePaymentGateTest {
  @Test
  fun sensitivePaymentAction_detectsUpiAndPaymentIntents() {
    assertTrue(DualBrainCoordinator.isSensitivePaymentAction("device_control", JSONObject().put("action","open_app").put("target","com.google.android.apps.nbu.paisa.user"), "open gpay"))
    assertTrue(DualBrainCoordinator.isSensitivePaymentAction("ui_action", JSONObject().put("op","tap_text").put("text","Pay ₹500"), "pay bill"))
    assertFalse(DualBrainCoordinator.isSensitivePaymentAction("ui_action", JSONObject().put("op","tap_text").put("text","Settings"), "open settings"))
  }

  @Test
  fun secretEntry_isBlocked() {
    assertTrue(DualBrainCoordinator.isSecretEntryAction(JSONObject().put("op","type").put("field_label","UPI PIN").put("text","1234")))
    assertTrue(DualBrainCoordinator.isSecretEntryAction(JSONObject().put("op","type").put("label","OTP")))
    assertFalse(DualBrainCoordinator.isSecretEntryAction(JSONObject().put("op","type").put("field_label","Search").put("text","pizza")))
  }

  @Test
  fun highImpact_treatsSensitiveAsHighRisk() {
    assertTrue(DualBrainCoordinator.isHighImpact("ui_action", JSONObject().put("op","tap_text").put("text","Pay now"), "send payment"))
  }

  @Test
  fun localFallback_sensitiveFailsClosed() {
    val r = DualBrainCoordinator.localFallbackReview("send upi payment", "ui_action", JSONObject().put("op","tap_text").put("text","Pay ₹500"))
    assertFalse(r.approved)
    assertTrue(r.needsUser)
  }
}
