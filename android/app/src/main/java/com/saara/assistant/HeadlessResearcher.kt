package com.saara.assistant

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class FetchResult(
  val url: String,
  val finalUrl: String = url,
  val title: String = "",
  val text: String = "",
  val headings: List<String> = emptyList(),
  val tables: List<String> = emptyList(),
  val links: List<Pair<String, String>> = emptyList(),
  val blockedReason: String = "",
  val statusCode: Int = 0,
  val usedDomFallback: Boolean = false
) {
  fun ok(): Boolean = blockedReason.isBlank() && text.isNotBlank()
  fun toJson(): JSONObject = JSONObject()
    .put("url", url)
    .put("finalUrl", finalUrl)
    .put("title", title)
    .put("blockedReason", blockedReason)
    .put("statusCode", statusCode)
    .put("usedDomFallback", usedDomFallback)
    .put("headings", JSONArray(headings.take(12)))
    .put("tables", JSONArray(tables.take(4)))
    .put("text", text.take(8000))
}

object HeadlessResearcher {
  private val http: OkHttpClient = OkHttpClient.Builder()
    .followRedirects(true)
    .followSslRedirects(true)
    .callTimeout(20, TimeUnit.SECONDS)
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .dns(object : Dns {
      override fun lookup(hostname: String): List<InetAddress> {
        val addresses = InetAddress.getAllByName(hostname).toList()
        if (addresses.isEmpty() || addresses.any { a ->
            a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress
          }) throw UnknownHostException("private or local network address blocked")
        return addresses
      }
    })
    .build()

  private val exec = Executors.newFixedThreadPool(3)

  fun needsDomFallback(text: String, statusCode: Int): Boolean = HeadlessResearchCore.needsDomFallback(text, statusCode)
  fun isBlockedPage(title: String, text: String, statusCode: Int): String = HeadlessResearchCore.isBlockedPage(title, text, statusCode)
  fun cleanDoc(doc: Document): ExtractedPage = HeadlessResearchCore.cleanDoc(doc)
  fun citationJson(title: String, url: String, blocked: String = ""): JSONObject = HeadlessResearchCore.citationJson(title, url, blocked)

  fun fetchUrlContent(url: String, context: Context? = null, allowDomFallback: Boolean = true): FetchResult {
    val raw = url.trim()
    if (raw.isBlank()) return FetchResult(url = raw, blockedReason = "URL is empty")
    val parsed = try { Uri.parse(raw) } catch (_: Exception) { return FetchResult(url = raw, blockedReason = "Invalid URL") }
    val scheme = parsed.scheme?.lowercase()
    val host = parsed.host?.lowercase()
    if (scheme !in listOf("http", "https") || host.isNullOrBlank()) return FetchResult(url = raw, blockedReason = "Only valid http/https links are supported")
    if (host == "localhost" || host.endsWith(".local") || host == "127.0.0.1" || host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("169.254.") || Regex("^172\\.(1[6-9]|2[0-9]|3[01])\\..*").matches(host)) {
      return FetchResult(url = raw, blockedReason = "Local/private network URLs are blocked")
    }

    var status = 0
    var finalUrl = raw
    var body = ""
    try {
      val req = Request.Builder().url(raw)
        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; SaaraAssistant) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36")
        .header("Accept-Language", "en-US,en;q=0.9")
        .get().build()
      http.newCall(req).execute().use { resp ->
        status = resp.code
        finalUrl = resp.request.url.toString()
        body = resp.body?.string()?.take(1_500_000).orEmpty()
        if (!resp.isSuccessful) {
          val reason = isBlockedPage("", body.take(1000), status).ifBlank { "HTTP $status fetch failed" }
          return FetchResult(url = raw, finalUrl = finalUrl, blockedReason = reason, statusCode = status)
        }
      }
    } catch (e: Exception) {
      val msg = (e.message ?: "fetch failed").take(180)
      return FetchResult(url = raw, finalUrl = finalUrl, blockedReason = "Fetch error: $msg", statusCode = status)
    }

