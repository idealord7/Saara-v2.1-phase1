package com.saara.assistant

import org.junit.Assert.*
import org.junit.Test

class ModelRouterGuardTest {
  @Test
  fun ttsModelsExcludedFromTextAndCriticFallback() {
    assertTrue(ModelRouter.isTtsModel("gemini-2.5-flash-preview-tts"))
    assertTrue(ModelRouter.isTextIncompatibleForTask(ModelTask.COMPLEX, "gemini-2.5-flash-preview-tts"))
    assertTrue(ModelRouter.isTextIncompatibleForTask(ModelTask.AUTO_REPLY, "gemini-2.5-pro-preview-tts"))
    assertFalse(ModelRouter.isTextIncompatibleForTask(ModelTask.LIVE_VOICE, "gemini-2.5-flash-native-audio-preview-12-2025"))
  }

  @Test
  fun circuitBreakerOpensOnQuota() {
    ModelRouter.resetCircuitsForTest()
    val key = "A:COMPLEX"
    assertFalse(ModelRouter.circuitOpenForTest(key))
    ModelRouter.noteQuotaFailureForTest(key, 429, "429 RESOURCE_EXHAUSTED quota")
    assertTrue(ModelRouter.circuitOpenForTest(key))
    ModelRouter.resetCircuitsForTest()
  }

  @Test
  fun chatSanitizationHidesRawAndFallbackNoise() {
    assertTrue(Bus.isChatNoise("system", "Model fallback used: gemini after 2 failed attempt(s)."))
    assertTrue(Bus.isChatNoise("system", "DualBrain raw: {\"verified\":false}"))
    assertTrue(Bus.isChatNoise("system", "{\"tool\":\"ui_action\",\"verified\":false}"))
    assertFalse(Bus.isChatNoise("saara", "Consumer 12345: paid, no due."))
  }
}
