package com.saara.assistant

import android.content.Context

/**
 * On-demand tiered screen access.
 * Tier 0: headless (no capture/UI permission) - connectors, headless research, active chat/task context.
 * Tier 1: Accessibility tree - UI interaction/read when MediaProjection not needed.
 * Tier 2: MediaProjection on-demand - explicit visual/OCR/QR request or Tier 1 insufficient (canvas/game/WebView).
 *
 * Rules: never keep MediaProjection active at rest; never auto-loop permission prompts on denial;
 * pause for FLAG_SECURE/manual control and never automate secrets.
 */
object ScreenAccessRouter {
  enum class Tier { TIER0_HEADLESS, TIER1_ACCESSIBILITY, TIER2_MEDIAPROJECTION_ONDEMAND }
  enum class VisualNeed { NONE, EXPLICIT_VISUAL, OCR_QR, CANVAS_OR_UNACTIONABLE }
  data class Decision(
    val tier: Tier,
    val reason: String,
    val canProceed: Boolean,
    val requiresUserHandoff: Boolean = false,
    val handoffMessage: String? = null
  )

  fun decideForRead(
    explicitVisual: Boolean,
    ocrOrQr: Boolean,
    tier1HasContent: Boolean,
    tier1Actionable: Boolean,
    mediaprojectionActive: Boolean,
    mediaprojectionPermAvailable: Boolean,
    sensitiveBlocked: Boolean,
    userDeniedRecently: Boolean = false
  ): Decision {
    if (sensitiveBlocked) {
      return Decision(Tier.TIER1_ACCESSIBILITY, "flag_secure_or_sensitive", false, true,
        "Screen is protected (FLAG_SECURE/payment/sensitive). I paused for manual control and will not capture or automate secrets.")
    }
    if (!explicitVisual && !ocrOrQr) {
      return if (tier1HasContent) Decision(Tier.TIER1_ACCESSIBILITY, "accessibility_tree_sufficient", true)
      else Decision(Tier.TIER0_HEADLESS, "headless_context_only", true)
    }
    // Explicit visual/OCR/QR: prefer active projection frame if already active (no new prompt), else Tier 1 if it can answer, else Tier 2.
    if (ocrOrQr) {
      if (mediaprojectionActive) return Decision(Tier.TIER2_MEDIAPROJECTION_ONDEMAND, "explicit_ocr_qr_active_projection_frame", true)
      if (userDeniedRecently) return Decision(Tier.TIER2_MEDIAPROJECTION_ONDEMAND, "user_denied_projection", false, true,
        "Screen capture permission was denied. I won't loop prompts. Reply with 'allow screen share' after you grant it, or continue manually.")
      if (mediaprojectionPermAvailable) return Decision(Tier.TIER2_MEDIAPROJECTION_ONDEMAND, "explicit_ocr_qr_one_shot_capture", true)
      return Decision(Tier.TIER2_MEDIAPROJECTION_ONDEMAND, "explicit_ocr_qr_needs_permission", false, true,
        "I need one-time screen capture permission for QR/OCR. Tap Allow on the Android prompt, or say 'cancel' to continue manually.")
    }
    // explicit visual but not OCR/QR
    if (tier1HasContent && tier1Actionable) return Decision(Tier.TIER1_ACCESSIBILITY, "accessibility_tree_actionable", true)
    if (mediaprojectionActive) return Decision(Tier.TIER2_MEDIAPROJECTION_ONDEMAND, "explicit_visual_active_projection_frame", true)
    if (userDeniedRecently) return Decision(Tier.TIER2_MEDIAPROJECTION_ONDEMAND, "user_denied_projection", false, true,
      "Screen capture permission was denied. I won't loop prompts. Use Accessibility/text path or grant screen share and ask again.")
    if (mediaprojectionPermAvailable) return Decision(Tier.TIER2_MEDIAPROJECTION_ONDEMAND, "explicit_visual_one_shot_capture", true)
    return Decision(Tier.TIER2_MEDIAPROJECTION_ONDEMAND, "explicit_visual_needs_permission", false, true,
      "This screen looks non-text/canvas or needs visual confirmation. I need one-time screen capture permission. Tap Allow, or continue manually.")
  }

  fun shouldReleaseProjection(reason: String): Boolean = when (reason) {
    "task_completed", "task_paused", "bubble_teardown", "call_teardown",
    "idle_timeout", "flag_secure", "user_stop", "service_destroy", "os_stop" -> true
    else -> false
  }

  fun tierLabel(tier: Tier): String = when (tier) {
    Tier.TIER0_HEADLESS -> "headless"
    Tier.TIER1_ACCESSIBILITY -> "accessibility_tree"
    Tier.TIER2_MEDIAPROJECTION_ONDEMAND -> "mediaprojection_ondemand"
  }

  fun logDecision(ctx: Context?, tool: String, d: Decision, releaseReason: String? = null) {
    val msg = "screen_access tier=${tierLabel(d.tier)} tool=$tool ok=${d.canProceed} reason=${d.reason}" +
      (releaseReason?.let { " release=$it" } ?: "")
    try { Bus.diag("screen_access", msg) } catch (_: Exception) {}
    val c = ctx ?: return
    try { Audit.append(c, Audit.Action("screen_access", mapOf(
      "tool" to tool, "tier" to tierLabel(d.tier), "ok" to d.canProceed.toString(),
      "reason" to d.reason, "release_reason" to (releaseReason ?: ""), "handoff" to d.requiresUserHandoff.toString()
    ), d.canProceed, d.reason)) } catch (_: Exception) {}
  }
}
