package com.saara.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserControlTest {
  @Test
  fun enqueuesAndPollsCommands() {
    val id = BrowserControl.enqueue("navigate", JSONObject().put("url", "https://example.com"))
    assertTrue(id.startsWith("bc_"))
    val cmd = BrowserControl.poll()
    assertTrue(cmd != null)
    assertEquals("navigate", cmd!!.action)
    assertEquals("https://example.com", cmd.args.optString("url"))
  }

  @Test
  fun storesLastResultAndPage() {
    BrowserControl.setPage("https://example.com", "Example")
    BrowserControl.setResult("ok")
    assertEquals("https://example.com", BrowserControl.pageUrl())
    assertEquals("Example", BrowserControl.pageTitle())
    assertEquals("ok", BrowserControl.getResult())
  }
}
