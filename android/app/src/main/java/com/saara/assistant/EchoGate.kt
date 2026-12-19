package com.saara.assistant

/** Pure self-echo gating decision for capture loop (testable). */
object EchoGate {
  enum class Decision { SEND, DROP_ECHO, DROP_NOT_OWNER, DROP_NO_PROFILE, DROP_MEDIA }

  fun shouldSendDuringEchoWindow(
    bargeInEnabled: Boolean,
    onlyUser: Boolean,
    hasProfile: Boolean,
    mediaPlaying: Boolean,
    hasRecentOwnerMatch: Boolean,
    ownerMatchPercent: Float,
    threshold: Float
  ): Decision {
    if (!bargeInEnabled) return Decision.DROP_ECHO
    if (!onlyUser) return Decision.DROP_ECHO // no owner profile/mode: never stream self-echo window
    if (!hasProfile) return Decision.DROP_NO_PROFILE
    if (mediaPlaying) return Decision.DROP_MEDIA
    if (!hasRecentOwnerMatch || ownerMatchPercent < threshold) return Decision.DROP_NOT_OWNER
    return Decision.SEND
  }
}
