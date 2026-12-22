package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTaskStateTest {
  @Test
  fun guardDetectsCaptchaOtpPasswordPayment() {
    assertTrue(WebTaskGuard.detectHandoff("Please solve captcha").contains("CAPTCHA"))
    assertTrue(WebTaskGuard.detectHandoff("Enter OTP sent").contains("OTP"))
    assertTrue(WebTaskGuard.detectHandoff("Login with password").contains("Password"))
    assertTrue(WebTaskGuard.detectHandoff("Enter UPI PIN").contains("PIN"))
    assertEquals("", WebTaskGuard.detectHandoff("Consumer bill amount Rs 500 due date 01-01-2026"))
  }

  @Test
  fun guardDetectsSensitiveInputs() {
    assertTrue(WebTaskGuard.isSensitiveInputSig("input password login"))
    assertTrue(WebTaskGuard.isSensitiveInputSig("card_number"))
    assertTrue(WebTaskGuard.isSensitiveInputSig("otp_code"))
    assertEquals(false, WebTaskGuard.isSensitiveInputSig("consumer number"))
  }

  @Test
  fun storePauseResumePreservesCheckpoint() {
    val s = WebTaskStore.start("Check bill", "https://example.com", listOf("Open site", "Read page", "Report"))
    assertEquals(WebTaskState.RUNNING, s.state)
    WebTaskStore.update(stepIndex = 1, stepStatus = 0 to "done", trace = "did step 1")
    val paused = WebTaskStore.pause("Paused by user")
    assertEquals(WebTaskState.PAUSED, paused.state)
    assertEquals(1, paused.stepIndex)
    assertEquals("blocked", paused.steps[1].status)
    val resumed = WebTaskStore.resume()
    assertEquals(WebTaskState.RUNNING, resumed.state)
    assertEquals(1, resumed.stepIndex)
    assertEquals("", resumed.blocker)
  }

  @Test
  fun handoffMarksBlockedAndNeedsUser() {
    WebTaskStore.start("Login task", "https://portal.example.com", listOf("Open", "Login"))
    val h = WebTaskStore.handoff("CAPTCHA detected. Manual solve required.")
    assertEquals(WebTaskState.WAITING_USER_HANDOFF, h.state)
    assertTrue(h.blocker.contains("CAPTCHA"))
    assertEquals("blocked", h.steps[h.stepIndex].status)
  }
}
