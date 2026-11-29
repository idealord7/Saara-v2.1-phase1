package com.saara.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Battery/power profile controlling which background services may run by default. */
object Power {
  enum class Mode(val key: String, val label: String) {
    LOW("low", "Low"),
    MEDIUM("medium", "Medium"),
    HIGH("high", "High");
    companion object {
      fun from(raw: String?): Mode = when (raw?.trim()?.lowercase()) {
        "low" -> LOW
        "high" -> HIGH
        else -> MEDIUM
      }
    }
  }

  enum class Cap(val key: String) {
    MIC("mic"), WAKE("wake"), SPEAKER_GUARD("speaker_guard"), NOTIFICATIONS("notifications"),
    CALLS("calls"), AUTOMATION("automation"), CAMERA("camera"), SCREEN("screen"),
    WS("ws"), OVERLAY("overlay");
    companion object { fun from(raw: String?): Cap? = entries.firstOrNull { it.key == raw?.trim()?.lowercase() } }
  }

  private data class LeaseState(val count: AtomicInteger = AtomicInteger(0), @Volatile var expiry: Long = 0L)
  private val leases = ConcurrentHashMap<String, LeaseState>()
  private val main = Handler(Looper.getMainLooper())

  fun mode(c: Context): Mode = Mode.from(Prefs.plain(c).getString("power_mode", Mode.MEDIUM.key))
  fun setMode(c: Context, m: Mode) { Prefs.plain(c).edit().putString("power_mode", m.key).apply() }

  /** Acquire a temporary capability lease. Returns lease token. */
  fun acquire(cap: Cap, reason: String = "", ttlMs: Long = 0L): String {
    val st = leases.computeIfAbsent(cap.key) { LeaseState() }
    st.count.incrementAndGet()
    if (ttlMs > 0L) st.expiry = maxOf(st.expiry, System.currentTimeMillis() + ttlMs)
    Bus.diag("power", "acquire ${cap.key} $reason leases=${st.count.get()} ttlMs=$ttlMs")
    if (ttlMs > 0L) main.postDelayed({ reap(cap) }, ttlMs + 50L)
    return "${cap.key}:${System.currentTimeMillis()}:${(Math.random()*100000).toInt()}"
  }

  fun release(cap: Cap, token: String? = null) {
    val st = leases[cap.key] ?: return
    val v = st.count.decrementAndGet()
    if (v <= 0) { leases.remove(cap.key); st.expiry = 0L }
    Bus.diag("power", "release ${cap.key} leases=${leases[cap.key]?.count?.get() ?: 0}")
  }

  private fun reap(cap: Cap) {
    val st = leases[cap.key] ?: return
    val now = System.currentTimeMillis()
    if (st.expiry > 0L && now >= st.expiry) {
      leases.remove(cap.key)
      Bus.diag("power", "reap ${cap.key} (ttl)")
      try { VoiceService.instance?.applyFeatureGates("power_lease_ttl:${cap.key}") } catch (_: Exception) {}
    }
  }

  fun leased(cap: Cap): Boolean {
    val st = leases[cap.key] ?: return false
    if (st.expiry > 0L && System.currentTimeMillis() >= st.expiry) { leases.remove(cap.key); return false }
    return st.count.get() > 0
  }
  fun clearLeases() { leases.clear() }

  fun allowsByDefault(c: Context, cap: Cap): Boolean {
    val m = mode(c)
    val on = Bus.assistantOn
    if (!on) return false
    return when (m) {
      Mode.LOW -> when (cap) {
        Cap.OVERLAY -> true
        else -> false // all background services on-demand only
      }
      Mode.MEDIUM -> when (cap) {
        Cap.MIC, Cap.WAKE, Cap.SPEAKER_GUARD, Cap.NOTIFICATIONS, Cap.CALLS, Cap.AUTOMATION, Cap.WS, Cap.OVERLAY -> true
        Cap.CAMERA, Cap.SCREEN -> false // on-demand/in-use only
      }
      Mode.HIGH -> when (cap) {
        Cap.MIC, Cap.WAKE, Cap.SPEAKER_GUARD, Cap.NOTIFICATIONS, Cap.CALLS, Cap.AUTOMATION, Cap.WS, Cap.OVERLAY -> true
        Cap.CAMERA, Cap.SCREEN -> false // on-demand/in-use; performance-critical stay active
      }
    }
  }

  /** Capability allowed now either by mode default or temporary lease. */
  fun allows(c: Context, cap: Cap): Boolean = allowsByDefault(c, cap) || (Bus.assistantOn && leased(cap))

  fun status(c: Context): String {
    val m = mode(c)
    return "Power mode: ${m.label} (${m.key}). " + Cap.entries.joinToString(", ") { c0 -> "${c0.key}=${if (allows(c,c0)) "on" else "off"}${if (leased(c0)) "*" else ""}" }
  }

  inline fun <T> withLease(cap: Cap, reason: String = "", ttlMs: Long = 0L, block: () -> T): T {
    val token = acquire(cap, reason, ttlMs)
    try { return block() } finally { release(cap, token) }
  }
}
