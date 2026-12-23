package com.saara.assistant

data class FeatureEntry(val group: String, val title: String, val description: String, val destination: String = "")

object FeaturesCatalog {
  fun entries(): List<FeatureEntry> = listOf(
    FeatureEntry("Web, Research & Learning", "Background Search", "Headless web search & URL research in background (no foreground browser). Read-only with citations.", "background_search"),
    FeatureEntry("Connections & Integrations", "Connection manager", "Connectors: Google Sheets, GitHub (extensible), Meta/custom APIs. Headless background actions with secure config.", "connections")
  )

  fun hasDestination(title: String, destination: String): Boolean = entries().any { it.title == title && it.destination == destination }
}
