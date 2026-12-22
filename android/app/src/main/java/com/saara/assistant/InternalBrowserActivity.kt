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
  private val cmdRunnable = object : Runnable {
    override fun run() {
      try { processBrowserCommand() } catch (_: Exception) {}
      if (!isFinishing) main.postDelayed(this, 500)
    }
  }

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
    main.postDelayed(cmdRunnable, 500)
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

  private fun processBrowserCommand() {
    val cmd = BrowserControl.poll() ?: return
    val a = cmd.args
    when (cmd.action.lowercase()) {
      "open","navigate","open_url","search" -> {
        val q = a.optString("query").ifBlank { a.optString("q") }
        val rawUrl = a.optString("url").ifBlank { if (q.isNotBlank()) "https://www.google.com/search?q=" + android.net.Uri.encode(q) else "" }
        val url = when {
          rawUrl.startsWith("http://") || rawUrl.startsWith("https://") -> rawUrl
          rawUrl.contains(".") && !rawUrl.contains(" ") -> "https://$rawUrl"
          rawUrl.isNotBlank() -> "https://www.google.com/search?q=" + android.net.Uri.encode(rawUrl)
          else -> ""
        }
        if (url.isNotBlank()) { go(url); BrowserControl.setResult("navigated:$url") } else BrowserControl.setResult("error:url/query required")
      }
      "back" -> { if (web.canGoBack()) web.goBack(); BrowserControl.setResult("back") }
      "forward" -> { if (web.canGoForward()) web.goForward(); BrowserControl.setResult("forward") }
      "reload" -> { web.reload(); BrowserControl.setResult("reload") }
      "scroll" -> {
        val dir = a.optString("direction","down").lowercase()
        val amt = (a.optDouble("amount", 0.75).coerceIn(0.1, 3.0) * web.height).toInt()
        val dy = if (dir == "up") -amt else amt
        val dx = when(dir){ "left" -> -amt; "right" -> amt; else -> 0 }
        web.evaluateJavascript("window.scrollBy(${dx}, ${dy}); 'ok';", null)
        BrowserControl.setResult("scrolled $dir")
      }
      "zoom" -> {
        val mode = a.optString("mode", a.optString("direction","in")).lowercase()
        when (mode) { "in" -> web.zoomIn(); "out" -> web.zoomOut(); "reset" -> { web.settings.textZoom = 100 }; else -> web.zoomIn() }
        BrowserControl.setResult("zoom $mode")
      }
      "zoom_in" -> { web.zoomIn(); BrowserControl.setResult("zoom_in") }
      "zoom_out" -> { web.zoomOut(); BrowserControl.setResult("zoom_out") }
      "zoom_reset" -> { web.settings.textZoom = 100; BrowserControl.setResult("zoom_reset") }
      "tap_xy", "click_xy" -> {
        val x = a.optDouble("x", -1.0); val y = a.optDouble("y", -1.0)
        if (x < 0 || y < 0) { BrowserControl.setResult("error:x/y required"); return }
        val js = "(function(x,y){var el=document.elementFromPoint(x,y); if(!el) return 'no_element'; el.click(); return 'clicked:'+ (el.innerText||el.value||el.tagName||'').slice(0,40);})(${x},${y});"
        evalJs(js) { BrowserControl.setResult(it) }
      }
      "double_tap", "double_tap_xy" -> {
        val text = a.optString("text")
        if (text.isNotBlank()) {
          val q = JSONObject.quote(text)
          val js = "(function(t){t=t.toLowerCase();var els=[].slice.call(document.querySelectorAll('a,button,input,[role=button],*')); var el=els.find(function(e){return ((e.innerText||e.value||'').toLowerCase().trim())===t || ((e.innerText||e.value||'').toLowerCase().includes(t));}); if(!el) return 'not_found'; el.dispatchEvent(new MouseEvent('dblclick',{bubbles:true,cancelable:true,view:window})); el.click(); el.click(); return 'double_tapped';})(${q});"
          evalJs(js) { BrowserControl.setResult(it) }
        } else {
          val x = a.optDouble("x", web.width/2.0); val y = a.optDouble("y", web.height/2.0)
          val js = "(function(x,y){var el=document.elementFromPoint(x,y); if(!el) return 'no_element'; el.dispatchEvent(new MouseEvent('dblclick',{bubbles:true,cancelable:true,view:window,clientX:x,clientY:y})); return 'double_tapped';})(${x},${y});"
          evalJs(js) { BrowserControl.setResult(it) }
        }
      }
      "swipe" -> {
        val dir = a.optString("direction","up").lowercase()
        val amt = (a.optDouble("amount", 0.6).coerceIn(0.1, 2.0) * web.height).toInt()
        val (dx,dy) = when(dir){ "up" -> 0 to amt; "down" -> 0 to -amt; "left" -> amt to 0; "right" -> -amt to 0; else -> 0 to amt }
        web.evaluateJavascript("window.scrollBy(${dx},${dy}); 'ok';", null)
        BrowserControl.setResult("swiped $dir")
      }
      "click_text", "tap_text" -> {
        val t = a.optString("text").trim()
        if (t.isBlank()) { BrowserControl.setResult("error:text required"); return }
        val q = JSONObject.quote(t)
        val js = "(function(t){t=t.toLowerCase();function vis(el){var r=el.getBoundingClientRect();var s=getComputedStyle(el);return r.width>0&&r.height>0&&s.visibility!='hidden'&&s.display!='none';} var els=[].slice.call(document.querySelectorAll('a,button,input,textarea,[role=button],[onclick],label,summary')).filter(vis); var el=els.find(function(e){return ((e.innerText||e.value||e.getAttribute('aria-label')||'').toLowerCase().trim())===t;}) || els.find(function(e){return ((e.innerText||e.value||e.getAttribute('aria-label')||'').toLowerCase()).includes(t);}); if(!el) return 'not_found'; el.scrollIntoView({block:'center'}); el.click(); return 'clicked:'+ (el.innerText||el.value||el.tagName||'').slice(0,60);})(${q});"
        evalJs(js) { BrowserControl.setResult(it) }
      }
      "click_selector" -> {
        val sel = a.optString("selector").trim()
        if (sel.isBlank()) { BrowserControl.setResult("error:selector required"); return }
        val q = JSONObject.quote(sel)
        val js = "(function(s){try{var el=document.querySelector(s); if(!el) return 'not_found'; el.scrollIntoView({block:'center'}); el.click(); return 'clicked';}catch(e){return 'error:'+String(e);}})(${q});"
        evalJs(js) { BrowserControl.setResult(it) }
      }
      "type", "fill", "input", "set_value" -> {
        val textVal = a.optString("text", a.optString("value"))
        val label = a.optString("label").ifBlank { a.optString("hint") }
        val selector = a.optString("selector")
        val sig = "$selector $label".lowercase()
        if (WebTaskGuard.isSensitiveInputSig(sig)) { BrowserControl.setResult("blocked:sensitive field"); return }
        val sq = JSONObject.quote(selector)
        val lq = JSONObject.quote(label)
        val vq = JSONObject.quote(textVal)
        val js = "(function(sel,label,val){function vis(el){var r=el.getBoundingClientRect();var s=getComputedStyle(el);return r.width>0&&r.height>0&&s.visibility!='hidden'&&s.display!='none';} function isSens(el){var t=((el.type||'')+' '+(el.name||'')+' '+(el.id||'')+' '+(el.placeholder||'')+' '+(el.getAttribute('aria-label')||'')).toLowerCase(); return /(password|passcode|pin|otp|cvv|card.?number|cc-number|secret|2fa|upi)/.test(t);} var el=null; if(sel){try{el=document.querySelector(sel);}catch(e){}} if(!el && label){var ll=label.toLowerCase(); var els=[].slice.call(document.querySelectorAll('input,textarea,[contenteditable=true]')).filter(vis); el=els.find(function(e){var t=((e.placeholder||'')+' '+(e.name||'')+' '+(e.id||'')+' '+(e.getAttribute('aria-label')||'')).toLowerCase(); return t.includes(ll);}); if(!el){var labs=[].slice.call(document.querySelectorAll('label')).filter(vis); var lab=labs.find(function(e){return (e.innerText||'').toLowerCase().includes(ll);}); if(lab && lab.control) el=lab.control; }} if(!el){var els2=[].slice.call(document.querySelectorAll('input:not([type=hidden]):not([type=submit]):not([type=button]),textarea')).filter(vis); el=els2.find(function(e){return !isSens(e);}); } if(!el) return 'not_found'; if(isSens(el)) return 'blocked_sensitive'; el.focus(); if(el.isContentEditable){el.innerText=val;} else {el.value=val;} el.dispatchEvent(new Event('input',{bubbles:true})); el.dispatchEvent(new Event('change',{bubbles:true})); return 'typed';})(${sq},${lq},${vq});"
        evalJs(js) { BrowserControl.setResult(it) }
      }
      "press_key", "key" -> {
        val key = a.optString("key","Enter")
        val js = when (key.lowercase()) {
          "enter" -> "(function(){var el=document.activeElement||document.body; ['keydown','keypress','keyup'].forEach(function(t){el.dispatchEvent(new KeyboardEvent(t,{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));}); if(el && el.form) try{el.form.submit();}catch(e){} return 'enter';})();"
          "tab" -> "(function(){var f=[].slice.call(document.querySelectorAll('a,button,input,select,textarea,[tabindex]')).filter(function(el){var r=el.getBoundingClientRect();return r.width>0&&r.height>0;}); var i=f.indexOf(document.activeElement); var n=f[(i+1)%Math.max(1,f.length)]; if(n){n.focus();n.scrollIntoView({block:'center'});} return n?'tab':'no_focusable';})();"
          "backspace" -> "(function(){var el=document.activeElement; if(!el) return 'no_focus'; if('value' in el){el.value=(el.value||'').slice(0,-1); el.dispatchEvent(new Event('input',{bubbles:true})); return 'backspace';} return 'not_input';})();"
          "escape","esc" -> "(function(){var el=document.activeElement||document.body; el.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',code:'Escape',keyCode:27,bubbles:true})); return 'escape';})();"
          else -> "(function(){return 'unsupported_key';})();"
        }
        evalJs(js) { BrowserControl.setResult(it) }
      }
      "tab" -> {
        evalJs("(function(){var f=[].slice.call(document.querySelectorAll('a,button,input,select,textarea,[tabindex]')).filter(function(el){var r=el.getBoundingClientRect();return r.width>0&&r.height>0;}); var i=f.indexOf(document.activeElement); var n=f[(i+1)%Math.max(1,f.length)]; if(n){n.focus();n.scrollIntoView({block:'center'});} return n?'tab':'no_focusable';})();") { BrowserControl.setResult(it) }
      }
      "extract" -> {
        val mode = a.optString("mode","text").lowercase()
        val js = when (mode) {
          "links" -> "(function(){return JSON.stringify([].slice.call(document.querySelectorAll('a[href]')).map(function(a){return {text:(a.innerText||'').trim().slice(0,80),href:a.href};}).filter(function(x){return x.text||x.href;}).slice(0,40));})();"
          "forms" -> "(function(){return JSON.stringify([].slice.call(document.querySelectorAll('input,textarea,select')).map(function(e){return {tag:e.tagName.toLowerCase(),type:(e.type||'').toLowerCase(),name:e.name||'',id:e.id||'',ph:e.placeholder||'',label:(e.getAttribute('aria-label')||'')};}).slice(0,60));})();"
          else -> "(function(){return JSON.stringify({title:document.title||'',url:location.href||'',text:(document.body?document.body.innerText:'').replace(/\\s+/g,' ').trim().slice(0,4000)});})();"
        }
        evalJs(js) { BrowserControl.setResult(it) }
      }
      "get_state","state","status" -> {
        val js = "(function(){return JSON.stringify({title:document.title||'',url:location.href||'',ready:document.readyState||''});})();"
        evalJs(js) { BrowserControl.setResult(it) }
      }
      "wait" -> { BrowserControl.setResult("waited") }
      else -> {
        BrowserControl.setResult("unknown_browser_action:${cmd.action}")
      }
    }
    BrowserControl.setPage(web.url ?: BrowserControl.pageUrl(), web.title ?: BrowserControl.pageTitle())
  }

  private fun evalJs(js: String, cb: (String) -> Unit) {
    try {
      web.evaluateJavascript(js) { raw -> main.post { cb(unquoteJs(raw)) } }
    } catch (e: Exception) { cb("error:${e.message}") }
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
