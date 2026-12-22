package com.saara.assistant

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.*
import android.content.Intent
import org.json.JSONObject

class InternalBrowserActivity : Activity() {
  private lateinit var web: WebView
  private lateinit var urlBox: EditText
  private lateinit var progress: ProgressBar
  private lateinit var taskBtn: TextView
  private val main = Handler(Looper.getMainLooper())
  private var autoRunning = false
  private val stepRunnable = Runnable { maybeRunWebTaskStep() }

  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#111315")) }

    val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(10), dp(8), dp(8)) }
    top.addView(iconBtn("←") { if (web.canGoBack()) web.goBack() else finish() })
    top.addView(iconBtn("→") { if (web.canGoForward()) web.goForward() })
    top.addView(iconBtn("↻") { web.reload() })
    urlBox = EditText(this).apply {
      setSingleLine(true); setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#9AA0A6"))
      hint = "Search or URL"; setBackgroundColor(Color.parseColor("#2A2C2E")); setPadding(dp(10), dp(8), dp(10), dp(8))
      setOnEditorActionListener { _, _, _ -> go(urlBox.text?.toString().orEmpty()); true }
    }
    top.addView(urlBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6); marginEnd = dp(6) })
    taskBtn = TextView(this).apply {
      text = "Task"; setTextColor(Color.WHITE); setBackgroundColor(Color.parseColor("#1A73E8")); setPadding(dp(12), dp(8), dp(12), dp(8))
      setOnClickListener { showTaskSheet() }
    }
    top.addView(taskBtn)
    top.addView(iconBtn("■") { stopTaskManual() }.apply { setTextColor(Color.parseColor("#FF8A80")) })
    root.addView(top, LinearLayout.LayoutParams(-1, -2))

    progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; visibility = View.GONE }
    root.addView(progress, LinearLayout.LayoutParams(-1, dp(3)))

    web = WebView(this)
    root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
    setContentView(root)

    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.settings.loadsImagesAutomatically = true
    web.settings.userAgentString = web.settings.userAgentString + " SaaraBrowser/1.0"
    web.webChromeClient = object : WebChromeClient() {
      override fun onProgressChanged(view: WebView?, newProgress: Int) {
        progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
        progress.progress = newProgress
      }
    }
    web.webViewClient = object : WebViewClient() {
      override fun onPageFinished(view: WebView?, url: String?) {
        progress.visibility = View.GONE
        urlBox.setText(url ?: "")
        val snap = WebTaskStore.get()
        if (snap.id.isNotBlank() && snap.state == WebTaskState.RUNNING) {
          WebTaskStore.update(url = url, trace = "Loaded: ${(url ?: "").take(120)}")
          scheduleStep(350)
        }
        refreshTaskButton()
      }
    }

    val startUrl = intent?.getStringExtra("url").orEmpty().ifBlank { WebTaskStore.get().url.ifBlank { "https://www.google.com" } }
    val goal = intent?.getStringExtra("goal").orEmpty()
    val taskId = intent?.getStringExtra("webTaskId").orEmpty()
    val existing = WebTaskStore.get()
    when {
      goal.isNotBlank() -> WebTaskStore.start(goal, startUrl, defaultSteps(goal, startUrl))
      taskId.isNotBlank() && existing.id == taskId -> { /* attach */ }
      existing.id.isNotBlank() && (existing.state == WebTaskState.RUNNING || existing.state == WebTaskState.PAUSED || existing.state == WebTaskState.WAITING_USER_HANDOFF) -> { /* attach to active task */ }
      else -> { WebTaskStore.start("Browse web", startUrl, listOf("Open page", "Read page", "Wait for user")); WebTaskStore.pause("No active automation task") }
    }
    go(startUrl)
    refreshTaskButton()
  }

  private fun defaultSteps(goal: String, url: String): List<String> {
    val g = goal.lowercase()
    return when {
      "bill" in g || "wbsedcl" in g || "electric" in g -> listOf("Open site", "Read page/find relevant input", "Fill required non-sensitive details if provided", "Wait for CAPTCHA/OTP/login/manual step", "Extract bill/result", "Report result")
      "search" in g || "research" in g || "compare" in g -> listOf("Open page", "Read content/results", "Extract key info", "Report summary")
      "form" in g || "apply" in g -> listOf("Open form", "Read fields", "Fill provided non-sensitive details", "Pause for review/submit confirmation", "Report status")
      else -> listOf("Open page", "Read page", "Extract requested info", "Report result")
    }
  }

  private fun iconBtn(label: String, onClick: () -> Unit): TextView {
    return TextView(this).apply {
      text = label; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
      setPadding(dp(10), dp(6), dp(10), dp(6)); setOnClickListener { onClick() }
    }
  }

  private fun go(raw: String) {
    val t = raw.trim()
    if (t.isBlank()) return
    val url = if (t.startsWith("http://") || t.startsWith("https://")) t
    else if (t.contains(".") && !t.contains(" ")) "https://$t"
    else "https://www.google.com/search?q=" + android.net.Uri.encode(t)
    urlBox.setText(url)
    web.loadUrl(url)
    WebTaskStore.update(url = url, trace = "Navigate: ${url.take(120)}")
    refreshTaskButton()
  }

  private fun refreshTaskButton() {
    val s = WebTaskStore.get()
    taskBtn.text = when (s.state) {
      WebTaskState.RUNNING -> "Task ●"
      WebTaskState.PAUSED -> "Task ❚❚"
      WebTaskState.WAITING_USER_HANDOFF -> "Task !"
      WebTaskState.COMPLETED -> "Task ✓"
      WebTaskState.FAILED -> "Task ✕"
      else -> "Task"
    }
  }

  private fun stopTaskManual() {
    autoRunning = false
    main.removeCallbacks(stepRunnable)
    WebTaskStore.handoff("Stopped by user. Manual control active.")
    refreshTaskButton()
    Toast.makeText(this, "Web task stopped. Manual control.", Toast.LENGTH_SHORT).show()
  }

  private fun showTaskSheet() {
    val s = WebTaskStore.get()
    val msg = buildString {
      append("State: ${s.state}\n")
      append("Goal: ${s.goal}\n")
      append("URL: ${s.url}\n")
      if (s.domain.isNotBlank()) append("Domain: ${s.domain}\n")
      append("Step: ${s.stepIndex + 1}/${s.steps.size.coerceAtLeast(1)}\n")
      if (s.blocker.isNotBlank()) append("Blocker: ${s.blocker}\n")
      append("\nChecklist:\n")
      s.steps.forEachIndexed { i, st -> append("${i+1}. [${st.status}] ${st.title}\n") }
      if (s.extracted.isNotEmpty()) {
        append("\nExtracted:\n")
        s.extracted.forEach { (k,v) -> append("- $k: ${v.take(180)}\n") }
      }
      append("\nTrace:\n")
      s.trace.takeLast(12).forEach { append("- $it\n") }
      append("\nManual control is always available. Saara never enters CAPTCHA/OTP/password/UPI PIN.")
    }
    val d = AlertDialog.Builder(this)
      .setTitle("Web Task")
      .setMessage(msg)
      .setPositiveButton(if (s.state == WebTaskState.RUNNING) "Pause" else "Resume") { _, _ ->
        val cur = WebTaskStore.get()
        if (cur.state == WebTaskState.RUNNING) {
          WebTaskStore.pause("Paused by user"); autoRunning = false; main.removeCallbacks(stepRunnable); refreshTaskButton()
        } else {
          WebTaskStore.resume(); refreshTaskButton(); scheduleStep(250)
        }
      }
      .setNegativeButton("Close", null)
      .setNeutralButton("Take over", null)
      .create()
    d.setOnShowListener {
      d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
        stopTaskManual(); d.dismiss()
      }
    }
    d.show()
  }

  private fun scheduleStep(delayMs: Long) {
    main.removeCallbacks(stepRunnable)
    main.postDelayed(stepRunnable, delayMs)
  }

  private fun maybeRunWebTaskStep() {
    val snap = WebTaskStore.get()
    if (snap.state != WebTaskState.RUNNING || autoRunning) { refreshTaskButton(); return }
    if (!::web.isInitialized) return
    autoRunning = true
    val idx = snap.stepIndex.coerceIn(0, (snap.steps.size - 1).coerceAtLeast(0))
    WebTaskStore.update(stepStatus = idx to "running", trace = "Running step ${idx + 1}: ${snap.steps.getOrNull(idx)?.title ?: ""}")
    refreshTaskButton()

    val js = "(function(){try{function vis(el){if(!el) return false;var r=el.getBoundingClientRect();var s=getComputedStyle(el);return r.width>0&&r.height>0&&s.visibility!='hidden'&&s.display!='none';}" +
      "var txt=(document.body?document.body.innerText:'')||'';" +
      "var inputs=[].slice.call(document.querySelectorAll('input,textarea,select')).filter(vis).map(function(e){return {tag:(e.tagName||'').toLowerCase(),type:(e.type||'').toLowerCase(),name:(e.name||''),id:(e.id||''),ph:(e.placeholder||''),aria:(e.getAttribute('aria-label')||''),val:(e.value||'').slice(0,40)};}).slice(0,20);" +
      "return JSON.stringify({title:document.title||'',url:location.href||'',text:txt.slice(0,5000),inputs:inputs});}catch(e){return JSON.stringify({title:'',url:location.href||'',text:'',inputs:[],err:String(e)});}})();"

    web.evaluateJavascript(js) { raw ->
      main.post {
        autoRunning = false
        val cur = WebTaskStore.get()
        if (cur.state != WebTaskState.RUNNING) { refreshTaskButton(); return@post }
        val json = try { JSONObject(unquoteJs(raw)) } catch (_: Exception) { JSONObject() }
        val text = (json.optString("text") + " " + json.optString("title")).lowercase()
        val pageUrl = json.optString("url").ifBlank { web.url.orEmpty() }
        val title = json.optString("title").take(120)
        WebTaskStore.update(url = pageUrl, extracted = "title" to title)
        extractCommonFields(json.optString("text"))

        val blockedReason = WebTaskGuard.detectHandoff(text)
        if (blockedReason.isNotBlank()) {
          WebTaskStore.handoff(blockedReason)
          refreshTaskButton()
          Toast.makeText(this, blockedReason, Toast.LENGTH_LONG).show()
          return@post
        }

        // If page has obvious sensitive inputs, fail closed.
        val inputs = json.optJSONArray("inputs")
        if (inputs != null) {
          for (i in 0 until inputs.length()) {
            val o = inputs.optJSONObject(i) ?: continue
            val sig = listOf(o.optString("type"), o.optString("name"), o.optString("id"), o.optString("ph"), o.optString("aria")).joinToString(" ").lowercase()
            if (WebTaskGuard.isSensitiveInputSig(sig)) {
              WebTaskStore.handoff("Sensitive input detected ($sig). Manual control required.")
              refreshTaskButton()
              Toast.makeText(this, "Sensitive input detected. Manual control required.", Toast.LENGTH_LONG).show()
              return@post
            }
          }
        }

        val curTitle = cur.steps.getOrNull(cur.stepIndex)?.title?.lowercase().orEmpty()
        // Bounded safe action: scroll/read for read/extract steps; otherwise pause for user command/input.
        if (curTitle.contains("read") || curTitle.contains("extract") || curTitle.contains("open") || curTitle.contains("find")) {
          web.evaluateJavascript("window.scrollBy(0, Math.floor(window.innerHeight*0.75)); 'scrolled';", null)
          WebTaskStore.update(stepStatus = cur.stepIndex to "done", trace = "Step ${cur.stepIndex + 1} done (read/extract)")
          advanceOrFinish()
          return@post
        }

        if (curTitle.contains("fill") || curTitle.contains("search") || curTitle.contains("enter") || curTitle.contains("consumer") || curTitle.contains("login") || curTitle.contains("captcha") || curTitle.contains("otp") || curTitle.contains("submit") || curTitle.contains("pay")) {
          WebTaskStore.pause("Waiting for user input/confirmation for: ${cur.steps.getOrNull(cur.stepIndex)?.title}")
          refreshTaskButton()
          return@post
        }

        // Default: mark done and advance.
        WebTaskStore.update(stepStatus = cur.stepIndex to "done", trace = "Step ${cur.stepIndex + 1} done")
        advanceOrFinish()
      }
    }
  }

  private fun extractCommonFields(text: String) {
    val t = text.replace("\n", " ").replace(Regex("\\s+"), " ").trim()
    fun grab(label: String, rx: Regex) { rx.find(t)?.groupValues?.getOrNull(1)?.trim()?.take(80)?.let { if (it.isNotBlank()) WebTaskStore.update(extracted = label to it) } }
    grab("amount", Regex("""(?i)(?:amount due|amount payable|total amount|payable|rs\.?|₹)\s*[:\-]?\s*([0-9,]+(?:\.[0-9]{1,2})?)"""))
    grab("due_date", Regex("""(?i)(?:due date|last date|pay by)\s*[:\-]?\s*([0-9]{1,2}[\/\-.][0-9]{1,2}[\/\-.][0-9]{2,4}|[0-9]{1,2}\s+[A-Za-z]{3,9}\s+[0-9]{2,4})"""))
    grab("consumer", Regex("""(?i)(?:consumer(?:\s+no\.?|\s+number|\s+id)?|consumer id)\s*[:\-]?\s*([A-Za-z0-9\/-]{4,30})"""))
  }

  private fun advanceOrFinish() {
    val cur = WebTaskStore.get()
    if (cur.state != WebTaskState.RUNNING) { refreshTaskButton(); return }
    val next = cur.stepIndex + 1
    if (next >= cur.steps.size) {
      WebTaskStore.complete("Web task finished. Review extracted info.")
      refreshTaskButton()
      return
    }
    WebTaskStore.update(stepIndex = next, trace = "Advance to step ${next + 1}")
    refreshTaskButton()
    val nextTitle = cur.steps.getOrNull(next)?.title?.lowercase().orEmpty()
    if (listOf("fill", "enter", "search", "consumer", "login", "captcha", "otp", "submit", "pay", "confirm").any { nextTitle.contains(it) }) {
      WebTaskStore.pause("Waiting for user input/command for: ${cur.steps.getOrNull(next)?.title}")
      refreshTaskButton()
    } else {
      scheduleStep(500)
    }
  }

  private fun unquoteJs(raw: String?): String {
    if (raw.isNullOrBlank() || raw == "null") return "{}"
    var s = raw.trim()
    if (s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length - 1)
    return s.replace("\\\\", "\\").replace("\\\"", "\"").replace("\\n", "\n").replace("\\u003C", "<").replace("\\u003E", ">")
  }

  private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

  override fun onBackPressed() {
    if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
  }

  override fun onNewIntent(intent: Intent?) {
    super.onNewIntent(intent)
    val i = intent ?: return
    val startUrl = i.getStringExtra("url").orEmpty()
    val goal = i.getStringExtra("goal").orEmpty()
    val taskId = i.getStringExtra("webTaskId").orEmpty()
    val existing = WebTaskStore.get()
    when {
      goal.isNotBlank() && startUrl.isNotBlank() -> { WebTaskStore.start(goal, startUrl, defaultSteps(goal, startUrl)); go(startUrl) }
      taskId.isNotBlank() && existing.id == taskId -> { if (startUrl.isNotBlank() && startUrl != web.url) go(startUrl) else refreshTaskButton(); if (WebTaskStore.get().state == WebTaskState.RUNNING) scheduleStep(300) }
      startUrl.isNotBlank() -> go(startUrl)
    }
    refreshTaskButton()
  }

  override fun onDestroy() {
    autoRunning = false
    main.removeCallbacks(stepRunnable)
    try { web.destroy() } catch (_: Exception) {}
    super.onDestroy()
  }
}
