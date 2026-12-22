package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnBubbleStateTest {
  @Test
  fun dedupsByTurnId() {
    val s = TurnBubbleState()
    s.begin("t1")
    assertFalse(s.canAppend("t1"))
    s.onCreated("t1", 42L)
    assertTrue(s.canAppend("t1"))
    assertFalse(s.canAppend("t2"))
    s.finalize("t1")
    assertFalse(s.canAppend("t1"))
    assertEquals(-1L, s.activeMsgId)
  }
}
