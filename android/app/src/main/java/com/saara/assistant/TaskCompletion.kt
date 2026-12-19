package com.saara.assistant

import org.json.JSONObject
import java.util.Locale

/** Classifies task scope and decides whether a tool batch reached a concrete deliverable. */
object TaskCompletion {
  enum class Mode { SCOPED, END_TO_END }
  enum class Status { DONE, CONTINUE, NEEDS_USER, BLOCKED }

  data class Eval(val mode: Mode, val status: Status, val reason: String)

  private val END_TO_END = listOf(
    "find the best", "find best", "best ", "recommend", "compare", "research",
    "search and", "look up and", "find and", "analyze", "analyse", "summarize", "summary",
    "complete till the end", "till the end", "end to end", "whole process", "full process",
    "step by step", "all steps", "finish the whole", "complete the whole", "do it fully",
    "rank", "top ", "list .* and", "which one", "what are the best"
  )
  private val SCOPED_HINTS = listOf(
    "just ", "only ", "single ", "one step", "only do", "just do", "tap ", "open ", "type ", "click "
  )
  private val DELIVERABLE_HINTS = listOf(
    "http://", "https://", "1.", "2.", "- ", "•", "recommendation", "best option", "caveat", "pros", "cons", "rank", "summary:", "result:"
  )
  private val PARTIAL_HINTS = listOf(
    "search results", "found ", "results:", "next page", "see more", "continue", "partial", "candidate", "here are", "i found"
  )
  private val BLOCKED_HINTS = listOf("action_blocked", "permission missing", "needs user", "confirmation required", "flag_secure", "secure/restricted", "timed out", "timeout", "429", "quota")

  fun classify(goal: String): Mode {
    val g = goal.lowercase(Locale.ROOT).trim()
    if (g.isBlank()) return Mode.SCOPED
    val scoped = SCOPED_HINTS.any { g.startsWith(it) } && !END_TO_END.any { Regex(it).containsMatchIn(g) }
    if (scoped) return Mode.SCOPED
    return if (END_TO_END.any { Regex(it).containsMatchIn(g) } || g.length > 90) Mode.END_TO_END else Mode.SCOPED
  }

  fun evaluate(goal: String, toolName: String, result: String, hadError: Boolean, userBlocked: Boolean): Eval {
    val mode = classify(goal)
    val r = result.trim()
    val rl = r.lowercase(Locale.ROOT)
    if (userBlocked || rl.contains("confirmation required") || rl.contains("action_blocked_sensitive") || rl.contains("needs user")) {
      return Eval(mode, Status.NEEDS_USER, "explicit confirmation/user input required")
    }
    val quotaOrTimeout = rl.contains("429") || rl.contains("quota") || rl.contains("timed out") || rl.contains("timeout") || rl.contains("rate limit")
    if ((hadError || quotaOrTimeout) && BLOCKED_HINTS.any { rl.contains(it) }) {
      return Eval(mode, Status.BLOCKED, "blocked/error: ${r.take(120)}")
    }
    if (mode == Mode.SCOPED) return Eval(mode, Status.DONE, "scoped step completed")

    // END_TO_END: require a concrete deliverable, not just raw search/tool output.
    val hasDeliverable = DELIVERABLE_HINTS.count { rl.contains(it) } >= 2 && r.length >= 120
    val looksRawSearch = toolName in setOf("web_assist", "search_web", "web_search", "search") && !hasDeliverable
    val looksPartial = PARTIAL_HINTS.any { rl.contains(it) } && !hasDeliverable
    val tooThin = r.length < 80 && !hadError
    return when {
      hasDeliverable -> Eval(mode, Status.DONE, "deliverable present")
      looksRawSearch || looksPartial || tooThin -> Eval(mode, Status.CONTINUE, "intermediate/partial result; continue to synthesize or fetch next needed evidence")
      hadError -> Eval(mode, Status.BLOCKED, "tool error without recoverable deliverable")
      else -> Eval(mode, Status.DONE, "result appears complete")
    }
  }

  fun continuationPrompt(goal: String, reason: String, stepsLeft: Int): String {
    return "[System continuation - do not ignore]\n" +
      "Task mode: END_TO_END. The user's goal is not fully complete yet ($reason). " +
      "Continue automatically: do the next bounded step, or synthesize the final concrete answer from results already available. " +
      "Do not stop at raw search/tool output. Do not repeat the same failing step. " +
      "If you have enough evidence, produce the final deliverable now (clear ranked/structured result with URLs/names/caveats as relevant). " +
      "If blocked by missing permission/confirmation/FLAG_SECURE/sensitive action/quota, report exact partial findings and blocker. " +
      "Continuations remaining: $stepsLeft."
  }
}
