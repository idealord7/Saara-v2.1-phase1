package com.saara.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ModelCapability(
  val name: String,
  val supportsGenerateContent: Boolean = false,
  val supportsLiveAudio: Boolean = false,
  val supportsTools: Boolean = false,
  val supportsJson: Boolean = true,
  val supportsTextReasoning: Boolean = false,
  val isTtsPreview: Boolean = false,
  val isWorking: Boolean = false,
  val cooldownUntilMs: Long = 0L,
  val lastError: String = "",
  val lastOkMs: Long = 0L
)

object ModelHealthRegistry {
  private fun now() = System.currentTimeMillis()
  private fun p(c: Context) = Prefs.plain(c)

  fun normalize(name: String): String = name.trim().removePrefix("models/")

  fun isTtsPreview(name: String): Boolean {
    val n = normalize(name).lowercase()
    return n.contains("tts") || n.contains("preview-tts")
  }

  fun isLiveAudio(name: String): Boolean {
    val n = normalize(name).lowercase()
    return n.contains("native-audio") || (n.contains("live") && !isTtsPreview(n))
  }

  fun supportsGenerateContent(methods: Collection<String>, name: String): Boolean {
    val n = normalize(name).lowercase()
    if (methods.any { it.equals("generateContent", true) }) return true
    // Conservative fallback when method list unavailable: non-live text/gemini models usually support generateContent.
    return n.startsWith("gemini-") && !isLiveAudio(n)
  }

  fun supportsTools(name: String, methods: Collection<String> = emptyList()): Boolean {
    val n = normalize(name).lowercase()
    if (isTtsPreview(n) || isLiveAudio(n)) return false
    if (n.contains("embedding") || n.contains("aqa")) return false
    return supportsGenerateContent(methods, name)
  }

  fun supportsTextReasoning(name: String, methods: Collection<String> = emptyList()): Boolean {
    val n = normalize(name).lowercase()
    if (isTtsPreview(n) || isLiveAudio(n)) return false
    if (n.contains("embedding") || n.contains("aqa")) return false
    return supportsGenerateContent(methods, name)
  }

  fun capabilityFor(name: String, methods: Collection<String> = emptyList(), existing: ModelCapability? = null): ModelCapability {
    val n = normalize(name)
    val live = isLiveAudio(n)
    val tts = isTtsPreview(n)
    val gen = supportsGenerateContent(methods, n)
    val tools = supportsTools(n, methods)
    val text = supportsTextReasoning(n, methods)
    val working = (gen || live) && !tts
    return ModelCapability(
      name = n,
      supportsGenerateContent = gen,
      supportsLiveAudio = live,
      supportsTools = tools,
      supportsJson = text || live,
      supportsTextReasoning = text,
      isTtsPreview = tts,
      isWorking = existing?.isWorking ?: working,
      cooldownUntilMs = existing?.cooldownUntilMs ?: 0L,
      lastError = existing?.lastError.orEmpty(),
      lastOkMs = existing?.lastOkMs ?: 0L
    )
  }

  fun matchesTask(cap: ModelCapability, task: ModelTask): Boolean {
    if (cap.isTtsPreview) return task == ModelTask.LIVE_VOICE && cap.supportsLiveAudio
    if (!cap.isWorking) return false
    if (cap.cooldownUntilMs > now()) return false
    return when (task) {
      ModelTask.LIVE_VOICE -> cap.supportsLiveAudio
      ModelTask.VISION -> cap.supportsTextReasoning || cap.supportsGenerateContent
      ModelTask.AUTO_REPLY, ModelTask.COMPLEX, ModelTask.DEFAULT -> cap.supportsTextReasoning && cap.supportsGenerateContent
    }
  }

  fun matchesConnectorTask(cap: ModelCapability): Boolean {
    return !cap.isTtsPreview && cap.isWorking && cap.cooldownUntilMs <= now() && cap.supportsTools && cap.supportsTextReasoning && cap.supportsGenerateContent
  }

  private fun key(brain: String) = "model_health_${brain.uppercase()}"

