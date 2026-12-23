package com.saara.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object ConnectorRegistry {
  private val builtIns: List<Connector> = listOf(
    GoogleSheetsConnector()
  )

  fun list(): List<Connector> = builtIns.toList()

  fun get(id: String): Connector? = builtIns.firstOrNull { it.id.equals(id.trim(), true) }

  fun listStatus(c: Context): JSONArray {
    val arr = JSONArray()
    builtIns.forEach { conn ->
      arr.put(JSONObject()
        .put("id", conn.id)
        .put("name", conn.name)
        .put("configured", conn.isConfigured(c))
        .put("capabilities", JSONArray(conn.capabilities.toList())))
    }
    return arr
  }

  fun redact(text: String): String {
    var out = text
    out = out.replace(Regex("(?i)(bearer\\s+)[a-z0-9._\\-]+"), "$1[REDACTED]")
    out = out.replace(Regex("(?i)(api[_-]?key|token|authorization|secret|password)\\s*[:=]\\s*[^\\s,;]+"), "$1=[REDACTED]")
    out = out.replace(Regex("https://[^\\s?]+\\?[^\\s]*key=[^\\s&]+"), "[REDACTED_URL]")
    return out
  }

  fun execute(c: Context, id: String, action: String, params: JSONObject): ConnectorResult {
    val conn = get(id) ?: return ConnectorResult(false, "Unknown connector: $id")
    if (!conn.isConfigured(c)) return ConnectorResult(false, "Connector not configured: ${conn.name}. Set credentials/config first.")
    val safeParams = JSONObject(params.toString())
    val redacted = redact(safeParams.toString())
    Bus.diag("connector", "exec id=${conn.id} action=$action params=${redacted.take(300)}")
    return try {
      val r = conn.execute(c, action, safeParams)
      Bus.diag("connector", "result id=${conn.id} action=$action ok=${r.ok} msg=${redact(r.message).take(220)}")
      r
    } catch (e: Exception) {
      val msg = redact(e.message ?: "connector error")
      Bus.diag("connector", "error id=${conn.id} action=$action msg=${msg.take(220)}")
      ConnectorResult(false, "Connector error: ${msg.take(220)}")
    }
  }
}
