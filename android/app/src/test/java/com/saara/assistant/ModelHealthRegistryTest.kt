package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelHealthRegistryTest {
  @Test
  fun excludesTtsPreviewAndLiveOnlyFromTextTasks() {
    val tts = ModelHealthRegistry.capabilityFor("gemini-2.5-flash-preview-tts", listOf("generateContent"))
    val live = ModelHealthRegistry.capabilityFor("gemini-2.5-flash-native-audio-preview-12-2025", listOf("bidiGenerateContent"))
    val text = ModelHealthRegistry.capabilityFor("gemini-2.5-flash-lite", listOf("generateContent"))

    assertTrue(tts.isTtsPreview)
    assertFalse(ModelHealthRegistry.matchesTask(tts, ModelTask.DEFAULT))
    assertFalse(ModelHealthRegistry.matchesTask(tts, ModelTask.COMPLEX))
    assertFalse(ModelHealthRegistry.matchesTask(tts, ModelTask.AUTO_REPLY))

    assertTrue(live.supportsLiveAudio)
    assertFalse(ModelHealthRegistry.matchesTask(live, ModelTask.DEFAULT))
    assertFalse(ModelHealthRegistry.matchesTask(live, ModelTask.COMPLEX))

    assertTrue(ModelHealthRegistry.matchesTask(text, ModelTask.DEFAULT))
    assertTrue(ModelHealthRegistry.matchesTask(text, ModelTask.COMPLEX))
    assertTrue(ModelHealthRegistry.matchesTask(text, ModelTask.AUTO_REPLY))
  }

  @Test
  fun taskCapabilityMatching_liveVoiceVsConnectorText() {
    val live = ModelHealthRegistry.capabilityFor("gemini-3.1-flash-live-preview", listOf("bidiGenerateContent"))
    val text = ModelHealthRegistry.capabilityFor("gemini-3.5-flash-lite", listOf("generateContent"))
    val tts = ModelHealthRegistry.capabilityFor("gemini-2.5-pro-preview-tts", listOf("generateContent"))

    assertTrue(ModelHealthRegistry.matchesTask(live, ModelTask.LIVE_VOICE))
    assertFalse(ModelHealthRegistry.matchesTask(text, ModelTask.LIVE_VOICE))

    assertTrue(ModelHealthRegistry.matchesConnectorTask(text))
    assertFalse(ModelHealthRegistry.matchesConnectorTask(live))
    assertFalse(ModelHealthRegistry.matchesConnectorTask(tts))
  }

  @Test
  fun cooldownAndNonWorkingModelsAreExcluded() {
    val now = System.currentTimeMillis()
    val ok = ModelHealthRegistry.capabilityFor("gemini-2.5-flash-lite", listOf("generateContent")).copy(isWorking = true, cooldownUntilMs = 0L)
    val cooldown = ok.copy(cooldownUntilMs = now + 60_000L)
    val broken = ok.copy(isWorking = false)

    assertTrue(ModelHealthRegistry.matchesTask(ok, ModelTask.DEFAULT))
    assertFalse(ModelHealthRegistry.matchesTask(cooldown, ModelTask.DEFAULT))
    assertFalse(ModelHealthRegistry.matchesTask(broken, ModelTask.DEFAULT))
    assertFalse(ModelHealthRegistry.matchesConnectorTask(cooldown))
  }

  @Test
  fun brainSelectionCanBeIndependentByUsingSeparateCapabilityMaps() {
    // Simulates Brain A and Brain B having different verified working models.
    val aMap = linkedMapOf(
      "gemini-a-text" to ModelHealthRegistry.capabilityFor("gemini-a-text", listOf("generateContent")).copy(isWorking = true),
      "gemini-shared" to ModelHealthRegistry.capabilityFor("gemini-shared", listOf("generateContent")).copy(isWorking = false, lastError = "404")
    )
    val bMap = linkedMapOf(
      "gemini-b-text" to ModelHealthRegistry.capabilityFor("gemini-b-text", listOf("generateContent")).copy(isWorking = true),
      "gemini-shared" to ModelHealthRegistry.capabilityFor("gemini-shared", listOf("generateContent")).copy(isWorking = true)
    )

    fun pick(map: Map<String, ModelCapability>, preferred: List<String>): List<String> {
      val out = LinkedHashSet<String>()
      fun add(name: String) {
        val cap = map[ModelHealthRegistry.normalize(name)] ?: return
        if (ModelHealthRegistry.matchesTask(cap, ModelTask.COMPLEX)) out.add(cap.name)
      }
      preferred.forEach { add(it) }
      map.values.forEach { if (ModelHealthRegistry.matchesTask(it, ModelTask.COMPLEX)) out.add(it.name) }
      return out.toList()
    }

    val a = pick(aMap, listOf("gemini-shared", "gemini-a-text"))
    val b = pick(bMap, listOf("gemini-shared", "gemini-b-text"))

    assertEquals(listOf("gemini-a-text"), a)
    assertEquals(listOf("gemini-shared", "gemini-b-text"), b)
  }
}