  @Synchronized fun load(c: Context, brain: String): MutableMap<String, ModelCapability> {
    val raw = p(c).getString(key(brain), "") ?: ""
    val out = linkedMapOf<String, ModelCapability>()
    if (raw.isBlank()) return out
    try {
      val arr = JSONArray(raw)
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val name = normalize(o.optString("name"))
        if (name.isBlank()) continue
        out[name] = ModelCapability(
          name = name,
          supportsGenerateContent = o.optBoolean("gen", false),
          supportsLiveAudio = o.optBoolean("live", false),
          supportsTools = o.optBoolean("tools", false),
          supportsJson = o.optBoolean("json", true),
          supportsTextReasoning = o.optBoolean("text", false),
          isTtsPreview = o.optBoolean("tts", false),
          isWorking = o.optBoolean("ok", false),
          cooldownUntilMs = o.optLong("cooldownUntilMs", 0L),
          lastError = o.optString("lastError"),
          lastOkMs = o.optLong("lastOkMs", 0L)
        )
      }
    } catch (_: Exception) {}
    return out
  }

  @Synchronized fun save(c: Context, brain: String, map: Map<String, ModelCapability>) {
    val arr = JSONArray()
    map.values.sortedBy { it.name }.forEach { m ->
      arr.put(JSONObject()
        .put("name", m.name)
        .put("gen", m.supportsGenerateContent)
        .put("live", m.supportsLiveAudio)
        .put("tools", m.supportsTools)
        .put("json", m.supportsJson)
        .put("text", m.supportsTextReasoning)
        .put("tts", m.isTtsPreview)
        .put("ok", m.isWorking)
        .put("cooldownUntilMs", m.cooldownUntilMs)
        .put("lastError", m.lastError.take(180))
        .put("lastOkMs", m.lastOkMs)
      )
    }
    p(c).edit().putString(key(brain), arr.toString()).apply()
  }

  @Synchronized fun updateFromCatalog(c: Context, brain: String, models: List<Pair<String, List<String>>>) {
    val map = load(c, brain)
    models.forEach { (name, methods) ->
      val n = normalize(name)
      if (n.isBlank()) return@forEach
      val existing = map[n]
      val cap = capabilityFor(n, methods, existing)
      // preserve known-good status/cooldown but refresh capabilities
      map[n] = cap.copy(
        isWorking = if (existing != null) existing.isWorking && !cap.isTtsPreview && (cap.supportsGenerateContent || cap.supportsLiveAudio) else cap.isWorking,
        cooldownUntilMs = existing?.cooldownUntilMs ?: 0L,
        lastError = existing?.lastError.orEmpty(),
        lastOkMs = existing?.lastOkMs ?: 0L
      )
    }
    save(c, brain, map)
  }

  @Synchronized fun markSuccess(c: Context, brain: String, model: String, task: ModelTask) {
    val map = load(c, brain)
    val n = normalize(model)
    val cur = map[n] ?: capabilityFor(n, emptyList())
    map[n] = cur.copy(isWorking = true, cooldownUntilMs = 0L, lastError = "", lastOkMs = now())
    save(c, brain, map)
  }

  @Synchronized fun markFailure(c: Context, brain: String, model: String, code: Int, message: String) {
    val map = load(c, brain)
    val n = normalize(model)
    val cur = map[n] ?: capabilityFor(n, emptyList())
    val msg = message.take(220)
    val lower = msg.lowercase()
    val unavailable = code == 404 || lower.contains("not found") || lower.contains("not supported") || lower.contains("no longer available")
    val quota = code == 429 || lower.contains("quota") || lower.contains("resource_exhausted") || lower.contains("rate limit")
    val transient = code == 503 || code == 500 || code == 502 || code == 504 || lower.contains("unavailable") || lower.contains("timeout") || lower.contains("temporar")
    val cooldown = when {
      unavailable -> Long.MAX_VALUE / 4 // effectively dead until refresh
      quota -> now() + 60_000L
      transient -> now() + 20_000L
      else -> cur.cooldownUntilMs
    }
    map[n] = cur.copy(isWorking = !unavailable && cur.isWorking, cooldownUntilMs = maxOf(cur.cooldownUntilMs, cooldown), lastError = msg)
    save(c, brain, map)
  }

  @Synchronized fun verifiedCandidates(c: Context, brain: String, task: ModelTask, preferred: List<String>): List<String> {
    val map = load(c, brain)
    val out = LinkedHashSet<String>()
    fun addIfOk(name: String) {
      val n = normalize(name); if (n.isBlank()) return
      val cap = map[n] ?: capabilityFor(n, emptyList())
      if (matchesTask(cap, task)) out.add(n)
    }
    preferred.forEach { addIfOk(it) }
    // then any known-good cached models for this brain
    map.values.forEach { if (matchesTask(it, task)) out.add(it.name) }
    return out.toList()
  }

  @Synchronized fun verifiedConnectorCandidates(c: Context, brain: String, preferred: List<String>): List<String> {
    val map = load(c, brain)
    val out = LinkedHashSet<String>()
    fun addIfOk(name: String) {
      val n = normalize(name); if (n.isBlank()) return
      val cap = map[n] ?: capabilityFor(n, emptyList())
      if (matchesConnectorTask(cap)) out.add(n)
    }
    preferred.forEach { addIfOk(it) }
    map.values.forEach { if (matchesConnectorTask(it)) out.add(it.name) }
    return out.toList()
  }
}
