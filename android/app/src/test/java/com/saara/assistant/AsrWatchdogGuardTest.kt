package com.saara.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrWatchdogGuardTest {
  @Test
  fun dropsStrayCjkTranscript() {
    assertTrue(AsrGuard.isStrayTranscript("你"))
    assertFalse(AsrGuard.isStrayTranscript("hello"))
    assertFalse(AsrGuard.isStrayTranscript("হ্যাঁ"))
  }

  @Test
  fun watchdogSuppressedWhenNoActiveEndToEndTask() {
    val casual = WatchdogGuard.shouldFire(
      running = true, saraActive = true, goal = "hi there",
      mode = TaskCompletion.Mode.SCOPED, runStatus = "active", runGoal = "hi there", idleMs = 30_000L
    )
    assertFalse(casual)

    val noRun = WatchdogGuard.shouldFire(
      running = true, saraActive = true, goal = "open chrome and do full task",
      mode = TaskCompletion.Mode.END_TO_END, runStatus = "done", runGoal = "open chrome and do full task", idleMs = 30_000L
    )
    assertFalse(noRun)
  }
}
