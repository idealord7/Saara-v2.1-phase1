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

  data class VerifyResult(
    val ok: Boolean,
    val finalResult: String,
    val message: String,
    val needsUser: Boolean = false,
    val reviewer: String = "local",
    val rounds: Int = 0
  )

  data class CallbackEvent(val kind: String, val brain: String, val goal: String, val detail: String, val ts: Long = System.currentTimeMillis())

  @Volatile private var lastCallback: CallbackEvent? = null
  @Volatile private var lastReviewVerdict: String = "none"
  @Volatile private var lastVerifyVerdict: String = "none"
  @Volatile private var fallbackCount: Int = 0
  @Volatile private var lastCallbackKey: String = ""
  @Volatile private var lastCallbackTs: Long = 0L

  fun lastCallback(): CallbackEvent? = lastCallback

  fun emitCallback(kind: String, brain: String, goal: String, detail: String) {
    val ev = CallbackEvent(kind, brain, goal, detail)
    lastCallback = ev
    val msg = "[$kind] brain=$brain ${detail.take(220)}"
    Bus.diag("DUAL-BRAIN", msg)
    val key = "$kind|$brain|${detail.take(80)}"
    val now = System.currentTimeMillis()
    // Avoid spamming repeated identical failure stops in chat.
    if (key == lastCallbackKey && (now - lastCallbackTs) < 8000L) return
    lastCallbackKey = key; lastCallbackTs = now
    val noisy = kind.endsWith("_fallback") || kind.endsWith("_error") || kind.contains("raw", true)
    if (noisy) return // diagnostics drawer/log only; no chat bubble spam
    try { Bus.add("system", "Dual-Brain $kind: ${detail.take(180)}", true) } catch (_: Exception) {}
  }

  fun noteReview(verdict: String) { lastReviewVerdict = verdict.take(180) }
  fun noteVerify(verdict: String) { lastVerifyVerdict = verdict.take(180) }
  fun noteFallback() { fallbackCount += 1 }

  private const val MAX_CONTINUATIONS_PER_TURN = 4
  @Volatile private var continuationCount: Int = 0
  @Volatile private var continuationGoal: String = ""

  fun resetContinuations(goal: String = "") { continuationCount = 0; continuationGoal = goal.take(300) }
  fun continuationCount(): Int = continuationCount
  fun canContinue(goal: String): Boolean {
    val g = goal.take(300)
    if (continuationGoal != g) { continuationGoal = g; continuationCount = 0 }
    return continuationCount < MAX_CONTINUATIONS_PER_TURN
  }
  fun noteContinuation() { continuationCount += 1 }

  fun evaluateCompletion(goal: String, toolName: String, result: String, hadError: Boolean, userBlocked: Boolean): TaskCompletion.Eval {
    val eval = TaskCompletion.evaluate(goal, toolName, result, hadError, userBlocked)
    Bus.diag("DUAL-BRAIN", "completion mode=${eval.mode} status=${eval.status} reason=${eval.reason.take(120)}")
    noteVerify("${eval.mode}/${eval.status}")
    return eval
  }

  fun runtimeStatus(c: Context): JSONObject = JSONObject().apply {
    put("brainAKeySet", ModelRouter.brainAKey(c).isNotBlank())
    put("brainBKeySet", ModelRouter.brainBKey(c).isNotBlank())
    put("dualBrainConfigured", ModelRouter.hasDualBrain(c))
    put("lastBrainUsed", ModelRouter.lastBrainUsed(c))
    put("brainAStatus", ModelRouter.brainStatus(c, "A"))
    put("brainBStatus", ModelRouter.brainStatus(c, "B"))
    put("lastModelUsed", Prefs.plain(c).getString("model_last_used", ""))
    put("lastModelBrain", Prefs.plain(c).getString("model_last_used_brain", ""))
    put("lastReviewVerdict", lastReviewVerdict)
    put("lastVerifyVerdict", lastVerifyVerdict)
    put("fallbackCount", fallbackCount)
    put("lastCallbackKind", lastCallback?.kind ?: "")
    put("lastCallbackDetail", lastCallback?.detail?.take(160) ?: "")
    put("lastCallbackTs", lastCallback?.ts ?: 0L)
    put("powerMode", Power.mode(c).key)
    put("peerReviewAllowedByPower", powerAllowsPeerReview(c))
  }

  fun powerAllowsPeerReview(c: Context): Boolean {
    return when (Power.mode(c)) {
      Power.Mode.LOW -> false
      Power.Mode.MEDIUM -> true
      Power.Mode.HIGH -> true
    }
  }

  private val SENSITIVE_APP_HINTS = listOf("upi","paytm","phonepe","gpay","google pay","bhim","bank","banking","paypal","stripe","razorpay","wallet","credit card","debit card","netbanking")
  private val SECRET_FIELD_HINTS = listOf("pin","upi pin","otp","one time password","password","passcode","cvv","biometric","fingerprint","face id")

  fun isSensitivePaymentAction(name: String, a: JSONObject, goal: String): Boolean {
    val g = goal.lowercase()
    val blob = (a.toString() + " " + g).lowercase()
    if (SENSITIVE_APP_HINTS.any { blob.contains(it) }) return true
    if (name == "device_control" && a.optString("action").equals("open_app", true)) {
      val t = a.optString("target").lowercase()
      if (SENSITIVE_APP_HINTS.any { t.contains(it) }) return true
    }
    if (name == "ui_action") {
      val text = listOf(a.optString("text"), a.optString("label"), a.optString("field_label"), a.optString("query"), a.optString("field_id")).joinToString(" ").lowercase()
      if (SENSITIVE_APP_HINTS.any { text.contains(it) }) return true
      if (listOf("pay","payment","checkout","send money","transfer","amount","upi").any { text.contains(it) || g.contains(it) }) return true
    }
    return false
  }

  fun isSecretEntryAction(a: JSONObject): Boolean {
    val text = listOf(a.optString("text"), a.optString("label"), a.optString("field_label"), a.optString("query"), a.optString("field_id"), a.optString("field"), a.optString("op")).joinToString(" ").lowercase()
    return SECRET_FIELD_HINTS.any { text.contains(it) }
  }

  fun isSensitiveFieldTarget(a: JSONObject): Boolean {
    val op = a.optString("op").lowercase()
    if (op !in setOf("type", "clear_text", "paste", "select_all")) return false
    return isSecretEntryAction(a)
  }

  fun isHighImpact(name: String, a: JSONObject, goal: String): Boolean {
    val n = name.lowercase()
    val g = goal.lowercase()
    if (isSensitivePaymentAction(name, a, goal)) return true
    if (n in setOf("send_whatsapp", "send_sms", "make_call", "send_email", "delete", "post", "submit")) return true
    if (n == "ui_action") {
      val op = a.optString("op").lowercase()
      val text = (a.optString("text") + " " + a.optString("label") + " " + a.optString("field_label") + " " + a.optString("query")).lowercase()
      if (op in setOf("submit", "confirm", "delete")) return true
      if (listOf("pay", "payment", "order", "place order", "book", "checkout", "submit", "send", "confirm", "purchase", "buy", "delete", "upi").any { text.contains(it) }) return true
      if (op == "type" && listOf("serial", "imei", "otp", "account", "amount", "price", "total", "invoice", "id", "utr", "ref").any { text.contains(it) }) return true
    }
    if (n == "web_assist") {
      val action = a.optString("action").lowercase()
      if (action in setOf("submit", "checkout", "pay")) return true
    }
    if (n == "connector") {
      val action = a.optString("action").lowercase()
      val connAction = a.optString("connector_action").lowercase().ifBlank { a.optString("op").lowercase() }
      if (action in setOf("execute","run") && connAction in setOf("append","update","delete","write","patch","post","put")) return true
      if (action in setOf("config_set","set_config")) return true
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

  fun localFallbackReview(goal: String, tool: String, args: JSONObject, screenSummary: String = ""): ReviewResult {
    val g = goal.lowercase()
    val text = args.toString().lowercase()
    val op = args.optString("op").lowercase()
    val safeUiOps = setOf("copy_text","paste","select_all","clear_text","dump_ui","dump_small","list_fields","find_text","wait","wait_text","scroll_down","scroll_up","back","home","recents","notifications")
    val risky = listOf("pay", "payment", "order", "submit", "delete", "send", "buy", "purchase", "transfer", "upi")
    val hasRisk = risky.any { g.contains(it) || text.contains(it) }
    val missingTarget = tool == "ui_action" && op.isBlank()
    if (missingTarget) return ReviewResult(false, "Local verifier: missing action details.", needsUser = true, reviewer = "local")
    if (tool == "ui_action" && op in safeUiOps) {
      return ReviewResult(true, "Local verifier: safe UI action.", reviewer = "local")
    }
    if (hasRisk) return ReviewResult(false, "Local verifier: high-risk action needs a quick confirmation before proceeding.", needsUser = true, reviewer = "local")
    if (screenSummary.contains("error", true) && tool == "ui_action") return ReviewResult(false, "Local verifier: screen shows an error; please confirm the next step.", needsUser = true, reviewer = "local")
    return ReviewResult(true, "Local verifier: action looks consistent (no peer brain available).", reviewer = "local")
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
    if (!powerAllowsPeerReview(c)) { noteReview("skipped_power_mode"); return ReviewResult(true, "Peer review skipped by power mode", reviewer = "local") }
    if (!ModelRouter.hasDualBrain(c)) { val local = localFallbackReview(goal, tool, args, screenSummary); noteReview("local_no_dual approved=${local.approved} needsUser=${local.needsUser}"); return local }

    val proposal = JSONObject().apply {
      put("goal", goal.take(500)); put("tool", tool); put("args", args); put("screen", screenSummary.take(1500))
    }.toString()
    val system = """You are Saara's $workerBrain brain acting as Worker/Critic. You share the same Saara persona/capability contract.
Review the proposed action before execution.
Return ONLY JSON:
{"approved":true|false,"needs_user":true|false,"message":"short reason","revised_args":{...optional...},"risk":"low|medium|high"}
Rules:
- Check user intent, obvious mismatches, missing target/value/field, risky sends/payments/submits, and screen/context mismatch.
- If ambiguous or risky and not clearly confirmed, set needs_user=true and approved=false.
- If safe and aligned, approved=true.
- Keep message concise and actionable. No infinite loops; one decision only."""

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
        if (result.approved || result.needsUser || round >= 2) { noteReview("brain=$workerBrain approved=${result.approved} needsUser=${result.needsUser} round=$round msg=${result.message.take(80)}"); return result }
        lastMsg = msg
      } catch (e: Exception) {
        lastMsg = e.message?.take(160) ?: "peer review failed"
        val msg = lastMsg.lowercase()
        if (msg.contains("quota") || msg.contains("429") || msg.contains("timeout") || msg.contains("api key") || msg.contains("401") || msg.contains("403") || msg.contains("unavailable")) {
          noteFallback(); emitCallback("peer_review_fallback", workerBrain, goal, "Peer review unavailable ($lastMsg). Using local verifier.")
          return localFallbackReview(goal, tool, args, screenSummary)
        }
        noteFallback(); emitCallback("peer_review_error", workerBrain, goal, "Peer review error ($lastMsg). Using local verifier.")
        return localFallbackReview(goal, tool, args, screenSummary)
      }
    }
    val local = localFallbackReview(goal, tool, args, screenSummary).copy(message = "Local verifier used after peer review: $lastMsg")
    noteReview("local approved=${local.approved} needsUser=${local.needsUser} msg=${local.message.take(80)}")
    return local
  }

  fun verifyAndRepair(
    c: Context,
    goal: String,
    tool: String,
    args: JSONObject,
    result: String,
    ok: Boolean,
    maxRounds: Int = 2
  ): VerifyResult {
    val highImpact = isHighImpact(tool, args, goal)
    val failure = !ok || looksLikeFailure(result)
    val roundsCap = maxRounds.coerceIn(1, 2)

    if (!failure) {
      // For high-impact successful-looking actions in dual-brain mode, do a lightweight peer verification when allowed.
      if (highImpact && powerAllowsPeerReview(c) && ModelRouter.hasDualBrain(c)) {
        val peer = peerVerifyResult(c, goal, tool, args, result, roundsCap)
        return peer
      }
      return VerifyResult(ok = true, finalResult = result, message = "Verified locally.", reviewer = "local", rounds = 0)
    }

    // Failure/mismatch: halt blind retry and ask peer brain for concrete fix plan.
    val localPlan = localRepairPlan(goal, tool, args, result)
    if (!powerAllowsPeerReview(c) || !ModelRouter.hasDualBrain(c)) {
      val msg = if (highImpact) "Verification failed. $localPlan Ask the user for confirmation before the next high-impact step." else "Verification failed. $localPlan"
      return VerifyResult(ok = false, finalResult = result + "\n[VERIFY] " + msg, message = msg, needsUser = highImpact, reviewer = "local", rounds = 1)
    }

    var lastPlan = localPlan
    val workerBrain = "B"
    for (round in 1..roundsCap) {
      try {
        val payload = JSONObject().apply {
          put("goal", goal.take(500)); put("tool", tool); put("args", args); put("result", result.take(1500)); put("ok", ok); put("round", round); put("max_rounds", roundsCap)
        }.toString()
        val system = """You are Saara's $workerBrain brain acting as Verifier/Critic.
A tool step failed or may be mismatched. Return ONLY JSON:
{"verified":false,"needs_user":true|false,"fix_plan":"concrete next step","user_message":"short message to speak/ask","risk":"low|medium|high"}
Rules: halt blind retry, identify mismatch, propose one concrete corrected next step, and require user confirmation for high-impact/irreversible actions. Max 2 rounds total."""
        val res = ModelRouter.generateContentWithFallback(c, ModelTask.COMPLEX, "FAILURE_PAYLOAD:\n$payload\nReturn JSON only.", system = system, temperature = 0.1, maxOutputTokens = 450, preferredBrain = workerBrain)
        val raw = res.text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val obj = JSONObject(raw)
        val fixPlan = obj.optString("fix_plan").ifBlank { localPlan }
        val userMsg = obj.optString("user_message").ifBlank { fixPlan }
        val needsUser = obj.optBoolean("needs_user", highImpact)
        lastPlan = fixPlan
        val finalMsg = "Fix plan (round $round/$roundsCap): $fixPlan"
        val decorated = result + "\n[VERIFY] " + finalMsg + if (needsUser) "\n[CONFIRM] " + userMsg else ""
        return VerifyResult(ok = false, finalResult = decorated, message = userMsg.take(300), needsUser = needsUser, reviewer = workerBrain, rounds = round)
      } catch (e: Exception) {
        val msg = (e.message ?: "peer verify failed").lowercase()
        if (msg.contains("quota") || msg.contains("429") || msg.contains("timeout") || msg.contains("api key") || msg.contains("401") || msg.contains("403") || msg.contains("unavailable")) {
          noteFallback(); emitCallback("verify_fallback", workerBrain, goal, "Peer verifier unavailable (${e.message?.take(120)}). Using local fallback.")
          val finalMsg = if (highImpact) "Verification unavailable; local fallback requires confirmation. $localPlan" else "Verification unavailable; local fallback. $localPlan"
          return VerifyResult(ok = false, finalResult = result + "\n[VERIFY] " + finalMsg, message = finalMsg, needsUser = highImpact, reviewer = "local", rounds = round)
        }
        // other error: try next round, else local fallback
        lastPlan = localPlan
      }
    }
    val finalMsg = "Verification failed after $roundsCap rounds. $lastPlan"
    noteVerify("failed rounds=$roundsCap needsUser=$highImpact")
    return VerifyResult(ok = false, finalResult = result + "\n[VERIFY] " + finalMsg, message = finalMsg, needsUser = highImpact, reviewer = "local", rounds = roundsCap)
  }

  private fun peerVerifyResult(c: Context, goal: String, tool: String, args: JSONObject, result: String, roundsCap: Int): VerifyResult {
    val workerBrain = "B"
    try {
      val payload = JSONObject().apply {
        put("goal", goal.take(500)); put("tool", tool); put("args", args); put("result", result.take(1500)); put("ok", true)
      }.toString()
      val system = """You are Saara's $workerBrain brain acting as Verifier/Critic.
Verify whether the successful-looking result actually matches the user goal and action args.
Return ONLY JSON: {"verified":true|false,"needs_user":true|false,"fix_plan":"...","user_message":"..."}"""
      val res = ModelRouter.generateContentWithFallback(c, ModelTask.COMPLEX, "VERIFY_PAYLOAD:\n$payload\nReturn JSON only.", system = system, temperature = 0.1, maxOutputTokens = 350, preferredBrain = workerBrain)
      val raw = res.text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
      val obj = JSONObject(raw)
      val verified = obj.optBoolean("verified", true)
      if (verified) { noteVerify("peer_verified brain=$workerBrain"); return VerifyResult(ok = true, finalResult = result + "\n[VERIFY] Peer verified.", message = "Peer verified.", reviewer = workerBrain, rounds = 1) }
      val fixPlan = obj.optString("fix_plan").ifBlank { "Recheck the screen/state and confirm the intended target/value before retrying." }
      val userMsg = obj.optString("user_message").ifBlank { fixPlan }
      val needsUser = obj.optBoolean("needs_user", true)
      noteVerify("peer_mismatch brain=$workerBrain needsUser=$needsUser"); return VerifyResult(ok = false, finalResult = result + "\n[VERIFY] Peer mismatch: " + fixPlan, message = userMsg.take(300), needsUser = needsUser, reviewer = workerBrain, rounds = 1)
    } catch (e: Exception) {
      val msg = (e.message ?: "").lowercase()
      noteFallback(); emitCallback("verify_fallback", workerBrain, goal, "Peer post-verify unavailable (${e.message?.take(120)}).")
      // Do not silently approve high-impact on verifier error: require confirmation.
      if (msg.contains("quota") || msg.contains("429") || msg.contains("timeout") || msg.contains("api key") || msg.contains("401") || msg.contains("403") || msg.contains("unavailable")) {
        return VerifyResult(ok = false, finalResult = result + "\n[VERIFY] Peer verifier unavailable; confirm this high-impact result before continuing.", message = "Peer verifier unavailable; please confirm the result before continuing.", needsUser = true, reviewer = "local", rounds = 1)
      }
      return VerifyResult(ok = false, finalResult = result + "\n[VERIFY] Peer verifier error; confirm this high-impact result before continuing.", message = "Please confirm the result before continuing.", needsUser = true, reviewer = "local", rounds = 1)
    }
  }

  fun capRounds(maxRounds: Int): Int = maxRounds.coerceIn(1, 2)

  fun looksLikeFailure(result: String): Boolean {
    val low = result.lowercase()
    return low.startsWith("error") || low.startsWith("unknown") || low.startsWith("timeout") ||
      low.contains("action_blocked") || low.contains("voice_feedback_required") || low.contains("not found") ||
      low.contains("could not") || low.contains("failed") || low.contains("permission missing")
  }

  fun localRepairPlan(goal: String, tool: String, args: JSONObject, result: String): String {
    val op = args.optString("op")
    val target = listOf(args.optString("text"), args.optString("label"), args.optString("field_label"), args.optString("query"), args.optString("target")).firstOrNull { it.isNotBlank() }.orEmpty()
    return when {
      tool == "ui_action" && op == "type" -> "Halt retry. Verify focused field/value for '${target.take(60)}', re-read screen/list_fields, then type only the intended value and verify."
      tool == "ui_action" && (op.startsWith("tap") || op == "click") -> "Halt retry. Re-read current screen, confirm the target '${target.take(60)}' is visible/correct, then use alternate locator (id/text/bounds) once and verify."
      tool == "ui_action" -> "Halt retry. Re-read screen/state, compare against goal, then apply one corrected UI step and verify."
      tool.contains("send") || tool.contains("reply") -> "Halt retry. Confirm recipient/content against user intent, then resend only after confirmation."
      else -> "Halt retry. Compare result against goal, collect current state, apply one corrected step, then re-verify."
    }
  }

  // --- Guide chunking (prevents thinking loops) ---
  private val guideProgress = java.util.concurrent.ConcurrentHashMap<Long, Int>() // guideId -> next step index (0-based)

  fun resetGuideProgress(guideId: Long) { guideProgress.remove(guideId) }

  fun planGuideNext(c: Context, guide: com.saara.assistant.GuideRow, userGoal: String, completedStep: Int? = null): String {
    val steps = Db.get(c).parseGuideSteps(guide.stepsJson)
    if (steps.isEmpty()) {
      return "Guide #${guide.id} has no structured steps. Summary: ${guide.summary.take(400)}. Ask user for clarification or transcript/screenshots."
    }
    val total = steps.size
    if (completedStep != null) {
      val done = completedStep.coerceIn(0, total)
      guideProgress[guide.id] = maxOf(guideProgress[guide.id] ?: 0, done)
    }
    val idx = (guideProgress[guide.id] ?: 0).coerceIn(0, total)
    if (idx >= total) {
      return "Guide #${guide.id} '${guide.title}': all ${total} steps completed. Report completion to user."
    }
    val chunk = if (total > 8) 1 else 2
    val end = minOf(total, idx + chunk)
    val sb = StringBuilder()
    sb.append("Guide #").append(guide.id).append(" '").append(guide.title.take(80)).append("' checkpoint ")
      .append(idx + 1).append("-").append(end).append(" of ").append(total).append(".\n")
    sb.append("Goal: ").append(userGoal.take(180)).append('\n')
    for (i in idx until end) sb.append((i + 1)).append(". ").append(steps[i].take(280)).append('\n')
    sb.append("Execute only these step(s), verify screen/state after each, then call guide_plan_next with completed_step=").append(end).append(".")
    if (end < total) sb.append(" Do not load or reason about the full remaining guide now.") else sb.append(" This is the final checkpoint.")
    guideProgress[guide.id] = idx
    return sb.toString().take(1800)
  }

  fun markGuideStepDone(guideId: Long, completedStep: Int, total: Int) {
    guideProgress[guideId] = completedStep.coerceIn(0, total)
  }
}
