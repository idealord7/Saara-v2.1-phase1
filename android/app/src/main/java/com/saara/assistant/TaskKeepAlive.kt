package com.saara.assistant

/** Pure keep-alive decision for active task execution (testable). */
object TaskKeepAlive {
  fun shouldDeferSessionTimeout(
    isEndToEnd: Boolean,
    hasGoal: Boolean,
    nowMs: Long,
    lastToolCompletedAtMs: Long,
    status: String
  ): Boolean {
    if (!hasGoal) return false
    val recentTool = nowMs - lastToolCompletedAtMs < 90_000L
    val s = status.lowercase()
    val busy = s.contains("executing") || s.contains("thinking") || s.contains("listening") || s.contains("starting") || s.contains("continuing")
    return (isEndToEnd && (recentTool || busy)) || recentTool
  }
}
