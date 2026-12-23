package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageUtilsTest {
  @Test
  fun quotePreviewBuildsCompactSenderPreview() {
    val m = Msg(1L, "you", "Hello\nthis is a long message", 0L)
    val p = ChatMessageUtils.quotePreview(m)
    assertTrue(p.startsWith("You:"))
    assertTrue(p.contains("Hello this is a long message"))
  }

  @Test
  fun extractUrlsFindsLinks() {
    val urls = ChatMessageUtils.extractUrls("see https://example.com/a and http://x.test/path?q=1).")
    assertEquals(listOf("https://example.com/a", "http://x.test/path?q=1"), urls)
  }

  @Test
  fun stripMarkdownLiteRemovesCommonMarkers() {
    val out = ChatMessageUtils.stripMarkdownLite("### Title\n**Bold** and *ok*\n- item")
    assertTrue(out.contains("Title"))
    assertTrue(out.contains("Bold and ok"))
    assertTrue(out.contains("• item"))
    assertTrue(!out.contains("###"))
    assertTrue(!out.contains("**"))
  }

  @Test
  fun actionRoutingUsesUrlWhenPresent() {
    assertEquals("url", ChatMessageUtils.actionForSelection("Web Search", true))
    assertEquals("text", ChatMessageUtils.actionForSelection("Web Search", false))
    assertEquals("url", ChatMessageUtils.actionForSelection("Background Research", true))
  }
}
