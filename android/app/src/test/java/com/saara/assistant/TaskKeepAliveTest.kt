package com.saara.assistant

import org.junit.Assert.*
import org.junit.Test

class TaskKeepAliveTest {
  @Test
  fun endToEndActiveTask_defersTimeout() {
    assertTrue(TaskKeepAlive.shouldDeferSessionTimeout(true, hasGoal = true, nowMs = 10_000L, lastToolCompletedAtMs = 5_000L, status = "Executing"))
    assertTrue(TaskKeepAlive.shouldDeferSessionTimeout(true, hasGoal = true, nowMs = 100_000L, lastToolCompletedAtMs = 20_000L, status = "Thinking"))
  }

  @Test
  fun noGoalOrStale_doesNotDefer() {
    assertFalse(TaskKeepAlive.shouldDeferSessionTimeout(true, hasGoal = false, nowMs = 10_000L, lastToolCompletedAtMs = 5_000L, status = "Executing"))
    assertFalse(TaskKeepAlive.shouldDeferSessionTimeout(false, hasGoal = true, nowMs = 200_000L, lastToolCompletedAtMs = 1_000L, status = "Idle"))
  }
}
