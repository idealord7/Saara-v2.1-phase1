package com.saara.assistant

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class ModelTask { AUTO_REPLY, LIVE_VOICE, VISION, COMPLEX, DEFAULT }

data class ModelAttempt(val model: String, val task: ModelTask, val ok: Boolean, val error: String = "", val ms: Long = 0L)
data class ModelResult(val text: String, val model: String, val attempts: List<ModelAttempt>)

object ModelRouter {
  private val jsonType = "application/json; charset=utf-8".toMediaType()
  private val http = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(35, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .callTimeout(45, TimeUnit.SECONDS)
    .build()

  private data class Circuit(@Volatile var failures: Int = 0, @Volatile var openUntilMs: Long = 0L, @Volatile var lastNoticeMs: Long = 0L)
  private val circuits = java.util.concurrent.ConcurrentHashMap<String, Circuit>()
  private fun circuit(key: String) = circuits.getOrPut(key) { Circuit() }
  private fun isCircuitOpen(key: String): Boolean = System.currentTimeMillis() < circuit(key).openUntilMs
  private fun circuitRemainingSec(key: String): Long = ((circuit(key).openUntilMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(1L)
  private fun noteQuotaFailure(key: String, code: Int, msg: String) {
    val c = circuit(key)
    c.failures = (c.failures + 1).coerceAtMost(10)
    val isQuota = code == 429 || msg.contains("429", true) || msg.contains("quota", true) || msg.contains("RESOURCE_EXHAUSTED", true) || msg.contains("rate limit", true)
    val base = if (isQuota) 30_000L else 8_000L
    val backoff = (base * (1L shl (c.failures - 1).coerceAtMost(5))).coerceAtMost(10 * 60_000L)
    c.openUntilMs = maxOf(c.openUntilMs, System.currentTimeMillis() + backoff)
  }
  private fun noteSuccess(key: String) { circuits.remove(key) }
  private fun notifyOnce(key: String, text: String) {
    val c = circuit(key)
    val now = System.currentTimeMillis()
    if (now - c.lastNoticeMs < 60_000L) { Bus.diag("model", text); return }
    c.lastNoticeMs = now
    Bus.add("system", text, true)
  }
  internal fun isTtsModel(name: String): Boolean = name.contains("tts", true) || name.contains("preview-tts", true)
  internal fun isTextIncompatibleForTask(task: ModelTask, name: String): Boolean {
    val n = name.lowercase()
    if (n.contains("live") && task != ModelTask.LIVE_VOICE) return true
    if (n.contains("image") && task != ModelTask.VISION) return true
    if (isTtsModel(n)) return task != ModelTask.LIVE_VOICE // never use TTS models for text/critic/reply/vision fallback
    return false
  }
  internal fun circuitOpenForTest(key: String): Boolean = isCircuitOpen(key)
  internal fun noteQuotaFailureForTest(key: String, code: Int = 429, msg: String = "429 quota") = noteQuotaFailure(key, code, msg)
  internal fun resetCircuitsForTest() { circuits.clear() }

  fun brainAKey(c: Context): String = Prefs.secure(c).getString("brain_a_api_key", null)?.trim()?.takeIf { it.isNotBlank() }
    ?: Prefs.secure(c).getString("apiKey", "")?.trim().orEmpty()
  fun brainBKey(c: Context): String = Prefs.secure(c).getString("brain_b_api_key", "")?.trim().orEmpty()
  fun brainKey(c: Context, brain: String): String = if (brain.equals("B", true)) brainBKey(c).ifBlank { brainAKey(c) } else brainAKey(c)
  fun hasDualBrain(c: Context): Boolean = brainAKey(c).isNotBlank() && brainBKey(c).isNotBlank()
  fun lastBrainUsed(c: Context): String = Prefs.plain(c).getString("brain_last_used", "A") ?: "A"
  private fun recordBrainStatus(c: Context, brain: String, status: String) {
    Prefs.plain(c).edit().putString("brain_last_used", brain).putString("brain_last_status_$brain", status.take(300)).putLong("brain_last_status_ts_$brain", System.currentTimeMillis()).apply()
  }
  fun brainStatus(c: Context, brain: String): String = Prefs.plain(c).getString("brain_last_status_$brain", "") ?: ""

  val DEFAULT_LIVE = listOf(
    "gemini-3.1-flash-live-preview",
    "gemini-2.5-flash-native-audio-preview-12-2025"
  )
  val DEFAULT_TEXT_FAST = listOf(
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite",
    "gemini-3-flash-preview",
    "gemini-2.5-flash-lite"
  )
  val DEFAULT_TEXT_CAPABLE = listOf(
    "gemini-3.8-flash",
    "gemini-3-flash-preview",
    "gemini-2.5-pro",
    "gemini-3.5-flash-lite"
  )
  val DEFAULT_VISION = listOf(
    "gemini-3.5-flash-lite",
    "gemini-3.8-flash",
    "gemini-3-flash-preview",
    "gemini-2.5-flash-lite"
  )

  fun autoFallbackEnabled(c: Context) = Prefs.on(c, "f_auto_model_fallback", true)
  fun smartSelectionEnabled(c: Context) = Prefs.on(c, "f_smart_model", true)
  fun retryCount(c: Context) = Prefs.plain(c).getInt("model_retry_count", 2).coerceIn(0, 5)
  fun retryDelayMs(c: Context) = Prefs.plain(c).getInt("model_retry_delay_ms", 1200).coerceIn(250, 10000)
  fun primaryModel(c: Context) = Prefs.plain(c).getString("model_primary", "")?.trim().orEmpty()
    .ifBlank { Prefs.plain(c).getString("model", "gemini-3.1-flash-live-preview") ?: "gemini-3.1-flash-live-preview" }

  fun fallbackModels(c: Context): MutableList<String> {
    val raw = Prefs.plain(c).getString("model_fallbacks", "") ?: ""
    val list = raw.split('\n', ',').map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
    if (list.isEmpty()) list.addAll(DEFAULT_TEXT_FAST)
    return list
  }

  fun saveFallbackModels(c: Context, models: List<String>) {
    val clean = models.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    Prefs.plain(c).edit().putString("model_fallbacks", clean.joinToString("\n")).apply()
  }

  fun supportedCache(c: Context): List<String> = supportedCacheForBrain(c, "A")

  fun supportedCacheForBrain(c: Context, brain: String): List<String> {
    val key = if (brain.equals("B", true)) "model_supported_cache_B" else "model_supported_cache_A"
    val raw = Prefs.plain(c).getString(key, null) ?: Prefs.plain(c).getString("model_supported_cache", "") ?: ""
    return raw.split('\n').map { it.trim() }.filter { it.isNotBlank() }
  }

  fun saveSupportedCache(c: Context, models: List<String>) { saveSupportedCacheForBrain(c, "A", models) }

  fun saveSupportedCacheForBrain(c: Context, brain: String, models: List<String>) {
    val key = if (brain.equals("B", true)) "model_supported_cache_B" else "model_supported_cache_A"
    val clean = models.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    Prefs.plain(c).edit().putString(key, clean.joinToString("\n")).putString("model_supported_cache", clean.joinToString("\n")).apply()
  }

  fun lastStatus(c: Context): String = Prefs.plain(c).getString("model_last_status", "") ?: ""
  fun recordStatus(c: Context, status: String) {
    Prefs.plain(c).edit().putString("model_last_status", status.take(500)).putLong("model_last_status_ts", System.currentTimeMillis()).apply()
    Bus.diag("model", status)
  }

  fun candidatesFor(c: Context, task: ModelTask, preferred: String? = null): List<String> = candidatesForBrain(c, "A", task, preferred)

  fun candidatesForBrain(c: Context, brain: String, task: ModelTask, preferred: String? = null): List<String> {
    val p = Prefs.plain(c)
    val configuredPrimary = primaryModel(c)
    val userFallbacks = fallbackModels(c)
    val supported = supportedCacheForBrain(c, brain)
    val smart = smartSelectionEnabled(c)
    val base = LinkedHashSet<String>()
    val pref = preferred?.trim()?.takeIf { it.isNotBlank() }
    if (pref != null) base.add(pref)

    if (smart) {
      when (task) {
        ModelTask.AUTO_REPLY -> {
          base.add(p.getString("model_auto_reply", "")?.trim().orEmpty().ifBlank { DEFAULT_TEXT_FAST.first() })
          base.addAll(DEFAULT_TEXT_FAST)
        }
        ModelTask.LIVE_VOICE -> {
          base.add(configuredPrimary)
          base.addAll(DEFAULT_LIVE)
        }
        ModelTask.VISION -> {
          base.add(p.getString("model_vision", "")?.trim().orEmpty().ifBlank { DEFAULT_VISION.first() })
          base.addAll(DEFAULT_VISION)
        }
        ModelTask.COMPLEX -> {
          base.add(p.getString("model_complex", "")?.trim().orEmpty().ifBlank { DEFAULT_TEXT_CAPABLE.first() })
          base.addAll(DEFAULT_TEXT_CAPABLE)
        }
        ModelTask.DEFAULT -> {
          base.add(configuredPrimary); base.addAll(userFallbacks); base.addAll(DEFAULT_TEXT_FAST)
        }
      }
    } else {
      base.add(configuredPrimary); base.addAll(userFallbacks)
    }

    // If we have supported cache, keep known-supported first but don't drop unknown user choices.
    val ordered = LinkedHashSet<String>()
    if (supported.isNotEmpty()) {
      val supportedSet = supported.toSet()
      base.forEach { if (supportedSet.contains(it)) ordered.add(it) }
      base.forEach { if (!supportedSet.contains(it)) ordered.add(it) }
    } else {
      ordered.addAll(base)
    }

    val filtered = ordered.filter { it.isNotBlank() && !isTextIncompatibleForTask(task, it) }.distinct()
    val verified = ModelHealthRegistry.verifiedCandidates(c, brain, task, filtered)
    // If registry has no data yet, keep filtered list (bootstrap); otherwise prefer verified.
    val chosen = if (verified.isNotEmpty()) verified else filtered.filter {
      val cap = ModelHealthRegistry.capabilityFor(it, emptyList())
      when (task) {
        ModelTask.LIVE_VOICE -> cap.supportsLiveAudio
        else -> !cap.isTtsPreview && !ModelHealthRegistry.isLiveAudio(it)
      }
    }
    return (if (chosen.isNotEmpty()) chosen else filtered).distinct().take(8)
  }

  fun isTransientError(msg: String?, code: Int = 0): Boolean {
    val m = msg.orEmpty()
    return code == 429 || code == 503 || code == 500 || code == 502 || code == 504 ||
      m.contains("503", true) || m.contains("429", true) || m.contains("UNAVAILABLE", true) ||
      m.contains("high demand", true) || m.contains("overload", true) || m.contains("RESOURCE_EXHAUSTED", true) ||
      m.contains("rate limit", true) || m.contains("quota", true) || m.contains("temporar", true) ||
      m.contains("timeout", true) || m.contains("deadline", true)
  }

  private fun isModelUnavailable(msg: String?, code: Int = 0): Boolean {
    val m = msg.orEmpty()
    return code == 404 || m.contains("not found", true) || m.contains("no longer available", true) ||
      m.contains("not supported for generateContent", true) || m.contains("is not found for API version", true)
  }

  fun generateContentWithFallback(
    c: Context,
    task: ModelTask,
    prompt: String,
    system: String? = null,
    imageB64: String? = null,
    preferredModel: String? = null,
    temperature: Double = 0.4,
    maxOutputTokens: Int = 512,
    preferredBrain: String = "A"
  ): ModelResult {
    val primaryBrain = if (preferredBrain.equals("B", true)) "B" else "A"
    val secondaryBrain = if (primaryBrain == "A") "B" else "A"
    val brains = LinkedHashSet<String>().apply {
      add(primaryBrain)
      if (hasDualBrain(c)) add(secondaryBrain)
    }
    val firstKey = brainKey(c, primaryBrain)
    if (firstKey.isBlank() && brainKey(c, secondaryBrain).isBlank()) throw RuntimeException("Gemini API key missing")
    val auto = autoFallbackEnabled(c)
    val retries = retryCount(c)
    val delay = retryDelayMs(c)
    val attempts = ArrayList<ModelAttempt>()
    var lastErr: Exception? = null

    for ((brainIndex, brain) in brains.toList().withIndex()) {
      val apiKey = brainKey(c, brain)
      if (apiKey.isBlank()) continue
      val cKey = "$brain:${task.name}"
      if (isCircuitOpen(cKey)) {
        Bus.diag("model", "Circuit open for brain $brain ${task.name.lowercase()} (${circuitRemainingSec(cKey)}s left); skipping.")
        lastErr = RuntimeException("quota_circuit_open:${task.name.lowercase()}:wait ${circuitRemainingSec(cKey)}s")
        continue
      }
      val baseCandidates = if (auto) candidatesForBrain(c, brain, task, preferredModel) else listOf(preferredModel ?: candidatesForBrain(c, brain, task).firstOrNull() ?: DEFAULT_TEXT_FAST.first())
      var candidates = ArrayList(baseCandidates.filter { !isTextIncompatibleForTask(task, it) })
      if (candidates.isEmpty()) candidates = ArrayList(baseCandidates)
      // If this brain has no verified working models, refresh its catalog once before crossing to other brain.
      if (auto && candidates.isEmpty()) {
        val fresh = fetchSupportedModelsForBrain(c, brain)
        if (fresh.isNotEmpty()) {
          candidates = ArrayList(candidatesForBrain(c, brain, task, preferredModel))
        }
      }
      var refreshed = false
      var idx = 0
      while (idx < candidates.size) {
        val model = candidates[idx]
        if (isTextIncompatibleForTask(task, model)) { idx++; continue }
        val maxTry = if (auto) retries + 1 else 1
        var attempt = 1
        while (attempt <= maxTry) {
          val t0 = System.currentTimeMillis()
          try {
            val text = generateOnce(apiKey, model, prompt, system, imageB64, temperature, maxOutputTokens)
            val ms = System.currentTimeMillis() - t0
            attempts.add(ModelAttempt(model, task, true, ms = ms))
            recordBrainStatus(c, brain, "OK: $model (${task.name.lowercase()})")
            try { ModelHealthRegistry.markSuccess(c, brain, model, task) } catch (_: Exception) {}
            Bus.diag("model", "Brain $brain selected model=$model task=${task.name.lowercase()} ok=true ms=$ms")
            noteSuccess(cKey)
            val switchedBrain = brainIndex > 0
            val status = when {
              switchedBrain -> "Brain $brain failover used: $model for ${task.name.lowercase()} after previous brain/key failure."
              idx > 0 || attempt > 1 -> "Model fallback used: $model for ${task.name.lowercase()} after ${attempts.size - 1} failed attempt(s)."
              else -> "Model used: $model (${task.name.lowercase()})."
            }
            Prefs.plain(c).edit().putString("model_last_used", model).putString("model_last_used_brain", brain).putString("model_last_status", status).putLong("model_last_status_ts", System.currentTimeMillis()).apply()
            if (switchedBrain || idx > 0 || attempt > 1) Bus.diag("model", status)
            return ModelResult(text, model, attempts)
          } catch (e: Exception) {
            val ms = System.currentTimeMillis() - t0
            val msg = e.message ?: e.javaClass.simpleName
            attempts.add(ModelAttempt(model, task, false, msg, ms))
            lastErr = e
            val transient = isTransientError(msg)
            val unavailable = isModelUnavailable(msg)
            val quota = msg.contains("429", true) || msg.contains("quota", true) || msg.contains("RESOURCE_EXHAUSTED", true) || msg.contains("rate limit", true)
            val authOrQuota = msg.contains("401", true) || msg.contains("403", true) || quota || msg.contains("API key", true) || msg.contains("PERMISSION_DENIED", true)
            recordBrainStatus(c, brain, "Failed: ${msg.take(180)}")
            Prefs.plain(c).edit().putString("model_last_status", "Brain $brain / $model failed (${task.name.lowercase()}): ${msg.take(180)}").putLong("model_last_status_ts", System.currentTimeMillis()).apply()
            val httpCode = Regex("""HTTP (\d{3})""").find(msg)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            try { ModelHealthRegistry.markFailure(c, brain, model, httpCode, msg) } catch (_: Exception) {}
            Bus.diag("model", "Brain $brain model=$model task=${task.name.lowercase()} failed code=$httpCode msg=${msg.take(140)}")
            if (!auto && !hasDualBrain(c)) throw e
            if (quota) {
              noteQuotaFailure(cKey, 429, msg)
              notifyOnce(cKey, "AI quota/rate limit hit for ${task.name.lowercase()}. Pausing background retries for ${circuitRemainingSec(cKey)}s.")
              idx = candidates.size
              break
            }
            if (attempt < maxTry && transient && !unavailable && !authOrQuota) {
              Bus.diag("model", "Brain $brain model $model busy/error, retrying ($attempt/$maxTry)...")
              val backoff = (delay.toLong() * (1L shl (attempt - 1).coerceAtMost(4))).coerceAtMost(12_000L)
              try { Thread.sleep(backoff) } catch (_: Exception) {}
              attempt++
              continue
            }
            if ((transient || unavailable) && idx < candidates.lastIndex) {
              Bus.diag("model", "Brain $brain model $model unavailable (${msg.take(120)}). Switching to ${candidates[idx + 1]}...")
              break
            }
            if (unavailable && !refreshed && auto) {
              refreshed = true
              val fresh = fetchSupportedModelsForKey(apiKey).filter { it.isNotBlank() }
              if (fresh.isNotEmpty()) {
                val merged = LinkedHashSet<String>()
                candidates.forEach { merged.add(it) }
                fresh.filter { !isTextIncompatibleForTask(task, it) }.forEach { merged.add(it) }
                candidates = ArrayList(merged.filter { !isTextIncompatibleForTask(task, it) })
                saveSupportedCache(c, candidates)
                Bus.diag("model", "Detected ${fresh.size} supported models; retrying with available models...")
                idx = -1
                break
              }
            }
            if ((authOrQuota || transient || unavailable) && brainIndex < brains.size - 1) {
              Bus.diag("model", "Brain $brain failed (${msg.take(120)}). Failing over to Brain ${brains.toList()[brainIndex + 1]}...")
              idx = candidates.size // break model loop, continue brain loop
              break
            }
            if (!transient && !unavailable && idx < candidates.lastIndex) {
              Bus.diag("model", "Model $model failed (${msg.take(120)}). Trying ${candidates[idx + 1]}...")
              break
            }
            if (brainIndex >= brains.size - 1) throw e
            idx = candidates.size
            break
          }
        }
        idx++
      }
    }
    throw lastErr ?: RuntimeException("No model available")
  }

  private fun generateOnce(apiKey: String, model: String, prompt: String, system: String?, imageB64: String?, temperature: Double, maxOutputTokens: Int): String {
    val parts = JSONArray().put(JSONObject().put("text", prompt))
    if (!imageB64.isNullOrBlank()) {
      parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", imageB64)))
    }
    val body = JSONObject()
      .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
      .put("generationConfig", JSONObject().put("temperature", temperature).put("maxOutputTokens", maxOutputTokens))
    if (!system.isNullOrBlank()) {
      body.put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
    }
    val req = Request.Builder()
      .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
      .header("Content-Type", "application/json")
      .post(body.toString().toRequestBody(jsonType))
      .build()
    http.newCall(req).execute().use { resp ->
      val s = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        val detail = try { JSONObject(s).optJSONObject("error")?.optString("message")?.take(300) ?: s.take(300) } catch (_: Exception) { s.take(300) }
        throw RuntimeException("HTTP ${resp.code}: $detail")
      }
      val j = JSONObject(s)
      val blocked = j.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotBlank() }
      if (blocked != null) throw RuntimeException("Blocked by Gemini: $blocked")
      val cand = j.optJSONArray("candidates")?.optJSONObject(0)
      val finish = cand?.optString("finishReason").orEmpty()
      val pArr = cand?.optJSONObject("content")?.optJSONArray("parts")
      val sb = StringBuilder()
      if (pArr != null) for (i in 0 until pArr.length()) sb.append(pArr.optJSONObject(i)?.optString("text").orEmpty())
      val out = sb.toString().trim()
      if (out.isBlank()) throw RuntimeException("Empty model output" + if (finish.isNotBlank()) " (finishReason=$finish)" else "")
      return out
    }
  }

  fun fetchSupportedModels(c: Context): List<String> {
    val a = fetchSupportedModelsForBrain(c, "A")
    val b = if (hasDualBrain(c)) fetchSupportedModelsForBrain(c, "B") else emptyList()
    return (a + b).distinct()
  }

  fun fetchSupportedModelsForBrain(c: Context, brain: String): List<String> {
    val key = brainKey(c, brain)
    val pairs = fetchSupportedModelsForKeyDetailed(key)
    val names = pairs.map { it.first }.filter { it.isNotBlank() }
    if (names.isNotEmpty()) {
      saveSupportedCacheForBrain(c, brain, names)
      try { ModelHealthRegistry.updateFromCatalog(c, brain, pairs) } catch (_: Exception) {}
      Bus.diag("model", "Brain $brain catalog refreshed: ${names.size} models (key-scoped).")
    }
    return names
  }

  fun fetchSupportedModelsForKey(key: String): List<String> = fetchSupportedModelsForKeyDetailed(key).map { it.first }

  fun fetchSupportedModelsForKeyDetailed(key: String): List<Pair<String, List<String>>> {
    if (key.isBlank()) return emptyList()
    val out = LinkedHashSet<Pair<String, List<String>>>()
    try {
      val req = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key=$key").build()
      http.newCall(req).execute().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) return emptyList()
        val arr = JSONObject(body).optJSONArray("models") ?: return emptyList()
        for (i in 0 until arr.length()) {
          val m = arr.optJSONObject(i) ?: continue
          val name = m.optString("name").removePrefix("models/").trim()
          if (name.isBlank()) continue
          val methodsArr = m.optJSONArray("supportedGenerationMethods")
          val methods = ArrayList<String>()
          var gen = false; var live = false
          if (methodsArr != null) for (k in 0 until methodsArr.length()) {
            val me = methodsArr.optString(k)
            methods.add(me)
            if (me == "generateContent") gen = true
            if (me == "bidiGenerateContent") live = true
          }
          if (gen || live) out.add(name to methods)
        }
      }
    } catch (_: Exception) {}
    // stable order by name; caller filters by capability
    return out.toList()
  }
}
