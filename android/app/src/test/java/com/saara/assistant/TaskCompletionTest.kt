package com.saara.assistant

import org.junit.Assert.*
import org.junit.Test

class TaskCompletionTest {
  @Test
  fun scopedTask_stopsAfterOneStep() {
    val mode = TaskCompletion.classify("open WhatsApp")
    assertEquals(TaskCompletion.Mode.SCOPED, mode)
    val eval = TaskCompletion.evaluate("open WhatsApp", "device_control", "opened com.whatsapp", hadError = false, userBlocked = false)
    assertEquals(TaskCompletion.Status.DONE, eval.status)
  }

  @Test
  fun portalBillLookup_isEndToEnd() {
    assertEquals(TaskCompletion.Mode.END_TO_END, TaskCompletion.classify("check WBSEDCL bills for given consumer IDs 1234567890 and 9876543210"))
  }

  @Test
  fun endToEndSearch_continuesUntilSynthesized() {
    val mode = TaskCompletion.classify("find the best GitHub repos for Android voice assistant and rank them")
    assertEquals(TaskCompletion.Mode.END_TO_END, mode)
    val partial = TaskCompletion.evaluate(
      "find the best GitHub repos for Android voice assistant and rank them",
      "web_assist",
      "Search results: found 10 links. 1. repo A ... 2. repo B ...",
      hadError = false,
      userBlocked = false
    )
    assertEquals(TaskCompletion.Status.CONTINUE, partial.status)

    val done = TaskCompletion.evaluate(
      "find the best GitHub repos for Android voice assistant and rank them",
      "web_assist",
      "1. RepoA https://github.com/a/a - best for voice pipeline. 2. RepoB https://github.com/b/b - good UI. Caveat: RepoA needs setup. Recommendation: RepoA for production.",
      hadError = false,
      userBlocked = false
    )
    assertEquals(TaskCompletion.Status.DONE, done.status)
  }

  @Test
  fun blockedOrNeedsUser_surfacesClearStatus() {
    val needsUser = TaskCompletion.evaluate("find best repos", "web_assist", "CONFIRMATION REQUIRED: approve action", hadError = true, userBlocked = false)
    assertEquals(TaskCompletion.Status.NEEDS_USER, needsUser.status)

    val blocked = TaskCompletion.evaluate("find best repos", "web_assist", "timeout: 429 quota exceeded", hadError = true, userBlocked = false)
    assertEquals(TaskCompletion.Status.BLOCKED, blocked.status)
  }

  @Test
  fun captchaOrOtp_reportsNeedsUser_notSilent() {
    val captcha = TaskCompletion.evaluate("check WBSEDCL bills for given consumer IDs 1234567890", "ui_action", "CAPTCHA visible on screen", hadError = false, userBlocked = false)
    assertEquals(TaskCompletion.Status.NEEDS_USER, captcha.status)
    val otp = TaskCompletion.evaluate("check WBSEDCL bills for given consumer IDs 1234567890", "ui_action", "OTP required", hadError = false, userBlocked = false)
    assertEquals(TaskCompletion.Status.NEEDS_USER, otp.status)
  }

  @Test
  fun partialInput_continuesBestEffort_targetedBlockerOnlyWhenConcrete() {
    val partial = TaskCompletion.evaluate(
      "check WBSEDCL bills for given consumer IDs 1234567890",
      "ui_action",
      "Opened portal page; consumer id field visible but not filled yet",
      hadError = false,
      userBlocked = false
    )
    assertEquals(TaskCompletion.Mode.END_TO_END, partial.mode)
    assertEquals(TaskCompletion.Status.CONTINUE, partial.status)

    val blocker = TaskCompletion.evaluate(
      "check WBSEDCL bills for given consumer IDs 1234567890",
      "ui_action",
      "Missing required field: consumer ID is required",
      hadError = false,
      userBlocked = false
    )
    assertEquals(TaskCompletion.Status.NEEDS_USER, blocker.status)
    assertTrue(blocker.reason.lowercase().contains("missing required"))
  }
}
