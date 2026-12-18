package com.saara.assistant

import android.content.Context
import org.json.JSONObject

object DualBrainCoordinator {
  data class ReviewResult(
    val approved: Boolean,
    val message: String,
    val revisedArgs: JSONObject? = null,
    val needsUser: Boolean = false,
    val reviewer: String = ""
  )

  data class CallbackEvent(val kind: String, val brain: String, val goal: String, val detail: String, val ts: Long = System.currentTimeMillis())

  @Volatile private var lastCallback: CallbackEvent? = null

  fun lastCallback(): CallbackEvent? = lastCallback

  fun emitCallback(kind: String, brain: String, goal: String, detail: String) {
    val ev = CallbackEvent(kind, brain, goal, detail)
    lastCallback = ev
    try { Bus.add("system", "Brain $brain callback [$kind]: ${detail.take(220)}", true) } catch (_: Exception) {}
  }

  fun powerAllowsPeerReview(c: Context): Boolean {
    return when (Power.mode(c)) {
      Power.Mode.LOW -> false
      Power.Mode.MEDIUM -> true
      Power.Mode.HIGH -> true
    }
  }

  fun isHighImpact(name: String, a: JSONObject, goal: String): Boolean {
    val n = name.lowercase()
    val g = goal.lowercase()
    if (n in setOf("send_whatsapp", "send_sms", "make_call", "send_email", "delete", "post", "submit")) return true
    if (n == "ui_action") {
      val op = a.optString("op").lowercase()
      val text = (a.optString("text") + " " + a.optString("label") + " " + a.optString("field_label") + " " + a.optString("query")).lowercase()
      if (op in setOf("submit", "confirm", "delete")) return true
      if (listOf("pay", "payment", "order", "place order", "book", "checkout", "submit", "send", "confirm", "purchase", "buy", "delete", "upi").any { text.contains(it) }) return true
      // multi-field / serial / id / amount pastes are high impact
      if (op == "type" && listOf("serial", "imei", "otp", "account", "amount", "price", "total", "invoice", "id", "utr", "ref").any { text.contains(it) }) return true
    }
    if (n == "web_assist") {
      val action = a.optString("action").lowercase()
      if (action in setOf("submit", "checkout", "pay")) return true
    }
    if (n == "device_control") {
      val action = a.optString("action").lowercase()
      if (action in setOf("send_sms", "make_call", "open_upi")) return true
    }
    if (listOf("pay", "payment", "order", "submit", "purchase", "buy", "serial", "invoice", "billing").any { g.contains(it) }) return true
    return false
  }

  fun shouldPeerReview(c: Context, name: String, a: JSONObject, goal: String): Boolean {
    if (!powerAllowsPeerReview(c)) return false
    if (!ModelRouter.hasDualBrain(c)) return false
    return isHighImpact(name, a, goal)
  }

  fun peerReviewBeforeAction(
    c: Context,
    goal: String,
    tool: String,
    args: JSONObject,
    screenSummary: String = "",
    talkerBrain: String = "A"
  ): ReviewResult {
    val workerBrain = if (talkerBrain == "A") "B" else "A"
    if (!ModelRouter.hasDualBrain(c)) {
      return localFallbackReview(goal, tool, args, screenSummary)
    }
    if (!powerAllowsPeerReview(c)) return ReviewResult(true, "Peer review skipped by power mode", reviewer = "local")

    val proposal = JSONObject().apply {
      put("goal", goal.take(500))
      put("tool", tool)
      put("args", args)
      put("screen", screenSummary.take(1500))
    }.toString()

    val system = """You are Saara's $workerBrain brain acting as Worker/Critic. You share the same Saara persona/capability contract.
Review the proposed action before execution.
Return ONLY JSON:
{"approved":true|false,"needs_user":true|false,"message":"short reason","revised_args":{...optional...},"risk":"low|medium|high"}
Rules:
- Check user intent, obvious mismatches, missing target/value/field, risky sends/payments/submits, and screen/context mismatch.
- If ambiguous or risky and not clearly confirmed, set needs_user=true and approved=false.
- If safe and aligned, approved=true.
- Keep message concise and actionable.
- No infinite loops; one decision only."""

    var lastMsg = "Peer review unavailable"
    for (round in 1..2) {
      try {
        val prompt = "PROPOSED_ACTION:\n$proposal\n\nRound:$round/2\nReturn JSON only."
        val res = ModelRouter.generateContentWithFallback(c, ModelTask.COMPLEX, prompt, system = system, temperature = 0.1, maxOutputTokens = 500, preferredBrain = workerBrain)
        val raw = res.text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val obj = JSONObject(raw)
        val approved = obj.optBoolean("approved", false)
        val needsUser = obj.optBoolean("needs_user", !approved)
        val msg = obj.optString("message").ifBlank { if (approved) "Approved by peer review." else "Peer review flagged this action." }
        val revised = obj.optJSONObject("revised_args")
        val result = ReviewResult(approved = approved && !needsUser, message = msg.take(300), revisedArgs = revised, needsUser = needsUser, reviewer = workerBrain)
        if (result.approved || result.needsUser || round >= 2) return result
        lastMsg = msg
        // round 2: ask for final decision
      } catch (e: Exception) {
        lastMsg = e.message?.take(160) ?: "peer review failed"
        // try other brain once via failover already inside ModelRouter; then local fallback
        val msg = lastMsg.lowercase()
        if (msg.contains("quota") || msg.contains("429") || msg.contains("timeout") || msg.contains("api key") || msg.contains("401") || msg.contains("403")) {
          emitCallback("peer_review_fallback", workerBrain, goal, "Peer review unavailable ($lastMsg). Using local verifier.")
          return localFallbackReview(goal, tool, args, screenSummary)
        }
      }
    }
    return localFallbackReview(goal, tool, args, screenSummary).copy(message = "Local verifier used after peer review: $lastMsg")
  }

  fun localFallbackReview(goal: String, tool: String, args: JSONObject, screenSummary: String = ""): ReviewResult {
    val g = goal.lowercase()
    val text = args.toString().lowercase()
    val risky = listOf("pay", "payment", "order", "submit", "delete", "send", "buy", "purchase", "transfer", "upi")
    val hasRisk = risky.any { g.contains(it) || text.contains(it) }
    val missingTarget = tool == "ui_action" && args.optString("op").isBlank()
    if (missingTarget) return ReviewResult(false, "Local verifier: missing action details.", needsUser = true, reviewer = "local")
    if (hasRisk) return ReviewResult(false, "Local verifier: high-risk action needs a quick confirmation before proceeding.", needsUser = true, reviewer = "local")
    if (screenSummary.contains("error", true) && tool == "ui_action") return ReviewResult(false, "Local verifier: screen shows an error; please confirm the next step.", needsUser = true, reviewer = "local")
    return ReviewResult(true, "Local verifier: action looks consistent.", reviewer = "local")
  }
}
