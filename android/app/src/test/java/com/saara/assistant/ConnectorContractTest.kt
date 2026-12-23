package com.saara.assistant

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectorContractTest {
  @Test
  fun registryExposesGoogleSheetsConnectorContract() {
    val ids = ConnectorRegistry.list().map { it.id }
    assertTrue(ids.contains("google_sheets"))
    val gs = ConnectorRegistry.get("google_sheets")
    assertTrue(gs != null)
    assertTrue(gs!!.capabilities.contains("read"))
    assertTrue(gs.capabilities.contains("append"))
    assertTrue(gs.capabilities.contains("update"))
  }

  @Test
  fun redactionMasksSecretsAndTokens() {
    val raw = "Authorization: Bearer abc.def-123 token=xyz api_key=SECRET https://sheets.googleapis.com/v4/spreadsheets/x?key=SECRET"
    val redacted = ConnectorRegistry.redact(raw)
    assertTrue(!redacted.contains("abc.def-123"))
    assertTrue(!redacted.contains("token=xyz"))
    assertTrue(redacted.lowercase().contains("redacted"))
  }

  @Test
  fun googleSheetsWriteContractRequiresConfirmationAndSchema() {
    val appendBulk = JSONObject().put("values", JSONArray().also { arr -> repeat(51) { arr.put(JSONArray().put("x")) } })
    assertEquals("confirmation_required", GoogleSheetsConnector.validateWrite("append", appendBulk))

    val updateNoConfirm = JSONObject().put("range", "Sheet1!A1:B1").put("values", JSONArray().put(JSONArray().put("a")))
    assertEquals("confirmation_required", GoogleSheetsConnector.validateWrite("update", updateNoConfirm))

    val updateMissingRange = JSONObject().put("confirmed", true).put("values", JSONArray().put(JSONArray().put("a")))
    assertEquals("range_required", GoogleSheetsConnector.validateWrite("update", updateMissingRange))

    val ok = JSONObject().put("confirmed", true).put("range", "Sheet1!A1:B1").put("values", JSONArray().put(JSONArray().put("a")))
    assertEquals(null, GoogleSheetsConnector.validateWrite("update", ok))
  }
}
