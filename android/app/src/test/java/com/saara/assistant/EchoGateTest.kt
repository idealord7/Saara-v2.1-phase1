package com.saara.assistant

import org.junit.Assert.*
import org.junit.Test

class EchoGateTest {
  @Test
  fun echoWindowDropsWhenBargeInDisabled() {
    val d = EchoGate.shouldSendDuringEchoWindow(
      bargeInEnabled = false, onlyUser = true, hasProfile = true,
      mediaPlaying = false, hasRecentOwnerMatch = true, ownerMatchPercent = 90f, threshold = 60f
    )
    assertEquals(EchoGate.Decision.DROP_ECHO, d)
  }

  @Test
  fun echoWindowDropsSelfWhenNoOwnerMatch() {
    val d = EchoGate.shouldSendDuringEchoWindow(
      bargeInEnabled = true, onlyUser = true, hasProfile = true,
      mediaPlaying = false, hasRecentOwnerMatch = false, ownerMatchPercent = 0f, threshold = 60f
    )
    assertEquals(EchoGate.Decision.DROP_NOT_OWNER, d)
  }

  @Test
  fun echoWindowAllowsRealOwnerBargeIn() {
    val d = EchoGate.shouldSendDuringEchoWindow(
      bargeInEnabled = true, onlyUser = true, hasProfile = true,
      mediaPlaying = false, hasRecentOwnerMatch = true, ownerMatchPercent = 82f, threshold = 60f
    )
    assertEquals(EchoGate.Decision.SEND, d)
  }

  @Test
  fun echoWindowDropsWhenNoProfileOrNotOnlyUser() {
    assertEquals(EchoGate.Decision.DROP_NO_PROFILE, EchoGate.shouldSendDuringEchoWindow(true, true, false, false, true, 99f, 60f))
    assertEquals(EchoGate.Decision.DROP_ECHO, EchoGate.shouldSendDuringEchoWindow(true, false, false, false, true, 99f, 60f))
  }
}