    val doc = try { Jsoup.parse(body, finalUrl) } catch (_: Exception) { Document(finalUrl) }
    val cleaned = cleanDoc(doc)
    val blocked = isBlockedPage(cleaned.title, cleaned.text, status)
    if (blocked.isNotBlank()) return FetchResult(url = raw, finalUrl = finalUrl, title = cleaned.title, text = cleaned.text.take(2000), headings = cleaned.headings, tables = cleaned.tables, links = cleaned.links, blockedReason = blocked, statusCode = status)
    if (cleaned.text.length >= 280) {
      return FetchResult(url = raw, finalUrl = finalUrl, title = cleaned.title, text = cleaned.text.take(12000), headings = cleaned.headings, tables = cleaned.tables, links = cleaned.links, statusCode = status)
    }

    // JS-shell/empty static content: offscreen DOM fallback (time-bounded, no foreground UI)
    if (allowDomFallback && context != null) {
      val dom = fetchViaOffscreenWebView(context, finalUrl)
      if (dom != null) {
        val domDoc = try { Jsoup.parse(dom, finalUrl) } catch (_: Exception) { Document(finalUrl) }
        val d = cleanDoc(domDoc)
        val domBlocked = isBlockedPage(d.title, d.text, status)
        if (domBlocked.isNotBlank()) return FetchResult(url = raw, finalUrl = finalUrl, title = d.title, text = d.text.take(2000), headings = d.headings, tables = d.tables, links = d.links, blockedReason = domBlocked, statusCode = status, usedDomFallback = true)
        if (d.text.isNotBlank()) return FetchResult(url = raw, finalUrl = finalUrl, title = d.title, text = d.text.take(12000), headings = d.headings, tables = d.tables, links = d.links, statusCode = status, usedDomFallback = true)
      }
    }
    return FetchResult(url = raw, finalUrl = finalUrl, title = cleaned.title, text = cleaned.text.take(2000), headings = cleaned.headings, tables = cleaned.tables, links = cleaned.links, blockedReason = if (cleaned.text.isBlank()) "No readable content extracted (possibly JS-only/login-gated page)" else "", statusCode = status)
  }

  private fun fetchViaOffscreenWebView(context: Context, url: String): String? {
    val latch = CountDownLatch(1)
    val out = AtomicReference<String?>(null)
    val main = Handler(Looper.getMainLooper())
    main.post {
      try {
        val wv = WebView(context.applicationContext)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = false
        wv.settings.loadsImagesAutomatically = false
        wv.settings.userAgentString = wv.settings.userAgentString + " SaaraHeadless/1.0"
        var done = false
        fun finish() {
          if (done) return
          done = true
          try {
            wv.evaluateJavascript("(function(){return (document.body?document.body.innerText:document.documentElement?document.documentElement.innerText:'')||'';})()") { raw ->
              out.set(unquote(raw))
              try { wv.stopLoading(); wv.destroy() } catch (_: Exception) {}
              latch.countDown()
            }
          } catch (_: Exception) {
            try { wv.destroy() } catch (_: Exception) {}
            latch.countDown()
          }
        }
        wv.webViewClient = object : WebViewClient() {
          override fun onPageFinished(view: WebView?, url: String?) { main.postDelayed({ finish() }, 900) }
          override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
            if (request?.isForMainFrame == true) { out.set(null); try { wv.destroy() } catch (_: Exception) {}; if (!done) { done = true; latch.countDown() } }
          }
        }
        wv.loadUrl(url)
        main.postDelayed({ finish() }, 4500)
      } catch (_: Exception) { latch.countDown() }
    }
    return try { latch.await(6, TimeUnit.SECONDS); out.get() } catch (_: Exception) { null }
  }

  private fun unquote(raw: String?): String {
    if (raw.isNullOrBlank() || raw == "null") return ""
    var s = raw.trim()
    if (s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length - 1)
    return s.replace("\\n", "\n").replace("\\t", "\t").replace("\\\"", "\"").replace("\\\\", "\\")
  }

  fun searchUrls(query: String, maxSources: Int = 5): List<String> {
    val q = query.trim()
    if (q.isBlank()) return emptyList()
    val url = "https://duckduckgo.com/html/?q=" + URLEncoder.encode(q, "UTF-8")
    val res = fetchUrlContent(url, context = null, allowDomFallback = false)
    val out = LinkedHashSet<String>()
    // Parse links from DDG HTML by refetching raw HTML quickly.
    try {
      val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 14; SaaraAssistant)").get().build()
      http.newCall(req).execute().use { resp ->
        val body = resp.body?.string()?.take(500_000).orEmpty()
        val doc = Jsoup.parse(body, "https://duckduckgo.com")
        doc.select("a.result__a[href], a[href]").forEach { a ->
          var href = a.absUrl("href").ifBlank { a.attr("href") }
          if (href.contains("uddg=")) {
            val m = Regex("[?&]uddg=([^&]+)").find(href)?.groupValues?.getOrNull(1)
            if (!m.isNullOrBlank()) href = java.net.URLDecoder.decode(m, "UTF-8")
          }
          if (href.startsWith("http") && !href.contains("duckduckgo.com") && !href.contains("google.com/search")) {
            out.add(href)
          }
        }
      }
    } catch (_: Exception) {
      // Fallback: use links from parsed result
      res.links.forEach { (_, href) -> if (href.startsWith("http") && !href.contains("duckduckgo.com")) out.add(href) }
    }
    return out.take(maxSources.coerceIn(1, 8))
  }

  fun webResearch(c: Context, query: String, maxSources: Int = 5): JSONObject {
    val q = query.trim()
    if (q.isBlank()) return JSONObject().put("ok", false).put("error", "query required")
    val urls = searchUrls(q, maxSources)
    val citations = JSONArray()
    val findings = StringBuilder()
    if (urls.isEmpty()) {
      return JSONObject().put("ok", false).put("query", q).put("error", "No search results fetched").put("citations", citations)
    }
    val futures = urls.map { u -> exec.submit<FetchResult> { fetchUrlContent(u, c, allowDomFallback = true) } }
    val results = futures.map { f -> try { f.get(25, TimeUnit.SECONDS) } catch (_: Exception) { FetchResult(url = "", blockedReason = "timeout") } }
    results.forEachIndexed { idx, r ->
      if (r.url.isBlank()) return@forEachIndexed
      val cite = JSONObject().put("title", r.title.ifBlank { Uri.parse(r.finalUrl).host ?: r.finalUrl }).put("url", r.finalUrl)
      if (r.blockedReason.isNotBlank()) cite.put("blocked", r.blockedReason)
      citations.put(cite)
      findings.append("SOURCE ${idx + 1}\n")
      findings.append("Title: ").append(r.title.ifBlank { "(no title)" }).append('\n')
      findings.append("URL: ").append(r.finalUrl).append('\n')
      if (r.blockedReason.isNotBlank()) {
        findings.append("Blocked: ").append(r.blockedReason).append('\n')
      } else {
        findings.append("Excerpt: ").append(r.text.take(1500)).append('\n')
      }
      findings.append('\n')
    }

    val summary = synthesize(c, q, findings.toString(), citations)
    return JSONObject().put("ok", true).put("query", q).put("summary", summary).put("citations", citations)
  }

  private fun synthesize(c: Context, query: String, findings: String, citations: JSONArray): String {
    val prompt = buildString {
      append("Research query: ").append(query).append("\n\n")
      append("Sources and extracted content:\n").append(findings.take(8000)).append("\n\n")
      append("Write a concise factual summary. Rules: use only provided sources; do not fabricate missing details; if a source is blocked/403/404/login/CAPTCHA, report the blocker explicitly; include key points and a short cited list with title+URL; if evidence is insufficient say so.")
    }
    return try {
      val system = "You are Saara's headless web research synthesizer. Be factual, concise, and cite provided sources. Never invent facts. Never bypass logins/CAPTCHAs. Output plain text/markdown."
      val res = ModelRouter.generateContentWithFallback(c, ModelTask.COMPLEX, prompt, system = system, temperature = 0.2, maxOutputTokens = 900, preferredBrain = ModelRouter.lastBrainUsed(c))
      res.text.trim().ifBlank { fallbackSummary(query, findings, citations) }
    } catch (_: Exception) {
      fallbackSummary(query, findings, citations)
    }
  }

  private fun fallbackSummary(query: String, findings: String, citations: JSONArray): String {
    val sb = StringBuilder()
    sb.append("Research summary (extractive fallback): ").append(query).append('\n')
    for (i in 0 until citations.length()) {
      val c = citations.optJSONObject(i) ?: continue
      sb.append("- ").append(c.optString("title")).append(" — ").append(c.optString("url"))
      val blocked = c.optString("blocked")
      if (blocked.isNotBlank()) sb.append(" [BLOCKED: ").append(blocked).append("]")
      sb.append('\n')
    }
    if (findings.isNotBlank()) {
      sb.append("\nNotes:\n")
      sb.append(findings.take(1500))
    }
    return sb.toString().take(4000)
  }
}
