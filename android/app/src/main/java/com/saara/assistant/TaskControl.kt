package com.saara.assistant

import org.json.JSONObject
import java.util.Locale

/** Smart confirmation, interruption and destructive-action guard: simple actions run; only risky ones ask. */
object TaskControl {
  private val STOP = Regex(
    "^(stop|stop it|stop now|stop it now|please stop|please stop it|stop stop|stop karo|stop kar do|wait|wait a moment|wait please|wait a second|wait a minute|hold on|hold on a second|hold|ruko|ruk jao|ruk|zara ruko|abhi ruko|thoda ruko|ek minute|ek second|bas|bas karo|bas bas|tham jao|thum jao|chhodo|chhod do|abhi nahi|never mind|nevermind|cancel that|cancel it|" +
      "थामो|थाम|रुको|ज़रा रुको|अभी रुको|रुक जाओ|बस|बस करो|ठहरो|ठहर जाओ|एक मिनट|छोड़ो|छोड़ दो|बंद करो|বন্ধ করো|বন্ধ|থামো|থাম|রুকো|এক মিনিট|রাখো)\\s*[.!।]*$",
    RegexOption.IGNORE_CASE
  )
  private val NEGATIVE = Regex(
    "^(no|nope|nah|nahi|na|mat|don't|do not|not now|never mind|nevermind|decline|reject|" +
      "नहीं|मत|रद्द|না|নাহ|না)\\s*[.!।]*$",
    RegexOption.IGNORE_CASE
  )
  private val AFFIRMATIVE_LATIN = Regex(
    "\\b(yes|yeah|yep|yup|ok|okay|sure|go ahead|do it|proceed|confirm|confirmed|continue|allow|approve|approved|haan|han|ha|theek|thik|karo|kar do|kariye|kijiye|chalo|chalega|chalta hai|bilkul|zaroor|ji)\\b",
    RegexOption.IGNORE_CASE
  )
  private val AFFIRMATIVE_INDIC = listOf(
    "হ্যাঁ", "হ্যা", "হা", "ঠিক আছে", "ঠিক", "করো", "করো", "করে দিন", "করুন", "চালাও", "চালিয়ে যান", "এগিয়ে যান", "এগিয়ে যাও", "বসান", "আপডেট করুন", "সেভ করুন", "জমা দিন", "আগে", "বিলকুল", "একদম",
    "हाँ", "हां", "ठीक है", "ठीक", "करो", "कर दो", "करिए", "कीजिए", "आगे बढ़ो", "आगे बढ़ें", "चलो", "चलिए", "बिल्कुल", "ज़रूर", "जरूर"
  )
  private val DESTRUCTIVE = Regex(
    "\\b(delete|erase|remove|uninstall|cancel|clear data|clear storage|factory reset|format|reset|pay|payment|purchase|buy|order|checkout|book|booking|confirm|submit|log out|logout|sign out|block|report|" +
      "हटाओ|हटा|मिटाओ|मिटा|रद्द|भुगतान|ऑर्डर|बुक|खरीद|কাট|মুছ|বাতিল|পেমেন্ট|অর্ডার|বুক|কিন)\\b",
    RegexOption.IGNORE_CASE
  )
  private val GATED_DEVICE = setOf("end_call", "reject_call")
  private val RISKY_DEVICE = setOf("call", "sms")
  private val RISKY_UI = Regex("\\b(delete|erase|remove|pay|payment|send|submit|order|buy|purchase|confirm|checkout|book|transfer|logout|log out|sign out|block|report)\\b", RegexOption.IGNORE_CASE)

  @Volatile private var askedSeq = -1
  @Volatile private var approvedSeq = -1
  @Volatile private var requested = ""
  @Volatile private var pendingActionKey = ""
  @Volatile private var approvedAction = ""
  @Volatile private var approvedActionAt = 0L
  private val APPROVED_ACTION_TTL_MS = 10L * 60 * 1000L

  private fun normalize(s: String) = s.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

  fun isStop(text: String): Boolean = STOP.matches(normalize(text))
  fun isNegative(text: String): Boolean = NEGATIVE.matches(normalize(text))

  fun isAffirmative(text: String): Boolean {
    val n = normalize(text)
    if (n.isBlank()) return false
    if (isNegative(text)) return false
    val negStart = Regex("^(no|nope|nah|not now|don't|dont|never|nahi|na|mat|না|নাহ|नहीं|मत)\\b", RegexOption.IGNORE_CASE)
    if (negStart.containsMatchIn(n)) return false
    if (AFFIRMATIVE_LATIN.containsMatchIn(n)) return true
    return AFFIRMATIVE_INDIC.any { n.contains(it) }
  }

  fun actionKey(name: String, a: JSONObject): String = when (name) {
    "device_control" -> "device:${a.optString("action").lowercase(Locale.ROOT)}:${a.optString("target").lowercase(Locale.ROOT).take(60)}"
    "ui_action" -> {
      val op = a.optString("op").lowercase(Locale.ROOT)
      val target = a.optString("text").ifBlank { a.optString("id") }.ifBlank { a.optString("field_id") }.ifBlank { a.optString("field_label") }.lowercase(Locale.ROOT).take(80)
      "ui:$op:$target"
    }
    "send_direct_message", "reply_notification" -> "msg:${a.optString("channel")}:${a.optString("target").ifBlank { a.optString("sender") }.lowercase(Locale.ROOT).take(60)}"
    "cancel_task" -> "cancel_task:${a.optLong("id")}"
    "saara_app_control" -> "app:${a.optString("action").lowercase(Locale.ROOT)}:${a.optLong("id")}"
    else -> "$name:${a.toString().take(120)}"
  }

