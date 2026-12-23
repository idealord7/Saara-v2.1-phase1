package com.saara.assistant

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

data class ExtractedPage(
  val title: String,
  val text: String,
  val headings: List<String>,
  val tables: List<String>,
  val links: List<Pair<String, String>>
)

object HeadlessResearchCore {
  fun needsDomFallback(text: String, statusCode: Int): Boolean {
    val t = text.trim()
    if (statusCode in 400..599) return false
    if (t.length >= 280) return false
    val lower = t.lowercase()
    if (lower.contains("enable javascript") || lower.contains("javascript required")) return true
    return t.length < 280
  }

  fun isBlockedPage(title: String, text: String, statusCode: Int): String {
    if (statusCode == 401 || statusCode == 403) return "HTTP $statusCode blocked/login/permission required"
    if (statusCode == 404) return "HTTP 404 not found"
    if (statusCode == 429) return "HTTP 429 rate limited"
    if (statusCode >= 500) return "HTTP $statusCode server error"
    val blob = (title + "\n" + text.take(3000)).lowercase()
    val captcha = listOf("captcha", "recaptcha", "hcaptcha", "verify you are human", "unusual traffic")
    if (captcha.any { blob.contains(it) }) return "CAPTCHA/bot check detected"
    val login = listOf("sign in", "log in", "login required", "please login", "authentication required")
    val password = listOf("password", "username", "email address")
    if (login.any { blob.contains(it) } && password.any { blob.contains(it) }) return "Login/auth wall detected"
    val blocked = listOf("access denied", "forbidden", "not authorized", "enable javascript", "javascript is required")
    if (blocked.any { blob.contains(it) } && text.trim().length < 500) return "Access/JS gate detected"
    return ""
  }

  fun cleanHtml(html: String, baseUrl: String = ""): ExtractedPage {
    val doc = try { Jsoup.parse(html, baseUrl) } catch (_: Exception) { Document(baseUrl) }
    return cleanDoc(doc)
  }

  fun cleanDoc(doc: Document): ExtractedPage {
    doc.select("script,style,noscript,svg,canvas,iframe,form,nav,footer,header,aside,button,input,select,textarea").remove()
    doc.select("[aria-hidden=true],[role=navigation],[role=banner],[role=contentinfo]").remove()
    val title = doc.title().trim()
    val headings = doc.select("h1,h2,h3").map { it.text().trim() }.filter { it.length in 3..160 }.distinct().take(12)
    val tables = doc.select("table").take(4).map { table ->
      table.select("tr").take(10).joinToString("\n") { row ->
        row.select("th,td").take(8).joinToString(" | ") { it.text().trim().replace(Regex("\\s+"), " ") }.trim()
      }.trim()
    }.filter { it.length > 10 }.map { it.take(1200) }
    val main = doc.select("main,article,[role=main],#content,.content,.post,.article").firstOrNull() ?: doc.body()
    val text = main.text().replace(Regex("\\s+"), " ").trim()
    val links = doc.select("a[href]").mapNotNull { a ->
      val href = a.absUrl("href").ifBlank { a.attr("href").trim() }
      val label = a.text().trim().replace(Regex("\\s+"), " ")
      if (href.startsWith("http") && label.length in 2..120) label to href else null
    }.distinctBy { it.second }.take(30)
    return ExtractedPage(title, text, headings, tables, links)
  }

  fun citationJson(title: String, url: String, blocked: String = ""): JSONObject {
    val o = JSONObject().put("title", title.ifBlank { url }).put("url", url)
    if (blocked.isNotBlank()) o.put("blocked", blocked)
    return o
  }

  fun formatCitations(citations: JSONArray): String {
    val sb = StringBuilder()
    for (i in 0 until citations.length()) {
      val c = citations.optJSONObject(i) ?: continue
      sb.append("- ").append(c.optString("title")).append(" — ").append(c.optString("url"))
      val blocked = c.optString("blocked")
      if (blocked.isNotBlank()) sb.append(" [BLOCKED: ").append(blocked).append("]")
      sb.append('\n')
    }
    return sb.toString().trim()
  }
}
