package com.saara.assistant

object WatchdogGuard {
  fun shouldFire(
    running: Boolean,
    saraActive: Boolean,
    goal: String,
    mode: TaskCompletion.Mode,
    runStatus: String?,
    runGoal: String?,
    idleMs: Long,
    minIdleMs: Long = 18_000L
  ): Boolean {
    if (!running || !saraActive) return false
    val g = goal.trim()
    if (g.isBlank()) return false
    if (mode != TaskCompletion.Mode.END_TO_END) return false
    val rg = runGoal?.trim().orEmpty()
    val active = runStatus == "active" && rg.isNotBlank() && (rg == g || g.contains(rg.take(40), true) || rg.contains(g.take(40), true))
    if (!active) return false
    return idleMs >= minIdleMs
  }
}
