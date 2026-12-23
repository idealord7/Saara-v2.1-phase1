package com.saara.assistant

data class DrawerEntry(val section: String, val icon: String, val title: String, val subtitle: String, val destination: String)

object DrawerMenu {
  fun entries(): List<DrawerEntry> = listOf(
    DrawerEntry("QUICK ACTIONS", "🧾", "Terminal / Logs", "Diagnostics and runtime logs", "diagnostics"),
    DrawerEntry("QUICK ACTIONS", "🌐", "Browser / Web", "Internal browser, web tasks, research", "internal_browser"),
    DrawerEntry("QUICK ACTIONS", "🔌", "Connection", "Connectors: Sheets, GitHub, Meta & APIs", "connections"),
    DrawerEntry("QUICK ACTIONS", "🔎", "Background Search", "Headless web search & URL research", "background_search"),

    DrawerEntry("SYSTEM", "🔓", "Grant Restricted Permission", "Fix Android restricted-settings block for Accessibility", "restricted_permission"),
    DrawerEntry("SYSTEM", "⚙️", "Settings", "All grouped settings", "settings"),

    DrawerEntry("MORE", "ℹ️", "About", "Version and app info", "about")
  )

  fun titles(): List<String> = entries().map { it.title }
}
