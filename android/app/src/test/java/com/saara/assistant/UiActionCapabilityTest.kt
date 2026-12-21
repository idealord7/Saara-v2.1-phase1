package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiActionCapabilityTest {
  @Test
  fun registry_contains_new_gestures() {
    val ops = UiActionCapability.actions.map { it.op }.toSet()
    assertTrue(ops.contains("double_tap_drag_zoom"))
    assertTrue(ops.contains("rotate_gesture"))
    assertTrue(ops.contains("fling"))
    assertTrue(ops.contains("multi_chord"))
    assertTrue(ops.contains("edge_swipe"))
    assertTrue(ops.contains("hit_map"))
    assertTrue(ops.contains("markers_show"))
  }

  @Test
  fun context_selector_routes_by_goal() {
    assertTrue(UiActionCapability.suggest("zoom map area", "map").contains("pinch"))
    assertTrue(UiActionCapability.suggest("fill name and email form", "input").contains("list_fields"))
    assertTrue(UiActionCapability.suggest("play game tap fast", "game").contains("multi_tap"))
    assertTrue(UiActionCapability.suggest("scroll feed", "timeline").contains("fling"))
  }
}
