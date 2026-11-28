package com.saara.assistant

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class WebViewActivity : AppCompatActivity() {
  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val url = intent.getStringExtra("url")?.trim().orEmpty()
    val title = intent.getStringExtra("title")?.trim().orEmpty().ifBlank { "Saara Web" }
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF111214.toInt()) }
    val web = WebView(this)
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.settings.loadsImagesAutomatically = true
    web.settings.userAgentString = web.settings.userAgentString + " SaaraAssistant/1.0"
    web.webViewClient = WebViewClient()
    web.webChromeClient = WebChromeClient()
    web.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)

    val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
    val titleTv = TextView(this).apply { text = title.take(60); setTextColor(0xFFE3E3E3.toInt()); textSize = 14f }
    val chromeBtn = Button(this).apply { text = "Chrome"; isAllCaps = false; setOnClickListener { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web.url ?: url))) } catch (_: Exception) {} } }
    val closeBtn = Button(this).apply { text = "Close"; isAllCaps = false; setOnClickListener { finish() } }
    top.addView(titleTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    top.addView(chromeBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    top.addView(closeBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    root.addView(top)
    root.addView(web)

    val hint = TextView(this).apply {
      text = "Saara can help fill steps. Confirm before final submit/order/payment."
      textSize = 11f; setTextColor(0xFF9AA0A6.toInt()); setPadding(dp(8), dp(4), dp(8), dp(8))
    }
    root.addView(hint)
    setContentView(root)

    if (url.startsWith("http://") || url.startsWith("https://")) web.loadUrl(url)
    else { Toast.makeText(this, "Invalid URL", Toast.LENGTH_SHORT).show(); finish() }
  }

  override fun onBackPressed() {
    val web = (findViewById<LinearLayout>(android.R.id.content)?.getChildAt(0) as? LinearLayout)?.getChildAt(1) as? WebView
    if (web != null && web.canGoBack()) web.goBack() else super.onBackPressed()
  }

  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}