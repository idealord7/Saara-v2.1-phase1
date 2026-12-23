package com.saara.assistant

object SettingsUiModel {
  val modes: List<String> = listOf("Settings", "Features")

  data class Section(val title: String, val subtitle: String, val icon: String, val cats: List<String>)

  fun sections(): List<Section> = listOf(
    Section("AI, Brain & API", "Keys, models, per-brain auto-switch, fallback, retry, AI defaults", "🧠", listOf("AI & Models")),
    Section("Connections & Integrations", "Google Sheets, AppSheet webhook, GitHub/Meta/API connectors", "🔌", listOf("Connections")),
    Section("Voice, Wake & Calls", "Wake word, voice, listening, call behavior", "🎙️", listOf("Voice & Wake")),
    Section("Screen, Overlay & QR", "Overlay labels, marker toggle, one-shot QR/barcode, screen automation", "🖥️", listOf("Screen & Automation")),
    Section("Permissions & Restricted Access", "Permissions, accessibility, overlay, restricted settings", "🔐", listOf("Permissions & Access")),
    Section("Rules, Safety & Automation", "Auto-reply rules, app rules, safety gates, automation", "🛡️", listOf("App UI Rules", "Auto-Reply & Rules")),
    Section("Memory, Tasks & Appearance", "Memory, tasks, persona, power, theme/appearance", "📦", listOf("Memory & Data", "Task Graph & Audit", "Persona & Companion", "Power & Battery", "Appearance"))
  )

  fun sectionForCategory(cat: String): String? = sections().firstOrNull { cat in it.cats }?.title
}
