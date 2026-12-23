package com.saara.assistant

import org.json.JSONObject

data class ConnectorResult(
  val ok: Boolean,
  val message: String,
  val data: JSONObject = JSONObject()
)

interface Connector {
  val id: String
  val name: String
  val capabilities: Set<String>

  fun isConfigured(context: android.content.Context): Boolean
  fun healthCheck(context: android.content.Context): ConnectorResult
  fun execute(context: android.content.Context, action: String, params: JSONObject): ConnectorResult
}
