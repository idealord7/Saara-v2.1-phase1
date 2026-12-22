package com.saara.assistant

class TurnBubbleState {
  var activeTurnId: String = ""
    private set
  var activeMsgId: Long = -1L
    private set

  fun begin(turnId: String) {
    activeTurnId = turnId
    activeMsgId = -1L
  }

  fun canAppend(turnId: String): Boolean = turnId.isNotBlank() && turnId == activeTurnId && activeMsgId > 0L

  fun onCreated(turnId: String, msgId: Long) {
    if (turnId == activeTurnId) activeMsgId = msgId
  }

  fun finalize(turnId: String) {
    if (turnId.isBlank() || turnId == activeTurnId) {
      activeTurnId = ""
      activeMsgId = -1L
    }
  }
}
