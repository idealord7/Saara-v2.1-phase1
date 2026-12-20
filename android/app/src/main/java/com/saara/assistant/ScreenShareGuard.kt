package com.saara.assistant

/** Pure decision helper for screen-share lifecycle (testable). */
object ScreenShareGuard {
  fun shouldStopOnBubbleState(visible: Boolean, screenOn: Boolean, nowMs: Long, startSettleUntilMs: Long): Boolean {
    if (visible || !screenOn) return false
    // Don't race with permission grant/start callback.
    if (nowMs < startSettleUntilMs) return false
    return true
  }

  fun stopReasonForBubble(present: Boolean): String = if (!present) "user_hide" else "user_dock"
}
