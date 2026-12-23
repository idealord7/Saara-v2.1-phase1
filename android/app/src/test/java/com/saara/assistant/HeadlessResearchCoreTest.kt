package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadlessResearchCoreTest {
  @Test
  fun cleanHtmlStripsBoilerplateAndExtractsMainContent() {
    val html = """
      <html><head><title>Example Page</title></head>
      <body>
        <nav>Menu Home Login</nav>
        <header>Top banner</header>
        <main>
          <h1>Real Heading</h1>
          <p>This is the main article content with useful information.</p>
          <table><tr><th>Name</th><th>Value</th></tr><tr><td>A</td><td>1</td></tr></table>
        </main>
        <footer>Copyright 2026</footer>
        <script>var secret='x';</script>
      </body></html>
    """.trimIndent()

    val page = HeadlessResearchCore.cleanHtml(html, "https://example.com")

    assertEquals("Example Page", page.title)
    assertTrue(page.headings.contains("Real Heading"))
    assertTrue(page.text.contains("main article content"))
    assertFalse(page.text.contains("Menu Home Login"))
    assertFalse(page.text.contains("Copyright 2026"))
    assertFalse(page.text.contains("var secret"))
    assertTrue(page.tables.any { it.contains("Name | Value") && it.contains("A | 1") })
  }

  @Test
  fun needsDomFallbackForJsShellOrEmptyButNotForHttpErrors() {
    assertTrue(HeadlessResearchCore.needsDomFallback("", 200))
    assertTrue(HeadlessResearchCore.needsDomFallback("Enable JavaScript to continue", 200))
    assertFalse(HeadlessResearchCore.needsDomFallback("This is a normal page with enough readable content to be useful. ".repeat(5), 200))
    assertFalse(HeadlessResearchCore.needsDomFallback("", 403))
    assertFalse(HeadlessResearchCore.needsDomFallback("", 404))
  }

  @Test
  fun blockedPageDetectionReportsRealBlocker() {
    assertEquals("HTTP 403 blocked/login/permission required", HeadlessResearchCore.isBlockedPage("Forbidden", "", 403))
    assertEquals("HTTP 404 not found", HeadlessResearchCore.isBlockedPage("Not Found", "", 404))
    assertTrue(HeadlessResearchCore.isBlockedPage("Just a moment", "Please verify you are human captcha", 200).contains("CAPTCHA"))
    assertTrue(HeadlessResearchCore.isBlockedPage("Sign in", "Sign in with your username and password", 200).contains("Login"))
    assertEquals("", HeadlessResearchCore.isBlockedPage("Article", "Normal content", 200))
  }

  @Test
  fun citationFormattingIncludesBlockedReason() {
    val citations = org.json.JSONArray()
      .put(HeadlessResearchCore.citationJson("Example", "https://example.com"))
      .put(HeadlessResearchCore.citationJson("Blocked", "https://blocked.com", "HTTP 403 blocked/login/permission required"))

    val out = HeadlessResearchCore.formatCitations(citations)

    assertTrue(out.contains("Example — https://example.com"))
    assertTrue(out.contains("Blocked — https://blocked.com [BLOCKED: HTTP 403 blocked/login/permission required]"))
  }
}
