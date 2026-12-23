package com.saara.assistant

object ChatMessageUtils {
  fun extractUrls(text: String): List<String> =
    Regex("https?://[^\\s)\\]]+").findAll(text).map { it.value.trimEnd('.', ',', ')', ']', '>') }.distinct().toList()

  fun quotePreview(m: Msg): String {
    val who = if (m.role == "you") "You" else "Saara"
    val body = m.text.replace(Regex("\\[\\[att:[^\\]]+\\]\\]"), "").replace("\n", " ").trim()
    return (who + ": " + body).take(140)
  }

  fun stripMarkdownLite(raw: String): String {
    var s = raw.replace("\r\n", "\n")
    s = s.replace(Regex("(?m)^#{1,6}\\s+"), "")
    s = s.replace(Regex("(?m)^[-*]\\s+"), "• ")
    s = s.replace(Regex("`([^`]+)`"), "$1")
    s = s.replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
    s = s.replace(Regex("(?<!\\*)\\*(?!\\*)(.+?)(?<!\\*)\\*(?!\\*)"), "$1")
    return s.trim()
  }

  fun actionForSelection(action: String, hasUrl: Boolean): String {
    return when (action) {
      "Web Search", "Background Research" -> if (hasUrl) "url" else "text"
      else -> action.lowercase()
    }
  }
}
