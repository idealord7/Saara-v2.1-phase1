package com.saara.assistant

object AsrGuard {
  fun isStrayTranscript(text: String): Boolean {
    val t = text.trim()
    if (t.isBlank()) return true
    val hasBangla = Regex("[\\u0980-\\u09FF]").containsMatchIn(t)
    val hasLatin = Regex("[A-Za-z]").containsMatchIn(t)
    val hasDevanagari = Regex("[\\u0900-\\u097F]").containsMatchIn(t)
    val hasCjk = Regex("[\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uF900-\\uFAFF]").containsMatchIn(t)
    if (hasCjk && !hasBangla && !hasLatin && !hasDevanagari && t.length <= 4) return true
    if (!hasBangla && !hasLatin && !hasDevanagari && t.length <= 2 && !t.any { it.isDigit() }) return true
    return false
  }
}
