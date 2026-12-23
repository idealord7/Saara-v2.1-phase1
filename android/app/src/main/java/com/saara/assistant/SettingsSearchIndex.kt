package com.saara.assistant

data class SearchEntry(
  val title: String,
  val description: String,
  val keywords: List<String>,
  val groupName: String,
  val route: String,
  val mode: String // Settings or Features
)

object SettingsSearchIndex {
  fun entries(): List<SearchEntry> = listOf(
    SearchEntry("AI Brain & API", "Keys, models, per-brain auto-switch, fallback, retry", listOf("ai","brain","api","key","model","fallback","retry","gemini"), "AI, Brain & API", "AI & Models", "Settings"),
    SearchEntry("Connections & Integrations", "Google Sheets, GitHub, Meta & APIs connectors", listOf("connection","connector","sheets","google sheets","github","meta","api","webhook","appsheet"), "Connections & Integrations", "Connections", "Settings"),
    SearchEntry("Voice, Wake & Calls", "Wake word, voice, calls, listening", listOf("voice","wake","call","mic","tts","stt"), "Voice, Wake & Calls", "Voice & Wake", "Settings"),
    SearchEntry("Screen, Overlay & QR", "Overlay labels, marker overlay, QR/barcode scan", listOf("screen","overlay","qr","barcode","marker","markers_show"), "Screen, Overlay & QR", "Screen & Automation", "Settings"),
    SearchEntry("Permissions & Restricted Access", "Permissions, accessibility, overlay, restricted settings", listOf("permission","restricted","accessibility","overlay","battery"), "Permissions & Restricted Access", "Permissions & Access", "Settings"),
    SearchEntry("Rules, Safety & Automation", "Rules, safety gates, automation, auto-reply", listOf("rules","safety","automation","auto reply","payment","pin","otp"), "Rules, Safety & Automation", "Auto-Reply & Rules", "Settings"),
    SearchEntry("Memory, Tasks & Appearance", "Memory, tasks, theme, about", listOf("memory","task","appearance","theme","about"), "Memory, Tasks & Appearance", "Memory & Data", "Settings"),
    SearchEntry("Background Search", "Headless web search & URL research", listOf("background","search","research","headless","url","web"), "Web & Research", "Background Search", "Settings"),
    SearchEntry("Connection manager", "Google Sheets, GitHub, Meta/custom APIs", listOf("connection","connector","sheets","github","meta","api"), "Connections & Integrations", "Connections", "Settings"),
    SearchEntry("Features catalog", "All Saara features grouped by category", listOf("features","catalog","capabilities"), "Features", "Features", "Features"),
    SearchEntry("Background Search", "Headless web search & URL research in background", listOf("background","search","research","headless"), "Web, Research & Learning", "background_search", "Features"),
    SearchEntry("Connection manager", "Connectors: Google Sheets, GitHub, Meta/custom APIs", listOf("connection","connector","sheets","github","meta","api"), "Connections & Integrations", "connections", "Features")
  )

  fun suggest(query: String, limit: Int = 8): List<SearchEntry> {
    val q = query.trim().lowercase()
    if (q.isBlank()) return emptyList()
    return entries().mapNotNull { e ->
      val hayTitle = e.title.lowercase()
      val hayDesc = e.description.lowercase()
      val hayGroup = e.groupName.lowercase()
      val hayKeys = e.keywords.joinToString(" ").lowercase()
      val score = when {
        hayTitle == q -> 100
        hayTitle.startsWith(q) -> 90
        hayTitle.contains(q) -> 80
        e.keywords.any { it.lowercase() == q } -> 75
        e.keywords.any { it.lowercase().startsWith(q) } -> 70
        hayKeys.contains(q) -> 60
        hayDesc.contains(q) || hayGroup.contains(q) -> 50
        else -> 0
      }
      if (score > 0) score to e else null
    }.sortedByDescending { it.first }.map { it.second }.distinctBy { it.mode + "|" + it.route + "|" + it.title }.take(limit)
  }
}
