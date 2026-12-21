package com.saara.assistant

import android.content.Context
import org.json.JSONObject

object TaskRunStore {
  private const val KEY = "task_run_v1"

  data class State(
    val goal: String = "",
    val status: String = "idle", // active|paused|blocked|done|stopped|idle
    val step: Int = 0,
    val totalSteps: Int = 0,
    val lastTool: String = "",
    val lastStep: String = "",
    val lastScreen: String = "",
    val blocker: String = "",
    val updatedTs: Long = 0L,
  )

  @Synchronized fun get(c: Context): State {
    return try {
      val raw = Prefs.plain(c).getString(KEY, "") ?: ""
      if (raw.isBlank()) return State()
      val o = JSONObject(raw)
      State(
        goal = o.optString("goal"),
        status = o.optString("status", "idle"),
        step = o.optInt("step", 0),
        totalSteps = o.optInt("totalSteps", 0),
        lastTool = o.optString("lastTool"),
        lastStep = o.optString("lastStep"),
        lastScreen = o.optString("lastScreen"),
        blocker = o.optString("blocker"),
        updatedTs = o.optLong("updatedTs", 0L),
      )
    } catch (_: Exception) { State() }
  }

  @Synchronized fun save(c: Context, s: State) {
    try {
      val o = JSONObject()
        .put("goal", s.goal.take(500))
        .put("status", s.status.take(40))
        .put("step", s.step.coerceAtLeast(0))
        .put("totalSteps", s.totalSteps.coerceAtLeast(0))
        .put("lastTool", s.lastTool.take(80))
        .put("lastStep", s.lastStep.take(240))
        .put("lastScreen", s.lastScreen.take(500))
        .put("blocker", s.blocker.take(240))
        .put("updatedTs", if (s.updatedTs > 0L) s.updatedTs else System.currentTimeMillis())
      Prefs.plain(c).edit().putString(KEY, o.toString()).apply()
    } catch (_: Exception) {}
  }

  fun update(c: Context, goal: String? = null, status: String? = null, stepDelta: Int = 0, step: Int? = null,
             totalSteps: Int? = null, lastTool: String? = null, lastStep: String? = null, lastScreen: String? = null,
             blocker: String? = null) {
    val cur = get(c)
    val nextStep = (step ?: (cur.step + stepDelta)).coerceAtLeast(0)
    save(c, cur.copy(
      goal = goal ?: cur.goal,
      status = status ?: cur.status,
      step = nextStep,
      totalSteps = totalSteps ?: cur.totalSteps,
      lastTool = lastTool ?: cur.lastTool,
      lastStep = lastStep ?: cur.lastStep,
      lastScreen = lastScreen ?: cur.lastScreen,
      blocker = blocker ?: cur.blocker,
      updatedTs = System.currentTimeMillis(),
    ))
  }

  fun clear(c: Context) { try { Prefs.plain(c).edit().remove(KEY).apply() } catch (_: Exception) {} }

  fun summary(c: Context): String {
    val s = get(c)
    if (s.goal.isBlank()) return "No saved task."
    return buildString {
      append("Task: ").append(s.goal.take(120))
      if (s.step > 0) append(" | step ").append(s.step).append(if (s.totalSteps > 0) "/${s.totalSteps}" else "")
      append(" | status ").append(s.status)
      if (s.blocker.isNotBlank()) append(" | blocker: ").append(s.blocker.take(80))
      if (s.lastStep.isNotBlank()) append(" | last: ").append(s.lastStep.take(80))
    }
  }

  fun resumePrompt(c: Context): String? {
    val s = get(c)
    if (s.goal.isBlank()) return null
    if (s.status == "done") return null
    return buildString {
      append("Resume unfinished task from saved state. Goal: ").append(s.goal.take(300))
      if (s.step > 0) append(". Last completed step: ").append(s.step)
      if (s.lastStep.isNotBlank()) append(". Last action: ").append(s.lastStep.take(180))
      if (s.lastScreen.isNotBlank()) append(". Last screen summary: ").append(s.lastScreen.take(300))
      if (s.blocker.isNotBlank()) append(". Last blocker: ").append(s.blocker.take(180)).append(". If blocker is resolved, continue; otherwise report concrete blocker.")
      append(". Continue from next step without asking unnecessary questions.")
    }
  }
}
