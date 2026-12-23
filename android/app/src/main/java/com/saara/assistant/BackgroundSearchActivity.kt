package com.saara.assistant

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.*
import android.graphics.Color
import android.view.ViewGroup

class BackgroundSearchActivity : Activity() {
  private val main = Handler(Looper.getMainLooper())

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#111315")); setPadding(dp(16), dp(16), dp(16), dp(16)) }
    val title = TextView(this).apply { text = "Background Search"; textSize = 20f; setTextColor(Color.WHITE) }
    val sub = TextView(this).apply { text = "Headless web search & URL research (no foreground browser). Read-only with citations."; textSize = 13f; setTextColor(Color.parseColor("#B0B6BC")) }
    val q = EditText(this).apply { hint = "Search query or paste URL"; setHintTextColor(Color.parseColor("#8A9096")); setTextColor(Color.WHITE); setSingleLine(true) }
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val btnSearch = Button(this).apply { text = "Search" }
    val btnFetch = Button(this).apply { text = "Fetch URL" }
    row.addView(btnSearch, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(btnFetch, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val status = TextView(this).apply { text = "Ready"; textSize = 12f; setTextColor(Color.parseColor("#9CCC65")) }
    val out = TextView(this).apply { text = ""; textSize = 13f; setTextColor(Color.WHITE); setTextIsSelectable(true) }
    val scroll = ScrollView(this)
    scroll.addView(out)

    root.addView(title)
    root.addView(sub)
    root.addView(q, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    root.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    root.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
    setContentView(root)

    fun runTask(label: String, block: () -> String) {
      status.text = "$label..."
      btnSearch.isEnabled = false; btnFetch.isEnabled = false
      Thread {
        val result = try { block() } catch (e: Exception) { "error: ${e.message}" }
        main.post {
          status.text = "Done"
          out.text = result
          btnSearch.isEnabled = true; btnFetch.isEnabled = true
        }
      }.start()
    }

    btnSearch.setOnClickListener {
      val query = q.text?.toString()?.trim().orEmpty()
      if (query.isBlank()) { status.text = "Enter a query"; return@setOnClickListener }
      runTask("Searching in background") {
        val j = HeadlessResearcher.webResearch(this, query, 5)
        formatResearch(j)
      }
    }
    btnFetch.setOnClickListener {
      val url = q.text?.toString()?.trim().orEmpty()
      if (url.isBlank()) { status.text = "Enter a URL"; return@setOnClickListener }
      runTask("Fetching URL in background") {
        val r = HeadlessResearcher.fetchUrlContent(url, this, allowDomFallback = true)
        if (r.blockedReason.isNotBlank()) {
          "BLOCKED: ${r.blockedReason}\nURL: ${r.finalUrl}\nTitle: ${r.title}\n\nDo not fabricate. You can open this URL in Internal Browser for manual access."
        } else {
          "Title: ${r.title}\nURL: ${r.finalUrl}\n\n${r.text.take(8000)}"
        }
      }
    }

    val initial = intent?.getStringExtra("query").orEmpty()
    if (initial.isNotBlank()) { q.setText(initial); btnSearch.performClick() }
  }

  private fun formatResearch(j: org.json.JSONObject): String {
    val sb = StringBuilder()
    sb.append("Query: ").append(j.optString("query")).append("\n\n")
    if (!j.optBoolean("ok", false) && j.has("error")) sb.append("Error: ").append(j.optString("error")).append("\n\n")
    sb.append(j.optString("summary")).append("\n\nCitations:\n")
    val cites = j.optJSONArray("citations")
    if (cites != null) {
      for (i in 0 until cites.length()) {
        val c = cites.optJSONObject(i) ?: continue
        sb.append("- ").append(c.optString("title")).append(" — ").append(c.optString("url"))
        val b = c.optString("blocked"); if (b.isNotBlank()) sb.append(" [BLOCKED: ").append(b).append("]")
        sb.append('\n')
      }
    }
    return sb.toString().trim()
  }

  private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
