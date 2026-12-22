package com.saara.assistant

enum class WebTaskState { IDLE, RUNNING, PAUSED, WAITING_USER_HANDOFF, COMPLETED, FAILED }

data class WebTaskStep(
  val id: String,
  val title: String,
  var status: String = "pending", // pending/running/done/blocked
  var note: String = ""
)

data class WebTaskSnapshot(
  val id: String = "",
  val goal: String = "",
  val url: String = "",
  val domain: String = "",
  val state: WebTaskState = WebTaskState.IDLE,
  val stepIndex: Int = 0,
  val steps: List<WebTaskStep> = emptyList(),
  val extracted: LinkedHashMap<String, String> = linkedMapOf(),
  val trace: List<String> = emptyList(),
  val blocker: String = ""
)

object WebTaskGuard {
  fun detectHandoff(pageText: String): String {
    val t = pageText.lowercase()
    return when {
      listOf("captcha", "recaptcha", "i'm not a robot", "i am not a robot", "hcaptcha").any { t.contains(it) } -> "CAPTCHA detected. Manual solve required."
      listOf("otp", "one time password", "2fa", "two-factor", "verification code").any { t.contains(it) } -> "OTP/2FA required. Manual entry required."
      t.contains("upi pin") || t.contains("enter pin") || t.contains("passcode") -> "Sensitive PIN/passcode screen detected. Manual control required."
      t.contains("password") -> "Password/credential screen detected. Manual control required."
      listOf("sign in", "login", "log in").any { t.contains(it) } && (t.contains("password") || t.contains("username") || t.contains("email") || t.contains("mobile")) -> "Login required. Manual control needed."
      t.contains("payment") && (t.contains("card") || t.contains("upi") || t.contains("net banking") || t.contains("pay now")) -> "Payment flow detected. Explicit confirmation/manual control required."
      else -> ""
    }
  }

  fun isSensitiveInputSig(sig: String): Boolean {
    val s = sig.lowercase()
    val needles = listOf("password", "passcode", "pin", "otp", "cvv", "card number", "card_number", "cc-number", "debit", "credit card", "upi", "secret", "2fa")
    return needles.any { s.contains(it) }
  }
}

object WebTaskStore {
  @Volatile private var snap: WebTaskSnapshot = WebTaskSnapshot()

  @Synchronized fun get(): WebTaskSnapshot = snap.copy(steps = snap.steps.map { it.copy() }, extracted = LinkedHashMap(snap.extracted), trace = snap.trace.toList())

  private fun domainOf(url: String): String {
    val u = url.trim()
    if (u.isBlank()) return ""
    return try {
      val host = android.net.Uri.parse(u).host
      if (!host.isNullOrBlank()) host else Regex("""^https?://([^/]+)""").find(u)?.groupValues?.getOrNull(1).orEmpty()
    } catch (_: Throwable) {
      Regex("""^https?://([^/]+)""").find(u)?.groupValues?.getOrNull(1).orEmpty()
    }
  }

  @Synchronized fun start(goal: String, url: String, steps: List<String>): WebTaskSnapshot {
    val domain = domainOf(url)
    snap = WebTaskSnapshot(
      id = "web_" + System.currentTimeMillis(),
      goal = goal.take(500),
      url = url,
      domain = domain,
      state = WebTaskState.RUNNING,
      stepIndex = 0,
      steps = steps.mapIndexed { i, s -> WebTaskStep("s${i+1}", s) }.ifEmpty { listOf(WebTaskStep("s1","Open page"), WebTaskStep("s2","Read/extract"), WebTaskStep("s3","Report result")) },
      trace = listOf("Task started")
    )
    return get()
  }

  @Synchronized fun update(
    state: WebTaskState? = null,
    url: String? = null,
    stepIndex: Int? = null,
    blocker: String? = null,
    trace: String? = null,
    stepStatus: Pair<Int, String>? = null,
    extracted: Pair<String, String>? = null
  ): WebTaskSnapshot {
    val cur = snap
    val steps = cur.steps.map { it.copy() }.toMutableList()
    if (stepStatus != null && stepStatus.first in steps.indices) steps[stepStatus.first].status = stepStatus.second
    val ex = LinkedHashMap(cur.extracted)
    if (extracted != null && extracted.first.isNotBlank()) ex[extracted.first] = extracted.second
    val tr = cur.trace.toMutableList()
    if (!trace.isNullOrBlank()) { tr.add(trace.take(240)); while (tr.size > 40) tr.removeAt(0) }
    val newUrl = url ?: cur.url
    snap = cur.copy(
      state = state ?: cur.state,
      url = newUrl,
      domain = if (url != null) domainOf(newUrl) else cur.domain,
      stepIndex = stepIndex ?: cur.stepIndex,
      blocker = blocker ?: (if (state == WebTaskState.RUNNING) "" else cur.blocker),
      steps = steps,
      extracted = ex,
      trace = tr
    )
    return get()
  }

  @Synchronized fun pause(reason: String = "Paused by user"): WebTaskSnapshot {
    val cur = snap
    val idx = cur.stepIndex.coerceIn(0, (cur.steps.size - 1).coerceAtLeast(0))
    return update(state = WebTaskState.PAUSED, blocker = reason, stepStatus = idx to "blocked", trace = "Paused: $reason")
  }
  @Synchronized fun resume(): WebTaskSnapshot {
    val cur = snap
    val next = cur.stepIndex.coerceIn(0, (cur.steps.size - 1).coerceAtLeast(0))
    val curStatus = cur.steps.getOrNull(next)?.status
    val fix = if (curStatus == "blocked" || curStatus == "running") next to "pending" else null
    val out = update(state = WebTaskState.RUNNING, blocker = "", stepIndex = next, stepStatus = fix, trace = "Resumed from step ${next + 1}")
    return out
  }
  @Synchronized fun handoff(reason: String): WebTaskSnapshot {
    val cur = snap
    val idx = cur.stepIndex.coerceIn(0, (cur.steps.size - 1).coerceAtLeast(0))
    return update(state = WebTaskState.WAITING_USER_HANDOFF, blocker = reason, stepStatus = idx to "blocked", trace = "Handoff: $reason")
  }
  @Synchronized fun complete(note: String = "Completed"): WebTaskSnapshot = update(state = WebTaskState.COMPLETED, blocker = "", trace = note)
  @Synchronized fun fail(reason: String): WebTaskSnapshot {
    val cur = snap
    val idx = cur.stepIndex.coerceIn(0, (cur.steps.size - 1).coerceAtLeast(0))
    return update(state = WebTaskState.FAILED, blocker = reason, stepStatus = idx to "blocked", trace = "Failed: $reason")
  }
  @Synchronized fun clear() { snap = WebTaskSnapshot() }
}
