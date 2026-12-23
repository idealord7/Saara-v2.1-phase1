package com.saara.assistant

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class GoogleSheetsConnector : Connector {
  override val id: String = "google_sheets"
  override val name: String = "Google Sheets"
  override val capabilities: Set<String> = setOf("read", "append", "update", "health")

  companion object {
    fun validateWrite(action: String, params: JSONObject): String? {
      val a = action.trim().lowercase()
      val values = params.optJSONArray("values") ?: params.optJSONArray("rows") ?: (params.optJSONArray("row")?.let { JSONArray().put(it) }) ?: JSONArray()
      if (a == "append" && values.length() > 50 && !params.optBoolean("confirmed", false)) return "confirmation_required"
      if (a == "update" && !params.optBoolean("confirmed", false)) return "confirmation_required"
      if (a == "update" && params.optString("range").isBlank()) return "range_required"
      if ((a == "append" || a == "update") && values.length() == 0 && params.optString("csv").isBlank()) return "values_required"
      return null
    }
  }

  private val jsonType = "application/json; charset=utf-8".toMediaType()
  private val http = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .writeTimeout(20, TimeUnit.SECONDS)
    .callTimeout(30, TimeUnit.SECONDS)
    .build()

  private fun p(c: Context) = Prefs.plain(c)
  private fun s(c: Context) = Prefs.secure(c)
  private fun sheetId(c: Context) = p(c).getString("connector_gsheets_spreadsheet_id", "")?.trim().orEmpty()
  private fun defaultRange(c: Context) = p(c).getString("connector_gsheets_default_range", "Sheet1!A1:Z100")?.trim().orEmpty().ifBlank { "Sheet1!A1:Z100" }
  private fun bearer(c: Context) = s(c).getString("connector_gsheets_bearer_token", "")?.trim().orEmpty()
  private fun apiKey(c: Context) = s(c).getString("connector_gsheets_api_key", "")?.trim().orEmpty()

  override fun isConfigured(context: Context): Boolean {
    return sheetId(context).isNotBlank() && (bearer(context).isNotBlank() || apiKey(context).isNotBlank())
  }

  override fun healthCheck(context: Context): ConnectorResult {
    if (sheetId(context).isBlank()) return ConnectorResult(false, "Missing spreadsheet_id config (connector_gsheets_spreadsheet_id).")
    if (bearer(context).isBlank() && apiKey(context).isBlank()) return ConnectorResult(false, "Missing Google Sheets token/api key (set connector_gsheets_bearer_token in secure prefs).")
    return ConnectorResult(true, "Google Sheets connector configured.", JSONObject().put("spreadsheetId", sheetId(context)).put("defaultRange", defaultRange(context)).put("auth", if (bearer(context).isNotBlank()) "bearer" else "api_key"))
  }

  override fun execute(context: Context, action: String, params: JSONObject): ConnectorResult {
    val a = action.trim().lowercase()
    return when (a) {
      "health", "status" -> healthCheck(context)
      "read", "get" -> read(context, params)
      "append" -> append(context, params)
      "update" -> update(context, params)
      else -> ConnectorResult(false, "Unsupported action '$action' for Google Sheets. Supported: read, append, update, health")
    }
  }

  private fun authReq(c: Context, url: String, builder: Request.Builder): Request.Builder {
    val b = bearer(c)
    if (b.isNotBlank()) builder.header("Authorization", "Bearer $b")
    return builder.header("Content-Type", "application/json")
  }

  private fun withKey(c: Context, base: String): String {
    val b = bearer(c)
    if (b.isNotBlank()) return base
    val k = apiKey(c)
    if (k.isBlank()) return base
    val sep = if (base.contains("?")) "&" else "?"
    return base + sep + "key=" + URLEncoder.encode(k, "UTF-8")
  }

  private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

  private fun read(c: Context, params: JSONObject): ConnectorResult {
    val sid = params.optString("spreadsheet_id").ifBlank { sheetId(c) }
    val range = params.optString("range").ifBlank { defaultRange(c) }
    if (sid.isBlank()) return ConnectorResult(false, "spreadsheet_id required")
    if (range.isBlank()) return ConnectorResult(false, "range required")
    val url = withKey(c, "https://sheets.googleapis.com/v4/spreadsheets/${enc(sid)}/values/${enc(range)}")
    val req = authReq(c, url, Request.Builder().url(url).get()).build()
    http.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) return ConnectorResult(false, "Sheets read failed HTTP ${resp.code}: ${ConnectorRegistry.redact(body).take(300)}")
      val j = JSONObject(body)
      val values = j.optJSONArray("values") ?: JSONArray()
      return ConnectorResult(true, "Read ${values.length()} row(s) from $range.", JSONObject().put("range", j.optString("range", range)).put("rows", values.length()).put("values", values))
    }
  }

  private fun parseValues(params: JSONObject): JSONArray {
    val values = params.optJSONArray("values")
    if (values != null) return values
    val row = params.optJSONArray("row")
    if (row != null) return JSONArray().put(row)
    val rows = params.optJSONArray("rows")
    if (rows != null) return rows
    val csv = params.optString("csv").trim()
    if (csv.isNotBlank()) {
      val arr = JSONArray()
      csv.lines().filter { it.isNotBlank() }.forEach { line ->
        val r = JSONArray(); line.split(',').forEach { r.put(it.trim()) }; arr.put(r)
      }
      return arr
    }
    return JSONArray()
  }

  private fun append(c: Context, params: JSONObject): ConnectorResult {
    val sid = params.optString("spreadsheet_id").ifBlank { sheetId(c) }
    val range = params.optString("range").ifBlank { defaultRange(c) }
    if (sid.isBlank()) return ConnectorResult(false, "spreadsheet_id required")
    val values = parseValues(params)
    if (values.length() == 0) return ConnectorResult(false, "values/row/rows/csv required for append")
    if (values.length() > 50 && !params.optBoolean("confirmed", false)) {
      return ConnectorResult(false, "confirmation_required: bulk append of ${values.length()} rows needs confirmed=true")
    }
    val payload = JSONObject().put("values", values)
    val url = withKey(c, "https://sheets.googleapis.com/v4/spreadsheets/${enc(sid)}/values/${enc(range)}:append?valueInputOption=USER_ENTERED&insertDataOption=INSERT_ROWS")
    val req = authReq(c, url, Request.Builder().url(url).post(payload.toString().toRequestBody(jsonType))).build()
    http.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) return ConnectorResult(false, "Sheets append failed HTTP ${resp.code}: ${ConnectorRegistry.redact(body).take(300)}")
      val j = JSONObject(body)
      val updates = j.optJSONObject("updates")
      return ConnectorResult(true, "Appended ${updates?.optInt("updatedRows", values.length()) ?: values.length()} row(s) to $range.", JSONObject().put("updatedRange", updates?.optString("updatedRange") ?: "").put("updatedRows", updates?.optInt("updatedRows") ?: values.length()))
    }
  }

  private fun update(c: Context, params: JSONObject): ConnectorResult {
    val sid = params.optString("spreadsheet_id").ifBlank { sheetId(c) }
    val range = params.optString("range").trim()
    if (sid.isBlank()) return ConnectorResult(false, "spreadsheet_id required")
    if (range.isBlank()) return ConnectorResult(false, "range required for update (explicit A1 range to avoid accidental overwrite)")
    val values = parseValues(params)
    if (values.length() == 0) return ConnectorResult(false, "values/row/rows/csv required for update")
    if (!params.optBoolean("confirmed", false)) {
      return ConnectorResult(false, "confirmation_required: update is a write operation (can overwrite). Pass confirmed=true after user confirmation. Range=$range rows=${values.length()}")
    }
    val payload = JSONObject().put("range", range).put("majorDimension", "ROWS").put("values", values)
    val url = withKey(c, "https://sheets.googleapis.com/v4/spreadsheets/${enc(sid)}/values/${enc(range)}?valueInputOption=USER_ENTERED")
    val req = authReq(c, url, Request.Builder().url(url).put(payload.toString().toRequestBody(jsonType))).build()
    http.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) return ConnectorResult(false, "Sheets update failed HTTP ${resp.code}: ${ConnectorRegistry.redact(body).take(300)}")
      val j = JSONObject(body)
      return ConnectorResult(true, "Updated range ${j.optString("updatedRange", range)} (${j.optInt("updatedRows", values.length())} row(s)).", JSONObject().put("updatedRange", j.optString("updatedRange", range)).put("updatedRows", j.optInt("updatedRows", values.length())).put("updatedCells", j.optInt("updatedCells", 0)))
    }
  }
}
