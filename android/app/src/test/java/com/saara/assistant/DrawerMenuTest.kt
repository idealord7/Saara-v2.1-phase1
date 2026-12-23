package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerMenuTest {
  @Test
  fun removedItemsAreAbsentFromDrawer() {
    val titles = DrawerMenu.titles()
    assertFalse(titles.contains("UI & Game Lab"))
    assertFalse(titles.contains("Accessibility"))
    assertFalse(titles.contains("Device / Sync"))
    assertFalse(titles.contains("Privacy"))
    assertFalse(titles.contains("Diagnostics"))
    assertFalse(titles.contains("Saara Rules & Safety"))
  }

  @Test
  fun requiredItemsArePresentAndAboutRoutesToAboutScreen() {
    val entries = DrawerMenu.entries()
    assertTrue(entries.any { it.title == "Terminal / Logs" && it.destination == "diagnostics" })
    assertTrue(entries.any { it.title == "Browser / Web" && it.destination == "internal_browser" })
    assertTrue(entries.any { it.title == "Grant Restricted Permission" && it.destination == "restricted_permission" })
    assertTrue(entries.any { it.title == "Settings" && it.destination == "settings" })
    val about = entries.firstOrNull { it.title == "About" }
    assertTrue(about != null)
    assertEquals("about", about!!.destination)
  }

  @Test
  fun connectionAndBackgroundSearchAppearInDrawerAndFeaturesCatalog() {
    val titles = DrawerMenu.titles()
    assertTrue(titles.contains("Connection"))
    assertTrue(titles.contains("Background Search"))

    val conn = DrawerMenu.entries().first { it.title == "Connection" }
    val bg = DrawerMenu.entries().first { it.title == "Background Search" }
    assertEquals("connections", conn.destination)
    assertEquals("background_search", bg.destination)

    assertTrue(FeaturesCatalog.hasDestination("Connection manager", "connections"))
    assertTrue(FeaturesCatalog.hasDestination("Background Search", "background_search"))
  }
}
