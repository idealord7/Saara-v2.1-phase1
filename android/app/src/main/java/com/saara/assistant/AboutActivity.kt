package com.saara.assistant

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.graphics.Color
import org.json.JSONObject

class AboutActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#111315")); setPadding(dp(16), dp(16), dp(16), dp(16)) }
    val scroll = ScrollView(this)
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    scroll.addView(col)
    root.addView(scroll)
    setContentView(root)

    fun h(t: String) = TextView(this).apply { text = t; textSize = 16f; setTextColor(Color.WHITE); setPadding(0, dp(10), 0, dp(4)) }
    fun p(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(Color.parseColor("#C7CCD1")); setPadding(0, dp(2), 0, dp(2)) }

    val version = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown" } catch (_: Exception) { "unknown" }
    val versionCode = try { val pi = packageManager.getPackageInfo(packageName, 0); if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong() } catch (_: Exception) { -1L }
    col.addView(TextView(this).apply { text = "About Saara"; textSize = 22f; setTextColor(Color.WHITE) })
    col.addView(p("Saara Assistant (com.saara.assistant)"))

    col.addView(h("Version"))
    col.addView(p("Version: $version ($versionCode)"))
    col.addView(p("Branch: fix/firebase-data"))
    col.addView(p("Package: $packageName"))

    col.addView(h("Brain / Connector Summary"))
    val st = try { DualBrainCoordinator.runtimeStatus(this) } catch (_: Exception) { JSONObject() }
    col.addView(p("Brain A key: ${if (st.optBoolean("brainAKeySet")) "set" else "not set"}"))
    col.addView(p("Brain B key: ${if (st.optBoolean("brainBKeySet")) "set" else "not set"}"))
    col.addView(p("Last brain used: ${st.optString("lastBrainUsed", "-")}"))
    col.addView(p("Last model: ${st.optString("lastModelUsed", "-")} (${st.optString("lastModelBrain", "-")})"))
    val sheets = try { ConnectorRegistry.get("google_sheets")?.isConfigured(this) == true } catch (_: Exception) { false }
    col.addView(p("Google Sheets connector: ${if (sheets) "configured" else "not configured"}"))
    col.addView(p("Background search: ready (headless)"))

    col.addView(h("Safety & Privacy"))
    col.addView(p("• Payment/sensitive actions are fail-closed and require explicit confirmation where enabled."))
    col.addView(p("• Saara does not capture/bypass PINs, OTPs, passwords, or biometrics."))
    col.addView(p("• Secure/FLAG_SECURE screens pause for manual control."))
    col.addView(p("• Headless research is read-only; blocked/login/CAPTCHA pages are reported, not fabricated."))
    col.addView(p("• Connector secrets are stored in secure prefs and redacted from logs."))
  }

  private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