  private fun isActionApproved(key: String): Boolean =
    key.isNotBlank() && approvedAction == key && System.currentTimeMillis() - approvedActionAt <= APPROVED_ACTION_TTL_MS

  fun isApprovedAction(key: String): Boolean = isActionApproved(key)

  private fun rememberApprovedAction() {
    if (requested.isNotBlank() && approvedAction.isBlank()) {
      // requested key is stored in approvedAction by request(); keep it
    }
  }

  /** Only high-impact/irreversible actions need confirmation. Clear, short actions run immediately. */
  fun confirmationFor(name: String, a: JSONObject): String? {
    val key = actionKey(name, a)
    if (isActionApproved(key) || a.optBoolean("confirmed", false)) return null
    return when (name) {
      "device_control" -> {
        val act = a.optString("action")
        val c = try { SaaraAccessibility.instance?.applicationContext } catch (_: Exception) { null }
        val confirmCall = c?.let { Prefs.on(it, "confirm_calls", true) } ?: true
        val confirmSms = c?.let { Prefs.on(it, "confirm_sms", true) } ?: true
        when {
          act in GATED_DEVICE -> "end or reject the call"
          act == "call" && confirmCall -> "call ${a.optString("target").take(40)} (high-risk action)"
          act == "sms" && confirmSms -> "sms ${a.optString("target").take(40)} (high-risk action)"
          else -> null
        }
      }
      "ui_action" -> {
        val op = a.optString("op")
        val detail = when {
          a.optString("text").isNotBlank() -> "tap \"${a.optString("text").take(80)}\""
          a.optString("id").isNotBlank() -> "tap id ${a.optString("id").take(80)}"
          a.has("x") || a.has("y") -> "tap at (${a.optDouble("x").toInt()}, ${a.optDouble("y").toInt()})"
          else -> "perform screen action '$op'"
        }
        val intent = listOf(Bus.lastUser, a.optString("text"), a.optString("id"), a.optString("target"), a.optString("direction"), a.optString("key")).joinToString(" ")
        if (DESTRUCTIVE.containsMatchIn(intent) || RISKY_UI.containsMatchIn(intent)) detail else null
      }
      "cancel_task" -> "cancel scheduled task #${a.optLong("id")}"
      "reply_notification", "send_direct_message" -> {
        val c = try { SaaraAccessibility.instance?.applicationContext } catch (_: Exception) { null }
        if (c != null && !Prefs.on(c, "confirm_messages", true)) null
        else {
          val target = a.optString("sender").ifBlank { a.optString("target") }
          "send message to ${target.ifBlank { "recipient" }} (high-risk action)"
        }
      }
      "saara_app_control" -> {
        val action = a.optString("action").trim().lowercase(Locale.ROOT)
        val destructive = setOf("clear_chat_history", "clear_recent_session_state", "clear_voice_sample", "delete_automation_rule", "delete_reply_rule", "delete_pre_action_rule")
        if (action in destructive) {
          when (action) {
            "clear_chat_history" -> "clear all saved chat history"
            "clear_recent_session_state" -> "clear recent session state"
            "clear_voice_sample" -> "clear enrolled voice sample"
            "delete_automation_rule" -> "delete automation rule #${a.optLong("id")}"
            "delete_reply_rule" -> "delete replying rule #${a.optLong("id")}"
            "delete_pre_action_rule" -> "delete pre-action rule #${a.optLong("id")}"
            else -> "perform destructive app action '$action'"
          }
        } else null
      }
      else -> null
    }
  }

  fun isApproved(): Boolean {
    if (approvedSeq == Bus.userSeq) {
      if (pendingActionKey.isNotBlank()) { approvedAction = pendingActionKey; approvedActionAt = System.currentTimeMillis() }
      return true
    }
    if (isStop(Bus.lastUser) || isNegative(Bus.lastUser)) {
      clear()
      return false
    }
    // The model may ask for confirmation in speech without calling a tool first.
    // A clear yes/haan/karo/হ্যাঁ/এগিয়ে যান in the current user turn is enough to approve.
    if (isAffirmative(Bus.lastUser)) {
      approvedSeq = Bus.userSeq
      if (pendingActionKey.isNotBlank()) approvedAction = pendingActionKey
      approvedActionAt = System.currentTimeMillis()
      askedSeq = -1
      return true
    }
    if (askedSeq >= 0 && Bus.userSeq > askedSeq) clear()
    return false
  }

  fun request(summary: String, actionKey: String = ""): String {
    askedSeq = Bus.userSeq
    approvedSeq = -1
    requested = summary
    pendingActionKey = actionKey
    Bus.add("system", "Confirmation required: $summary", true)
    return "CONFIRMATION REQUIRED: \"$summary\" has NOT been done. Ask the user clearly via voice/overlay to confirm. Do not call any action tool until the user confirms. After confirmation, retry with confirmed=true."
  }

  fun clear() {
    askedSeq = -1
    approvedSeq = -1
    requested = ""
    pendingActionKey = ""
    approvedAction = ""
    approvedActionAt = 0L
  }

  fun pendingSummary(): String = requested
}
