package com.saara.assistant

import org.junit.Assert.*
import org.junit.Test

class ScreenShareGuardTest {
  @Test
  fun dockDuringStartupGrace_doesNotStopProjection() {
    val stop = ScreenShareGuard.shouldStopOnBubbleState(
      visible = false,
      screenOn = true,
      nowMs = 1_000L,
      startSettleUntilMs = 2_000L
    )
    assertFalse(stop)
  }

  @Test
  fun dockAfterStartupSettles_stopsProjection() {
    val stop = ScreenShareGuard.shouldStopOnBubbleState(
      visible = false,
      screenOn = true,
      nowMs = 5_000L,
      startSettleUntilMs = 2_000L
    )
    assertTrue(stop)
    assertEquals("user_dock", ScreenShareGuard.stopReasonForBubble(present = true))
    assertEquals("user_hide", ScreenShareGuard.stopReasonForBubble(present = false))
  }

  @Test
  fun visibleOrNotSharing_neverStops() {
    assertFalse(ScreenShareGuard.shouldStopOnBubbleState(true, true, 5_000L, 0L))
    assertFalse(ScreenShareGuard.shouldStopOnBubbleState(false, false, 5_000L, 0L))
  }
}
