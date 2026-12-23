package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsUiModelTest {
  @Test
  fun headerHasOnlyTwoModes() {
    assertEquals(listOf("Settings", "Features"), SettingsUiModel.modes)
  }

  @Test
  fun sectionsAreConsolidatedAndCoverKeyAreas() {
    val titles = SettingsUiModel.sections().map { it.title }
    assertTrue(titles.contains("AI, Brain & API"))
    assertTrue(titles.contains("Connections & Integrations"))
    assertTrue(titles.contains("Voice, Wake & Calls"))
    assertTrue(titles.contains("Screen, Overlay & QR"))
    assertTrue(titles.contains("Permissions & Restricted Access"))
    assertTrue(titles.contains("Rules, Safety & Automation"))
    assertTrue(titles.contains("Memory, Tasks & Appearance"))
    assertEquals("Connections & Integrations", SettingsUiModel.sectionForCategory("Connections"))
  }

  @Test
  fun searchSuggestionsMatchTitleDescriptionAndKeywords() {
    val byName = SettingsSearchIndex.suggest("connection")
    assertTrue(byName.any { it.title.contains("Connection") || it.groupName.contains("Connections") })

    val byKeyword = SettingsSearchIndex.suggest("sheets")
    assertTrue(byKeyword.any { it.route == "Connections" || it.groupName.contains("Connections") })

    val byResearch = SettingsSearchIndex.suggest("background search")
    assertTrue(byResearch.any { it.title.contains("Background Search") })
  }
}
