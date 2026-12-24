package com.saara.assistant
import android.Manifest
import android.content.Intent
import android.os.PowerManager
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.provider.ContactsContract
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity() {
  companion object { @Volatile var visible = false; private const val ASSISTANT_START_ACTION = "custom.actions.intent.START_SAARA"; private const val SAARA_SCHEME = "saara"; private const val SAARA_DEEP_LINK_HOST = "start"; private const val ASSISTANT_COMMAND = "saara_command" }

  private var BG = 0xFF131314.toInt(); private var SURF = 0xFF1E1F20.toInt(); private var SURF2 = 0xFF2A2C2E.toInt()
  private var TXT = 0xFFE3E3E3.toInt(); private var SUB = 0xFF9AA0A6.toInt(); private var ACC = 0xFF4FA3F7.toInt(); private var ACC2 = 0xFF1A73E8.toInt()
  private var GOOD = 0xFF81C995.toInt(); private var WARN = 0xFFFDD663.toInt(); private var BAD = 0xFFF28B82.toInt(); private var LINE = 0xFF3C4043.toInt()

  private fun applyTheme() {
    val light = Prefs.plain(this).getString("ui_theme", "dark") == "light"
    if (light) {
      BG = 0xFFF4F6FB.toInt(); SURF = 0xFFFFFFFF.toInt(); SURF2 = 0xFFEAEFF7.toInt()
      TXT = 0xFF1F2937.toInt(); SUB = 0xFF6B7280.toInt(); ACC = 0xFF4F7DF3.toInt(); ACC2 = 0xFF3B6FE0.toInt()
      GOOD = 0xFF2E7D5B.toInt(); WARN = 0xFFB7791F.toInt(); BAD = 0xFFD9534F.toInt(); LINE = 0xFFD7DEEA.toInt()
    } else {
      BG = 0xFF131314.toInt(); SURF = 0xFF1E1F20.toInt(); SURF2 = 0xFF2A2C2E.toInt()
      TXT = 0xFFE3E3E3.toInt(); SUB = 0xFF9AA0A6.toInt(); ACC = 0xFF4FA3F7.toInt(); ACC2 = 0xFF1A73E8.toInt()
      GOOD = 0xFF81C995.toInt(); WARN = 0xFFFDD663.toInt(); BAD = 0xFFF28B82.toInt(); LINE = 0xFF3C4043.toInt()
    }
  }

  private val updaters = ArrayList<() -> Unit>()
  private val settingsUpdaters = ArrayList<() -> Unit>()
  private val pages = ArrayList<View>()
  private val navItems = ArrayList<Pair<TextView, TextView>>()
  private var curTab = 0
  private lateinit var statusTv: TextView
  private lateinit var startBtn: TextView
  private var drawerView: View? = null
  private var drawerScrim: View? = null
  private lateinit var chatList: LinearLayout
  private lateinit var chatScroll: ScrollView
  private lateinit var emptyView: View
  private lateinit var muteChip: TextView
  private lateinit var camChip: TextView
  private lateinit var flipChip: TextView
  private lateinit var photoChip: TextView
  private lateinit var screenChip: TextView
  private lateinit var learnBox: LinearLayout
  private lateinit var shopBox: LinearLayout
  private var learnSearchQuery = ""
  private var learnFilter = "All"
  private val learnSelectedFactIds = linkedSetOf<Long>()
  private val learnSelectedRuleIds = linkedSetOf<Long>()
  private val learnSelectedBehaviorIds = linkedSetOf<Long>()
  private val learnCollapsed = hashSetOf<String>()
  private val learnFilterChips = linkedMapOf<String, TextView>()
  private lateinit var taskBox: LinearLayout
  private lateinit var contactsBox: LinearLayout
  private lateinit var contactsSearch: EditText
  private var settingsRoot: LinearLayout? = null
  private var settingsScroll: ScrollView? = null
  private var settingsContent: LinearLayout? = null
  private var settingsSearchInput: EditText? = null
  private var lastSettingsRebuild = 0L
  private var settingsSearchQuery = ""
  private var settingsSearchVisible = true
  private var settingsSuggestionsBox: LinearLayout? = null
  private var settingsCategory = "All"
  private var wakePhrasesCollapsed = true
  private val settingsCategoryOrder = listOf("All", "Features", "Task Graph & Audit", "Connections", "Background Search", "App UI Rules", "Permissions & Access", "AI & Models", "Voice & Wake", "Screen & Automation", "Auto-Reply & Rules", "Memory & Data", "Power & Battery", "Persona & Companion", "Appearance")
  private val settingsCategoryChips = LinkedHashMap<String, TextView>()
  private val shown = HashMap<Long, TextView>()
  private var lastId = 0L
  private var firstId = Long.MAX_VALUE
  private var noMore = false
  private var loadingOlder = false
  private var pendingStart = false
  private var pendingCam = false
  private var assistantLaunch = false
  private var pendingAssistantText: String? = null
  private var pendingAssistantWake = false
  private var camFront = false
  private var photoCaptureUri: Uri? = null
  private var guideCaptureUri: Uri? = null
  private var pendingDictation = false
  private var lastToggle = 0L

  private data class PendingAttachment(
    val kind: String, // image, pdf, file, url
    val name: String,
    val uri: Uri? = null,
    val url: String? = null,
    val mime: String? = null
  )
  private val pendingAttachments = ArrayList<PendingAttachment>()
  private var attachmentsRow: LinearLayout? = null
  private var composerInput: EditText? = null
  private var replyBanner: LinearLayout? = null
  private var replyBannerText: TextView? = null
  private var composerSendBtn: TextView? = null
  private var composerDictateBtn: TextView? = null
  @Volatile private var activeChatReference: String = ""
  @Volatile private var lastChatReferenceTitle: String = ""
  private var lastChatReferenceAtts: List<PendingAttachment> = emptyList()
  private val fetchedModels = ArrayList<String>()
  // Contact provider I/O must never run on Android's main/UI thread.
  private val contactsExecutor = Executors.newSingleThreadExecutor()
  private val contactsHandler = Handler(Looper.getMainLooper())
  private val contactsGeneration = AtomicInteger(0)
  private val contactsDebounce = Runnable { loadContactsInBackground() }
  private val knowledgeExecutor = Executors.newSingleThreadExecutor()
  private val busListener: () -> Unit = { try { refresh() } catch (_: Exception) {} }

  // ---------- small UI helpers ----------
  private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()
  private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
  private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
  private fun bg(color: Int, r: Int = 16) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }
  private fun tv(t: String, size: Float = 14f, color: Int = TXT, bold: Boolean = false): TextView {
    val v = TextView(this); v.text = t; v.textSize = size; v.setTextColor(color)
    if (bold) v.setTypeface(v.typeface, Typeface.BOLD)
    return v
  }
  private fun btn(label: String, color: Int = ACC2, f: () -> Unit): Button {
    val b = Button(this); b.text = label; b.isAllCaps = false; b.setTextColor(Color.WHITE); b.background = bg(color, 22)
    b.setOnClickListener { f() }
    return b
  }
  private fun smallBtn(label: String, color: Int = SURF2, f: () -> Unit): Button {
    val b = Button(this); b.text = label; b.isAllCaps = false; b.textSize = 11f
    b.minHeight = 0; b.minimumHeight = 0; b.minWidth = 0; b.minimumWidth = 0
    b.setPadding(dp(10), dp(5), dp(10), dp(5)); b.setTextColor(Color.WHITE); b.background = bg(color, 12)
    b.setOnClickListener { f() }
    return b
  }
  private fun chip(label: String, f: () -> Unit): TextView {
    val t = tv(label, 13f); t.setPadding(dp(14), dp(8), dp(14), dp(8)); t.background = bg(SURF2, 18); t.gravity = Gravity.CENTER
    t.setOnClickListener { f() }
    return t
  }
  private fun card(parent: LinearLayout, padH: Int = 16, padV: Int = 14, topMargin: Int = 12, radius: Int = 20): LinearLayout {
    val c = LinearLayout(this)
    c.orientation = LinearLayout.VERTICAL; c.background = bg(SURF, radius); c.setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
    val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(topMargin)
    parent.addView(c, lp)
    return c
  }
  private fun edit(hint: String, pw: Boolean = false): EditText {
    val e = EditText(this); e.hint = hint; e.setTextColor(TXT); e.setHintTextColor(0xFF6F7580.toInt()); e.textSize = 14f
    if (pw) e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    return e
  }
  private fun gap(parent: LinearLayout, h: Int = 8) { parent.addView(View(this), LinearLayout.LayoutParams(1, dp(h))) }
  private fun page(): Pair<ScrollView, LinearLayout> {
    val sv = ScrollView(this); sv.setBackgroundColor(BG)
    val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL; root.setPadding(dp(16), dp(8), dp(16), dp(24))
    sv.addView(root); return sv to root
  }
  private fun heading(parent: LinearLayout, t: String, sub: String = "") {
    val h = tv(t, 22f, bold = true); h.setPadding(0, dp(10), 0, 0); parent.addView(h)
    if (sub.isNotEmpty()) parent.addView(tv(sub, 13f, SUB))
  }
  private fun hhmm(ms: Long) = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(ms))
  private fun money(v: Double) = "₹" + (if (v == Math.floor(v)) v.toLong().toString() else "%.2f".format(v))

  private fun a11yOn(): Boolean {
    val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    return s.contains(packageName)
  }
  private fun notifOn() = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
  private fun svc(a: String) = Intent(this, VoiceService::class.java).setAction(a)

  private fun isAssistantLaunch(i: Intent?): Boolean {
    if (i == null) return false
    val action = i.action
    if (action == Intent.ACTION_ASSIST || action == Intent.ACTION_VOICE_COMMAND || action == ASSISTANT_START_ACTION) return true
    if (action == Intent.ACTION_VIEW) {
      val d = i.data ?: return false
      return d.scheme?.lowercase() == SAARA_SCHEME && d.host == SAARA_DEEP_LINK_HOST
    }
    return false
  }

  private fun handleIntentActions(i: Intent?) {
    if (i == null) return
    if (i.getBooleanExtra("finish_all", false)) {
      i.removeExtra("finish_all")
      try { finishAffinity() } catch (_: Exception) {}
      finishAndRemoveTask()
      return
    }
    if (i.getBooleanExtra("request_screen_share", false)) {
      i.removeExtra("request_screen_share")
      window.decorView.post { toggleScreen() }
    }
    val action = i.action
    if (action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE) {
      // Avoid re-processing the same share on config changes.
      if (i.getBooleanExtra("saara_share_handled", false)) return
      i.putExtra("saara_share_handled", true)
      handleSharedTeachIntent(i)
    }
  }

  private fun startAssistantFlow(i: Intent? = null) {
    val cmd = i?.let { it.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { s -> s.isNotEmpty() } ?: it.getStringExtra(VoiceService.ASSISTANT_COMMAND)?.trim()?.takeIf { s -> s.isNotEmpty() } }
    if (cmd != null) pendingAssistantText = cmd
    pendingAssistantWake = true
    if (!has(Manifest.permission.RECORD_AUDIO)) {
      pendingStart = true
      requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)
      return
    }
    startSaara()
  }

  // ---------- screen skeleton ----------
  override fun onCreate(b: Bundle?) {
    try {
      super.onCreate(b)
      // User-requested: remove mic-blocking privacy settings that reduce hearing; keep clipboard access enabled.
      try { Prefs.plain(this).edit().putBoolean("f_only_user_voice", false).putBoolean("f_voice_verify_all", false).putBoolean("f_bubble_mic_gate", false).putBoolean("f_voice_reject_media", false).putBoolean("f_clipboard", true).apply() } catch (_: Exception) {}
      if (intent?.getBooleanExtra("finish_all", false) == true) {
        handleIntentActions(intent)
        return
      }
      assistantLaunch = isAssistantLaunch(intent)
      onCreateInner(b)
      if (assistantLaunch) { assistantLaunch = false; startAssistantFlow(intent) }
      handleIntentActions(intent)
    } catch (t: Throwable) {
      Crash.save(this, t, "MainActivity.onCreate")
      throw t
    }
  }

  override fun onNewIntent(intent: Intent?) {
    super.onNewIntent(intent)
    setIntent(intent)
    assistantLaunch = isAssistantLaunch(intent)
    if (assistantLaunch) startAssistantFlow(intent)
    handleIntentActions(intent)
  }

  private fun onCreateInner(b: Bundle?) {
    try {
      Bus.init(this); migrateFacts(this)
      applyTheme()
      window.statusBarColor = BG; window.navigationBarColor = SURF
      val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL; root.setBackgroundColor(BG)

    // top bar: menu, logo, name + status, start/stop
    val top = LinearLayout(this); top.gravity = Gravity.CENTER_VERTICAL; top.setPadding(dp(16), dp(34), dp(16), dp(8))
    val menuBtn = tv("☰", 22f, TXT, true); menuBtn.setPadding(dp(4), dp(4), dp(12), dp(4))
    menuBtn.setOnClickListener { toggleDrawer(true) }
    top.addView(menuBtn)
    val logo = ImageView(this); logo.setImageResource(R.drawable.logo_symbol); logo.scaleType = ImageView.ScaleType.CENTER_CROP
    logo.background = bg(0xFFF8FAF9.toInt(), 20); logo.clipToOutline = true
    top.addView(logo, LinearLayout.LayoutParams(dp(40), dp(40)))
    val names = LinearLayout(this); names.orientation = LinearLayout.VERTICAL; names.setPadding(dp(12), 0, 0, 0)
    names.addView(tv("Saara", 20f, bold = true)); statusTv = tv("Stopped", 12f, SUB); names.addView(statusTv)
    top.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
    startBtn = tv("Start", 14f, Color.WHITE, true); startBtn.setPadding(dp(18), dp(9), dp(18), dp(9)); startBtn.setOnClickListener { toggle() }
    top.addView(startBtn)
    root.addView(top)

    val frame = FrameLayout(this)
    root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
    pages.add(buildChat()); pages.add(buildLearning()); pages.add(buildAutomation()); pages.add(buildSettings())
    pages.forEach { frame.addView(it, FrameLayout.LayoutParams(-1, -1)) }

    // bottom navigation
    val nav = LinearLayout(this); nav.setBackgroundColor(SURF); nav.setPadding(0, dp(6), 0, dp(6))
    val items = listOf("💬" to "Chat", "🧠" to "Learning", "⏰" to "Tasks", "⚙️" to "Settings")
    items.forEachIndexed { i, (e, l) ->
      val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL; col.gravity = Gravity.CENTER
      val ic = tv(e, 20f); ic.gravity = Gravity.CENTER; val lb = tv(l, 11f, SUB); lb.gravity = Gravity.CENTER
      col.addView(ic); col.addView(lb); navItems.add(ic to lb)
      col.setOnClickListener { select(i) }
      nav.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
    }
    root.addView(nav)
    select(0)

    // simple drawer overlay
    val scrim = View(this).apply { setBackgroundColor(0x88000000.toInt()); visibility = View.GONE; setOnClickListener { toggleDrawer(false) } }
    val drawer = ScrollView(this).apply { setBackgroundColor(SURF); visibility = View.GONE; isClickable = true }
    val drawerContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(40), dp(16), dp(24)) }
    drawer.addView(drawerContent)
    buildDrawerContent(drawerContent)
    val overlay = FrameLayout(this)
    overlay.addView(scrim, FrameLayout.LayoutParams(-1, -1))
    val dw = (resources.displayMetrics.widthPixels * 0.82f).toInt().coerceAtMost(dp(340))
    overlay.addView(drawer, FrameLayout.LayoutParams(dw, -1))
    (root.parent as? android.view.ViewGroup)?.removeView(root)
    val shell = FrameLayout(this)
    shell.addView(root, FrameLayout.LayoutParams(-1, -1))
    shell.addView(overlay, FrameLayout.LayoutParams(-1, -1))
    setContentView(shell)
    drawerView = drawer; drawerScrim = scrim
    } catch (t: Throwable) {
      Crash.save(this, t, "MainActivity.onCreateInner")
      try { android.app.AlertDialog.Builder(this).setTitle("Saara startup error").setMessage(t.stackTraceToString().take(2000)).setPositiveButton("OK", null).show() } catch (_: Exception) {}
    }
  }

  private fun select(i: Int) {
    curTab = i
    pages.forEachIndexed { k, p -> p.visibility = if (k == i) View.VISIBLE else View.GONE }
    navItems.forEachIndexed { k, (ic, lb) -> lb.setTextColor(if (k == i) ACC else SUB); ic.alpha = if (k == i) 1f else 0.6f }
    when (i) { 1 -> { rebuildLearning() }; 2 -> rebuildTasks(); 3 -> { rebuildSettings(force = true); refresh() } }
  }

  private fun showRestrictedSettingsHelp() {
    fun buildStatusView(): Pair<LinearLayout, () -> Unit> {
      val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(4)) }
      val title = tv("Why this is needed", 13f, TXT, true)
      val expl = tv("On Android 13+ sideloaded/non-Play builds, Android may block Accessibility from being enabled until you allow restricted settings for Saara in App Info. This is an Android safety gate. Saara cannot bypass it automatically.", 12f, SUB)
      val statusTitle = tv("Live status", 13f, TXT, true)
      val statusBody = tv("", 12f, SUB)
      val hint = tv("", 12f, WARN)
      box.addView(title); box.addView(expl)
      box.addView(statusTitle, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(12) })
      box.addView(statusBody); box.addView(hint)
      val refresh = {
        val st = RestrictedSettingsSupport.status(a11yOn(), Settings.canDrawOverlays(this), android.os.Build.VERSION.SDK_INT)
        statusBody.text = "Accessibility enabled: ${st.accessibilityEnabled}\nOverlay granted: ${st.overlayGranted}\nRestricted settings likely blocked: ${st.restrictedSettingsLikelyBlocked}"
        hint.text = st.summary
      }
      refresh()
      return box to refresh
    }

    val (view, refresh) = buildStatusView()
    val d = AlertDialog.Builder(this)
      .setTitle("Grant Restricted Permission")
      .setView(view)
      .setPositiveButton("Re-check", null)
      .setNegativeButton("Close", null)
      .setNeutralButton("App Info", null)
      .create()
    d.setOnShowListener {
      d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { refresh(); toast("Status refreshed") }
      d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
        try { startActivity(Intent(RestrictedSettingsSupport.appDetailsAction(), Uri.parse(RestrictedSettingsSupport.appDetailsUri(packageName))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast("App Info unavailable") }
      }
    }
    d.show()
    // Add extra actions below standard buttons using a follow-up action bar in the view.
    val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
    actions.addView(btn("Open Accessibility Settings", SURF2) {
      try { startActivity(Intent(RestrictedSettingsSupport.accessibilityAction()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast("Accessibility settings unavailable") }
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    actions.addView(btn("Copy ADB / Shizuku helper", SURF2) {
      try {
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Saara restricted settings helper", RestrictedSettingsSupport.adbHelperText(packageName)))
        toast("Helper copied")
      } catch (_: Exception) { toast("Copy failed") }
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    view.addView(actions)
  }

  // ---------- CHAT ----------
  private fun showDiagnosticsDialog() {
    val lines = Bus.diagSnapshot(120)
    val msg = if (lines.isEmpty()) "No diagnostics captured yet." else lines.joinToString("\n")
    val sv = ScrollView(this)
    val tv = tv(msg, 11f, TXT)
    tv.setPadding(dp(16), dp(12), dp(16), dp(12))
    tv.setTextIsSelectable(true)
    sv.addView(tv)
    AlertDialog.Builder(this).setTitle("Diagnostics (debug)").setView(sv)
      .setPositiveButton("Close", null)
      .setNeutralButton("Copy") { _, _ ->
        val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("saara-diagnostics", msg))
        Toast.makeText(this, "Diagnostics copied", Toast.LENGTH_SHORT).show()
      }
      .show()
  }

  private fun toggleDrawer(show: Boolean) {
    drawerView?.visibility = if (show) View.VISIBLE else View.GONE
    drawerScrim?.visibility = if (show) View.VISIBLE else View.GONE
  }

  private fun drawerSection(parent: LinearLayout, title: String) {
    parent.addView(tv(title, 11f, SUB, true).apply { setPadding(0, dp(10), 0, dp(6)) })
  }
  private fun drawerRow(parent: LinearLayout, icon: String, title: String, sub: String, onClick: () -> Unit) {
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = bg(SURF2, 14); setPadding(dp(12), dp(10), dp(12), dp(10)) }
    row.addView(tv(icon, 18f), LinearLayout.LayoutParams(dp(28), -2))
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    col.addView(tv(title, 14f, TXT, true))
    col.addView(tv(sub, 11f, SUB))
    row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
    row.addView(tv("›", 18f, SUB))
    row.setOnClickListener { toggleDrawer(false); onClick() }
    val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(8)
    parent.addView(row, lp)
  }

  private fun buildDrawerContent(parent: LinearLayout) {
    val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val logo = ImageView(this); logo.setImageResource(R.drawable.logo_symbol); logo.scaleType = ImageView.ScaleType.CENTER_CROP
    logo.background = bg(0xFFF8FAF9.toInt(), 20); logo.clipToOutline = true
    head.addView(logo, LinearLayout.LayoutParams(dp(44), dp(44)))
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12),0,0,0) }
    col.addView(tv("Saara Assistant", 18f, TXT, true))
    col.addView(tv(if (Bus.assistantOn) "Online • Ready" else "Offline", 12f, if (Bus.assistantOn) GOOD else SUB))
    head.addView(col, LinearLayout.LayoutParams(0,-2,1f))
    val bell = tv("🔔", 18f); bell.setPadding(dp(8), dp(8), dp(8), dp(8)); bell.setOnClickListener { toggleDrawer(false); showDiagnosticsDialog() }
    head.addView(bell)
    parent.addView(head)
    parent.addView(View(this).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(12); bottomMargin = dp(8) })

    drawerSection(parent, "QUICK ACTIONS")
    drawerRow(parent, "🧾", "Terminal / Logs", "Diagnostics and runtime logs", { showDiagnosticsDialog() })
    drawerRow(parent, "🌐", "Browser / Web", "Internal browser, web tasks, research", { toggleDrawer(false); startActivity(Intent(this, InternalBrowserActivity::class.java)) })
    drawerRow(parent, "🔌", "Connection", "Connectors: Sheets, GitHub, Meta & APIs", { openSettingsCategory("Connections") })
    drawerRow(parent, "🔎", "Background Search", "Headless web search & URL research", { openBackgroundSearchScreen() })

    drawerSection(parent, "SYSTEM")
    drawerRow(parent, "🔓", "Grant Restricted Permission", "Fix Android restricted-settings block for Accessibility", { toggleDrawer(false); showRestrictedSettingsHelp() })
    drawerRow(parent, "⚙️", "Settings", "All grouped settings", { select(3) })

    drawerSection(parent, "MORE")
    drawerRow(parent, "ℹ️", "About", "Version and app info", { openAboutScreen() })
  }

  private fun openSettingsCategory(cat: String) {
    settingsCategory = cat
    select(3)
    paintSettingsCategoryChips()
    rebuildSettings(force = true, keepScroll = false)
  }

  private fun openBackgroundSearchScreen() {
    try { startActivity(Intent(this, BackgroundSearchActivity::class.java)) } catch (_: Exception) { toast("Background Search unavailable") }
  }

  private fun openAboutScreen() {
    try { startActivity(Intent(this, AboutActivity::class.java)) } catch (_: Exception) { toast("About unavailable") }
  }

  private fun featureDestination(title: String): String? = when (title) {
    "Live voice conversation", "Wake word + always-ready mode", "Speak-while-listening", "Voice language control" -> "cat:Voice & Wake"
    "Resume last task", "Task queue/checkpoint/resume", "Task graph state" -> "cat:Task Graph & Audit"
    "Floating bubble controls", "Edge dock behavior", "Bubble status emojis" -> "cat:Screen & Automation"
    "Incoming call voice control" -> "cat:Voice & Wake"
    "Screen understanding", "Fast UI actions", "Game-grade gestures", "Smart form autofill", "Clipboard read/write", "OCR / ScreenAsk", "Screen QR/Barcode scan", "Overlay labels on/off", "System controls", "Unified hit-map", "Live numbered markers" -> "cat:Screen & Automation"
    "Dual Brain (A/B)", "Model routing/fallback", "Best-effort execution", "Context-to-action routing", "Capability self-awareness" -> "cat:AI & Models"
    "Web assist", "Auto research/compare" -> "screen:background_search"
    "Guide learning", "Skill/Playbook store (no-code)" -> "tab:1"
    "Structured export / table inspect" -> "cat:Memory & Data"
    "Background Search" -> "screen:background_search"
    "Connection manager", "Google Sheets connector", "Background connector framework" -> "cat:Connections"
    "Daily briefing" -> "cat:Memory & Data"
    "Tasks & reminders", "Call notes + follow-up" -> "tab:2"
    "Memory" -> "cat:Memory & Data"
    "Camera Vision" -> "screen:camera_vision"
    "Guidance hints" -> "cat:Screen & Automation"
    "Screen share" -> "cat:Screen & Automation"
    "Notification auto-reply" -> "cat:Auto-Reply & Rules"
    "Automation rules" -> "cat:Auto-Reply & Rules"
    "Calls/SMS/app actions" -> "cat:Permissions & Access"
    "Action audit log", "Export/Copy/Clear audit", "Per-app UI telemetry" -> "cat:Task Graph & Audit"
    "Per-app UI rules" -> "cat:App UI Rules"
    "Payment/sensitive gate", "Secret protection", "Secure screen handling", "Redacted logs" -> "cat:Screen & Automation"
    "Device handoff (foundation)", "More coming" -> "cat:Memory & Data"
    "100% accuracy capture rule" -> "cat:Screen & Automation"
    "Voice language control" -> "cat:Voice & Wake"
    else -> "cat:All"
  }

  private fun featureStatusText(title: String): String = when (title) {
    "Connection manager" -> if (ConnectorRegistry.get("google_sheets")?.isConfigured(this) == true) "Status: Google Sheets configured" else "Status: not configured"
    "Google Sheets connector" -> if (ConnectorRegistry.get("google_sheets")?.isConfigured(this) == true) "Status: configured" else "Status: not configured"
    "Background Search" -> "Status: ready (headless)"
    "Screen QR/Barcode scan" -> if (Prefs.on(this, "f_qr_scan", false)) "Status: enabled" else "Status: off (open to enable)"
    "Overlay labels on/off" -> if (Prefs.on(this, "f_overlay_labels", true)) "Status: on" else "Status: off"
    "Live numbered markers" -> if (Prefs.on(this, "f_marker_overlay", false)) "Status: on" else "Status: off"
    "Incoming call voice control" -> if (Prefs.on(this, "f_call_voice_control", true)) "Status: on" else "Status: off"
    "Payment/sensitive gate" -> if (Prefs.on(this, "f_allow_payment_sensitive", false)) "Status: enabled (gated)" else "Status: off (safe default)"
    else -> "Status: available"
  }

  private fun openFeatureDestination(dest: String) {
    when {
      dest == "screen:background_search" -> openBackgroundSearchScreen()
      dest == "screen:camera_vision" -> { try { startActivity(Intent(this, CameraVisionActivity::class.java)) } catch (_: Exception) { openSettingsCategory("Screen & Automation") } }
      dest.startsWith("cat:") -> openSettingsCategory(dest.removePrefix("cat:"))
      dest.startsWith("tab:") -> { val idx = dest.removePrefix("tab:").toIntOrNull() ?: 0; select(idx) }
      else -> openSettingsCategory("All")
    }
  }

  private fun buildChat(): View {
    val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setBackgroundColor(BG)
    val fr = FrameLayout(this)
    chatScroll = ScrollView(this)
    chatList = LinearLayout(this); chatList.orientation = LinearLayout.VERTICAL; chatList.setPadding(dp(14), dp(8), dp(14), dp(12))
    chatScroll.addView(chatList)
    chatScroll.setOnScrollChangeListener { _, _, y, _, _ -> if (y == 0 && !noMore && !loadingOlder && shown.isNotEmpty()) loadOlder() }
    fr.addView(chatScroll, FrameLayout.LayoutParams(-1, -1))
    val e = LinearLayout(this); e.orientation = LinearLayout.VERTICAL; e.gravity = Gravity.CENTER; emptyView = e
    val big = ImageView(this); big.setImageResource(R.drawable.logo_full); big.alpha = 0.95f
    e.addView(big, LinearLayout.LayoutParams(dp(200), dp(200)))
    val hi = tv("Hi, I'm Saara", 22f, bold = true); hi.gravity = Gravity.CENTER; e.addView(hi)
    val sub = tv("Tap Start to connect. Use + to attach files/links, the mic to dictate, and send to chat.", 13f, SUB); sub.gravity = Gravity.CENTER; sub.setPadding(dp(24), dp(6), dp(24), 0); e.addView(sub)
    fr.addView(e, FrameLayout.LayoutParams(-1, -1))
    box.addView(fr, LinearLayout.LayoutParams(-1, 0, 1f))

    // Hidden legacy chip refs so existing refresh() calls remain safe.
    muteChip = TextView(this); camChip = TextView(this); photoChip = TextView(this); flipChip = TextView(this); screenChip = TextView(this)
    listOf(muteChip, camChip, photoChip, flipChip, screenChip).forEach { it.visibility = View.GONE }

    // Pending attachment preview row (shown only when attachments exist)
    val attachRow = LinearLayout(this); attachRow.orientation = LinearLayout.HORIZONTAL
    attachRow.setPadding(dp(12), dp(4), dp(12), dp(0)); attachRow.visibility = View.GONE
    attachmentsRow = attachRow
    val attachScroll = HorizontalScrollView(this); attachScroll.isHorizontalScrollBarEnabled = false; attachScroll.addView(attachRow)
    box.addView(attachScroll, LinearLayout.LayoutParams(-1, -2))

    // Reply quote banner (WhatsApp-style)
    val rb = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = bg(SURF2, 14); setPadding(dp(12), dp(8), dp(10), dp(8)); visibility = View.GONE }
    val rbText = tv("", 12f, SUB); rbText.maxLines = 2
    rb.addView(rbText, LinearLayout.LayoutParams(0, -2, 1f))
    val rbClose = tv("✕", 16f, SUB); rbClose.setPadding(dp(10), dp(4), dp(4), dp(4)); rbClose.setOnClickListener { Bus.clearPendingReply(); hideReplyBanner() }
    rb.addView(rbClose)
    rb.setOnClickListener { Bus.pendingReplyToId.takeIf { it > 0L }?.let { scrollToMsg(it) } }
    replyBanner = rb; replyBannerText = rbText
    val rbLp = LinearLayout.LayoutParams(-1, -2); rbLp.setMargins(dp(10), dp(4), dp(10), 0)
    box.addView(rb, rbLp)

    // Gemini-style bottom composer
    val composerWrap = LinearLayout(this); composerWrap.orientation = LinearLayout.HORIZONTAL; composerWrap.gravity = Gravity.BOTTOM
    composerWrap.setPadding(dp(10), dp(6), dp(10), dp(10))

    val dbgBtn = tv("≡", 16f, SUB); dbgBtn.gravity = Gravity.CENTER; dbgBtn.background = bg(SURF2, 18)
    dbgBtn.setOnClickListener { showDiagnosticsDialog() }
    val dbgLp = LinearLayout.LayoutParams(dp(36), dp(36)); dbgLp.gravity = Gravity.BOTTOM; dbgLp.rightMargin = dp(6); dbgLp.bottomMargin = dp(4)
    composerWrap.addView(dbgBtn, dbgLp)

    val plusBtn = tv("+", 24f, TXT, true); plusBtn.gravity = Gravity.CENTER; plusBtn.background = bg(SURF2, 24)
    plusBtn.setPadding(0, 0, 0, dp(2))
    plusBtn.setOnClickListener { showAttachSheet() }
    val plusLp = LinearLayout.LayoutParams(dp(44), dp(44)); plusLp.gravity = Gravity.BOTTOM; plusLp.rightMargin = dp(8)
    composerWrap.addView(plusBtn, plusLp)

    val inputPill = LinearLayout(this); inputPill.orientation = LinearLayout.HORIZONTAL; inputPill.gravity = Gravity.CENTER_VERTICAL
    inputPill.background = bg(SURF2, 26); inputPill.setPadding(dp(14), dp(4), dp(6), dp(4))
    val input = edit("Message Saara..."); input.maxLines = 6; input.minLines = 1
    input.background = null; input.setPadding(dp(4), dp(8), dp(4), dp(8))
    input.imeOptions = EditorInfo.IME_ACTION_SEND
    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    composerInput = input
    inputPill.addView(input, LinearLayout.LayoutParams(0, -2, 1f))

    val dictate = tv("🎙", 18f, TXT); dictate.gravity = Gravity.CENTER; dictate.background = bg(SURF, 20)
    dictate.setPadding(dp(8), dp(8), dp(8), dp(8))
    dictate.setOnClickListener { startDictation() }
    composerDictateBtn = dictate
    val dictateLp = LinearLayout.LayoutParams(dp(40), dp(40)); dictateLp.leftMargin = dp(4); dictateLp.gravity = Gravity.BOTTOM
    inputPill.addView(dictate, dictateLp)

    val send = tv("➤", 18f, Color.WHITE, true); send.gravity = Gravity.CENTER; send.background = bg(ACC2, 22)
    send.setOnClickListener { handleComposerPrimaryAction() }
    composerSendBtn = send
    val sendLp = LinearLayout.LayoutParams(dp(40), dp(40)); sendLp.leftMargin = dp(6); sendLp.gravity = Gravity.BOTTOM
    inputPill.addView(send, sendLp)

    composerWrap.addView(inputPill, LinearLayout.LayoutParams(0, -2, 1f))
    box.addView(composerWrap)

    input.addTextChangedListener(object : android.text.TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
      override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { updateComposerButtons() }
      override fun afterTextChanged(s: android.text.Editable?) {}
    })
    input.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEND) { handleComposerPrimaryAction(); true } else false }
    updateComposerButtons()
    return box
  }

  private fun updateComposerButtons() {
    val hasText = composerInput?.text?.toString()?.trim()?.isNotEmpty() == true
    val hasAtt = pendingAttachments.isNotEmpty()
    val send = composerSendBtn ?: return
    if (hasText || hasAtt) {
      send.text = "➤"; send.background = bg(ACC2, 22); send.setTextColor(Color.WHITE)
    } else {
      val micOn = VoiceService.instance?.isMicOn() ?: false
      send.text = if (micOn) "●" else "🎤"
      send.background = bg(if (micOn) ACC2 else SURF, 22)
      send.setTextColor(Color.WHITE)
    }
  }

  private fun handleComposerPrimaryAction() {
    val text = composerInput?.text?.toString()?.trim().orEmpty()
    val hasAtt = pendingAttachments.isNotEmpty()
    if (text.isNotEmpty() || hasAtt) {
      sendComposerMessage()
    } else {
      // Live voice / mic toggle when empty
      VoiceService.instance?.toggleMic() ?: toast("Tap Start first to connect Saara")
      updateComposerButtons()
    }
  }

  private fun renderPendingAttachments() {
    val row = attachmentsRow ?: return
    row.removeAllViews()
    row.visibility = if (pendingAttachments.isEmpty()) View.GONE else View.VISIBLE
    for ((idx, att) in pendingAttachments.withIndex()) {
      val chip = LinearLayout(this); chip.orientation = LinearLayout.HORIZONTAL; chip.gravity = Gravity.CENTER_VERTICAL
      chip.background = bg(SURF2, 16); chip.setPadding(dp(10), dp(8), dp(8), dp(8))
      val icon = when (att.kind) { "image" -> "🖼"; "pdf" -> "📄"; "url" -> "🔗"; else -> "📎" }
      chip.addView(tv("$icon ${att.name.take(28)}", 12f, TXT))
      val x = tv(" ✕", 12f, SUB); x.setPadding(dp(6), 0, 0, 0)
      x.setOnClickListener { pendingAttachments.removeAt(idx); renderPendingAttachments(); updateComposerButtons() }
      chip.addView(x)
      val lp = LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(8); lp.bottomMargin = dp(4)
      row.addView(chip, lp)
    }
  }

  private fun addPendingAttachment(att: PendingAttachment) {
    pendingAttachments.add(att)
    renderPendingAttachments()
    updateComposerButtons()
    toast("Attached: ${att.name.take(60)}")
  }

  private fun showAttachSheet() {
    val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL; root.setBackgroundColor(SURF)
    root.setPadding(dp(18), dp(16), dp(18), dp(20))
    root.addView(tv("Add to chat", 18f, TXT, true))
    root.addView(tv("Attach a reference, or choose a Saara action.", 12f, SUB))
    fun row(icon: String, title: String, subtitle: String, onClick: () -> Unit) {
      val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
      r.setPadding(dp(6), dp(12), dp(6), dp(12))
      r.addView(tv(icon, 20f, TXT), LinearLayout.LayoutParams(dp(36), -2))
      val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL
      col.addView(tv(title, 15f, TXT, true)); col.addView(tv(subtitle, 11f, SUB))
      r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
      r.setOnClickListener { onClick() }
      root.addView(r)
    }
    val d = android.app.Dialog(this)
    row("📷", "Camera", "Capture photo for chat reference / Camera Vision") { d.dismiss(); showCameraAttachOptions() }
    row("🖼", "Photos", "Pick image from gallery") { d.dismiss(); pickPhotoForChat() }
    row("📄", "Files / PDF", "Pick PDF or readable document") { d.dismiss(); pickFileForChat() }
    row("🔗", "Add URL / Link", "Paste web, YouTube, or Instagram link") { d.dismiss(); showAddUrlDialog() }
    row("📚", "Teach / Save as Guide", "Learn and save instructions into Learning") { d.dismiss(); showLearnGuideDialog() }
    val screenLabel = if (Bus.screenOn) "Turn off screen sharing" else "Turn on screen sharing"
    row("🖥", "Screen Share", screenLabel) { d.dismiss(); toggleScreen() }
    d.setContentView(root)
    d.window?.setBackgroundDrawable(bg(SURF, 24))
    d.window?.setLayout(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    d.window?.setGravity(Gravity.BOTTOM)
    d.show()
  }

  private fun showCameraAttachOptions() {
    val options = arrayOf("Capture photo for chat", "Open Camera Vision")
    AlertDialog.Builder(this).setTitle("Camera").setItems(options) { _, which ->
      when (which) { 0 -> capturePhotoForChat(); 1 -> openCameraVision() }
    }.setNegativeButton("Cancel", null).show()
  }

  @Suppress("DEPRECATION")
  private fun pickFileForChat() {
    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
    i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/pdf", "text/plain", "text/*", "text/csv", "application/json", "application/xml", "text/html"))
    try { startActivityForResult(i, 23) } catch (_: Exception) { toast("Cannot open file picker") }
  }

  private fun showAddUrlDialog() {
    val input = edit("Paste web / YouTube / Instagram URL")
    input.setSingleLine(true)
    AlertDialog.Builder(this).setTitle("Add URL / Link").setView(input)
      .setPositiveButton("Attach") { _, _ ->
        val raw = input.text.toString().trim()
        val url = extractHttpUrl(raw) ?: raw
        if (!url.startsWith("http://") && !url.startsWith("https://")) toast("Enter a valid URL")
        else addPendingAttachment(PendingAttachment(kind = if (GuideIngestor.isVideoUrl(url)) "url" else "url", name = url.take(60), url = url, mime = "text/uri-list"))
      }
      .setNeutralButton("Learn as guide") { _, _ ->
        val raw = input.text.toString().trim(); val url = extractHttpUrl(raw) ?: raw
        if (!url.startsWith("http://") && !url.startsWith("https://")) toast("Enter a valid URL") else startGuideIngestFromUrl(url)
      }
      .setNegativeButton("Cancel", null).show()
  }

  private fun startDictation() {
    val i = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
    i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
    i.putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES, arrayListOf("bn-BD", "bn-IN", "en-IN", "en-US", "hi-IN"))
    i.putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
    i.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Speak your message for Saara (Bangla/English)")
    try { startActivityForResult(i, 41) } catch (_: Exception) { toast("Voice dictation is not available on this device.") }
  }

  private fun sendComposerMessage() {
    val text = composerInput?.text?.toString()?.trim().orEmpty()
    val atts = ArrayList(pendingAttachments)
    if (text.isEmpty() && atts.isEmpty()) return

    // If user typed a URL with no attachment and explicitly asked to learn, keep explicit learn flow.
    val typedUrl = if (atts.isEmpty()) extractHttpUrl(text) else null
    val wantsLearn = text.lowercase().contains("learn this") || text.lowercase().contains("teach this") || text.lowercase().contains("save as guide")
    if (typedUrl != null && wantsLearn) {
      composerInput?.text?.clear()
      startGuideIngestFromUrl(typedUrl, text)
      return
    }

    // Build display message for chat (summary-first reference workflow)
    val display = buildString {
      if (atts.isNotEmpty()) {
        atts.forEach { a -> append("[[att:${a.kind}|${a.name.replace("|","/").replace("]]", "") }|${(a.url ?: a.uri?.toString() ?: "").replace("|","%7C").replace("]]", "")}]]\n") }
      }
      if (text.isNotEmpty()) append(text)
      else append("Please review this attachment and summarize key details/instructions.")
    }.trim()

    val replyToId = Bus.pendingReplyToId
    val replyPrev = Bus.pendingReplyPreview
    val displayForModel = if (replyToId > 0L && replyPrev.isNotBlank()) "Replying to: ${replyPrev}\n\n$display" else display

    // Show in chat as user message
    Bus.add("you", display, true, replyToId, replyPrev)
    Bus.clearPendingReply()
    hideReplyBanner()
    composerInput?.text?.clear()
    pendingAttachments.clear()
    renderPendingAttachments()
    updateComposerButtons()

    val textForAgent = if (replyToId > 0L && replyPrev.isNotBlank()) "Replying to: ${replyPrev}\nUser: $text" else text
    // Process attachments as active references (summary-first, NO auto-save to Learning)
    if (atts.isNotEmpty()) {
      processChatAttachments(atts, textForAgent)
      return
    }

    // Plain text / URL-as-reference
    if (typedUrl != null) {
      val att = PendingAttachment(kind = if (GuideIngestor.isVideoUrl(typedUrl)) "url" else "url", name = typedUrl.take(60), url = typedUrl, mime = "text/uri-list")
      processChatAttachments(listOf(att), textForAgent)
      return
    }

    // Explicit save/teach request for the active chat reference
    val lower = text.lowercase(Locale.ROOT)
    val wantsSave = (lower.contains("save") && (lower.contains("guide") || lower.contains("learning") || lower.contains("teach"))) || lower.contains("teach this") || lower.contains("save as guide")
    if (wantsSave && (activeChatReference.isNotBlank() || lastChatReferenceAtts.isNotEmpty())) {
      saveActiveReferenceAsGuide(text)
      return
    }

    // Normal text to live assistant
    val s = VoiceService.instance
    if (s == null) {
      if (activeChatReference.isNotBlank()) {
        Bus.add("system", "Saara is not started. Start Saara to act on this reference, or say \"save this as guide\" to store it in Learning.", true)
      } else {
        Bus.add("system", "Saara is not started. Tap Start to connect, or use + to attach a file/link for in-chat summary.", true)
      }
    } else {
      val ref = activeChatReference
      val msg = if (ref.isNotBlank()) "[Active attachment/reference context]\n${ref.take(4000)}\n\n[User message]\n$text" else text
      s.sendText(msg)
    }
  }

  private fun processChatAttachments(atts: List<PendingAttachment>, userText: String) {
    lastChatReferenceAtts = ArrayList(atts)
    lastChatReferenceTitle = atts.firstOrNull()?.name ?: "Chat reference"
    Bus.add("system", "Reading attachment(s) for chat reference…", true)
    knowledgeExecutor.execute {
      val sb = StringBuilder()
      val refs = StringBuilder()
      for (att in atts) {
        try {
          when (att.kind) {
            "image" -> {
              val uri = att.uri ?: continue
              val b64 = readUriAsBase64Jpeg(uri, 1400) ?: throw RuntimeException("Could not read image")
              val prompt = "Analyze this user-attached image for chat. Summarize what you see, extract any text/instructions/steps/fields/data, and list what the user can ask Saara to do next. Be clear and factual. Do not invent unreadable content."
              val raw = ScreenAnalyzer.geminiVisionBlocking(this, prompt, b64)
              sb.append("🖼 ${att.name}\n").append(raw.take(1800)).append("\n\n")
              refs.append("Image ${att.name}: ").append(raw.take(1200)).append("\n")
            }
            "pdf", "file" -> {
              val uri = att.uri ?: continue
              val mime = att.mime ?: contentResolver.getType(uri)
              val name = att.name
              val summary = summarizeFileForChat(uri, mime, name, userText)
              sb.append("📄 ${name}\n").append(summary).append("\n\n")
              refs.append("File ${name}: ").append(summary.take(1500)).append("\n")
            }
            "url" -> {
              val url = att.url ?: continue
              val summary = summarizeUrlForChat(url, userText)
              sb.append("🔗 ${url}\n").append(summary).append("\n\n")
              refs.append("URL ${url}: ").append(summary.take(1500)).append("\n")
            }
          }
        } catch (e: Exception) {
          sb.append("⚠ ${att.name}: ${e.message?.take(220)}\n\n")
        }
      }
      val finalText = sb.toString().trim().ifBlank { "No readable content was extracted." }
      activeChatReference = refs.toString().take(8000)
      val reply = buildString {
        append("Here's what I found (chat reference, not saved to Learning):\n\n")
        append(finalText.take(3500))
        append("\n\nYou can reply with what to do next. Say \"save this as guide\" / \"teach this\" if you want me to store it in Learning.")
      }
      runOnUiThread {
        Bus.add("saara", reply, true)
      }
    }
  }

  private fun summarizeFileForChat(uri: Uri, mime: String?, name: String, userText: String): String {
    val lower = (name + " " + (mime ?: "")).lowercase(Locale.ROOT)
    val isPdf = mime == "application/pdf" || lower.contains(".pdf")
    val isImage = (mime ?: "").startsWith("image/") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp")
    if (isImage) {
      val b64 = readUriAsBase64Jpeg(uri, 1400) ?: return "Could not read image."
      val prompt = "Summarize this attached image for chat. Extract key text/instructions/data. User note: ${userText.ifBlank { "(none)" }}"
      return ScreenAnalyzer.geminiVisionBlocking(this, prompt, b64).take(1800)
    }
    if (isPdf) {
      // Render a few pages and summarize via vision (no background save)
      val pages = renderPdfPagesForChat(uri, 4, 1280)
      if (pages.isEmpty()) {
        val text = readTextFromUri(uri, 120000)
        if (text.isNotBlank()) return summarizeTextForChat("PDF", name, text, userText)
        return "Could not read PDF. It may be locked, corrupted, or unsupported. Try sharing key pages as images."
      }
      val parts = ArrayList<String>()
      for (i in 0 until minOf(pages.size, 3)) {
        val b64 = bitmapToBase64Jpeg(pages[i], 80)
        val prompt = "Extract and summarize key content from this PDF page ${i + 1}. Focus on instructions/steps/fields/important details. User note: ${userText.ifBlank { "(none)" }}"
        parts.add(ScreenAnalyzer.geminiVisionBlocking(this, prompt, b64).take(1200))
      }
      val merged = parts.joinToString("\n")
      val prompt = "Summarize this PDF content for the user. Be clear and factual. Include key details/instructions found and what can be done next. Do not invent missing parts.\n\n${merged.take(12000)}"
      return try { ModelRouter.generateContentWithFallback(this, ModelTask.COMPLEX, prompt, temperature = 0.1, maxOutputTokens = 900).text.take(1800) } catch (_: Exception) { merged.take(1800) }
    }
    val text = readTextFromUri(uri, 160000)
    if (text.isBlank()) return "This file type couldn't be read as text/image/PDF. Try PDF, image, text/CSV/JSON/HTML, or paste the content."
    return summarizeTextForChat(mime ?: "file", name, text, userText)
  }

  private fun summarizeTextForChat(kind: String, name: String, text: String, userText: String): String {
    val prompt = "Summarize this attached $kind ($name) for chat. Extract key details/instructions/steps. Be factual and do not invent missing info. User note: ${userText.ifBlank { "(none)" }}\n\nContent:\n${text.take(12000)}"
    return try { ModelRouter.generateContentWithFallback(this, ModelTask.COMPLEX, prompt, temperature = 0.1, maxOutputTokens = 900).text.take(1800) }
    catch (e: Exception) { "Extracted text (structuring unavailable: ${e.message?.take(80)}):\n" + text.take(1500) }
  }

  private fun summarizeUrlForChat(url: String, userText: String): String {
    val fetched = if (GuideIngestor.isVideoUrl(url)) {
      val meta = StringBuilder()
      if (url.contains("youtube.com") || url.contains("youtu.be")) {
        val o = Tools.fetchUrlText("https://www.youtube.com/oembed?url=" + Uri.encode(url) + "&format=json")
        if (!o.startsWith("error:")) meta.append("YouTube metadata:\n").append(o.take(3000)).append("\n\n")
      }
      val page = Tools.fetchUrlText(url)
      if (!page.startsWith("error:")) meta.append(page.take(9000)) else meta.append(page)
      meta.toString()
    } else {
      Tools.fetchUrlText(url)
    }
    if (fetched.startsWith("error:")) return fetched
    val note = if (GuideIngestor.isVideoUrl(url)) " This is a video URL. Only use accessible metadata/captions/description; if transcript/captions are unavailable, say so clearly and ask for transcript/screenshots/summary." else ""
    val prompt = "Summarize this web/video link content for chat. Extract key instructions/details/steps if present. Be factual.$note User note: ${userText.ifBlank { "(none)" }}\n\nContent:\n${fetched.take(12000)}"
    return try { ModelRouter.generateContentWithFallback(this, ModelTask.COMPLEX, prompt, temperature = 0.1, maxOutputTokens = 900).text.take(1800) }
    catch (e: Exception) { "Fetched content (summary unavailable: ${e.message?.take(80)}):\n" + fetched.take(1500) }
  }

  private fun saveActiveReferenceAsGuide(userText: String) {
    val atts = ArrayList(lastChatReferenceAtts)
    val ref = activeChatReference
    if (atts.isEmpty() && ref.isBlank()) { Bus.add("system", "No active attachment reference to save.", true); return }
    Bus.add("system", "Saving active reference to Learning…", true)
    knowledgeExecutor.execute {
      try {
        val id = if (atts.size == 1) {
          val att = atts[0]
          val draft = when (att.kind) {
            "url" -> GuideIngestor.ingestUrl(this, att.url ?: "", userNote = userText)
            else -> {
              val uri = att.uri
              if (uri != null) GuideIngestor.ingestUri(this, uri, mimeHint = att.mime, userNote = userText)
              else GuideIngestor.ingestUrl(this, att.url ?: "", userNote = userText)
            }
          }
          Db.get(this).guideAdd(draft.title, draft.sourceType, draft.sourceUri, draft.summary, draft.stepsJson(), draft.extractedText)
        } else {
          val prompt = """Create a reusable guide/workflow from this extracted chat reference. Return ONLY JSON: {"title":"...","summary":"...","steps":["..."],"extracted_text":"..."}.
User note: ${userText.ifBlank { "(none)" }}
Reference:
${ref.take(12000)}"""
          val raw = ModelRouter.generateContentWithFallback(this, ModelTask.COMPLEX, prompt, temperature = 0.1, maxOutputTokens = 1200).text
          val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
          val obj = org.json.JSONObject(cleaned)
          val title = obj.optString("title").ifBlank { lastChatReferenceTitle.ifBlank { "Chat guide" } }.take(160)
          val summary = obj.optString("summary").take(1000)
          val stepsArr = obj.optJSONArray("steps") ?: org.json.JSONArray()
          val steps = (0 until stepsArr.length()).mapNotNull { stepsArr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
          val extracted = obj.optString("extracted_text").ifBlank { ref.take(4000) }
          Db.get(this).guideAdd(title, "file", "chat_reference", summary, org.json.JSONArray(steps).toString(), extracted)
        }
        runOnUiThread {
          Bus.add("saara", "Saved to Learning as guide #$id. You can review it in Learning → Guides.", true)
          rebuildLearning()
        }
      } catch (e: Exception) {
        // Fallback: save raw reference
        try {
          val id = Db.get(this).guideAdd(lastChatReferenceTitle.ifBlank { "Chat guide" }, "file", "chat_reference", ref.take(220), org.json.JSONArray().toString(), ref.take(8000))
          runOnUiThread { Bus.add("saara", "Saved reference to Learning as guide #$id (basic save).", true); rebuildLearning() }
        } catch (e2: Exception) {
          runOnUiThread { Bus.add("system", "Could not save guide: ${e2.message?.take(180)}", true) }
        }
      }
    }
  }

  private fun readUriAsBase64Jpeg(uri: Uri, maxDim: Int): String? {
    return try {
      val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
      val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
      val m = maxOf(bmp.width, bmp.height)
      val scaled = if (m > maxDim) {
        val s = maxDim.toFloat() / m.toFloat()
        android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
      } else bmp
      val out = java.io.ByteArrayOutputStream(); scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
      android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    } catch (_: Exception) { null }
  }

  private fun bitmapToBase64Jpeg(bmp: android.graphics.Bitmap, quality: Int): String {
    val out = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, out)
    return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
  }

  private fun readTextFromUri(uri: Uri, maxChars: Int): String {
    return try {
      contentResolver.openInputStream(uri)?.use { ins ->
        val bytes = ins.readBytes().take(maxChars + 1024).toByteArray()
        val s = bytes.toString(Charsets.UTF_8)
        val control = s.count { ch -> ch.code < 32 && ch != '\n' && ch != '\r' && ch != '\t' }
        if (s.isNotEmpty() && control.toDouble() / s.length.toDouble() > 0.02) "" else s.take(maxChars)
      } ?: ""
    } catch (_: Exception) { "" }
  }

  private fun renderPdfPagesForChat(uri: Uri, maxPages: Int, maxDim: Int): List<android.graphics.Bitmap> {
    val out = mutableListOf<android.graphics.Bitmap>()
    var pfd: android.os.ParcelFileDescriptor? = null
    var renderer: android.graphics.pdf.PdfRenderer? = null
    try {
      pfd = contentResolver.openFileDescriptor(uri, "r") ?: return emptyList()
      renderer = android.graphics.pdf.PdfRenderer(pfd)
      val count = minOf(renderer.pageCount, maxPages)
      for (i in 0 until count) {
        val page = renderer.openPage(i)
        val scale = maxDim.toFloat() / maxOf(page.width, page.height).toFloat()
        val w = (page.width * scale).toInt().coerceAtLeast(320)
        val h = (page.height * scale).toInt().coerceAtLeast(320)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bmp).drawColor(android.graphics.Color.WHITE)
        page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        page.close(); out.add(bmp)
      }
    } catch (_: Exception) { } finally { try { renderer?.close() } catch (_: Exception) {}; try { pfd?.close() } catch (_: Exception) {} }
    return out
  }

  private fun fmtBody(bodyText: String, m: Msg): String {
    val body = when (m.role) { "tool" -> "⚙ " + bodyText.take(180); else -> bodyText }
    val stamp = SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date(m.ts))
    return body + "  ·  " + stamp
  }

  private fun fmt(m: Msg): String {
    val (_, bodyText) = parseMsgAttachments(m.text)
    val display = bodyText.ifBlank { if (m.text.contains("[[att:")) "(attachment)" else m.text }
    return fmtBody(display, m)
  }

  private fun dateLabel(ts: Long): TextView {
    val v = tv(SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date(ts)), 12f, SUB)
    v.gravity = Gravity.CENTER; v.setPadding(0, dp(12), 0, dp(2)); return v
  }
  private fun sameDay(a: Long, b: Long): Boolean = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(a)) == SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(b))

  private fun parseMsgAttachments(text: String): Pair<List<Triple<String,String,String>>, String> {
    val atts = ArrayList<Triple<String,String,String>>()
    val lines = text.lines()
    var i = 0
    while (i < lines.size) {
      val line = lines[i].trim()
      val m = Regex("""^\[\[att:([^|\]]+)\|([^\]]*?)\|([^\]]*?)\]\]$""").find(line)
      if (m != null) {
        atts.add(Triple(m.groupValues[1], m.groupValues[2], m.groupValues[3]))
        i++
      } else break
    }
    val rest = lines.drop(i).joinToString("\n").trim()
    return atts to rest
  }

  private fun attachmentCard(kind: String, name: String, uriStr: String): View {
    val card = LinearLayout(this); card.orientation = LinearLayout.HORIZONTAL; card.gravity = Gravity.CENTER_VERTICAL
    card.background = bg(0xFF2A2A2E.toInt(), 14); card.setPadding(dp(10), dp(8), dp(10), dp(8))
    val icon = when (kind) { "image" -> "🖼"; "pdf" -> "📄"; "url" -> "🔗"; else -> "📎" }
    val label = tv("$icon  ${name.ifBlank { kind }}", 12f, TXT, true)
    label.maxLines = 1; label.ellipsize = android.text.TextUtils.TruncateAt.END
    card.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
    return card
  }

  private fun showReplyBanner() {
    val p = Bus.pendingReplyPreview
    if (p.isBlank()) { hideReplyBanner(); return }
    replyBannerText?.text = p
    replyBanner?.visibility = View.VISIBLE
  }
  private fun hideReplyBanner() { replyBanner?.visibility = View.GONE }
  private fun setReplyTarget(m: Msg) {
    Bus.setPendingReply(m)
    showReplyBanner()
    composerInput?.requestFocus()
  }
  private fun scrollToMsg(id: Long) {
    val tv = shown[id] ?: return
    val row = tv.parent as? View ?: return
    chatScroll.post { chatScroll.smoothScrollTo(0, (row.top - dp(40)).coerceAtLeast(0)) }
  }

  private val selectedMsgIds = linkedSetOf<Long>()
  private var selectionMode = false

  private fun toggleMsgSelection(m: Msg) {
    if (selectedMsgIds.contains(m.id)) selectedMsgIds.remove(m.id) else selectedMsgIds.add(m.id)
    if (selectedMsgIds.isEmpty()) selectionMode = false
    refresh()
  }

  private fun extractUrls(text: String): List<String> = Regex("https?://[^\\s)]+").findAll(text).map { it.value.trimEnd('.', ',', ')') }.distinct().toList()

  private fun showMessageActions(m: Msg) {
    val body = parseMsgAttachments(m.text).second.ifBlank { m.text }
    val urls = extractUrls(m.text)
    val items = mutableListOf("Reply", "Copy", "Share", "Select / Multi-select", "Add to Memory / Knowledge", "Web Search", "Background Research", "Create Task", "Schedule Task")
    android.app.AlertDialog.Builder(this)
      .setTitle("Message actions")
      .setItems(items.toTypedArray()) { _, which ->
        when (items[which]) {
          "Reply" -> setReplyTarget(m)
          "Copy" -> {
            val txt = if (selectionMode && selectedMsgIds.isNotEmpty()) Bus.msgs.filter { selectedMsgIds.contains(it.id) }.joinToString("\n\n") { it.text } else body
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Saara message", txt))
            toast("Copied")
          }
          "Share" -> {
            val txt = if (selectionMode && selectedMsgIds.isNotEmpty()) Bus.msgs.filter { selectedMsgIds.contains(it.id) }.joinToString("\n\n") { it.text } else body
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, txt)
            startActivity(Intent.createChooser(i, "Share message"))
          }
          "Select / Multi-select" -> { selectionMode = true; toggleMsgSelection(m); toast("Selection mode: tap messages to select, then long-press for bulk actions") }
          "Add to Memory / Knowledge" -> {
            val input = EditText(this); input.setText(body.take(500)); input.hint = "Memory text (optional tag: #work #personal)"
            android.app.AlertDialog.Builder(this).setTitle("Save to Memory").setView(input)
              .setPositiveButton("Save") { _, _ ->
                val txt = input.text?.toString()?.trim().orEmpty().ifBlank { body.take(500) }
                val cat = when { txt.contains("#work") -> "work"; txt.contains("#personal") -> "personal"; txt.contains("#pref") -> "preferences"; else -> "general" }
                Db.get(this).factAdd(cat, txt.take(500), source = "chat_action")
                toast("Saved to memory")
              }.setNegativeButton("Cancel", null).show()
          }
          "Web Search" -> {
            val q = if (urls.isNotEmpty()) urls.first() else body.take(120)
            try { startActivity(Intent(this, InternalBrowserActivity::class.java).putExtra("url", "https://www.google.com/search?q=" + android.net.Uri.encode(q)).putExtra("goal", "Search: $q")) } catch (_: Exception) { toast("Browser unavailable") }
          }
          "Background Research" -> {
            val q = if (urls.isNotEmpty()) urls.first() else body.take(200)
            Toast.makeText(this, "Background research started...", Toast.LENGTH_SHORT).show()
            Thread {
              val result = try {
                if (urls.isNotEmpty()) {
                  val r = HeadlessResearcher.fetchUrlContent(urls.first(), this, allowDomFallback = true)
                  if (r.blockedReason.isNotBlank()) "Background fetch blocked: ${r.blockedReason}\nURL: ${r.finalUrl}" else "Background fetch: ${r.title}\n${r.finalUrl}\n\n${r.text.take(1500)}"
                } else {
                  val j = HeadlessResearcher.webResearch(this, q, 4)
                  j.optString("summary").ifBlank { j.toString().take(1500) }
                }
              } catch (e: Exception) { "Background research error: ${e.message}" }
              runOnUiThread { Bus.add("saara", result.take(3000), true) }
            }.start()
          }
          "Create Task" -> {
            val input = EditText(this); input.setText(body.take(180)); input.hint = "Task"
            android.app.AlertDialog.Builder(this).setTitle("Create Task").setView(input)
              .setPositiveButton("Create") { _, _ ->
                val txt = input.text?.toString()?.trim().orEmpty(); if (txt.isBlank()) return@setPositiveButton
                Db.get(this).taskAdd(System.currentTimeMillis(), txt, 0L)
                Bus.add("system", "✅ Task created: $txt", true)
                refresh()
              }.setNegativeButton("Cancel", null).show()
          }
          "Schedule Task" -> {
            val input = EditText(this); input.setText(body.take(180)); input.hint = "Task"
            android.app.AlertDialog.Builder(this).setTitle("Schedule Task").setView(input)
              .setPositiveButton("Next") { _, _ ->
                val txt = input.text?.toString()?.trim().orEmpty(); if (txt.isBlank()) return@setPositiveButton
                val cal = java.util.Calendar.getInstance()
                android.app.DatePickerDialog(this, { _, y, mo, d ->
                  android.app.TimePickerDialog(this, { _, h, mi ->
                    cal.set(y, mo, d, h, mi, 0)
                    Db.get(this).taskAdd(cal.timeInMillis, txt, 0L)
                    Bus.add("system", "✅ Task scheduled: $txt (${android.text.format.DateFormat.format("dd MMM hh:mm a", cal.timeInMillis)})", true)
                    refresh()
                  }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), false).show()
                }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).show()
              }.setNegativeButton("Cancel", null).show()
          }
        }
      }.setNegativeButton("Close", null).show()
  }

  private fun formatChatText(raw: String): CharSequence {
    var s = raw.replace("\r\n", "\n")
    // strip markdown headings
    s = s.replace(Regex("(?m)^#{1,6}\\s+"), "")
    // bullets keep as-is but normalize
    s = s.replace(Regex("(?m)^[-*]\\s+"), "• ")
    // inline code
    s = s.replace(Regex("`([^`]+)`"), "$1")
    // bold/italic markers (simple)
    val b = android.text.SpannableStringBuilder(s)
    val bold = Regex("\\*\\*(.+?)\\*\\*")
    while (true) {
      val m = bold.find(b.toString()) ?: break
      val start = m.range.first
      val end = m.range.last + 1
      val inner = m.groupValues[1]
      b.replace(start, end, inner)
      b.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, start + inner.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    val ital = Regex("(?<!\\*)\\*(?!\\*)(.+?)(?<!\\*)\\*(?!\\*)")
    var guard = 0
    while (guard++ < 30) {
      val m = ital.find(b.toString()) ?: break
      val start = m.range.first; val end = m.range.last + 1; val inner = m.groupValues[1]
      b.replace(start, end, inner)
      b.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.ITALIC), start, start + inner.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    android.text.util.Linkify.addLinks(b, android.text.util.Linkify.WEB_URLS)
    return b
  }

  private fun msgRow(m: Msg): Pair<View, TextView> {
    val (atts, bodyText) = parseMsgAttachments(m.text)
    val displayBody = bodyText.ifBlank { if (atts.isNotEmpty()) "(attachment)" else m.text }
    val t = tv("", 15f)
    t.text = formatChatText(displayBody)
    t.setTextIsSelectable(false)
    t.isLongClickable = true
    t.linksClickable = true
    t.movementMethod = android.text.method.LinkMovementMethod.getInstance()
    val maxW = (resources.displayMetrics.widthPixels * 0.80).toInt()
    fun makeBubble(content: TextView, you: Boolean): LinearLayout {
      val wrap = LinearLayout(this); wrap.orientation = LinearLayout.VERTICAL
      if (m.replyPreview.isNotBlank()) {
        val q = tv(m.replyPreview, 11f, SUB)
        q.maxLines = 2
        q.background = bg(if (you) 0x33444444 else SURF2, 10)
        q.setPadding(dp(8), dp(6), dp(8), dp(6))
        val qlp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, -2); qlp.bottomMargin = dp(4); qlp.gravity = if (you) Gravity.END else Gravity.START
        wrap.addView(q, qlp)
        q.setOnClickListener { if (m.replyToId > 0L) scrollToMsg(m.replyToId) }
      }
      val blp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, -2); blp.gravity = if (you) Gravity.END else Gravity.START
      wrap.addView(content, blp)
      return wrap
    }
    fun attachGestures(row: View, bubble: View) {
      var downX = 0f; var downY = 0f; var dragging = false; var longPressed = false
      val slop = dp(18).toFloat(); val trigger = dp(72).toFloat()
      val replyIcon = tv("↩", 16f, ACC2).apply { alpha = 0f; visibility = View.GONE }
      if (row is LinearLayout) {
        try { row.addView(replyIcon, 0, LinearLayout.LayoutParams(dp(28), -2).apply { gravity = Gravity.CENTER_VERTICAL; marginEnd = dp(4) }) } catch (_: Exception) {}
      }
      fun cancelLongPressAll() {
        try { bubble.cancelLongPress() } catch (_: Exception) {}
        if (bubble is LinearLayout) {
          for (i in 0 until bubble.childCount) try { bubble.getChildAt(i).cancelLongPress() } catch (_: Exception) {}
        }
      }
      val longPress = View.OnLongClickListener {
        if (dragging) return@OnLongClickListener false
        longPressed = true
        try { bubble.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) } catch (_: Exception) {}
        showMessageActions(m)
        true
      }
      val touch = View.OnTouchListener { v, ev ->
        when (ev.actionMasked) {
          android.view.MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY; dragging = false; longPressed = false; false }
          android.view.MotionEvent.ACTION_MOVE -> {
            val dx = ev.rawX - downX; val dy = ev.rawY - downY
            if (!dragging && dx > slop && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.2f) {
              // Left-to-right swipe only: reference/reply. Never open popup.
              dragging = true
              cancelLongPressAll()
              v.isPressed = false
              if (bubble.parent?.parent is android.view.ViewGroup) (bubble.parent?.parent as android.view.ViewGroup).requestDisallowInterceptTouchEvent(true)
            }
            if (dragging) {
              val tx = dx.coerceIn(0f, trigger + dp(24).toFloat())
              bubble.translationX = tx
              replyIcon.visibility = View.VISIBLE
              replyIcon.alpha = (tx / trigger).coerceIn(0f, 1f)
              true
            } else false
          }
          android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
            val dx = ev.rawX - downX
            if (dragging) {
              if (dx >= trigger && ev.actionMasked == android.view.MotionEvent.ACTION_UP) {
                try { bubble.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) } catch (_: Exception) {}
                setReplyTarget(m) // reply reference only
              }
              bubble.animate().translationX(0f).setDuration(120).start()
              replyIcon.animate().alpha(0f).setDuration(120).withEndAction { replyIcon.visibility = View.GONE }.start()
              dragging = false
              cancelLongPressAll()
              true
            } else {
              bubble.translationX = 0f
              replyIcon.alpha = 0f
              replyIcon.visibility = View.GONE
              false
            }
          }
          else -> false
        }
      }
      bubble.setOnLongClickListener(longPress)
      bubble.setOnTouchListener(touch)
      // Also attach to text child so taps on text still trigger gestures/long-press.
      if (bubble is LinearLayout) {
        for (i in 0 until bubble.childCount) {
          val child = bubble.getChildAt(i)
          child.setOnLongClickListener(longPress)
          child.setOnTouchListener(touch)
        }
      }
    }

    when (m.role) {
      "you" -> {
        t.background = bg(SURF2, 20); t.setPadding(dp(14), dp(10), dp(14), dp(10)); t.maxWidth = maxW
        val row = LinearLayout(this); row.gravity = Gravity.END
        val bubble = makeBubble(t, true)
        if (atts.isNotEmpty()) {
          val wrap = LinearLayout(this); wrap.orientation = LinearLayout.VERTICAL; wrap.gravity = Gravity.END
          for (a in atts) { val c = attachmentCard(a.first, a.second, a.third); val lp = LinearLayout.LayoutParams(-2, -2); lp.bottomMargin = dp(4); lp.gravity = Gravity.END; wrap.addView(c, lp) }
          wrap.addView(bubble); row.addView(wrap); attachGestures(row, bubble); return row to t
        }
        row.addView(bubble); attachGestures(row, bubble); return row to t
      }
      "saara" -> {
        val row = LinearLayout(this); row.gravity = Gravity.TOP
        val av = ImageView(this); av.setImageResource(R.drawable.logo_symbol); av.background = bg(0xFFF8FAF9.toInt(), 12); av.clipToOutline = true
        row.addView(av, LinearLayout.LayoutParams(dp(24), dp(24)))
        t.setPadding(dp(10), 0, 0, 0); t.textSize = 16f; t.maxWidth = maxW + dp(20)
        val bubble = makeBubble(t, false)
        row.addView(bubble); attachGestures(row, bubble); return row to t
      }
      "tool" -> {
        t.textSize = 12f; t.setTextColor(SUB); t.background = bg(SURF, 12); t.setPadding(dp(10), dp(5), dp(10), dp(5))
        val row = LinearLayout(this); val bubble = makeBubble(t, false); row.addView(bubble); attachGestures(row, bubble); return row to t
      }
      else -> {
        val summary = displayBody.startsWith("Done:") || displayBody.startsWith("Couldn't complete") || displayBody.startsWith("✅")
        if (summary) {
          t.textSize = 13f; t.setTextColor(TXT); t.background = bg(SURF, 14); t.setPadding(dp(12), dp(8), dp(12), dp(8)); t.maxWidth = maxW
          val row = LinearLayout(this); row.gravity = Gravity.START; val bubble = makeBubble(t, false); row.addView(bubble); attachGestures(row, bubble); return row to t
        }
        t.textSize = 12f; t.setTextColor(SUB); t.gravity = Gravity.CENTER
        val row = LinearLayout(this); row.gravity = Gravity.CENTER; val bubble = makeBubble(t, false); row.addView(bubble); attachGestures(row, bubble); return row to t
      }
    }
  }
  private fun rowLp(): LinearLayout.LayoutParams { val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(10); return lp }

  private fun loadOlder() {
    loadingOlder = true
    val older = Bus.older(firstId, 40)
    if (older.isEmpty()) { noMore = true; loadingOlder = false; return }
    val oldH = chatList.height
    val ordered = older.reversed()
    for (idx in ordered.indices.reversed()) {
      val m = ordered[idx]
      val nextNewer = ordered.getOrNull(idx + 1) ?: Bus.msgs.firstOrNull { it.id > m.id }
      val (row, t) = msgRow(m); chatList.addView(row, 0, rowLp()); shown[m.id] = t
      if (nextNewer == null || !sameDay(m.ts, nextNewer.ts)) chatList.addView(dateLabel(m.ts), 0, rowLp())
      if (m.id < firstId) firstId = m.id
    }
    chatScroll.post { chatScroll.post { chatScroll.scrollTo(0, maxOf(0, chatList.height - oldH)); loadingOlder = false } }
  }

  private fun toggleCam() {
    if (!Prefs.on(this, "f_share", true)) { toast("Camera & screen sharing is switched off in Settings → App features."); return }
    if (!Bus.running) { toast("Tap Start first, then share the camera."); return }
    if (Bus.camOn) { startService(svc("CAM_STOP")); return }
    if (!has(Manifest.permission.CAMERA)) { pendingCam = true; requestPermissions(arrayOf(Manifest.permission.CAMERA), 3); return }
    if (Prefs.on(this, "f_overlay", true) && !Settings.canDrawOverlays(this)) {
      AlertDialog.Builder(this).setTitle("Allow camera status overlay?")
        .setMessage("To keep the live camera-sharing indicator visible over other apps, allow Saara to display over other apps.")
        .setPositiveButton("Allow") { _, _ -> startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        .setNegativeButton("Continue without overlay") { _, _ -> startService(svc("CAM_START").putExtra("front", camFront)) }.show()
      return
    }
    startService(svc("CAM_START").putExtra("front", camFront))
  }
  @Suppress("DEPRECATION")
  private fun toggleScreen() {
    if (!Prefs.on(this, "f_share", true)) { toast("Camera & screen sharing is switched off in Settings → App features."); return }
    if (!Bus.running) { toast("Tap Start first, then share the screen."); return }
    if (Bus.screenOn) { startService(svc("SCREEN_STOP")); return }
    val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    startActivityForResult(mpm.createScreenCaptureIntent(), 10)
  }

  private fun openCameraVision() {
    startActivity(Intent(this, CameraVisionActivity::class.java).putExtra("front", false).putExtra("auto_start", true))
  }

  @Suppress("DEPRECATION")
  private fun pickPhotoForChat() {
    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
    try { startActivityForResult(i, 21) } catch (_: Exception) { toast("Cannot open gallery") }
  }

  private fun capturePhotoForChat() {
    if (!has(Manifest.permission.CAMERA)) { requestPermissions(arrayOf(Manifest.permission.CAMERA), 3); toast("Grant camera permission then try again"); return }
    val cv = android.content.ContentValues().apply {
      put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "saara_photo_${System.currentTimeMillis()}.jpg")
      put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
    }
    photoCaptureUri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
    val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, photoCaptureUri)
    try { startActivityForResult(i, 22) } catch (_: Exception) { toast("Camera capture unavailable") }
  }

  private fun handlePhotoUri(uri: Uri, source: String) {
    knowledgeExecutor.execute {
      try {
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@execute
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@execute
        val maxDim = 1280
        val m = maxOf(bmp.width, bmp.height)
        val scaled = if (m > maxDim) { val s = maxDim.toFloat() / m.toFloat(); android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width*s).toInt(), (bmp.height*s).toInt(), true) } else bmp
        val out = java.io.ByteArrayOutputStream(); scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
        val b64 = android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        Db.get(this).visionEventAdd("chat_photo", "Photo from $source", b64.take(1000))
        runOnUiThread {
          Bus.add("you", "[Photo] Sent image ($source)", true)
          Bus.add("system", "Analyzing photo...", true)
        }
        ScreenAnalyzer.geminiVision(this, "Analyze this user-sent photo. Describe key contents. If it is an invoice/bill extract vendor/items/totals; if day-book extract staff entries/totals; if text translate/extract as needed; if handwriting solve math if present. Be concise and clear.", b64) { raw ->
          runOnUiThread {
            Bus.add("saara", raw.take(1400), true)
            Bus.add("system", "Done: Photo analyzed", true)
          }
        }
      } catch (e: Exception) { runOnUiThread { toast("Photo failed: ${e.message}") } }
    }
  }

  @Suppress("DEPRECATION")
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    super.onActivityResult(requestCode, resultCode, data)
    if (requestCode == 10) {
      if (resultCode == RESULT_OK && data != null) startService(svc("SCREEN_START").putExtra("code", resultCode).putExtra("data", data))
      else toast("Screen sharing was cancelled.")
    }
    if (requestCode == 21 && resultCode == RESULT_OK) {
      val uri = data?.data ?: return
      try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
      addPendingAttachment(PendingAttachment(kind = "image", name = GuideIngestor.displayName(this, uri).ifBlank { "Photo" }, uri = uri, mime = contentResolver.getType(uri) ?: "image/*"))
    }
    if (requestCode == 22 && resultCode == RESULT_OK) {
      photoCaptureUri?.let { uri ->
        addPendingAttachment(PendingAttachment(kind = "image", name = "Camera photo", uri = uri, mime = "image/jpeg"))
      }
    }
    if (requestCode == 23 && resultCode == RESULT_OK) {
      val uri = data?.data ?: return
      try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
      val name = GuideIngestor.displayName(this, uri).ifBlank { "File" }
      val mime = contentResolver.getType(uri)
      val kind = when { mime == "application/pdf" || name.lowercase().endsWith(".pdf") -> "pdf"; (mime ?: "").startsWith("image/") -> "image"; else -> "file" }
      addPendingAttachment(PendingAttachment(kind = kind, name = name, uri = uri, mime = mime))
    }
    if (requestCode == 41 && resultCode == RESULT_OK) {
      val matches = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
      val spoken = matches?.firstOrNull()?.trim().orEmpty()
      if (spoken.isNotBlank()) {
        val cur = composerInput?.text?.toString().orEmpty()
        val next = if (cur.isBlank()) spoken else "$cur $spoken"
        composerInput?.setText(next)
        composerInput?.setSelection(composerInput?.text?.length ?: 0)
        updateComposerButtons()
      }
    }
    if (requestCode == 31 && resultCode == RESULT_OK) {
      val uri = data?.data ?: return
      try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
      ingestGuideUri(uri, contentResolver.getType(uri) ?: "image/*")
    }
    if (requestCode == 32 && resultCode == RESULT_OK) {
      val uri = data?.data ?: return
      try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
      ingestGuideUri(uri, contentResolver.getType(uri))
    }
    if (requestCode == 33 && resultCode == RESULT_OK) {
      guideCaptureUri?.let { ingestGuideUri(it, "image/jpeg") }
    }
  }

  // ---------- FEATURES ----------
  private fun feature(parent: LinearLayout, title: String, desc: String, key: String, def: Boolean, ok: () -> Boolean,
                      grantLabel: String, grant: () -> Unit, extra: ((LinearLayout) -> Unit)? = null) {
    val c = card(parent)
    val top = LinearLayout(this); top.gravity = Gravity.CENTER_VERTICAL
    val titles = LinearLayout(this); titles.orientation = LinearLayout.VERTICAL
    titles.addView(tv(title, 16f, bold = true)); titles.addView(tv(desc, 12f, SUB))
    val sw = Switch(this)
    sw.isChecked = Prefs.on(this, key, def)
      sw.setOnCheckedChangeListener { _, v ->
        Prefs.plain(this).edit().putBoolean(key, v).apply()
        val vs = VoiceService.instance
        if (key == "f_bubble" || key == "f_overlay") {
          if (key == "f_bubble" && v) vs?.onExplicitTrigger() else vs?.refreshBubble()
        }
        if (key == "f_calls" || key == "f_share" || key == "f_notif") vs?.applyFeatureGates("feature:$key")
      }
    top.addView(titles, LinearLayout.LayoutParams(0, -2, 1f)); top.addView(sw)
    c.addView(top)
    val st = tv("", 12f)
    c.addView(st)
    val g = btn(grantLabel, SURF2) { grant() }
    val glp = LinearLayout.LayoutParams(-1, -2); glp.topMargin = dp(8)
    if (grantLabel.isNotEmpty()) c.addView(g, glp)
    extra?.invoke(c)
    addSettingsUpdater {
      val good = ok()
      st.text = if (good) (if (grantLabel.isEmpty()) "✓ Ready" else "✓ Permission granted") else "⚠ Permission needed"
      st.setTextColor(if (good) GOOD else WARN)
      g.visibility = if (good) View.GONE else View.VISIBLE
    }
  }

  private fun addFeatures(root: LinearLayout) {
    fun addCategory(cat: String, title: String, sub: String, blocks: List<Pair<Array<String>, (LinearLayout) -> Unit>>) {
      if (!settingsCatAllowed(cat)) return
      val matching = blocks.filter { (_, _) -> true }.filter { (kw, _) -> settingsQueryMatch(*kw) }
      if (matching.isEmpty()) return
      heading(root, title, sub)
      for ((_, build) in matching) {
        val tmp = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        build(tmp)
        while (tmp.childCount > 0) { val v = tmp.getChildAt(0); tmp.removeViewAt(0); root.addView(v) }
      }
    }

    // ---- VOICE & WAKE ----
    addCategory("Power & Battery", "Power & Battery", "Control background activity and battery usage with Low, Medium, or High power modes.", listOf(
      arrayOf("power usage battery low medium high mode background service drain", "power", "battery", "low", "medium", "high") to { r ->
        val pc = card(r)
        pc.addView(tv("Power Usage", 16f, bold = true))
        pc.addView(tv("Low = minimum battery (services on-demand). Medium = core services active. High = performance-critical services active.", 12f, SUB))
        val status = tv("", 12f, SUB)
        val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL
        fun paint() {
          val cur = Power.mode(this)
          status.text = Power.status(this)
          for (i in 0 until row.childCount) {
            val v = row.getChildAt(i) as? TextView ?: continue
            val tag = v.tag as? String ?: continue
            val sel = tag == cur.key
            v.background = bg(if (sel) ACC2 else SURF2, 18)
            v.setTextColor(if (sel) Color.WHITE else TXT)
          }
        }
        listOf(Power.Mode.LOW, Power.Mode.MEDIUM, Power.Mode.HIGH).forEach { m ->
          val b = chip(m.label) {
            Power.setMode(this, m)
            VoiceService.instance?.applyFeatureGates("power_mode:${m.key}")
            toast("Power mode: ${m.label}")
            paint(); Bus.ping()
          }
          b.tag = m.key
          val lp = LinearLayout.LayoutParams(0, -2, 1f); lp.rightMargin = dp(8)
          row.addView(b, lp)
        }
        (row.getChildAt(row.childCount - 1)?.layoutParams as? LinearLayout.LayoutParams)?.rightMargin = 0
        pc.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(8) })
        pc.addView(status)
        addSettingsUpdater { paint() }
      }
    ))

    addCategory("Persona & Companion", "Persona & Companion", "Switch Saara between Normal assistant mode and Girlfriend companion mode.", listOf(
      arrayOf("persona companion mode normal girlfriend boyfriend partner tone style तुम তুমি affectionate caring", "persona", "companion", "girlfriend", "normal", "mode") to { r ->
        val pc = card(r)
        pc.addView(tv("Persona / Companion Mode", 16f, bold = true))
        pc.addView(tv("Choose how Saara talks to you. Normal Mode keeps the standard helpful assistant tone. Girlfriend Mode makes Saara behave like a real girlfriend/romantic partner: loving, caring, playful, teasing, sometimes lightly jealous/mock-angry, using 'তুমি' and natural Bengali expressions like 'কেন গো?' while staying respectful and safe.", 12f, SUB))
        val status = tv("", 13f, TXT, true)
        val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL
        fun currentMode() = Prefs.plain(this).getString("companion_mode", "normal") ?: "normal"
        fun paint() {
          val m = currentMode()
          status.text = "Current mode: ${if (m == "girlfriend") "Girlfriend Mode" else "Normal Mode"}"
          for (i in 0 until row.childCount) {
            val b = row.getChildAt(i) as? TextView ?: continue
            val key = b.tag as? String ?: continue
            val sel = key == m
            b.background = bg(if (sel) ACC2 else SURF2, 18)
            b.setTextColor(if (sel) Color.WHITE else TXT)
          }
        }
        listOf("normal" to "Normal Mode", "girlfriend" to "Girlfriend Mode").forEach { (k, label) ->
          val b = tv(label, 13f, Color.WHITE, true)
          b.tag = k
          b.gravity = Gravity.CENTER
          b.setPadding(dp(14), dp(10), dp(14), dp(10))
          b.setOnClickListener {
            val old = currentMode()
            if (old == k) return@setOnClickListener
            Prefs.plain(this).edit().putString("companion_mode", k).apply()
            paint()
            Bus.add("system", "Persona mode: ${if (k == "girlfriend") "Girlfriend Mode" else "Normal Mode"}", true)
            toast(if (k == "girlfriend") "Girlfriend Mode enabled" else "Normal Mode enabled")
            VoiceService.instance?.let { vs ->
              try { vs.refreshPersonaMode() } catch (_: Exception) {}
            }
          }
          val lp = LinearLayout.LayoutParams(0, -2, 1f); lp.rightMargin = dp(8)
          row.addView(b, lp)
        }
        (row.getChildAt(row.childCount - 1)?.layoutParams as? LinearLayout.LayoutParams)?.rightMargin = 0
        pc.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        pc.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(6) })
        pc.addView(tv("Girlfriend Mode uses a natural Indian Bengali girlfriend style: always “তুমি”, no “আপনি”, uses expressions like “কেন গো?”, avoids calling you by name unless you ask for a nickname, and behaves loving/caring/playful/teasing with light jealousy/mock-anger while staying respectful and safe (no explicit sexual content/roleplay).", 12f, SUB))

        fun voiceForMode(mode: String): String {
          val p = Prefs.plain(this)
          val m = if (mode == "girlfriend") "girlfriend" else "normal"
          val key = if (m == "girlfriend") "voice_girlfriend" else "voice_normal"
          val def = if (m == "girlfriend") "Kore" else "Aoede"
          return p.getString(key, p.getString("voice", def))?.trim()?.ifBlank { def } ?: def
        }
        fun setVoiceForMode(mode: String, voice: String) {
          val m = if (mode == "girlfriend") "girlfriend" else "normal"
          val key = if (m == "girlfriend") "voice_girlfriend" else "voice_normal"
          Prefs.plain(this).edit().putString(key, voice).putString("voice", voice).apply()
          VoiceService.instance?.refreshVoiceConfig("settings:$m")
        }

        pc.addView(tv("Mode voice settings", 14f, TXT, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        pc.addView(tv("Each mode has its own voice. Changes apply automatically when Saara reconnects.", 12f, SUB))
        val normalVoiceBtn = btn("", SURF2) {}
        val gfVoiceBtn = btn("", SURF2) {}
        fun paintVoices() {
          normalVoiceBtn.text = "Normal voice: ${voiceForMode("normal")}  ▾"
          gfVoiceBtn.text = "Girlfriend voice: ${voiceForMode("girlfriend")}  ▾"
        }
        normalVoiceBtn.setOnClickListener {
          AlertDialog.Builder(this).setTitle("Normal Mode Voice").setItems(VOICES.toTypedArray()) { _, w ->
            setVoiceForMode("normal", VOICES[w]); paintVoices(); toast("Normal mode voice: ${VOICES[w]}")
          }.show()
        }
        gfVoiceBtn.setOnClickListener {
          AlertDialog.Builder(this).setTitle("Girlfriend Mode Voice").setItems(VOICES.toTypedArray()) { _, w ->
            setVoiceForMode("girlfriend", VOICES[w]); paintVoices(); toast("Girlfriend mode voice: ${VOICES[w]}")
          }.show()
        }
        val vLp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        pc.addView(normalVoiceBtn, vLp)
        pc.addView(gfVoiceBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(4) })
        paintVoices()

        addSettingsUpdater { paint(); paintVoices() }
        paint()
      }
    ))

    addCategory("Voice & Wake", "Voice & Wake", "Wake phrases, speaker focus, language, barge-in, and confirmations.", listOf(
      arrayOf("wake phrase session timeout listen activation follow-up commands hey saara okay saara", "wake", "phrase", "session", "timeout") to { r ->
        val cw = card(r)
        cw.addView(tv("Wake phrases & session timeout", 16f, bold = true))
        cw.addView(tv("Saara listens continuously but ignores speech until a wake phrase is heard. After activation, follow-up commands work without repeating the wake phrase until the session times out.", 12f, SUB))
        val wakeList = LinearLayout(this); wakeList.orientation = LinearLayout.VERTICAL
        val wakeHeader = LinearLayout(this); wakeHeader.gravity = Gravity.CENTER_VERTICAL
        val wakeCount = tv("", 12f, SUB)
        val wakeToggle = tv("", 12f, ACC, true); wakeToggle.setPadding(dp(10), dp(6), dp(0), dp(6))
        fun renderWakePhrases() {
          wakeList.removeAllViews()
          val phrases = VoiceService.loadWakePhrases(Prefs.plain(this))
          wakeCount.text = "${phrases.size} phrase(s)"
          wakeToggle.text = if (wakePhrasesCollapsed) "Show" else "Hide"
          val show = if (wakePhrasesCollapsed) phrases.take(4) else phrases
          for ((idx, ph) in phrases.withIndex()) {
            if (wakePhrasesCollapsed && idx >= 4) continue
            val row = LinearLayout(this); row.gravity = Gravity.CENTER_VERTICAL; row.setPadding(0, dp(4), 0, dp(4))
            row.addView(tv(ph, 14f), LinearLayout.LayoutParams(0, -2, 1f))
            val del = tv("Remove", 12f, BAD); del.setPadding(dp(10), dp(6), dp(0), dp(6))
            del.setOnClickListener {
              val cur = VoiceService.loadWakePhrases(Prefs.plain(this))
              if (idx in cur.indices) { cur.removeAt(idx); val e = Prefs.plain(this).edit(); VoiceService.saveWakePhrases(e, cur); e.apply(); renderWakePhrases(); VoiceService.instance?.refreshWakeConfig(); toast("Wake phrase removed") }
            }
            row.addView(del); wakeList.addView(row)
          }
          if (phrases.isEmpty()) wakeList.addView(tv("No wake phrases set (defaults will be used).", 12f, SUB))
          else if (wakePhrasesCollapsed && phrases.size > 4) wakeList.addView(tv("+ ${phrases.size - 4} more… tap Show to edit all.", 12f, SUB))
        }
        wakeToggle.setOnClickListener { wakePhrasesCollapsed = !wakePhrasesCollapsed; renderWakePhrases() }
        wakeHeader.addView(tv("Configured wake phrases", 13f, TXT, true), LinearLayout.LayoutParams(0, -2, 1f))
        wakeHeader.addView(wakeCount); wakeHeader.addView(wakeToggle)
        cw.addView(wakeHeader, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        renderWakePhrases()
        cw.addView(wakeList)
        val addRow = LinearLayout(this); addRow.gravity = Gravity.CENTER_VERTICAL
        val addIn = edit("Add wake phrase (e.g. okay saara)"); addIn.setSingleLine(true)
        val addBtn = btn("Add", ACC2) {
          val v = addIn.text.toString().trim()
          if (v.isNotEmpty()) { val cur = VoiceService.loadWakePhrases(Prefs.plain(this)); if (cur.none { it.equals(v, true) }) cur.add(v); val e = Prefs.plain(this).edit(); VoiceService.saveWakePhrases(e, cur); e.apply(); addIn.text.clear(); renderWakePhrases(); VoiceService.instance?.refreshWakeConfig(); toast("Wake phrase added") }
        }
        addRow.addView(addIn, LinearLayout.LayoutParams(0, -2, 1f))
        addRow.addView(addBtn, LinearLayout.LayoutParams(-2, -2))
        cw.addView(addRow)
        cw.addView(btn("Reset default wake phrases", SURF2) {
          val e = Prefs.plain(this).edit(); VoiceService.saveWakePhrases(e, VoiceService.DEFAULT_WAKE_PHRASES); e.apply(); renderWakePhrases(); VoiceService.instance?.refreshWakeConfig(); toast("Defaults restored")
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val timeoutTitle = tv("", 14f, TXT)
        val timeoutSeek = SeekBar(this); timeoutSeek.max = 999
        timeoutSeek.progress = Prefs.plain(this).getInt(VoiceService.PREF_SESSION_TIMEOUT_SEC, VoiceService.DEFAULT_SESSION_TIMEOUT_SEC).coerceIn(0, 999)
        val timeoutBtn = tv("", 13f, Color.WHITE, true)
        fun paintTimeout() {
          val on = Prefs.plain(this).getBoolean(VoiceService.PREF_SESSION_TIMEOUT_ENABLED, true)
          val sec = timeoutSeek.progress
          val effectiveOff = !on || sec <= 0
          timeoutBtn.text = if (effectiveOff) "Turn ON session timeout" else "Turn OFF session timeout"
          timeoutBtn.background = bg(if (!effectiveOff) ACC2 else SURF2, 18)
          timeoutBtn.setPadding(dp(14), dp(8), dp(14), dp(8))
          timeoutSeek.alpha = if (!effectiveOff) 1f else 0.45f
          timeoutTitle.text = if (effectiveOff) "Session timeout: OFF (0–999s). Active session stays on until you stop/mute Saara." else "Session timeout: ${sec}s (0–999). After this silence, wake phrase is required again."
        }
        paintTimeout()
        timeoutBtn.setOnClickListener {
          val curOn = Prefs.plain(this).getBoolean(VoiceService.PREF_SESSION_TIMEOUT_ENABLED, true) && timeoutSeek.progress > 0
          if (curOn) { Prefs.plain(this).edit().putBoolean(VoiceService.PREF_SESSION_TIMEOUT_ENABLED, false).apply(); toast("Session timeout OFF") }
          else {
            val sec = if (timeoutSeek.progress <= 0) VoiceService.DEFAULT_SESSION_TIMEOUT_SEC else timeoutSeek.progress
            timeoutSeek.progress = sec
            Prefs.plain(this).edit().putBoolean(VoiceService.PREF_SESSION_TIMEOUT_ENABLED, true).putInt(VoiceService.PREF_SESSION_TIMEOUT_SEC, sec).apply()
            toast("Session timeout ON")
          }
          paintTimeout(); VoiceService.instance?.refreshWakeConfig()
        }
        timeoutSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
          override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (fromUser) { val enabled = progress > 0; Prefs.plain(this@MainActivity).edit().putInt(VoiceService.PREF_SESSION_TIMEOUT_SEC, progress).putBoolean(VoiceService.PREF_SESSION_TIMEOUT_ENABLED, enabled).apply(); paintTimeout(); VoiceService.instance?.refreshWakeConfig() }
          }
          override fun onStartTrackingTouch(seekBar: SeekBar?) {}
          override fun onStopTrackingTouch(seekBar: SeekBar?) { toast("Session timeout saved") }
        })
        val tlp = LinearLayout.LayoutParams(-1, -2); tlp.topMargin = dp(12)
        cw.addView(timeoutTitle, tlp); cw.addView(timeoutBtn, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) }); cw.addView(timeoutSeek)
      },

      arrayOf("incoming call voice control answer reject message reply phone call toggle", "call", "incoming", "phone", "voice") to { r ->
        val cc = card(r)
        cc.addView(tv("Incoming Call Voice Control", 16f, bold = true))
        cc.addView(tv("When ON, Saara announces incoming calls and listens for answer/reject/message commands. When OFF, this voice control is disabled and normal phone behavior stays untouched.", 12f, SUB))
        val row = LinearLayout(this); row.gravity = Gravity.CENTER_VERTICAL
        row.addView(tv("Enable incoming-call voice control", 14f, TXT), LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(this); sw.isChecked = Prefs.on(this, "f_call_voice_control", true)
        sw.setOnCheckedChangeListener { _, v ->
          Prefs.plain(this).edit().putBoolean("f_call_voice_control", v).apply()
          VoiceService.instance?.refreshCalls()
          toast(if (v) "Incoming-call voice control ON" else "Incoming-call voice control OFF")
        }
        row.addView(sw); cc.addView(row)
        cc.addView(tv("OFF disables voice prompts, auto answer/reject voice triggers, and extended incoming-call mic listening windows.", 11f, SUB))
      },

      arrayOf("language priority bengali hindi english hinglish auto speak", "language", "bangla") to { r ->
        val cl = card(r)
        cl.addView(tv("Language priority", 16f, bold = true))
        cl.addView(tv("First-priority languages: Bengali, Hindi, English. Pick how Saara should speak by default.", 12f, SUB))
        val opts = listOf("auto" to "Auto", "bn" to "বাংলা", "hi" to "हिन्दी", "en" to "English", "hinglish" to "Hinglish")
        val chips = HashMap<String, TextView>()
        val paint = { val cur = Prefs.plain(this).getString("lang", "auto"); for ((k, v) in chips) { v.background = bg(if (k == cur) ACC2 else SURF2, 18); v.setTextColor(if (k == cur) Color.WHITE else TXT) } }
        val row = LinearLayout(this); row.setPadding(0, dp(10), 0, 0)
        for ((k, l) in opts) { val ch = chip(l) { Prefs.plain(this).edit().putString("lang", k).apply(); paint(); toast("Saved. Stop and Start Saara to apply.") }; chips[k] = ch; val lp = LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6); row.addView(ch, lp) }
        val hs = HorizontalScrollView(this); hs.isHorizontalScrollBarEnabled = false; hs.addView(row); cl.addView(hs); paint()
      },

      arrayOf("barge in interruption stop speech", "barge", "interrupt") to { r ->
        feature(r, "Barge-in interruption", "Stop Saara speech when user speaks a new command.", "f_barge_in", true, { true }, "", {})
      },

      arrayOf("confirm calls sms messages whatsapp telegram reply before sending", "confirm", "confirmation", "call", "sms", "message") to { r ->
        feature(r, "Confirm before calls", "Ask before placing calls.", "confirm_calls", true, { true }, "", {})
        feature(r, "Confirm before SMS/messages", "Ask before sending SMS/WhatsApp/Telegram/replies.", "confirm_messages", true, { true }, "", {})
      }
    ))

    // ---- AI & MODELS ----
    addCategory("AI & Models", "AI & Models", "Gemini connection, model selection, fallback, and retry behavior.", listOf(
      arrayOf("gemini api key brain model voice fallback retry offline 503 429 timeout detect supported models save", "api", "key", "gemini", "model", "brain", "voice", "retry") to { r ->
        val mc = card(r)
        mc.addView(tv("AI / Model Setup", 16f, bold = true))
        mc.addView(tv("Simple setup: API keys, model choice, and auto-fallback. Advanced options open in popup.", 12f, SUB))
        val status = tv("Status: ${ModelRouter.lastStatus(this).ifBlank { "No model fallback event yet." }}", 11f, SUB); status.setPadding(0, dp(8), 0, dp(8)); mc.addView(status)

        fun showPopup(title: String, build: (LinearLayout) -> Unit) {
          val sc = ScrollView(this)
          val inner = LinearLayout(this); inner.orientation = LinearLayout.VERTICAL
          inner.setPadding(dp(16), dp(12), dp(16), dp(8))
          sc.addView(inner)
          build(inner)
          AlertDialog.Builder(this).setTitle(title).setView(sc).setPositiveButton("Close", null).show()
        }

        mc.addView(btn("Gemini API & Brain Keys", ACC2) {
          showPopup("Gemini API & Brain Keys") { c3 ->
            c3.addView(tv("Brain A is the default Gemini key. Brain B is optional for peer review/failover.", 12f, SUB))
            val savedA = ModelRouter.brainAKey(this).isNotBlank()
            val savedB = ModelRouter.brainBKey(this).isNotBlank()
            val keyA = edit(if (savedA) "Brain A key saved ✓ (type to replace)" else "Paste Brain A Gemini API key", true)
            val keyB = edit(if (savedB) "Brain B key saved ✓ (type to replace)" else "Paste Brain B Gemini API key (optional)", true)
            c3.addView(tv("Brain A Gemini API key (default)", 12f, SUB)); c3.addView(keyA)
            c3.addView(tv("Brain B Gemini API key (peer/failover)", 12f, SUB)); c3.addView(keyB)
            val brainStatus = tv("Brain A: ${if (savedA) "set" else "missing"} · Brain B: ${if (savedB) "set" else "not set"} · Last used: ${ModelRouter.lastBrainUsed(this)}", 11f, SUB)
            c3.addView(brainStatus)
            val model = edit("Live model"); model.setText(Prefs.plain(this).getString("model", "gemini-3.1-flash-live-preview"))
            var voiceName = Prefs.plain(this).getString("voice_normal", Prefs.plain(this).getString("voice", "Aoede")) ?: "Aoede"
            c3.addView(tv("Live / Primary model", 12f, SUB)); c3.addView(model)
            val lp1 = LinearLayout.LayoutParams(-1, -2); lp1.topMargin = dp(8)
            c3.addView(btn("Pick model from list", SURF2) {
              val all = (MODELS + fetchedModels).distinct()
              AlertDialog.Builder(this).setTitle("Live models").setItems(all.toTypedArray()) { _, w -> model.setText(all[w]) }.show()
            }, lp1)
            c3.addView(btn("Fetch live models for my key", SURF2) {
              val k = keyA.text.toString().trim().ifBlank { ModelRouter.brainAKey(this) }
              if (k.isBlank()) toast("Add Brain A API key first") else fetchModels(k) { list -> if (list.isEmpty()) toast("No live models found (or key invalid)") else { fetchedModels.clear(); fetchedModels.addAll(list); toast("${list.size} model(s) found. Tap 'Pick model from list'.") } }
            }, lp1)
            c3.addView(btn("Test Brain keys / status", SURF2) {
              Thread {
                val a = keyA.text.toString().trim().ifBlank { ModelRouter.brainAKey(this) }
                val b = keyB.text.toString().trim().ifBlank { ModelRouter.brainBKey(this) }
                val aOk = a.isNotBlank() && ModelRouter.fetchSupportedModelsForKey(a).isNotEmpty()
                val bOk = b.isNotBlank() && ModelRouter.fetchSupportedModelsForKey(b).isNotEmpty()
                val msg = "Brain A: ${if (a.isBlank()) "missing" else if (aOk) "OK" else "error/quota/invalid"} · Brain B: ${if (b.isBlank()) "not set" else if (bOk) "OK" else "error/quota/invalid"}"
                runOnUiThread { brainStatus.text = msg; toast(msg) }
              }.start()
            }, lp1)
            val voiceBtn = btn("Default/Normal voice: $voiceName  ▾", SURF2) {}
            voiceBtn.setOnClickListener { AlertDialog.Builder(this).setTitle("Default / Normal Mode Voice").setItems(VOICES.toTypedArray()) { _, w -> voiceName = VOICES[w]; voiceBtn.text = "Default/Normal voice: $voiceName  ▾" }.show() }
            c3.addView(voiceBtn, lp1)
            c3.addView(btn("Save settings") {
              Prefs.plain(this).edit().putString("model", model.text.toString().trim()).putString("voice", voiceName).putString("voice_normal", voiceName).apply()
              val sec = Prefs.secure(this)
              val ed = sec.edit()
              if (keyA.text.isNotBlank()) { val v = keyA.text.toString().trim(); ed.putString("apiKey", v); ed.putString("brain_a_api_key", v) }
              if (keyB.text.isNotBlank()) { ed.putString("brain_b_api_key", keyB.text.toString().trim()) }
              ed.apply()
              keyA.text.clear(); keyB.text.clear()
              keyA.hint = "Brain A key saved ✓ (type to replace)"; keyB.hint = "Brain B key saved ✓ (type to replace)"
              brainStatus.text = "Brain A: ${if (ModelRouter.brainAKey(this).isNotBlank()) "set" else "missing"} · Brain B: ${if (ModelRouter.brainBKey(this).isNotBlank()) "set" else "not set"} · Last used: ${ModelRouter.lastBrainUsed(this)}"
              VoiceService.instance?.refreshVoiceConfig("settings_save")
              toast("Saved. Brain failover/peer review uses these keys.")
            }, lp1)
            c3.addView(btn("Get free Gemini API key", SURF2) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey"))) }, lp1)
          }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        mc.addView(btn("Model Selection & Fallback", SURF2) {
          showPopup("Model Selection & Fallback") { p ->
            p.addView(tv("Automatic model switching on 503/busy/rate-limit and task-aware model selection.", 12f, SUB))
            val autoSw = Switch(this); autoSw.text = "Auto-switch model on error / busy (503, 429, timeout)"; autoSw.isChecked = Prefs.on(this, "f_auto_model_fallback", true)
            autoSw.setOnCheckedChangeListener { _, v -> Prefs.plain(this).edit().putBoolean("f_auto_model_fallback", v).apply(); toast(if (v) "Auto model fallback ON" else "Auto model fallback OFF") }
            p.addView(autoSw)
            val smartSw = Switch(this); smartSw.text = "Smart task-based model selection"; smartSw.isChecked = Prefs.on(this, "f_smart_model", true)
            smartSw.setOnCheckedChangeListener { _, v -> Prefs.plain(this).edit().putBoolean("f_smart_model", v).apply(); toast(if (v) "Smart model selection ON" else "Smart model selection OFF") }
            p.addView(smartSw)
            val pStatus = tv("Status: ${ModelRouter.lastStatus(this).ifBlank { "No model fallback event yet." }}", 12f, SUB); pStatus.setPadding(0, dp(8), 0, dp(8)); p.addView(pStatus)
            fun labeledEdit(label: String, hint: String, value: String): EditText { p.addView(tv(label, 12f, SUB)); val e = edit(hint); e.setText(value); p.addView(e, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }); return e }
            val primary = labeledEdit("Live / Primary model", "e.g. gemini-3.1-flash-live-preview", ModelRouter.primaryModel(this))
            val arModel = labeledEdit("Fast / Lite auto-reply model (task)", "e.g. gemini-3.5-flash-lite", Prefs.plain(this).getString("model_auto_reply", ModelRouter.DEFAULT_TEXT_FAST.first()) ?: "")
            val visionModel = labeledEdit("Vision / screen analysis model (task)", "e.g. gemini-3.5-flash-lite", Prefs.plain(this).getString("model_vision", ModelRouter.DEFAULT_VISION.first()) ?: "")
            val complexModel = labeledEdit("Task / Smart complex reasoning model", "e.g. gemini-3.8-flash", Prefs.plain(this).getString("model_complex", ModelRouter.DEFAULT_TEXT_CAPABLE.first()) ?: "")
            p.addView(tv("Fallback model order (one per line, used on 503/busy/error)", 12f, SUB))
            val fb = edit("One model per line"); fb.minLines = 3; fb.setText(ModelRouter.fallbackModels(this).joinToString("\n")); p.addView(fb)
            fun seekInt(title:String, key:String, def:Int, min:Int, max:Int, suffix:String) {
              val lbl = tv("", 12f, TXT); fun paint() { lbl.text = "$title: ${Prefs.plain(this).getInt(key, def)}$suffix" }; paint(); p.addView(lbl)
              val sk = SeekBar(this); sk.max = max - min; sk.progress = (Prefs.plain(this).getInt(key, def) - min).coerceIn(0, max-min)
              sk.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) { Prefs.plain(this@MainActivity).edit().putInt(key, min + progress).apply(); paint() } }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })
              p.addView(sk)
            }
            seekInt("Retry count before fallback/fail", "model_retry_count", 2, 0, 5, "")
            seekInt("Retry delay", "model_retry_delay_ms", 1200, 250, 10000, " ms")
            val rowBtns = LinearLayout(this); rowBtns.orientation = LinearLayout.HORIZONTAL
            rowBtns.addView(btn("Save model settings", ACC2) {
              val pe = Prefs.plain(this).edit()
              pe.putString("model_primary", primary.text.toString().trim())
              pe.putString("model", primary.text.toString().trim().ifBlank { ModelRouter.primaryModel(this) })
              pe.putString("model_auto_reply", arModel.text.toString().trim())
              pe.putString("model_vision", visionModel.text.toString().trim())
              pe.putString("model_complex", complexModel.text.toString().trim())
              pe.apply()
              ModelRouter.saveFallbackModels(this, fb.text.toString().split('\n', ','))
              toast("Model settings saved. Restart Saara for live model changes.")
              pStatus.text = "Status: ${ModelRouter.lastStatus(this).ifBlank { "Saved." }}"; status.text = "Status: ${ModelRouter.lastStatus(this).ifBlank { "Saved." }}"
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
            rowBtns.addView(btn("Detect supported models", SURF2) {
              Thread {
                val models = ModelRouter.fetchSupportedModels(this)
                runOnUiThread {
                  if (models.isEmpty()) toast("No models detected (check API key/network)")
                  else {
                    ModelRouter.saveSupportedCache(this, models)
                    val cur = fb.text.toString().split('\n').map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
                    models.filter { it.contains("flash", true) || it.contains("pro", true) }.take(8).forEach { cur.add(it) }
                    fb.setText(cur.joinToString("\n"))
                    toast("Detected ${models.size} models; supported cache updated")
                  }
                }
              }.start()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            p.addView(rowBtns, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
          }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val offRow = LinearLayout(this); offRow.gravity = Gravity.CENTER_VERTICAL; offRow.setPadding(0, dp(10), 0, 0)
        offRow.addView(tv("Offline/503 fallback retry", 14f, TXT), LinearLayout.LayoutParams(0, -2, 1f))
        val offSw = Switch(this); offSw.isChecked = Prefs.on(this, "f_offline_retry", true)
        offSw.setOnCheckedChangeListener { _, v -> Prefs.plain(this).edit().putBoolean("f_offline_retry", v).apply() }
        offRow.addView(offSw); mc.addView(offRow)
        mc.addView(tv("Auto-retry transient network/503 errors with backoff.", 11f, SUB))
      }
    ))

    // ---- AUTO-REPLY & RULES ----
    addCategory("Auto-Reply & Rules", "Auto-Reply & Rules", "Notification replies, rules, automation, and logs.", listOf(
      arrayOf("notification auto reply master ai smart auto reply gemini group fallback sender names system instructions replying rules logs manage view", "auto-reply", "reply", "notification", "rules", "logs", "sender") to { r ->
        feature(r, "Notification auto-reply master", "Read incoming notifications and auto-reply with rules/AI. Works with Notification Access.", "f_notif", false, { notifOn() },
          "Enable Notification access", { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { c ->
          val aiRow = LinearLayout(this); aiRow.gravity = Gravity.CENTER_VERTICAL
          aiRow.addView(tv("AI smart auto-reply (Gemini)", 14f, TXT), LinearLayout.LayoutParams(0, -2, 1f))
          val aiSw = Switch(this); aiSw.isChecked = Prefs.on(this, "f_ai_reply", false)
          aiSw.setOnCheckedChangeListener { _, v -> Prefs.plain(this).edit().putBoolean("f_ai_reply", v).apply() }
          aiRow.addView(aiSw); c.addView(aiRow)

          val grpRow = LinearLayout(this); grpRow.gravity = Gravity.CENTER_VERTICAL
          grpRow.addView(tv("Reply in group chats (fallback)", 14f, TXT), LinearLayout.LayoutParams(0, -2, 1f))
          val grpSw = Switch(this); grpSw.isChecked = Prefs.on(this, "reply_groups", false)
          grpSw.setOnCheckedChangeListener { _, v -> Prefs.plain(this).edit().putBoolean("reply_groups", v).apply() }
          grpRow.addView(grpSw); c.addView(grpRow)

          c.addView(tv("Fallback sender names (CSV, when no rules match)", 12f, SUB))
          val names = edit("e.g. Mom, +9198..., WhatsApp"); names.setText(Prefs.plain(this).getString("reply_names", ""))
          names.doAfterTextChanged { Prefs.plain(this).edit().putString("reply_names", it.toString()).apply() }; c.addView(names)

          c.addView(tv("AI system instructions", 12f, SUB))
          val prompt = edit("Custom instructions for auto-replies"); prompt.minLines = 3
          prompt.setText(Prefs.plain(this).getString("ai_reply_prompt", null) ?: AiAutoReply.defaultPrompt())
          prompt.doAfterTextChanged { Prefs.plain(this).edit().putString("ai_reply_prompt", it.toString()).apply() }; c.addView(prompt)

          c.addView(btn("Manage Replying Rules (per-app/sender/quiet/chat/keywords)", SURF2) { showReplyRulesDialog() }, LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
          c.addView(btn("View auto-reply logs", SURF2) { showAutoReplyLogs() }, LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(6)})
        }
      },

      arrayOf("automation triggers rules post-task verification self-learning lessons mistake-to-rule open automation manager condition action", "automation", "trigger", "task", "verification", "lesson") to { r ->
        feature(r, "Post-task verification loop", "After UI/tool actions, verify screen/result and suggest retry path on failure.", "f_post_verify", true, { true }, "", {})
        feature(r, "Task self-learning / lessons", "Remember what worked/failed and store guardrail lessons from repeated mistakes.", "learn_tasks", true, { true }, "", {})
        feature(r, "Mistake-to-rule self-correction", "Convert repeated failures into actionable guardrail lessons/rules.", "f_mistake_lessons", true, { true }, "", {})
        val autoBtnCard = card(r)
        autoBtnCard.addView(tv("Automation rules & triggers", 16f, bold = true))
        autoBtnCard.addView(tv("Triggers: time, screen_on, screen_off, battery, notification, missed_call, active_app. Conditions: battery<20, screen off, notification contains otp, etc.", 12f, SUB))
        autoBtnCard.addView(btn("Open Automation Manager", ACC2) { select(2) }, LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
      }
    ))

    // ---- SCREEN & AUTOMATION ----
    addCategory("Screen & Automation", "Screen & Automation", "Screen control, sharing, overlay, clipboard, and OCR actions.", listOf(
      arrayOf("payment sensitive app assistance upi bank otp pin permission confirmation privacy delete remove", "payment", "sensitive", "upi", "permission", "confirm", "delete") to { r ->
        feature(r, "Sensitive action confirmation", "ON = Saara asks confirmation before sensitive actions (delete/remove/pay/send/transfer/order/submit). OFF = no confirmation prompts.", "f_confirm_sensitive_actions", true, { true }, "", {})
        feature(r, "Allow Payment & Sensitive App Assistance", "Default OFF. When ON, Saara can assist in payment/sensitive apps. PIN/OTP/password/biometric entry is never automated; secure screens still pause.", "f_allow_payment_sensitive", false, { true }, "", {}) { c ->
          c.addView(tv("Safety: secure/FLAG_SECURE screens pause for manual control. PIN/OTP/password/biometric never automated.", 11f, SUB))
        }
      },
      arrayOf("screen automation accessibility camera screen sharing live caption overlay labels floating bubble mic gating edge dock visibility clipboard copy paste screenask ocr qr barcode scan summarize autofill extract", "screen", "overlay", "bubble", "mic", "dock", "clipboard", "ocr", "qr", "barcode", "accessibility", "camera", "share") to { r ->
        feature(r, "Screen automation (Accessibility)", "Read screen, tap/type/scroll in other apps.", "f_ui", true, { a11yOn() }, "Enable Accessibility", { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        feature(r, "Camera & screen sharing", "Allow live camera/screen frames and one-shot screen capture/OCR.", "f_share", true, { has(Manifest.permission.CAMERA) }, "Allow camera", { requestPermissions(arrayOf(Manifest.permission.CAMERA), 3) })
        feature(r, "Live caption overlay (labels)", "Show/hide Saara overlay labels/caption pill over other apps. OFF = no overlay labels.", "f_overlay", true, { Settings.canDrawOverlays(this) }, "Allow overlay", { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) })
        feature(r, "Screen QR/Barcode scan", "Allow explicit one-shot QR/barcode scan from current screen (only when you ask). No background scanning.", "f_screen_code_scan", true, { true }, "", {})
        feature(r, "Floating bubble", "Messenger-style chat head. Tap to open panel; drag to X to hide. When ON, Saara shows it on every start/trigger.", "f_bubble", false, { Settings.canDrawOverlays(this) }, "Allow overlay", { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }) { c ->
          c.addView(tv("Bubble size", 12f, SUB))
          val sizeLabel = tv("", 13f, TXT)
          val sizeSeek = SeekBar(this); sizeSeek.max = 32; sizeSeek.progress = (Prefs.plain(this).getInt("bubble_size_dp", 58).coerceIn(44, 76) - 44)
          fun paintSize() { sizeLabel.text = "Size: ${44 + sizeSeek.progress}dp" }
          paintSize(); c.addView(sizeLabel); c.addView(sizeSeek)
          sizeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) { Prefs.plain(this@MainActivity).edit().putInt("bubble_size_dp", 44 + progress).apply(); paintSize(); VoiceService.instance?.refreshBubbleCustomization() } }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
          })
          val edgeRow = LinearLayout(this); edgeRow.gravity = Gravity.CENTER_VERTICAL
          edgeRow.addView(tv("Swipe bubble to edge to hide; tap or drag inward to reveal", 14f, TXT), LinearLayout.LayoutParams(0, -2, 1f))
          val edgeSw = Switch(this); edgeSw.isChecked = Prefs.on(this, "bubble_edge_hide", false)
          edgeSw.setOnCheckedChangeListener { _, v -> Prefs.plain(this).edit().putBoolean("bubble_edge_hide", v).apply(); VoiceService.instance?.refreshBubbleCustomization() }
          edgeRow.addView(edgeSw); c.addView(edgeRow)

        }
        feature(r, "Clipboard copy & paste", "Allow UI automation copy/paste helpers.", "f_clipboard", true, { true }, "", {})
        val scr = card(r)
        scr.addView(tv("ScreenAsk / OCR quick actions", 16f, bold = true))
        scr.addView(tv("Use when you want Saara to summarize or extract structured fields from the current screen.", 12f, SUB))
        val rowScr = LinearLayout(this); rowScr.orientation = LinearLayout.HORIZONTAL
        rowScr.addView(btn("Summarize screen", SURF2) { if (Bus.running) startActivity(Intent(this, ScreenAskActivity::class.java).putExtra("mode","capture").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else toast("Start Saara first") }, LinearLayout.LayoutParams(0,-2,1f).apply { rightMargin = dp(8) })
        rowScr.addView(btn("OCR / Autofill extract", SURF2) { if (Bus.running) startActivity(Intent(this, ScreenAskActivity::class.java).putExtra("mode","ocr").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else toast("Start Saara first") }, LinearLayout.LayoutParams(0,-2,1f))
        scr.addView(rowScr)
        val markersRow = LinearLayout(this); markersRow.gravity = Gravity.CENTER_VERTICAL
        markersRow.addView(tv("Overlay element label numbering (hit-map markers)", 14f, TXT), LinearLayout.LayoutParams(0, -2, 1f))
        val swMarkers = Switch(this); swMarkers.isChecked = Prefs.on(this, "f_marker_overlay", false) || Prefs.on(this, "markers_show", false)
        swMarkers.setOnCheckedChangeListener { _, on ->
          Prefs.plain(this).edit().putBoolean("f_marker_overlay", on).putBoolean("markers_show", on).apply()
          if (!on) { /* hide on next render */ }
        }
        markersRow.addView(swMarkers); scr.addView(markersRow)
      }
    ))

    // ---- APPEARANCE ----
    addCategory("Appearance", "Appearance", "Theme and layout style.", listOf(
      arrayOf("theme dark light appearance maya style layout", "theme", "dark", "light", "appearance") to { r ->
        val c = card(r)
        c.addView(tv("Theme", 16f, bold = true))
        c.addView(tv("Dark keeps Saara's obsidian look. Light uses a soft cool-ice/lavender Maya-inspired look.", 12f, SUB))
        val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL
        fun paintTheme() {
          val cur = Prefs.plain(this).getString("ui_theme", "dark") ?: "dark"
          for (i in 0 until row.childCount) {
            val b = row.getChildAt(i) as? TextView ?: continue
            val key = b.tag as? String ?: continue
            val sel = key == cur
            b.background = bg(if (sel) ACC2 else SURF2, 18)
            b.setTextColor(if (sel) Color.WHITE else TXT)
          }
        }
        listOf("dark" to "Dark", "light" to "Light").forEach { (k, label) ->
          val b = chip(label) {
            Prefs.plain(this).edit().putString("ui_theme", k).apply()
            toast("Theme: $label (reopening screen)")
            recreate()
          }
          b.tag = k
          val lp = LinearLayout.LayoutParams(0, -2, 1f); lp.rightMargin = dp(8)
          row.addView(b, lp)
        }
        (row.getChildAt(row.childCount - 1)?.layoutParams as? LinearLayout.LayoutParams)?.rightMargin = 0
        c.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        addSettingsUpdater { paintTheme() }
      }
    ))

    // ---- FEATURES (catalog) ----
    addCategory("Features", "Features", "Saara app-er sob features ek jaygay. Tap kore group expand/collapse korun.", listOf(
      arrayOf("features list all capabilities catalog what saara can do connection connector sheets github meta api background search research", "features", "catalog", "capabilities", "connection", "research") to { r ->
        val c = card(r)
        c.addView(tv("All Features", 16f, bold = true))
        c.addView(tv("Click a group to see features. Future features can be added here as new groups/items.", 12f, SUB))

        val groups = listOf(
          Triple("🎙️", "Voice & Live Assistant", listOf(
            "Live voice conversation" to "Gemini Live voice mode, wake phrase, mute/unmute, interrupt/barge-in.",
            "Wake word + always-ready mode" to "Wake phrase detection and background listening when enabled.",
            "Speak-while-listening" to "Saara can speak during active task/listening with self-echo suppression.",
            "Resume last task" to "Bubble ▶ button or say 'resume last task' to continue unfinished work.",
            "Voice language control" to "Bangla/Hindi/English/Hinglish priority and voice settings.",
            "100% accuracy capture rule" to "Cross-check screen+voice for numbers/names/IDs; asks on ambiguity before fill/save."
          )),
          Triple("🫧", "Floating Bubble & Call", listOf(
            "Floating bubble controls" to "Quick access bubble for start/stop/resume and status.",
            "Edge dock behavior" to "Edge-docked bubble pauses mic but keeps screen sharing/task running.",
            "Bubble status emojis" to "Shows thinking/executing/confused/error/working/viewing/saving/waiting/done/step states.",
            "Incoming call voice control" to "Separate ON/OFF toggle for voice prompts/auto answer-reject voice triggers."
          )),
          Triple("🖥️", "Screen & UI Automation", listOf(
            "Screen understanding" to "Reads UI via Accessibility and screen share; finds text/buttons/fields.",
            "Unified hit-map" to "hit_map merges accessibility targets (+optional OCR/Vision inputs) with bounds, clickable, parentClickable, offscreen, occluded, safeZone.",
            "Live numbered markers" to "Toggle on-screen numbered target markers for visual grounding (Screen & Automation settings / markers_show).",
            "Fast UI actions" to "Tap/type/scroll/swipe/back/home with self-healing retries and state verification.",
            "Game-grade gestures" to "tap_xy(count/hold), multi_tap, long_press, drag/swipe fast/slow, fling, draw/gesture_path, pinch, rotate, double_tap_drag_zoom, multi_chord, edge_swipe, slider_drag.",
            "Smart form autofill" to "Maps user-given data to correct fields and fills step-by-step with validation.",
            "Clipboard read/write" to "Copy/paste helpers for faster data entry.",
            "OCR / ScreenAsk" to "Summarize screen or extract structured fields from current screen.",
            "Screen QR/Barcode scan" to "Explicit one-shot QR/barcode read from screen (no background scan). Setting in Screen & Automation.",
            "Overlay labels on/off" to "Show/hide live caption overlay labels. Setting in Screen & Automation.",
            "System controls" to "Back/Home/Recents/Notifications/Quick Settings/Screenshot/Split-screen (device-supported)."
          )),
          Triple("🧠", "AI Brain & Models", listOf(
            "Dual Brain (A/B)" to "Two Gemini keys with failover/peer review support.",
            "Model routing/fallback" to "Task-aware model selection and auto fallback on 503/429/timeout.",
            "Best-effort execution" to "Continues with available context; asks only on concrete blockers.",
            "Context-to-action routing" to "Chooses gesture/action by screen goal (map/feed/form/game/interrupt).",
            "Capability self-awareness" to "Prompt includes real UI action registry so Saara avoids unsupported actions."
          )),
          Triple("🌐", "Web, Research & Learning", listOf(
            "Web assist" to "Open/fetch/search/save web procedures for portal workflows.",
            "Auto research/compare" to "Research query/URLs with summary, source links, differences, action suggestion.",
            "Background Search" to "Headless web search & URL research in background (no foreground browser). Read-only with citations.",
            "Guide learning" to "Learn from links/files/images/videos and save reusable guides.",
            "Skill/Playbook store (no-code)" to "Save/list/get/delete custom skills/playbooks.",
            "Structured export / table inspect" to "inspect_table and export_structured (JSON/CSV/Sheets/AppSheet payload)."
          )),
          Triple("🔌", "Connections & Integrations", listOf(
            "Connection manager" to "Connectors: Google Sheets, GitHub (extensible), Meta/custom APIs. Headless background actions with secure config.",
            "Google Sheets connector" to "Read/append/update sheets via secure config (no foreground UI, fail-closed writes).",
            "Background connector framework" to "Universal connector contract with secret redaction and confirmation for destructive/bulk writes."
          )),
          Triple("📋", "Productivity & Personal Assistant", listOf(
            "Daily briefing" to "Summary of pending tasks/session/reminders/chat context with action suggestions.",
            "Tasks & reminders" to "Create/list/manage tasks and reminders.",
            "Call notes + follow-up" to "Save call notes/action items and create follow-up reminder.",
            "Memory" to "Save/recall facts, notes, preferences, and task context.",
            "Task queue/checkpoint/resume" to "Queue tasks, pause/resume, checkpoint, rollback."
          )),
          Triple("👁️", "Camera, Vision & Guidance", listOf(
            "Camera Vision" to "Describe/analyze photos/screens, face remember (consent/local), invoice/day-book help.",
            "Guidance hints" to "Step guidance/status hints during tasks (AR-guidance foundation).",
            "Screen share" to "Live screen sharing for guided UI tasks."
          )),
          Triple("🤖", "Automation & Communication", listOf(
            "Notification auto-reply" to "Rule/AI based replies with safety controls.",
            "Automation rules" to "Trigger-condition-action automations.",
            "Calls/SMS/app actions" to "Device actions with confirmation gates where needed."
          )),
          Triple("📊", "Task Graph, Audit & Rules", listOf(
            "Action audit log" to "Redacted sensitive-safe log of actions, results, and verification state.",
            "Export/Copy/Clear audit" to "Export or copy audit log for debugging; clear when needed.",
            "Task graph state" to "Goal/step/status/screen/blocker summary and recent steps.",
            "Per-app UI rules" to "Allow/block UI automation per app package/name (Settings > App UI Rules).",
            "Per-app UI telemetry" to "DB-backed per-app/op success/latency stats (ui_perf) for adaptive tuning."
          )),
          Triple("🔒", "Safety & Privacy", listOf(
            "Payment/sensitive gate" to "Default OFF, explicit per-action confirmation, no silent approval.",
            "Secret protection" to "No PIN/OTP/password/biometric capture or bypass.",
            "Secure screen handling" to "FLAG_SECURE/restricted screens pause for manual control.",
            "Redacted logs" to "Sensitive values masked in audit/diagnostics."
          )),
          Triple("🚀", "Advanced / Future", listOf(
            "Device handoff (foundation)" to "Copy task handoff package for PC/browser agent workflow.",
            "More coming" to "New features will appear in this tab automatically as they are added."
          ))
        )

        groups.forEach { g ->
          val emoji = g.first; val gTitle = g.second; val items = g.third
          val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
          val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10)); background = bg(SURF2, 14)
          }
          val title = tv("$emoji  $gTitle (${items.size})", 14f, TXT, true)
          val arrow = tv("▸", 16f, SUB, true)
          header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
          header.addView(arrow)
          val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(10), dp(8), dp(10), dp(4)) }
          items.forEach { item ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            row.addView(tv("• ${item.first}", 13f, TXT, true))
            row.addView(tv(item.second, 12f, SUB))
            val dest = featureDestination(item.first)
            if (dest != null) {
              val status = featureStatusText(item.first)
              row.addView(tv(status, 11f, if (status.startsWith("Status: ready") || status.contains("configured") && !status.contains("not configured")) GOOD else ACC2))
              row.addView(tv("Tap to open →", 11f, ACC2))
              row.isClickable = true; row.isFocusable = true
              row.setOnClickListener { openFeatureDestination(dest) }
            }
            body.addView(row)
          }
          header.setOnClickListener {
            val open = body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            arrow.text = if (open) "▾" else "▸"
          }
          box.addView(header)
          box.addView(body)
          c.addView(box)
        }
      }
    ))

    // ---- TASK GRAPH & AUDIT ----
    addCategory("Task Graph & Audit", "Task Graph & Audit", "Task progress, resume state, and action audit trail.", listOf(
      arrayOf("task graph resume audit trail action log timeline steps blocker", "task", "resume", "audit", "steps") to { r ->
        val c = card(r)
        c.addView(tv("Task Graph / Resume", 16f, bold = true))
        c.addView(tv("Current/last task run state (local). Use Resume from bubble or say 'resume last task'.", 12f, SUB))
        val status = tv("", 12f, TXT)
        fun refresh() {
          val run = TaskRunStore.get(this)
          val audit = try { org.json.JSONArray(Prefs.plain(this).getString("action_audit_v1", "[]")).length() } catch (_: Exception) { 0 }
          status.text = if (run.goal.isBlank()) "No task saved.\nAudit entries: $audit" else
            "Goal: ${run.goal.take(180)}\nStatus: ${run.status}\nStep: ${run.step}${if (run.totalSteps>0) "/${run.totalSteps}" else ""}\nLast tool: ${run.lastTool}\nLast step: ${run.lastStep.take(140)}\nBlocker: ${run.blocker.ifBlank { "none" }.take(140)}\nLast screen: ${run.lastScreen.take(140)}\nAudit entries: $audit"
        }
        refresh()
        c.addView(status)
        val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL
        row.addView(btn("Refresh", SURF2) { refresh() }, LinearLayout.LayoutParams(0,-2,1f).apply { rightMargin = dp(8) })
        row.addView(btn("Export Audit", SURF2) {
          val txt = Tools.exportAuditPublic(this)
          val sv = ScrollView(this); val tvv = tv(txt, 11f, TXT); tvv.setPadding(dp(16),dp(12),dp(16),dp(12)); sv.addView(tvv)
          AlertDialog.Builder(this).setTitle("Action Audit (redacted)").setView(sv).setPositiveButton("Close", null)
            .setNeutralButton("Copy") { _, _ -> val cm = getSystemService(android.content.ClipboardManager::class.java); cm.setPrimaryClip(android.content.ClipData.newPlainText("Saara audit", txt)); toast("Audit copied") }
            .show()
        }, LinearLayout.LayoutParams(0,-2,1f))
        c.addView(row, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
        c.addView(btn("Clear Audit Log", SURF2) {
          Prefs.plain(this).edit().putString("action_audit_v1", "[]").apply(); refresh(); toast("Audit log cleared")
        }, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
      }
    ))

    // ---- CONNECTIONS ----
    addCategory("Connections", "Connections", "Background connectors and integrations (headless).", listOf(
      arrayOf("connection connector sheets google sheets github meta api integrations webhook token background connector", "connection", "connector", "sheets", "github", "meta", "api") to { r ->
        val c = card(r)
        c.addView(tv("Connection Manager", 16f, bold = true))
        c.addView(tv("Configure background connectors. Secrets are stored in secure prefs and redacted from logs. No foreground UI automation.", 12f, SUB))
        val status = tv("", 12f, TXT)
        fun refresh() {
          val gs = ConnectorRegistry.get("google_sheets")
          val configured = gs?.isConfigured(this) == true
          val p = Prefs.plain(this)
          val hasToken = !Prefs.secure(this).getString("connector_gsheets_bearer_token", "").isNullOrBlank()
          status.text = "Google Sheets: ${if (configured) "configured" else "not configured"}\nSpreadsheet ID: ${p.getString("connector_gsheets_spreadsheet_id", "")}\nDefault range: ${p.getString("connector_gsheets_default_range", "Sheet1!A1:Z100")}\nBearer token saved: $hasToken\n\nGitHub / Meta / custom APIs: extensible via Connector framework (coming next connectors)."
        }
        refresh(); c.addView(status)
        val sheetId = edit("Google Sheets Spreadsheet ID"); sheetId.setText(Prefs.plain(this).getString("connector_gsheets_spreadsheet_id", "")); c.addView(sheetId)
        val range = edit("Default range (e.g. Sheet1!A1:Z100)"); range.setText(Prefs.plain(this).getString("connector_gsheets_default_range", "Sheet1!A1:Z100")); c.addView(range)
        val token = edit("Bearer token (stored securely; leave blank to keep existing)"); c.addView(token)
        c.addView(btn("Save Google Sheets Config", ACC2) {
          val pe = Prefs.plain(this).edit()
          pe.putString("connector_gsheets_spreadsheet_id", sheetId.text.toString().trim())
          pe.putString("connector_gsheets_default_range", range.text.toString().trim().ifBlank { "Sheet1!A1:Z100" })
          pe.apply()
          val t = token.text.toString().trim()
          if (t.isNotBlank()) Prefs.secure(this).edit().putString("connector_gsheets_bearer_token", t).apply()
          token.setText("")
          refresh(); toast("Connector config saved")
        }, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
        c.addView(btn("Health Check", SURF2) {
          val r = ConnectorRegistry.execute(this, "google_sheets", "health", org.json.JSONObject())
          toast(if (r.ok) r.message else r.message)
          refresh()
        }, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })

        c.addView(tv("AppSheet webhook (consolidated)", 14f, TXT, true).apply { setPadding(0, dp(14), 0, dp(4)) })
        c.addView(tv("Used for staff-wise day-book submission after confirmation.", 12f, SUB))
        val wh = edit("AppSheet webhook URL (https://...)")
        wh.setText(Prefs.plain(this).getString("appsheet_webhook_url", ""))
        c.addView(wh)
        c.addView(btn("Save AppSheet webhook", SURF2) {
          val url = wh.text.toString().trim()
          if (url.isNotBlank() && !url.startsWith("https://")) { toast("Use a valid https:// webhook URL"); return@btn }
          Prefs.plain(this).edit().putString("appsheet_webhook_url", url).apply(); toast(if (url.isBlank()) "Webhook cleared" else "AppSheet webhook saved")
        }, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
      }
    ))

    // ---- BACKGROUND SEARCH ----
    addCategory("Background Search", "Background Search", "Headless web search and URL research (no foreground browser).", listOf(
      arrayOf("background search research headless web url fetch citations summary", "background", "search", "research", "headless", "url") to { r ->
        val c = card(r)
        c.addView(tv("Background Search / Research", 16f, bold = true))
        c.addView(tv("Runs headless web search + URL extraction in background. Read-only, citations included, blocked/login/CAPTCHA pages reported (no fabrication).", 12f, SUB))
        c.addView(btn("Open Background Search", ACC2) { openBackgroundSearchScreen() }, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
      }
    ))

    // ---- APP UI RULES ----
    addCategory("App UI Rules", "App UI Rules", "Per-app allow/block rules for UI automation.", listOf(
      arrayOf("app rules allow block ui automation per app", "allow", "block", "rules", "app") to { r ->
        val c = card(r)
        c.addView(tv("Per-app UI Rules", 16f, bold = true))
        c.addView(tv("Optional. Leave Allow empty to allow all (except blocked). Use package/name fragments, comma or newline separated.", 12f, SUB))
        val rules = try { org.json.JSONObject(Prefs.plain(this).getString("app_ui_rules_json", "{}")) } catch (_: Exception) { org.json.JSONObject() }
        val allow = edit("Allow list (empty = all)"); allow.setText(rules.optString("allow","")); c.addView(allow)
        val block = edit("Block list"); block.setText(rules.optString("block","")); c.addView(block)
        c.addView(btn("Save Rules", ACC2) {
          val o = org.json.JSONObject().put("allow", allow.text.toString().trim()).put("block", block.text.toString().trim())
          Prefs.plain(this).edit().putString("app_ui_rules_json", o.toString()).apply()
          toast("App UI rules saved")
        }, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
      }
    ))

    // ---- PERMISSIONS / MEMORY & DATA ----
    addCategory("Permissions & Access", "Permissions & Access", "All required permissions and system access in one place.", listOf(
      arrayOf("permissions system readiness notification listener accessibility overlay battery optimization phone sms contacts call log restricted settings grant restricted permission app info allow restricted settings sideloaded", "permission", "ready", "battery", "accessibility", "overlay", "restricted") to { r ->
        val ready = card(r)
        fun statusRow(label: String, ok: Boolean, actionLabel: String, action: () -> Unit): View {
          val row = LinearLayout(this); row.gravity = Gravity.CENTER_VERTICAL; row.setPadding(0, dp(6), 0, dp(6))
          val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL
          col.addView(tv(label, 14f, TXT, true))
          col.addView(tv(if (ok) "Ready" else "Action needed", 12f, if (ok) GOOD else WARN))
          row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
          if (!ok) row.addView(btn(actionLabel, SURF2, action), LinearLayout.LayoutParams(-2, -2))
          return row
        }
        var readyBuilt = false
        addSettingsUpdater {
          try {
            if (!readyBuilt || ready.childCount == 0) {
              ready.removeAllViews()
              ready.addView(tv("Permissions & System Readiness", 16f, bold = true))
              ready.addView(tv("Live status and one-tap shortcuts for required system access.", 12f, SUB))
              ready.addView(statusRow("Notification Listener", notifOn(), "Open") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
              ready.addView(statusRow("Accessibility Service", a11yOn(), "Open") { try { startActivity(Intent(RestrictedSettingsSupport.accessibilityAction()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast("Accessibility settings unavailable") } })
              val grantRow = LinearLayout(this); grantRow.gravity = Gravity.CENTER_VERTICAL; grantRow.setPadding(0, dp(6), 0, dp(6))
              val grantCol = LinearLayout(this); grantCol.orientation = LinearLayout.VERTICAL
              grantCol.addView(tv("Grant Restricted Permission", 14f, TXT, true))
              grantCol.addView(tv("If Android blocks Accessibility on sideloaded build, allow restricted settings from App Info.", 12f, SUB))
              grantRow.addView(grantCol, LinearLayout.LayoutParams(0, -2, 1f))
              grantRow.addView(btn("Guide", SURF2) { showRestrictedSettingsHelp() }, LinearLayout.LayoutParams(-2, -2))
              ready.addView(grantRow)
              ready.addView(statusRow("Overlay permission", Settings.canDrawOverlays(this), "Open") { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) })
              val pm = getSystemService(PowerManager::class.java)
              val battOk = try { pm?.isIgnoringBatteryOptimizations(packageName) == true } catch (_: Exception) { false }
              ready.addView(statusRow("Battery optimization exemption", battOk, "Open") {
                try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } catch (_: Exception) { try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {} }
              })
              ready.addView(statusRow("Phone/SMS/Contacts/Call log", has(Manifest.permission.CALL_PHONE) && has(Manifest.permission.SEND_SMS) && has(Manifest.permission.READ_SMS) && has(Manifest.permission.READ_CONTACTS) && has(Manifest.permission.READ_CALL_LOG), "Grant") {
                requestPermissions(arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS, Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_PHONE_STATE), 2)
              })
              readyBuilt = true
            }
          } catch (_: Exception) {}
        }
      }
    ))

    addCategory("Memory & Data", "Memory & Data", "Memory, cloud sync, chat history, and session continuity.", listOf(
      arrayOf("memory pruning retention ledger open memory inspector fact prune days ledger rows cloud sync firebase firestore", "memory", "prune", "ledger", "cloud", "sync", "inspector") to { r ->
        feature(r, "Memory pruning (3D+ low-use)", "Auto-prune old unused, unpinned facts.", "f_mem_prune", true, { true }, "", {})
        val memCard = card(r)
        memCard.addView(tv("Memory retention & ledger", 16f, bold = true))
        fun seekSetting(title:String, key:String, def:Int, min:Int, max:Int, suffix:String) {
          val label = tv("", 13f, TXT)
          fun paint(){ label.text = "$title: ${Prefs.plain(this).getInt(key,def)}$suffix" }
          paint(); memCard.addView(label)
          val sk = SeekBar(this); sk.max=max-min; sk.progress=(Prefs.plain(this).getInt(key,def)-min).coerceIn(0,max-min)
          sk.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { if(fromUser){ Prefs.plain(this@MainActivity).edit().putInt(key,min+progress).apply(); paint() } }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
          }); memCard.addView(sk)
        }
        seekSetting("Fact prune days", "mem_prune_days", 3, 1, 30, " days")
        seekSetting("Ledger recent rows", "ledger_recent_n", 10, 5, 50, " rows")
        memCard.addView(btn("Open Memory Inspector", SURF2) { select(1) }, LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
        val cloud = card(r)
        cloud.addView(tv("Cloud sync (Firebase/Firestore)", 16f, bold = true))
        cloud.addView(tv("Current build: no Firebase/Firestore dependency detected in this repo. Memory remains local-first. Add Firebase config/dependencies to enable cloud sync controls.", 12f, SUB))
        cloud.addView(tv("Status: Not configured", 13f, WARN))

        val integ = card(r)
        integ.addView(tv("Vision integrations", 16f, bold = true))
        integ.addView(tv("Invoice/Bill -> Vyapar: Saara extracts and prepares summary; opens Vyapar for review before financial writes. Day-book -> AppSheet: configure webhook for staff-wise submission after confirmation.", 12f, SUB))
        val wh = edit("AppSheet webhook URL (https://...)")
        wh.setText(Prefs.plain(this).getString("appsheet_webhook_url", ""))
        integ.addView(wh)
        integ.addView(btn("Save AppSheet webhook", SURF2) {
          val url = wh.text.toString().trim()
          if (url.isNotEmpty() && !url.startsWith("https://") && !url.startsWith("http://")) { toast("Enter a valid http/https URL"); return@btn }
          Prefs.plain(this).edit().putString("appsheet_webhook_url", url).apply(); toast(if (url.isBlank()) "Webhook cleared" else "AppSheet webhook saved")
        }, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
      },

      arrayOf("chat history session continuity resume recent session task clear chat history clear recent session state", "chat", "history", "session", "continuity", "clear") to { r ->
        val c4 = card(r)
        c4.addView(tv("Chat history & session continuity", 16f, bold = true))
        c4.addView(tv("Old chats stay on-device and load as you scroll up. Recent session context can resume after reconnect/restart.", 12f, SUB))
        val contRow = LinearLayout(this); contRow.gravity = Gravity.CENTER_VERTICAL
        contRow.addView(tv("Resume recent session/task", 14f, TXT), LinearLayout.LayoutParams(0, -2, 1f))
        val contSw = Switch(this); contSw.isChecked = Prefs.on(this, "f_session_continuity", true)
        contSw.setOnCheckedChangeListener { _, v -> Prefs.plain(this).edit().putBoolean("f_session_continuity", v).apply(); toast(if (v) "Session continuity ON" else "Session continuity OFF") }
        contRow.addView(contSw); c4.addView(contRow)
        val st = try { Db.get(this).sessionState() } catch (_: Exception) { null }
        val recent = try { Db.get(this).chatRecent(8) } catch (_: Exception) { emptyList() }
        val summary = buildString {
          append("Saved turns: ").append(recent.size).append(" recent loaded")
          if (st != null && st.updatedTs > 0) {
            append("\nStatus: ").append(st.status)
            if (st.activeGoal.isNotBlank()) append("\nActive goal: ").append(st.activeGoal.take(120))
            if (st.pending.isNotBlank()) append("\nPending: ").append(st.pending.take(120))
            if (st.lastError.isNotBlank()) append("\nLast issue: ").append(st.lastError.take(120))
          }
        }
        c4.addView(tv(summary, 12f, SUB))
        val lp1 = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        c4.addView(btn("Clear chat history", SURF2) {
          AlertDialog.Builder(this).setMessage("Delete all saved chats? Learned memory and shop data stay.").setPositiveButton("Delete") { _, _ -> Bus.clear(); Bus.add("system", "Chat history cleared.", true); refresh() }.setNegativeButton("Cancel", null).show()
        }, lp1)
        c4.addView(btn("Clear recent session state", SURF2) {
          AlertDialog.Builder(this).setMessage("Clear recent session state? This removes active/pending session continuity but keeps chat history.").setPositiveButton("Clear") { _, _ ->
            try { Db.get(this).sessionStateClear(true) } catch (_: Exception) {}
            Bus.add("system", "Recent session state cleared.", true); toast("Recent session state cleared"); refresh()
          }.setNegativeButton("Cancel", null).show()
        }, lp1)
      }
    ))

    // Footer
    if (settingsSearchQuery.isBlank() && settingsCategory == "All") {
      val c5 = card(root); c5.gravity = Gravity.CENTER_HORIZONTAL; c5.background = bg(SURF, 20)
      val img = ImageView(this); img.setImageResource(R.drawable.logo_full)
      c5.addView(img, LinearLayout.LayoutParams(dp(120), dp(120)))
      c5.addView(tv("Saara AI Agent", 16f, TXT, true).apply { gravity = Gravity.CENTER })
      c5.addView(tv("Your on-device assistant settings, organized and ready.", 12f, SUB).apply { gravity = Gravity.CENTER })
    }
  }

  private fun buildAutomation(): View {
    val (sv, root) = page()
    heading(root, "Tasks & Automation", "Condition + Trigger + Action rules, plus scheduled reminders.")
    val autoCard = card(root)
    autoCard.addView(tv("Automation rules", 16f, bold = true))
    autoCard.addView(tv("Triggers: time, screen_on, screen_off, battery, notification, missed_call, active_app. Condition examples: battery<20, screen off, notification contains otp. Action: text Saara should execute.", 12f, SUB))
    autoCard.addView(btn("Add automation rule", ACC2) { showAutoRuleEditor(null) { rebuildTasks() } }, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
    taskBox = card(root)
    return sv
  }

  private fun showAutoRuleEditor(existing: AutoRule?, onDone: () -> Unit) {
    val db = Db.get(this)
    val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL; root.setPadding(dp(12), dp(8), dp(12), dp(8))
    fun e(h:String,v:String="") = edit(h).apply { setText(v) }
    val name = e("Rule name", existing?.name ?: "")
    val trigger = e("Trigger: time/screen_on/screen_off/battery/notification/missed_call/active_app", existing?.trigger ?: "time")
    val condition = e("Condition (e.g. battery<20, screen off, notification contains bank)", existing?.condition ?: "")
    val action = e("Action (Saara command/text)", existing?.action ?: "")
    val cooldown = e("Cooldown minutes", ((existing?.cooldownMs ?: 0L)/60000L).toString())
    val enabled = Switch(this); enabled.text="Enabled"; enabled.isChecked = existing?.enabled ?: true
    listOf<View>(name,trigger,condition,action,cooldown,enabled).forEach { root.addView(it) }
    AlertDialog.Builder(this).setTitle(if (existing==null) "Add automation rule" else "Edit automation rule").setView(ScrollView(this).apply{addView(root)})
      .setPositiveButton("Save") { _, _ ->
        val r = AutoRule(existing?.id ?: 0, name.text.toString(), enabled.isChecked, trigger.text.toString(), condition.text.toString(), action.text.toString(), (cooldown.text.toString().toLongOrNull() ?: 0L)*60000L, existing?.lastFiredMs ?: 0L, System.currentTimeMillis())
        if (existing==null) db.autoRuleAdd(r) else db.autoRuleUpdate(r)
        Automation.scheduleAll(this); onDone()
      }.setNegativeButton("Cancel", null).show()
  }

  private fun showReplyRulesDialog() {
    val db = Db.get(this)
    val box = LinearLayout(this); box.orientation = LinearLayout.VERTICAL; box.setPadding(dp(12), dp(8), dp(12), dp(8))
    fun refresh() {
      box.removeAllViews()
      box.addView(tv("Replying Rules control where/when Saara replies. First matching block/quiet/screen-off rule can stop replies; matching allow rules add instructions.", 12f, SUB))
      box.addView(btn("Add rule", ACC2) { showReplyRuleEditor(null) { showReplyRulesDialog() } }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
      val rules = db.replyRules()
      if (rules.isEmpty()) box.addView(tv("No rules yet. Fallback uses sender filter + group toggle.", 13f, SUB))
      for (r in rules) {
        val card = LinearLayout(this); card.orientation = LinearLayout.VERTICAL; card.background = bg(SURF2, 14); card.setPadding(dp(10), dp(8), dp(10), dp(8))
        val top = LinearLayout(this); top.gravity = Gravity.CENTER_VERTICAL
        top.addView(tv(r.name.ifBlank { "Rule ${r.id}" }, 14f, TXT, true), LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(this); sw.isChecked = r.enabled; sw.setOnCheckedChangeListener { _, v -> db.replyRuleSetEnabled(r.id, v) }
        top.addView(sw); card.addView(top)
        card.addView(tv("apps=${r.apps.ifBlank { "any" }} · senders=${r.senders.ifBlank { "any" }} · vip=${r.vipSenders.ifBlank { "none" }} · mute=${r.muteSenders.ifBlank { "none" }} · chat=${r.chatType} · mode=${r.mode}", 11f, SUB))
        card.addView(tv("keywords=${r.keywords.ifBlank { "any" }} · quiet=${r.quietStart.ifBlank { "--" }}-${r.quietEnd.ifBlank { "--" }} · screenOffOnly=${r.screenOffOnly}", 11f, SUB))
        if (r.instruction.isNotBlank()) card.addView(tv("instruction: ${r.instruction}", 11f, SUB))
        if (r.replyData.isNotBlank()) card.addView(tv("reply data: configured (${r.replyData.take(60).replace("\n", " ")}${if (r.replyData.length > 60) "…" else ""})", 11f, ACC))
        val actions = LinearLayout(this)
        actions.addView(btn("Edit", SURF) { showReplyRuleEditor(r) { showReplyRulesDialog() } }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(btn("Delete", SURF) { db.replyRuleDelete(r.id); refresh() }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(actions)
        box.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
      }
    }
    refresh()
    val sv = ScrollView(this); sv.addView(box)
    AlertDialog.Builder(this).setTitle("Replying Rules").setView(sv).setPositiveButton("Close", null).show()
  }

  private fun showReplyRuleEditor(existing: ReplyRule?, onDone: () -> Unit) {
    val db = Db.get(this)
    val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL; root.setPadding(dp(12), dp(8), dp(12), dp(8))
    fun e(h: String, v: String = "") = edit(h).apply { setText(v) }
    val name = e("Rule name", existing?.name ?: "")
    val apps = e("Apps CSV: whatsapp,whatsapp_business,instagram,telegram (empty=any)", existing?.apps ?: "")
    val senders = e("Allow senders/contacts CSV (empty=any)", existing?.senders ?: "")
    val blocked = e("Blocked senders/contacts CSV", existing?.blockedSenders ?: "")
    val vip = e("VIP senders CSV (extra careful, can bypass draft-only)", existing?.vipSenders ?: "")
    val mute = e("Mute senders CSV (never auto-reply)", existing?.muteSenders ?: "")
    val chatType = e("Chat type: any/direct/group", existing?.chatType ?: "any")
    val keywords = e("Keywords CSV (empty=any)", existing?.keywords ?: "")
    val quietStart = e("Quiet start HH:mm (optional)", existing?.quietStart ?: "")
    val quietEnd = e("Quiet end HH:mm (optional)", existing?.quietEnd ?: "")
    val instruction = e("Per-rule reply instruction (optional)", existing?.instruction ?: "")
    val replyData = e("Per-rule reply data (optional)", existing?.replyData ?: ""); replyData.minLines = 3
    root.addView(tv("Saara checks this data first when replying for this rule. Put facts, FAQs, prices, availability, or answers here.", 11f, SUB))
    val mode = e("Mode: ai/block", existing?.mode ?: "ai")
    val screenOff = Switch(this); screenOff.text = "Only when screen is off"; screenOff.isChecked = existing?.screenOffOnly == true
    val enabled = Switch(this); enabled.text = "Enabled"; enabled.isChecked = existing?.enabled ?: true
    listOf<View>(name, apps, senders, blocked, vip, mute, chatType, keywords, quietStart, quietEnd, instruction, replyData, mode, screenOff, enabled).forEach { root.addView(it) }
    AlertDialog.Builder(this).setTitle(if (existing == null) "Add Replying Rule" else "Edit Replying Rule").setView(ScrollView(this).apply { addView(root) })
      .setPositiveButton("Save") { _, _ ->
        val r = ReplyRule(existing?.id ?: 0, name.text.toString(), enabled.isChecked, apps.text.toString(), senders.text.toString(), blocked.text.toString(), chatType.text.toString(), keywords.text.toString(), quietStart.text.toString(), quietEnd.text.toString(), screenOff.isChecked, mode.text.toString(), instruction.text.toString(), System.currentTimeMillis(), vip.text.toString(), mute.text.toString(), replyData.text.toString())
        if (existing == null) db.replyRuleAdd(r) else db.replyRuleUpdate(r)
        onDone()
      }
      .setNegativeButton("Cancel", null).show()
  }

  private fun showAutoReplyLogs() {
    AiAutoReply.loadPersisted(this)
    SaaraNotifications.requestRebindIfPossible(this)
    val status = buildString {
      append("Notification access: ").append(if (notifOn()) "ON" else "OFF")
      append("\nListener connected: ").append(if (SaaraNotifications.isConnected()) "YES" else "NO")
      append("\nNotification auto-reply: ").append(if (Prefs.on(this@MainActivity, "f_notif", false)) "ON" else "OFF")
      append("\nAI smart auto-reply: ").append(if (Prefs.on(this@MainActivity, "f_ai_reply", false)) "ON" else "OFF")
      append("\nBrain A API key: ").append(if (ModelRouter.brainAKey(this@MainActivity).isBlank()) "MISSING" else "SET")
      append("\nBrain B API key: ").append(if (ModelRouter.brainBKey(this@MainActivity).isBlank()) "NOT SET" else "SET")
      append("\nLast brain used: ").append(ModelRouter.lastBrainUsed(this@MainActivity))
    }
    val logs = AiAutoReply.logs()
    val body = if (logs.isEmpty()) "No auto-reply activity yet.\n\nTip: enable Notification access, Notification auto-reply, and AI smart auto-reply; set Gemini API key in Settings." else logs.joinToString("\n\n————————————\n\n")
    val msg = "$status\n\n—— LOGS ——\n$body"
    val sv = ScrollView(this)
    val t = tv(msg, 13f, TXT); t.setPadding(dp(16), dp(12), dp(16), dp(12)); t.setTextIsSelectable(true)
    sv.addView(t)
    AlertDialog.Builder(this).setTitle("Auto-reply logs (latest first)").setView(sv)
      .setPositiveButton("Close", null)
      .setNeutralButton("Copy") { _, _ ->
        val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Saara auto-reply logs", msg))
        toast("Logs copied")
      }
      .setNegativeButton("Clear") { _, _ -> AiAutoReply.clearLogs(); toast("Logs cleared") }
      .show()
  }

  private fun rebuildTasks() {
    taskBox.removeAllViews()
    val db = Db.get(this)
    taskBox.addView(tv("Automation rules", 15f, bold = true))
    val ars = try { db.autoRules() } catch (_: Exception) { emptyList() }
    if (ars.isEmpty()) taskBox.addView(tv("No automation rules yet.", 13f, SUB))
    for (r in ars) {
      val row = LinearLayout(this); row.orientation = LinearLayout.VERTICAL; row.background = bg(SURF2, 12); row.setPadding(dp(10),dp(8),dp(10),dp(8))
      val top = LinearLayout(this); top.gravity = Gravity.CENTER_VERTICAL
      top.addView(tv(r.name.ifBlank { "Rule ${r.id}" }, 14f, TXT, true), LinearLayout.LayoutParams(0,-2,1f))
      val sw = Switch(this); sw.isChecked = r.enabled; sw.setOnCheckedChangeListener { _,v -> db.autoRuleSetEnabled(r.id,v); Automation.scheduleAll(this); rebuildTasks() }
      top.addView(sw); row.addView(top)
      row.addView(tv("trigger=${r.trigger} · condition=${r.condition.ifBlank{"any"}} · cooldown=${r.cooldownMs/60000}m", 11f, SUB))
      row.addView(tv("action: ${r.action}", 12f, TXT))
      val acts = LinearLayout(this)
      acts.addView(btn("Edit", SURF) { showAutoRuleEditor(r) { rebuildTasks() } }, LinearLayout.LayoutParams(0,-2,1f))
      acts.addView(btn("Delete", SURF) { db.autoRuleDelete(r.id); Automation.cancel(this,r.id); rebuildTasks() }, LinearLayout.LayoutParams(0,-2,1f))
      row.addView(acts)
      taskBox.addView(row, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
    }
    gap(taskBox, 10)
    taskBox.addView(tv("Scheduled tasks", 15f, bold = true))
    val ts = db.tasks()
    if (ts.isEmpty()) { taskBox.addView(tv("No scheduled tasks yet.", 13f, SUB)); return }
    for (t in ts) {
      val r = LinearLayout(this); r.gravity = Gravity.CENTER_VERTICAL
      val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL
      col.addView(tv(t.text, 14f)); col.addView(tv(hhmm(t.whenMs) + if (t.repeatMs > 0) "  •  repeats" else "", 12f, SUB))
      r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
      val x = tv("✕", 18f, BAD); x.setPadding(dp(12), dp(6), dp(4), dp(6)); x.setOnClickListener { Scheduler.cancel(this, t.id); rebuildTasks() }
      r.addView(x); taskBox.addView(r); gap(taskBox, 6)
    }
  }

  // ---------- LEARNING ----------
  private fun buildLearning(): View {
    val (sv, root) = page()
    heading(root, "Memory & Knowledge", "Search, clean duplicates, manage rules/lessons, and record/replay behaviors.")
    val search = edit("Search memory, rules, lessons, behaviors...")
    search.setSingleLine(true); search.setText(learnSearchQuery); search.setSelection(search.text?.length ?: 0)
    search.doAfterTextChanged { val q = it?.toString() ?: ""; if (q != learnSearchQuery) { learnSearchQuery = q; rebuildLearning() } }
    root.addView(search, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    val chipsRow = LinearLayout(this); chipsRow.orientation = LinearLayout.HORIZONTAL
    learnFilterChips.clear()
    val filters = listOf("All", "Knowledge/Memory", "Rules", "Lessons", "Behaviors", "Guides")
    for (f in filters) {
      val c = chip(f) { if (learnFilter != f) { learnFilter = f; paintLearnFilterChips(); rebuildLearning() } }
      learnFilterChips[f] = c
      val lp = LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(8); lp.topMargin = dp(8); chipsRow.addView(c, lp)
    }
    val hs = HorizontalScrollView(this); hs.isHorizontalScrollBarEnabled = false; hs.addView(chipsRow); root.addView(hs)
    paintLearnFilterChips()
    learnBox = LinearLayout(this); learnBox.orientation = LinearLayout.VERTICAL; root.addView(learnBox)
    rebuildLearning()
    return sv
  }

  private fun hour12(h: Int) = (if (h % 12 == 0) 12 else h % 12).toString() + (if (h < 12) " AM" else " PM")

  private fun learnMatches(text: String): Boolean {
    val q = learnSearchQuery.trim().lowercase(Locale.getDefault())
    return q.isBlank() || text.lowercase(Locale.getDefault()).contains(q)
  }

  private fun paintLearnFilterChips() {
    for ((f, v) in learnFilterChips) {
      val sel = f == learnFilter
      v.background = bg(if (sel) ACC2 else SURF2, 18)
      v.setTextColor(if (sel) Color.WHITE else TXT)
    }
  }

  private fun rebuildLearning() {
    if (!::learnBox.isInitialized) return
    learnBox.removeAllViews()
    val db = Db.get(this)
    val factsAll = try { db.facts() } catch (_: Exception) { emptyList() }
    val rulesAll = try { db.rules() } catch (_: Exception) { emptyList() }
    val behaviorsAll = try { db.behaviors() } catch (_: Exception) { emptyList() }
    val guidesAll = try { db.guides(200) } catch (_: Exception) { emptyList() }
    val lessons = factsAll.filter { it.cat.equals("mistakes_and_lessons", true) }
    val knowledge = factsAll.filter { !it.cat.equals("mistakes_and_lessons", true) }
    val dupFacts = try { db.findDuplicateFacts().sumOf { (it.size - 1).coerceAtLeast(0) } } catch (_: Exception) { 0 }
    val dupRules = try { db.findDuplicateRules().sumOf { (it.size - 1).coerceAtLeast(0) } } catch (_: Exception) { 0 }
    val dupCount = dupFacts + dupRules

    val sum = card(learnBox, padH = 12, padV = 10, topMargin = 8, radius = 14)
    sum.addView(tv("Summary", 14f, bold = true))
    sum.addView(tv("Knowledge ${knowledge.size} · Rules ${rulesAll.size} · Lessons ${lessons.size} · Behaviors ${behaviorsAll.size} · Guides ${guidesAll.size}", 12f, TXT))
    sum.addView(tv("Duplicates: $dupCount${if (dupCount > 0) " (facts $dupFacts, rules $dupRules)" else ""}", 11f, if (dupCount > 0) WARN else GOOD))
    val sumRow = LinearLayout(this); sumRow.orientation = LinearLayout.HORIZONTAL
    sumRow.addView(smallBtn("Clean Duplicates", if (dupCount > 0) ACC2 else SURF) {
      val fDup = db.findDuplicateFacts(); val rDup = db.findDuplicateRules()
      val total = fDup.sumOf { it.size - 1 } + rDup.sumOf { it.size - 1 }
      if (total == 0) { toast("No duplicates found"); return@smallBtn }
      val preview = buildString {
        append("Remove/merge $total duplicate entries?\n\n")
        fDup.take(3).forEach { g -> append("• Fact: ").append(g.first().text.take(70)).append(" (+${g.size - 1})\n") }
        rDup.take(3).forEach { g -> append("• Rule: ").append(g.first().text.take(70)).append(" (+${g.size - 1})\n") }
      }
      AlertDialog.Builder(this).setTitle("Clean Duplicates").setMessage(preview)
        .setPositiveButton("Clean") { _, _ -> val rf = db.cleanDuplicateFacts(); val rr = db.cleanDuplicateRules(); toast("Cleaned ${rf + rr} duplicates"); rebuildLearning() }
        .setNegativeButton("Cancel", null).show()
    }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
    sumRow.addView(smallBtn("Batch Delete", SURF) {
      val fc = learnSelectedFactIds.size; val rc = learnSelectedRuleIds.size; val bc = learnSelectedBehaviorIds.size
      val total = fc + rc + bc
      if (total == 0) { toast("Select items to delete"); return@smallBtn }
      AlertDialog.Builder(this).setMessage("Delete $total selected item(s)?").setPositiveButton("Delete") { _, _ ->
        learnSelectedFactIds.forEach { db.factDelete(it) }; learnSelectedRuleIds.forEach { db.ruleDelete(it) }; learnSelectedBehaviorIds.forEach { db.behaviorDelete(it) }
        learnSelectedFactIds.clear(); learnSelectedRuleIds.clear(); learnSelectedBehaviorIds.clear(); rebuildLearning()
      }.setNegativeButton("Cancel", null).show()
    }, LinearLayout.LayoutParams(-2, -2))
    sum.addView(sumRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

    fun sectionCard(key: String, title: String, subtitle: String, count: Int, body: (LinearLayout) -> Unit) {
      val c = card(learnBox, padH = 12, padV = 10, topMargin = 8, radius = 14)
      val header = LinearLayout(this); header.gravity = Gravity.CENTER_VERTICAL
      header.addView(tv("$title ($count)", 15f, TXT, true), LinearLayout.LayoutParams(0, -2, 1f))
      val toggle = tv(if (learnCollapsed.contains(key)) "Show" else "Hide", 11f, ACC, true); toggle.setPadding(dp(8), dp(2), dp(0), dp(2))
      header.addView(toggle); c.addView(header)
      val subTv = tv(subtitle, 11f, SUB); subTv.setPadding(0, 0, 0, dp(4)); c.addView(subTv)
      val bodyBox = LinearLayout(this); bodyBox.orientation = LinearLayout.VERTICAL
      if (!learnCollapsed.contains(key)) body(bodyBox) else bodyBox.addView(tv("Collapsed", 11f, SUB))
      c.addView(bodyBox)
      toggle.setOnClickListener { if (learnCollapsed.contains(key)) learnCollapsed.remove(key) else learnCollapsed.add(key); rebuildLearning() }
    }

    val showKnowledge = learnFilter == "All" || learnFilter == "Knowledge/Memory"
    val showRules = learnFilter == "All" || learnFilter == "Rules"
    val showLessons = learnFilter == "All" || learnFilter == "Lessons"
    val showBehaviors = learnFilter == "All" || learnFilter == "Behaviors"
    val showGuides = learnFilter == "All" || learnFilter == "Guides"

    if (showKnowledge) {
      val list = knowledge.filter { learnMatches(it.text + " " + it.cat) }
      sectionCard("knowledge", "Knowledge / Memory", "Facts and preferences. Select items for batch delete.", list.size) { box ->
        val addRow = LinearLayout(this); addRow.orientation = LinearLayout.HORIZONTAL; addRow.gravity = Gravity.CENTER_VERTICAL
        val ti = edit("Teach Saara (e.g. I prefer Bengali after 9 PM)"); ti.textSize = 13f
        addRow.addView(ti, LinearLayout.LayoutParams(0, -2, 1f))
        val add = smallBtn("Add", ACC2) { val t = ti.text.toString().trim(); if (t.isNotEmpty()) { db.factAdd("preference", t); rebuildLearning() } }
        addRow.addView(add, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
        box.addView(addRow)
        shopBox = LinearLayout(this); shopBox.orientation = LinearLayout.VERTICAL
        box.addView(shopBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        rebuildShop()
        for (f in list.take(60)) {
          val row = LinearLayout(this); row.orientation = LinearLayout.VERTICAL; row.setPadding(dp(8), dp(6), dp(8), dp(6)); row.background = bg(SURF2, 10)
          val top = LinearLayout(this); top.gravity = Gravity.CENTER_VERTICAL
          val cb = CheckBox(this); cb.isChecked = learnSelectedFactIds.contains(f.id); cb.scaleX = 0.9f; cb.scaleY = 0.9f; cb.setOnCheckedChangeListener { _, v -> if (v) learnSelectedFactIds.add(f.id) else learnSelectedFactIds.remove(f.id) }
          top.addView(cb)
          top.addView(tv((if (f.pinned) "📌 " else "") + f.text.take(140), 13f, TXT), LinearLayout.LayoutParams(0, -2, 1f))
          row.addView(top)
          val meta = tv("${f.cat} · ${hhmm(f.ts)}${if (f.source.isNotBlank()) " · ${f.source}" else ""}", 10f, SUB)
          meta.setPadding(dp(36), 0, 0, 0); row.addView(meta)
          val acts = LinearLayout(this); acts.orientation = LinearLayout.HORIZONTAL; acts.setPadding(dp(36), dp(4), 0, 0)
          val aLp = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) }
          acts.addView(smallBtn("Edit", SURF) { val input = edit("Edit memory"); input.setText(f.text); AlertDialog.Builder(this).setTitle("Edit memory").setView(input).setPositiveButton("Save") { _, _ -> db.factUpdate(f.id, f.cat, input.text.toString()); rebuildLearning() }.setNegativeButton("Cancel", null).show() }, aLp)
          acts.addView(smallBtn(if (f.pinned) "Unpin" else "Pin", SURF) { db.factSetPinned(f.id, !f.pinned); rebuildLearning() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
          acts.addView(smallBtn("Delete", SURF) { db.factDelete(f.id); rebuildLearning() }, LinearLayout.LayoutParams(-2, -2))
          row.addView(acts)
          box.addView(row, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(6) })
        }
        if (list.size > 60) box.addView(tv("Showing 60 of ${list.size}. Use search to narrow.", 11f, SUB))
      }
    }

    if (showRules) {
      val list = rulesAll.filter { learnMatches(it.text) }
      sectionCard("rules", "Rules", "Saara follows enabled rules before actions/tools/replies.", list.size) { box ->
        val addRow = LinearLayout(this); addRow.orientation = LinearLayout.HORIZONTAL; addRow.gravity = Gravity.CENTER_VERTICAL
        val ri = edit("Add a rule, e.g. Ask before sending SMS"); ri.textSize = 13f
        addRow.addView(ri, LinearLayout.LayoutParams(0, -2, 1f))
        addRow.addView(smallBtn("Add", ACC2) { val t = ri.text.toString().trim(); if (t.isNotEmpty()) { db.ruleAdd(t); rebuildLearning() } }, LinearLayout.LayoutParams(-2,-2).apply { leftMargin = dp(6) })
        box.addView(addRow)
        for (r in list.take(60)) {
          val row = LinearLayout(this); row.orientation = LinearLayout.VERTICAL; row.setPadding(dp(8), dp(6), dp(8), dp(6)); row.background = bg(SURF2, 10)
          val top = LinearLayout(this); top.gravity = Gravity.CENTER_VERTICAL
          val cb = CheckBox(this); cb.isChecked = learnSelectedRuleIds.contains(r.id); cb.scaleX = 0.9f; cb.scaleY = 0.9f; cb.setOnCheckedChangeListener { _, v -> if (v) learnSelectedRuleIds.add(r.id) else learnSelectedRuleIds.remove(r.id) }
          top.addView(cb)
          top.addView(tv(r.text.take(160), 13f, TXT), LinearLayout.LayoutParams(0,-2,1f))
          val sw = Switch(this); sw.isChecked = r.enabled; sw.scaleX = 0.85f; sw.scaleY = 0.85f; sw.setOnCheckedChangeListener { _, v -> db.ruleSetEnabled(r.id, v) }
          top.addView(sw); row.addView(top)
          val acts = LinearLayout(this); acts.orientation = LinearLayout.HORIZONTAL; acts.setPadding(dp(36), dp(4), 0, 0)
          acts.addView(smallBtn("Edit", SURF) { val input = edit("Rule"); input.setText(r.text); AlertDialog.Builder(this).setTitle("Edit rule").setView(input).setPositiveButton("Save") { _, _ -> db.ruleUpdate(r.id, input.text.toString()); rebuildLearning() }.setNegativeButton("Cancel", null).show() }, LinearLayout.LayoutParams(-2,-2).apply { rightMargin = dp(6) })
          acts.addView(smallBtn("Delete", SURF) { db.ruleDelete(r.id); rebuildLearning() }, LinearLayout.LayoutParams(-2,-2))
          row.addView(acts)
          box.addView(row, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(6) })
        }
      }
    }

    if (showLessons) {
      val list = lessons.filter { learnMatches(it.text) }
      sectionCard("lessons", "Lessons / Guardrails", "Mistakes and lessons Saara should avoid repeating.", list.size) { box ->
        for (f in list.take(60)) {
          val row = LinearLayout(this); row.orientation = LinearLayout.VERTICAL; row.setPadding(dp(8), dp(6), dp(8), dp(6)); row.background = bg(SURF2, 10)
          val top = LinearLayout(this); top.gravity = Gravity.CENTER_VERTICAL
          val cb = CheckBox(this); cb.isChecked = learnSelectedFactIds.contains(f.id); cb.scaleX = 0.9f; cb.scaleY = 0.9f; cb.setOnCheckedChangeListener { _, v -> if (v) learnSelectedFactIds.add(f.id) else learnSelectedFactIds.remove(f.id) }
          top.addView(cb); top.addView(tv(f.text.take(160), 13f, TXT), LinearLayout.LayoutParams(0,-2,1f)); row.addView(top)
          val meta = tv(hhmm(f.ts), 10f, SUB); meta.setPadding(dp(36), 0, 0, 0); row.addView(meta)
          val acts = LinearLayout(this); acts.orientation = LinearLayout.HORIZONTAL; acts.setPadding(dp(36), dp(4), 0, 0)
          acts.addView(smallBtn("Edit", SURF) { val input = edit("Lesson"); input.setText(f.text); AlertDialog.Builder(this).setTitle("Edit lesson").setView(input).setPositiveButton("Save") { _, _ -> db.factUpdate(f.id, "mistakes_and_lessons", input.text.toString()); rebuildLearning() }.setNegativeButton("Cancel", null).show() }, LinearLayout.LayoutParams(-2,-2).apply { rightMargin = dp(6) })
          acts.addView(smallBtn("Delete", SURF) { db.factDelete(f.id); rebuildLearning() }, LinearLayout.LayoutParams(-2,-2))
          row.addView(acts)
          box.addView(row, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(6) })
        }
        if (list.isEmpty()) box.addView(tv("No lessons yet.", 11f, SUB))
      }
    }

    if (showBehaviors) {
      val list = behaviorsAll.filter { learnMatches(it.name + " " + it.stepsJson) }
      sectionCard("behaviors", "Behaviors / Recorded Steps", "Record, edit, replay, or delete user workflows.", list.size) { box ->
        val recBtn = smallBtn(if (BehaviorRecorder.isRecording()) "Stop Recording" else "Record User Steps", if (BehaviorRecorder.isRecording()) 0xFFB3261E.toInt() else ACC2) {
          if (BehaviorRecorder.isRecording()) { BehaviorRecorder.stopAndSave(this) { rebuildLearning() } } else { BehaviorRecorder.start(this); rebuildLearning() }
        }
        box.addView(recBtn, LinearLayout.LayoutParams(-2,-2))
        box.addView(tv(if (BehaviorRecorder.isRecording()) "Recording... perform actions, then tap Stop." else "Tap Record, perform steps, then Stop to save.", 10f, SUB))
        for (b in list.take(40)) {
          val row = LinearLayout(this); row.orientation = LinearLayout.VERTICAL; row.setPadding(dp(8), dp(6), dp(8), dp(6)); row.background = bg(SURF2, 10)
          val top = LinearLayout(this); top.gravity = Gravity.CENTER_VERTICAL
          val cb = CheckBox(this); cb.isChecked = learnSelectedBehaviorIds.contains(b.id); cb.scaleX = 0.9f; cb.scaleY = 0.9f; cb.setOnCheckedChangeListener { _, v -> if (v) learnSelectedBehaviorIds.add(b.id) else learnSelectedBehaviorIds.remove(b.id) }
          top.addView(cb); top.addView(tv(b.name, 13f, TXT, true), LinearLayout.LayoutParams(0,-2,1f)); row.addView(top)
          val steps = BehaviorRecorder.parseSteps(b.stepsJson)
          val meta = tv("${steps.size} steps · ${hhmm(b.updatedTs)}", 10f, SUB); meta.setPadding(dp(36), 0, 0, 0); row.addView(meta)
          val acts = LinearLayout(this); acts.orientation = LinearLayout.HORIZONTAL; acts.setPadding(dp(36), dp(4), 0, 0)
          acts.addView(smallBtn("Run / Replay", ACC2) { BehaviorRecorder.replay(this, b) }, LinearLayout.LayoutParams(-2,-2).apply { rightMargin = dp(6) })
          acts.addView(smallBtn("Edit", SURF) { BehaviorRecorder.showEditDialog(this, b) { rebuildLearning() } }, LinearLayout.LayoutParams(-2,-2).apply { rightMargin = dp(6) })
          acts.addView(smallBtn("Delete", SURF) { db.behaviorDelete(b.id); rebuildLearning() }, LinearLayout.LayoutParams(-2,-2))
          row.addView(acts)
          box.addView(row, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(6) })
        }
        if (list.isEmpty()) box.addView(tv("No recorded behaviors yet.", 11f, SUB))
      }
    }

    if (showGuides) {
      val list = guidesAll.filter { learnMatches(it.title + " " + it.summary + " " + it.sourceType + " " + it.sourceUri + " " + it.extractedText) }
      sectionCard("guides", "Guides / Teach", "Guides learned from images, PDFs, files, web URLs, and video links. Saara uses them as step-by-step procedures.", list.size) { box ->
        val addRow = LinearLayout(this); addRow.orientation = LinearLayout.HORIZONTAL
        addRow.addView(smallBtn("Teach guide", ACC2) { showLearnGuideDialog() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        addRow.addView(smallBtn("Learn from URL", SURF) { showLearnUrlDialog() }, LinearLayout.LayoutParams(-2, -2))
        box.addView(addRow)
        box.addView(tv("Tip: share a YouTube/Instagram/web link, PDF, or screenshot to Saara and choose ‘Learn guide’.", 10f, SUB))
        for (g in list.take(60)) {
          val row = LinearLayout(this); row.orientation = LinearLayout.VERTICAL; row.setPadding(dp(8), dp(6), dp(8), dp(6)); row.background = bg(SURF2, 10)
          val top = LinearLayout(this); top.gravity = Gravity.CENTER_VERTICAL
          top.addView(tv(g.title.take(120), 13f, TXT, true), LinearLayout.LayoutParams(0, -2, 1f))
          row.addView(top)
          val meta = tv("${g.sourceType.uppercase()} · ${g.stepsJson.let { db.parseGuideSteps(it).size }} steps · ${hhmm(g.updatedTs)}", 10f, SUB)
          row.addView(meta)
          if (g.summary.isNotBlank()) row.addView(tv(g.summary.take(220), 11f, SUB))
          if (g.sourceUri.isNotBlank()) row.addView(tv(g.sourceUri.take(180), 10f, SUB))
          val acts = LinearLayout(this); acts.orientation = LinearLayout.HORIZONTAL; acts.setPadding(0, dp(4), 0, 0)
          acts.addView(smallBtn("View", SURF) { showGuideDetails(g.id) }, LinearLayout.LayoutParams(-2,-2).apply { rightMargin = dp(6) })
          acts.addView(smallBtn("Use now", ACC2) {
            val prompt = "Use learned guide #${g.id} (${g.title}). Retrieve its full steps and execute them in order for my current request. Verify each step and respect confirmations/safety."
            val s = VoiceService.instance
            if (s != null) { s.sendText(prompt); toast("Sent guide to Saara") } else { Bus.add("you", prompt, true); toast("Start Saara to execute this guide") }
          }, LinearLayout.LayoutParams(-2,-2).apply { rightMargin = dp(6) })
          acts.addView(smallBtn("Edit", SURF) { showGuideEditDialog(g.id) }, LinearLayout.LayoutParams(-2,-2).apply { rightMargin = dp(6) })
          acts.addView(smallBtn("Delete", SURF) {
            AlertDialog.Builder(this).setMessage("Delete guide '${g.title.take(80)}'?").setPositiveButton("Delete") { _, _ -> db.guideDelete(g.id); rebuildLearning() }.setNegativeButton("Cancel", null).show()
          }, LinearLayout.LayoutParams(-2,-2))
          row.addView(acts)
          box.addView(row, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(6) })
        }
        if (list.isEmpty()) box.addView(tv("No guides learned yet. Tap Teach guide or share a link/PDF/image to Saara.", 11f, SUB))
      }
    }

    if (showKnowledge) {
      val conflicts = try { db.factConflicts() } catch (_: Exception) { emptyList() }
      if (conflicts.isNotEmpty()) {
        sectionCard("conflicts", "Conflicts", "Keep the correct fact and remove stale duplicates.", conflicts.size) { box ->
          for (grp in conflicts.take(4)) {
            grp.forEachIndexed { idx, f ->
              val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER_VERTICAL; row.setPadding(0, dp(4), 0, dp(4))
              row.addView(tv((if (idx==0) "NEW: " else "OLD: ") + "[${f.cat}] ${f.text.take(100)}", 11f, if (idx==0) GOOD else TXT), LinearLayout.LayoutParams(0, -2, 1f))
              row.addView(smallBtn(if (idx==0) "Keep" else "Keep this", SURF2) { db.factResolveKeep(f.id); rebuildLearning() }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
              box.addView(row)
            }
          }
        }
      }
      val steps = try { db.taskSteps(15) } catch (_: Exception) { emptyList() }
      if (steps.isNotEmpty() && learnFilter == "All") {
        sectionCard("taskmethods", "Task methods", "Recent on-device task steps that worked/failed.", steps.size) { box ->
          for (s in steps.take(8)) box.addView(tv((if (s.ok) "✓ " else "✗ ") + s.goal.take(80) + " · " + s.tool, 11f, if (s.ok) GOOD else WARN))
          box.addView(smallBtn("Clear task learning", SURF2) { db.taskStepsClear(); rebuildLearning() }, LinearLayout.LayoutParams(-2,-2).apply { topMargin = dp(6) })
        }
      }
    }
  }

  // ---------- URL IMPORT ----------
  private fun handleSharedTeachIntent(i: Intent) {
    val action = i.action
    val mime = i.type ?: "*/*"
    val text = i.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
    val subject = i.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
    val uris = ArrayList<Uri>()
    if (action == Intent.ACTION_SEND_MULTIPLE) {
      val list = try { i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) } catch (_: Exception) { null }
      if (list != null) uris.addAll(list.filterNotNull())
    } else {
      val u = try { i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) } catch (_: Exception) { null }
      if (u != null) uris.add(u)
    }
    // ClipData may contain additional URIs/permission grants.
    val cd = i.clipData
    if (cd != null) {
      for (idx in 0 until cd.itemCount) {
        val u = cd.getItemAt(idx)?.uri
        if (u != null && !uris.contains(u)) uris.add(u)
      }
    }
    uris.forEach { u -> try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {} }

    val url = extractHttpUrl(text) ?: text.takeIf { GuideIngestor.isWebUrl(it) }
    when {
      uris.isNotEmpty() -> {
        val label = if (uris.size == 1) (GuideIngestor.displayName(this, uris[0]).ifBlank { "shared file" }) else "${uris.size} shared items"
        AlertDialog.Builder(this).setTitle("Teach Saara this guide?")
          .setMessage("Saara can learn instructions from $label and save the steps for later execution.\n\nChoose what to do.")
          .setPositiveButton("Learn guide") { _, _ -> ingestSharedUris(uris, mime, subject.ifBlank { text.take(120) }) }
          .setNegativeButton("Cancel", null)
          .setNeutralButton("Analyze only") { _, _ -> analyzeSharedUrisOnly(uris) }
          .show()
      }
      url != null -> {
        val kind = if (GuideIngestor.isVideoUrl(url)) "video link" else "web link"
        AlertDialog.Builder(this).setTitle("Teach Saara from this link?")
          .setMessage("Saara can learn instructions from this $kind:\n${url.take(300)}\n\nFor video links, Saara will only use accessible metadata/captions/description and will ask for transcript/screenshots if steps are unavailable.")
          .setPositiveButton("Learn guide") { _, _ -> startGuideIngestFromUrl(url, subject.ifBlank { text }) }
          .setNegativeButton("Cancel", null)
          .setNeutralButton("Save link only") { _, _ -> fetchAndSaveUrl(url) }
          .show()
      }
      text.isNotBlank() -> {
        AlertDialog.Builder(this).setTitle("Teach Saara this text?")
          .setMessage("Save this shared text as a learned guide/workflow?")
          .setPositiveButton("Learn guide") { _, _ -> ingestSharedTextAsGuide(text, subject) }
          .setNegativeButton("Cancel", null)
          .show()
      }
    }
  }

  private fun analyzeSharedUrisOnly(uris: List<Uri>) {
    // Preserve existing behavior: analyze first image as photo.
    val first = uris.firstOrNull() ?: return
    handlePhotoUri(first, "shared")
  }

  private fun ingestSharedUris(uris: List<Uri>, mime: String, note: String) {
    toast("Learning guide… Saara will extract steps and save them locally.")
    Bus.add("system", "Learning guide from ${uris.size} shared item(s)…", true)
    knowledgeExecutor.execute {
      var ok = 0
      val errors = mutableListOf<String>()
      for ((idx, uri) in uris.withIndex()) {
        try {
          val draft = GuideIngestor.ingestUri(this, uri, mimeHint = mime, userNote = note)
          val id = Db.get(this).guideAdd(draft.title, draft.sourceType, draft.sourceUri, draft.summary, draft.stepsJson(), draft.extractedText)
          ok++
          val warn = if (draft.warnings.isEmpty()) "" else "\nWarnings: ${draft.warnings.joinToString(" | ").take(300)}"
          val msg = "Learned guide #$id: ${draft.title} (${draft.steps.size} steps).${warn}"
          runOnUiThread { Bus.add("system", msg, true) }
        } catch (e: Exception) {
          errors.add("${GuideIngestor.displayName(this, uri).ifBlank { "item ${idx + 1}" }}: ${e.message?.take(180)}")
        }
      }
      runOnUiThread {
        if (ok > 0) { toast("Learned $ok guide(s)"); rebuildLearning() }
        if (errors.isNotEmpty()) {
          val msg = "Some items could not be learned:\n" + errors.joinToString("\n").take(900)
          Bus.add("system", msg, true)
          AlertDialog.Builder(this).setTitle("Guide learning issue").setMessage(msg).setPositiveButton("OK", null).show()
        }
      }
    }
  }

  private fun startGuideIngestFromUrl(url: String, note: String = "") {
    val u = url.trim()
    if (!u.startsWith("http://") && !u.startsWith("https://")) { toast("Enter a valid http:// or https:// URL"); return }
    toast("Learning guide from link…")
    Bus.add("system", "Learning guide from link: ${u.take(180)}", true)
    knowledgeExecutor.execute {
      try {
        val draft = GuideIngestor.ingestUrl(this, u, userNote = note)
        val id = Db.get(this).guideAdd(draft.title, draft.sourceType, draft.sourceUri, draft.summary, draft.stepsJson(), draft.extractedText)
        val warn = if (draft.warnings.isEmpty()) "" else "\nWarnings: ${draft.warnings.joinToString(" | ").take(400)}"
        runOnUiThread {
          Bus.add("system", "Learned guide #$id: ${draft.title} (${draft.steps.size} steps).${warn}", true)
          if (draft.warnings.isNotEmpty()) {
            AlertDialog.Builder(this).setTitle("Guide learned with notes").setMessage("${draft.title}\n\n${draft.summary.take(500)}\n\n${draft.warnings.joinToString("\n").take(700)}").setPositiveButton("OK", null).show()
          } else {
            toast("Guide learned: ${draft.title.take(60)}")
          }
          rebuildLearning()
        }
      } catch (e: Exception) {
        runOnUiThread {
          val msg = "Could not learn guide from link: ${e.message?.take(300)}"
          Bus.add("system", msg, true)
          AlertDialog.Builder(this).setTitle("Guide learning failed").setMessage(msg).setPositiveButton("OK", null).show()
        }
      }
    }
  }

  private fun ingestSharedTextAsGuide(text: String, subject: String) {
    toast("Learning guide from text…")
    knowledgeExecutor.execute {
      try {
        val titleHint = subject.ifBlank { text.lineSequence().firstOrNull { it.isNotBlank() }?.take(80) ?: "Text guide" }
        val prompt = """Extract a reusable guide/workflow from this text. Return ONLY JSON: {"title":"...","summary":"...","steps":["..."],"extracted_text":"..."}.
Text:
${text.take(12000)}"""
        val raw = ModelRouter.generateContentWithFallback(this, ModelTask.COMPLEX, prompt, temperature = 0.1, maxOutputTokens = 1200).text
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val obj = org.json.JSONObject(cleaned)
        val title = obj.optString("title").ifBlank { titleHint }.take(160)
        val summary = obj.optString("summary").take(1000)
        val stepsArr = obj.optJSONArray("steps") ?: org.json.JSONArray()
        val steps = (0 until stepsArr.length()).mapNotNull { stepsArr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
        val extracted = obj.optString("extracted_text").ifBlank { text.take(4000) }
        val id = Db.get(this).guideAdd(title, "file", "shared_text", summary, org.json.JSONArray(steps).toString(), extracted)
        runOnUiThread {
          Bus.add("system", "Learned guide #$id: $title (${steps.size} steps).", true)
          toast("Guide learned")
          rebuildLearning()
        }
      } catch (e: Exception) {
        // fallback: save raw text as guide
        val title = subject.ifBlank { "Text guide" }
        val id = Db.get(this).guideAdd(title, "file", "shared_text", text.take(220), org.json.JSONArray().toString(), text.take(8000))
        runOnUiThread {
          Bus.add("system", "Saved guide #$id with raw text (structuring failed: ${e.message?.take(120)}).", true)
          rebuildLearning()
        }
      }
    }
  }

  private fun showLearnGuideDialog() {
    val options = arrayOf("From web/video URL", "From image (gallery)", "From PDF/file", "From camera photo")
    AlertDialog.Builder(this).setTitle("Teach Saara a guide")
      .setItems(options) { _, which ->
        when (which) {
          0 -> showLearnUrlDialog()
          1 -> pickImageForGuide()
          2 -> pickFileForGuide()
          3 -> capturePhotoForGuide()
        }
      }.setNegativeButton("Cancel", null).show()
  }

  private fun showLearnUrlDialog() {
    val input = edit("Paste web URL or video URL (YouTube/Instagram)")
    input.setSingleLine(true)
    AlertDialog.Builder(this).setTitle("Learn guide from URL")
      .setMessage("Saara will fetch accessible page/video info and extract actionable steps. If captions/transcript are not accessible, Saara will tell you what is missing.")
      .setView(input)
      .setPositiveButton("Learn") { _, _ ->
        val url = input.text.toString().trim()
        val found = extractHttpUrl(url) ?: url
        if (!found.startsWith("http://") && !found.startsWith("https://")) toast("Enter a valid URL") else startGuideIngestFromUrl(found)
      }
      .setNegativeButton("Cancel", null)
      .show()
  }

  @Suppress("DEPRECATION")
  private fun pickImageForGuide() {
    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
    try { startActivityForResult(i, 31) } catch (_: Exception) { toast("Cannot open gallery") }
  }

  @Suppress("DEPRECATION")
  private fun pickFileForGuide() {
    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
    i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/pdf", "text/plain", "text/*", "text/csv", "application/json", "application/xml", "text/html"))
    try { startActivityForResult(i, 32) } catch (_: Exception) { toast("Cannot open file picker") }
  }

  @Suppress("DEPRECATION")
  private fun capturePhotoForGuide() {
    if (!has(Manifest.permission.CAMERA)) { requestPermissions(arrayOf(Manifest.permission.CAMERA), 3); toast("Grant camera permission then try again"); return }
    val cv = android.content.ContentValues().apply {
      put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "saara_guide_${System.currentTimeMillis()}.jpg")
      put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
    }
    guideCaptureUri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
    val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, guideCaptureUri)
    try { startActivityForResult(i, 33) } catch (_: Exception) { toast("Camera capture unavailable") }
  }

  private fun ingestGuideUri(uri: Uri, mime: String?, note: String = "") {
    toast("Learning guide from file…")
    Bus.add("system", "Learning guide from file: ${GuideIngestor.displayName(this, uri).ifBlank { uri.lastPathSegment ?: "file" }}", true)
    knowledgeExecutor.execute {
      try {
        val draft = GuideIngestor.ingestUri(this, uri, mimeHint = mime, userNote = note)
        val id = Db.get(this).guideAdd(draft.title, draft.sourceType, draft.sourceUri, draft.summary, draft.stepsJson(), draft.extractedText)
        val warn = if (draft.warnings.isEmpty()) "" else "\nWarnings: ${draft.warnings.joinToString(" | ").take(400)}"
        runOnUiThread {
          Bus.add("system", "Learned guide #$id: ${draft.title} (${draft.steps.size} steps).${warn}", true)
          if (draft.warnings.isNotEmpty()) AlertDialog.Builder(this).setTitle("Guide learned with notes").setMessage("${draft.title}\n\n${draft.summary.take(400)}\n\n${draft.warnings.joinToString("\n").take(700)}").setPositiveButton("OK", null).show()
          else toast("Guide learned: ${draft.title.take(60)}")
          rebuildLearning()
        }
      } catch (e: Exception) {
        runOnUiThread {
          val msg = "Could not learn guide: ${e.message?.take(350)}"
          Bus.add("system", msg, true)
          AlertDialog.Builder(this).setTitle("Guide learning failed").setMessage(msg + "\n\nYou can try a clearer screenshot, export the PDF as images, or paste the text/URL.").setPositiveButton("OK", null).show()
        }
      }
    }
  }

  private fun showGuideDetails(id: Long) {
    val g = Db.get(this).guideGet(id) ?: return
    val steps = Db.get(this).parseGuideSteps(g.stepsJson)
    val msg = buildString {
      append(g.summary.take(800))
      append("\n\nSource: ").append(g.sourceType).append(if (g.sourceUri.isNotBlank()) " · ${g.sourceUri}" else "")
      append("\n\nSteps:\n")
      if (steps.isEmpty()) append("(No structured steps extracted)")
      else steps.forEachIndexed { i, s -> append(i + 1).append(". ").append(s).append('\n') }
      if (g.extractedText.isNotBlank()) append("\nDetails:\n").append(g.extractedText.take(2500))
    }
    AlertDialog.Builder(this).setTitle(g.title.take(120)).setMessage(msg.take(6000))
      .setPositiveButton("OK", null)
      .setNeutralButton("Use now") { _, _ ->
        val s = VoiceService.instance
        val prompt = "Use learned guide #${g.id} (${g.title}). Retrieve its full steps and execute them in order for my current request. Verify each step and respect confirmations/safety."
        if (s != null) s.sendText(prompt) else { Bus.add("you", prompt, true); toast("Start Saara to execute this guide") }
      }
      .show()
  }

  private fun showGuideEditDialog(id: Long) {
    val g = Db.get(this).guideGet(id) ?: return
    val layout = LinearLayout(this); layout.orientation = LinearLayout.VERTICAL; layout.setPadding(dp(16), dp(8), dp(16), dp(8))
    val title = edit("Title"); title.setText(g.title)
    val summary = edit("Summary"); summary.setText(g.summary); summary.minLines = 2
    val steps = edit("Steps (one per line)"); steps.setText(Db.get(this).parseGuideSteps(g.stepsJson).joinToString("\n")); steps.minLines = 5
    val details = edit("Extracted details / notes"); details.setText(g.extractedText); details.minLines = 3
    listOf(title, summary, steps, details).forEach { layout.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }) }
    AlertDialog.Builder(this).setTitle("Edit guide").setView(layout)
      .setPositiveButton("Save") { _, _ ->
        val stepList = steps.text.toString().lines().map { it.trim().removePrefix("-").removePrefix("*").trim().replace(Regex("^\\d+[.)]\\s*"), "") }.filter { it.isNotBlank() }
        Db.get(this).guideUpdate(g.id, title.text.toString(), summary.text.toString(), org.json.JSONArray(stepList).toString(), details.text.toString())
        rebuildLearning(); toast("Guide updated")
      }
      .setNegativeButton("Cancel", null)
      .show()
  }

  private fun extractHttpUrl(text: String): String? = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE).find(text)?.value?.trimEnd('.', ',', ')', ']')

  private fun fetchAndSaveUrl(url: String) {
    toast("Fetching link locally. Content will stay on this device…")
    knowledgeExecutor.execute {
      val result = Tools.fetchUrlText(url)
      runOnUiThread {
        if (isFinishing || isDestroyed) return@runOnUiThread
        if (result.startsWith("error:")) {
          Bus.add("system", result, true); toast(result.take(220))
        } else {
          Db.get(this).factAdd("web_source", result.take(12000))
          Db.get(this).factAdd("web_source", "Imported URL: $url")
          Bus.add("system", "Link fetched and saved locally (${result.length} characters). No page content was sent to Gemini.", true)
          toast("Fetched and saved on this device")
          rebuildLearning()
        }
      }
    }
  }

  // ---------- SHOP ----------
  private fun buildShop(): View {
    val (sv, root) = page()
    heading(root, "Knowledge & Google Sheets", "Saved locally on this phone. Public webpages and Sheets links can be imported; private Sheets need Google sign-in.")
    shopBox = LinearLayout(this); shopBox.orientation = LinearLayout.VERTICAL
    root.addView(shopBox)
    return sv
  }

  private fun rebuildShop() {
    if (!::shopBox.isInitialized) return
    shopBox.removeAllViews()
    val sheets = LinearLayout(this); sheets.orientation = LinearLayout.VERTICAL; sheets.background = bg(SURF2, 10)
    sheets.setPadding(dp(10), dp(8), dp(10), dp(8))
    sheets.addView(tv("Google Sheets / Web import", 13f, TXT, true))
    sheets.addView(tv("Import public links; private Sheets need OAuth.", 10f, SUB))
    val url = edit("Website or Google Sheets URL"); url.textSize = 12f
    url.setText(Prefs.plain(this).getString("knowledge_sheet_url", ""))
    sheets.addView(url, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
    val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL
    row.addView(smallBtn("Save link", SURF) {
      val value = url.text.toString().trim()
      if (!value.startsWith("https://") && !value.startsWith("http://")) toast("Enter a valid http:// or https:// URL")
      else { Prefs.plain(this).edit().putString("knowledge_sheet_url", value).apply(); Db.get(this).factAdd("web_source", "Saved source URL: $value"); toast("Link saved locally. Fetching its data now…"); rebuildLearning(); fetchAndSaveUrl(value) }
    }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
    row.addView(smallBtn("Fetch & save", ACC2) {
      val value = url.text.toString().trim()
      if (!value.startsWith("https://") && !value.startsWith("http://")) { toast("Enter a valid http:// or https:// URL"); return@smallBtn }
      Prefs.plain(this).edit().putString("knowledge_sheet_url", value).apply()
      fetchAndSaveUrl(value)
    }, LinearLayout.LayoutParams(-2, -2))
    sheets.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    shopBox.addView(sheets)
  }


  // ---------- CONTACTS ----------
  private fun buildContacts(): View {
    val (sv, root) = page()
    heading(root, "Contacts", "People saved on this phone, including Google contacts synced to Android.")
    val permission = card(root)
    permission.addView(tv("Contact access", 16f, bold = true))
    permission.addView(tv("Saara reads contacts only after you grant Android permission. Gmail message history and email-based enrichment require a separate Google OAuth connection and are not enabled in this build.", 12f, SUB))
    permission.addView(btn(if (has(Manifest.permission.READ_CONTACTS)) "Refresh contacts" else "Grant contacts access") {
      if (has(Manifest.permission.READ_CONTACTS)) rebuildContacts() else requestContactsAccess()
    })
    contactsSearch = edit("Search name, phone or email")
    contactsSearch.background = bg(SURF2, 18); contactsSearch.setPadding(dp(12), dp(8), dp(12), dp(8))
    root.addView(contactsSearch, LinearLayout.LayoutParams(-1, -2))
    contactsSearch.doAfterTextChanged { scheduleContactsRefresh() }
    contactsBox = LinearLayout(this); contactsBox.orientation = LinearLayout.VERTICAL
    root.addView(contactsBox)
    return sv
  }

  private data class ContactEntry(val name: String, val phone: String, val email: String)
  private data class MutableContact(var name: String = "Unknown", var phone: String = "", var email: String = "")

  private fun requestContactsAccess() {
    if (has(Manifest.permission.READ_CONTACTS)) { rebuildContacts(); return }
    val prefs = getSharedPreferences("saara_permissions", MODE_PRIVATE)
    val askedBefore = prefs.getBoolean("contacts_asked", false)
    if (askedBefore && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
      AlertDialog.Builder(this).setTitle("Contacts permission is disabled")
        .setMessage("Allow Contacts permission in Android App Settings so Saara can display your phone contacts.")
        .setPositiveButton("Open settings") { _, _ ->
          startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }.setNegativeButton("Cancel", null).show()
      return
    }
    prefs.edit().putBoolean("contacts_asked", true).apply()
    toast("Requesting Contacts permission…")
    try { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 4) }
    catch (e: Exception) { toast("Could not open permission prompt. Open App info → Permissions → Contacts and allow it."); startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
  }

  private fun rebuildContacts() {
    if (!::contactsBox.isInitialized) return
    contactsBox.removeAllViews()
    if (!has(Manifest.permission.READ_CONTACTS)) {
      contactsBox.addView(tv("Contacts permission is not granted. Tap 'Grant contacts access' above.", 13f, WARN)); return
    }
    contactsBox.addView(tv("Loading contacts…", 13f, SUB))
    scheduleContactsRefresh()
  }

  private fun scheduleContactsRefresh() {
    if (!::contactsBox.isInitialized) return
    if (!has(Manifest.permission.READ_CONTACTS)) { rebuildContacts(); return }
    contactsHandler.removeCallbacks(contactsDebounce)
    contactsGeneration.incrementAndGet()
    contactsHandler.postDelayed(contactsDebounce, 250L)
  }

  private fun loadContactsInBackground() {
    if (!::contactsBox.isInitialized) return
    if (!has(Manifest.permission.READ_CONTACTS)) {
      contactsHandler.post { if (::contactsBox.isInitialized) { contactsBox.removeAllViews(); contactsBox.addView(tv("Contacts permission is not granted. Tap 'Grant contacts access' above.", 13f, WARN)) } }
      return
    }
    val generation = contactsGeneration.get()
    val query = if (::contactsSearch.isInitialized) contactsSearch.text.toString().trim().lowercase(Locale.ROOT) else ""
    contactsExecutor.execute {
      val grouped = LinkedHashMap<String, MutableContact>()
      var error: String? = null
      try {
        contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
          arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME), null, null,
          ContactsContract.Contacts.DISPLAY_NAME + " COLLATE NOCASE ASC")?.use { c ->
          val idCol = c.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
          val nameCol = c.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME)
          while (c.moveToNext()) {
            val id = c.getString(idCol) ?: continue
            grouped[id] = MutableContact(c.getString(nameCol) ?: "Unknown", "", "")
          }
        }
        contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
          arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
          val idCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
          val valCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
          while (c.moveToNext()) { val id = c.getString(idCol) ?: continue; val item = grouped[id] ?: continue; if (item.phone.isBlank()) item.phone = c.getString(valCol) ?: "" }
        }
        contentResolver.query(ContactsContract.CommonDataKinds.Email.CONTENT_URI,
          arrayOf(ContactsContract.CommonDataKinds.Email.CONTACT_ID, ContactsContract.CommonDataKinds.Email.ADDRESS), null, null, null)?.use { c ->
          val idCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.CONTACT_ID)
          val valCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.ADDRESS)
          while (c.moveToNext()) { val id = c.getString(idCol) ?: continue; val item = grouped[id] ?: continue; if (item.email.isBlank()) item.email = c.getString(valCol) ?: "" }
        }
      } catch (e: Exception) { error = e.message ?: "permission unavailable" }
      val entries = grouped.values.map { ContactEntry(it.name, it.phone, it.email) }.filter {
        query.isBlank() || it.name.lowercase(Locale.ROOT).contains(query) || it.phone.lowercase(Locale.ROOT).contains(query) || it.email.lowercase(Locale.ROOT).contains(query)
      }
      contactsHandler.post {
        if (isFinishing || isDestroyed || generation != contactsGeneration.get() || !::contactsBox.isInitialized) return@post
        contactsBox.removeAllViews()
        if (error != null) { contactsBox.addView(tv("Could not read contacts: $error. Open Android App Settings and allow Contacts.", 13f, BAD)); return@post }
        if (entries.isEmpty()) { contactsBox.addView(tv("No matching contacts found. Check whether contacts are synced to this phone.", 13f, SUB)); return@post }
        contactsBox.addView(tv("${entries.size} contact(s) · showing up to 100 · stored/read locally", 12f, SUB))
        entries.take(100).forEach { person ->
          val c = card(contactsBox)
          c.addView(tv(person.name, 16f, bold = true))
          if (person.phone.isNotBlank()) c.addView(tv("☎  ${person.phone}", 13f, SUB))
          if (person.email.isNotBlank()) c.addView(tv("✉  ${person.email}", 13f, SUB))
          val actions = LinearLayout(this); actions.gravity = Gravity.CENTER_VERTICAL
          if (person.phone.isNotBlank()) {
            actions.addView(btn("Call", SURF2) { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(person.phone)))) }, LinearLayout.LayoutParams(0, -2, 1f))
            actions.addView(btn("Message", SURF2) { startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(person.phone)))) }, LinearLayout.LayoutParams(0, -2, 1f))
          }
          if (person.email.isNotBlank()) actions.addView(btn("Email", SURF2) { startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(person.email)))) }, LinearLayout.LayoutParams(0, -2, 1f))
          c.addView(actions)
        }
      }
    }
  }

  // ---------- SETTINGS ----------
  private val VOICES = listOf("Aoede", "Kore", "Leda", "Zephyr", "Callirrhoe", "Autonoe", "Despina", "Puck", "Charon", "Fenrir", "Orus")
  private val MODELS = listOf("gemini-3.1-flash-live-preview", "gemini-2.5-flash-native-audio-preview-12-2025", "gemini-live-2.5-flash-preview")

  private fun addSettingsUpdater(u: () -> Unit) { settingsUpdaters.add(u); updaters.add(u) }

  private fun settingsCatAllowed(cat: String): Boolean {
    if (settingsCategory == "All") return true
    if (settingsCategory == cat) return true
    if (settingsCategory.startsWith("SEC:")) {
      val secName = settingsCategory.removePrefix("SEC:")
      val sec = consolidatedSettingsSections().firstOrNull { it.title == secName } ?: return false
      return sec.cats.contains(cat)
    }
    return false
  }

  private fun settingsQueryMatch(vararg parts: String?): Boolean {
    val q = settingsSearchQuery.trim().lowercase(Locale.getDefault())
    if (q.isBlank()) return true
    return parts.any { it?.lowercase(Locale.getDefault())?.contains(q) == true }
  }

  private fun settingsHubMeta(cat: String): Pair<String,String> = when (cat) {
    "Features" -> "✨" to "All Saara features catalog"
    "Task Graph & Audit" -> "📊" to "Task state, action audit, export"
    "App UI Rules" -> "🛡️" to "Per-app allow/block UI automation rules"
    "Permissions & Access" -> "🔐" to "Permissions, accessibility, overlay, contacts"
    "AI & Models" -> "🧠" to "Brain keys, models, routing, status"
    "Voice & Wake" -> "🎙️" to "Wake, mic, language, call voice controls"
    "Screen & Automation" -> "🖥️" to "Screen share, gestures, markers, OCR"
    "Auto-Reply & Rules" -> "🤖" to "Auto-reply, automation, rules"
    "Memory & Data" -> "💾" to "Memory, guides, backup, diagnostics"
    "Power & Battery" -> "🔋" to "Power modes and service gates"
    "Persona & Companion" -> "💬" to "Persona, language style, companion mode"
    "Appearance" -> "🎨" to "Dark/Light theme and layout style"
    else -> "⚙️" to "Settings"
  }

  private fun consolidatedSettingsSections() = SettingsUiModel.sections()

  private fun buildSettingsHub(content: LinearLayout) {
    val c = card(content)
    c.addView(tv("SETTINGS", 12f, SUB, true))
    c.addView(tv("Manage your Saara setup", 20f, TXT, true))
    c.addView(tv("Grouped sections. Use search to jump to any setting or feature.", 12f, SUB))
    consolidatedSettingsSections().forEach { sec ->
      val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), 0, dp(12)) }
      val badge = tv(sec.icon, 16f); badge.gravity = Gravity.CENTER; badge.background = bg(SURF2, 12); badge.setPadding(dp(8), dp(6), dp(8), dp(6))
      row.addView(badge, LinearLayout.LayoutParams(dp(36), dp(36)))
      val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12),0,0,0) }
      col.addView(tv(sec.title, 15f, TXT, true))
      col.addView(tv(sec.subtitle, 12f, SUB))
      row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
      row.addView(tv("›", 20f, SUB))
      row.setOnClickListener {
        settingsCategory = "SEC:" + sec.title
        rebuildSettings(force = true, keepScroll = false)
      }
      c.addView(row)
      val line = View(this); line.setBackgroundColor(LINE)
      c.addView(line, LinearLayout.LayoutParams(-1, dp(1)))
    }
  }

  private fun rebuildSettings(force: Boolean = false, keepScroll: Boolean = true) {
    val now = SystemClock.elapsedRealtime()
    if (!force && now - lastSettingsRebuild < 1200L) return
    val content = settingsContent ?: return
    lastSettingsRebuild = now
    val y = settingsScroll?.scrollY ?: 0
    updaters.removeAll { settingsUpdaters.contains(it) }
    settingsUpdaters.clear()
    content.removeAllViews()

    // Suggestions
    val sugBox = settingsSuggestionsBox
    if (sugBox != null) {
      sugBox.removeAllViews()
      val q = settingsSearchQuery.trim()
      val suggestions = if (settingsSearchVisible && q.isNotBlank()) SettingsSearchIndex.suggest(q, 8) else emptyList()
      sugBox.visibility = if (suggestions.isEmpty()) View.GONE else View.VISIBLE
      suggestions.forEach { e ->
        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = bg(SURF2, 12); setPadding(dp(10), dp(8), dp(10), dp(8)) }
        row.addView(tv("${e.title}  •  ${e.groupName}", 13f, TXT, true))
        row.addView(tv(e.description, 11f, SUB))
        row.setOnClickListener {
          when (e.route) {
            "background_search" -> openBackgroundSearchScreen()
            "connections" -> openSettingsCategory("Connections")
            "Features" -> openSettingsCategory("Features")
            else -> { settingsCategory = e.route; rebuildSettings(force = true, keepScroll = false) }
          }
        }
        sugBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
      }
    }

    val isFeatures = settingsCategory == "Features"
    val isSection = settingsCategory.startsWith("SEC:")
    if (settingsSearchQuery.isBlank() && settingsCategory == "All" && !isFeatures) {
      buildSettingsHub(content)
    } else {
      if (!isFeatures && settingsCategory != "All" && settingsSearchQuery.isBlank()) {
        val back = btn("← All Settings", SURF2) { settingsCategory = "All"; rebuildSettings(force = true, keepScroll = false) }
        content.addView(back, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8) })
        if (isSection) {
          val name = settingsCategory.removePrefix("SEC:")
          content.addView(tv(name, 18f, TXT, true).apply { setPadding(0, 0, 0, dp(6)) })
        }
      }
      addFeatures(content)
      if (settingsSearchQuery.isNotBlank() || settingsCategory != "All") {
        var hasVisible = false
        for (i in 0 until content.childCount) if (content.getChildAt(i).visibility == View.VISIBLE) { hasVisible = true; break }
        if (!hasVisible) {
          val c = card(content)
          c.addView(tv("No settings found", 16f, bold = true))
          c.addView(tv("Try a different search or category filter.", 13f, SUB))
        }
      }
    }
    settingsScroll?.post { settingsScroll?.scrollTo(0, if (keepScroll) y else 0) }
  }

  private fun buildSettings(): View {
    val (sv, root) = page()
    settingsScroll = sv
    settingsRoot = root
    heading(root, "Settings & Features")

    val top = card(root)
    val modeRow = LinearLayout(this); modeRow.orientation = LinearLayout.HORIZONTAL; modeRow.gravity = Gravity.CENTER_VERTICAL
    fun modeBtn(label: String, onClick: () -> Unit): TextView = tv(label, 13f, TXT, true).apply {
      setPadding(dp(14), dp(10), dp(14), dp(10)); gravity = Gravity.CENTER; setOnClickListener { onClick() }
    }
    val settingsModeBtn = modeBtn("Settings") {
      settingsCategory = "All"
      settingsSearchVisible = settingsSearchVisible
      rebuildSettings(force = true, keepScroll = false)
    }
    val featuresModeBtn = modeBtn("Features") {
      settingsCategory = "Features"
      settingsSearchVisible = settingsSearchVisible
      rebuildSettings(force = true, keepScroll = false)
    }
    val searchToggle = tv("🔍", 16f, TXT, true).apply {
      setPadding(dp(12), dp(10), dp(12), dp(10)); gravity = Gravity.CENTER
      setOnClickListener { settingsSearchVisible = !settingsSearchVisible; rebuildSettings(force = true, keepScroll = false) }
    }
    modeRow.addView(settingsModeBtn, LinearLayout.LayoutParams(0, -2, 1f))
    modeRow.addView(featuresModeBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
    modeRow.addView(searchToggle, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
    top.addView(modeRow)

    val search = edit("Search settings, features, keywords...")
    search.setSingleLine(true)
    search.imeOptions = EditorInfo.IME_ACTION_DONE
    search.setText(settingsSearchQuery)
    search.setSelection(search.text?.length ?: 0)
    search.visibility = if (settingsSearchVisible) View.VISIBLE else View.GONE
    search.doAfterTextChanged {
      val q = it?.toString() ?: ""
      if (q != settingsSearchQuery) {
        settingsSearchQuery = q
        rebuildSettings(force = true, keepScroll = false)
      }
    }
    settingsSearchInput = search
    top.addView(search, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

    // Dynamic suggestion list
    val suggestionsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
    top.addView(suggestionsBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    settingsSuggestionsBox = suggestionsBox

    fun paintModes() {
      val feat = settingsCategory == "Features"
      settingsModeBtn.background = bg(if (!feat) ACC2 else SURF2, 16)
      settingsModeBtn.setTextColor(if (!feat) Color.WHITE else TXT)
      featuresModeBtn.background = bg(if (feat) ACC2 else SURF2, 16)
      featuresModeBtn.setTextColor(if (feat) Color.WHITE else TXT)
      searchToggle.background = bg(if (settingsSearchVisible) ACC2 else SURF2, 16)
      searchToggle.setTextColor(if (settingsSearchVisible) Color.WHITE else TXT)
    }
    paintModes()

    settingsContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    root.addView(settingsContent, LinearLayout.LayoutParams(-1, -2))
    rebuildSettings(force = true)
    return sv
  }

  private fun paintSettingsCategoryChips() {
    // Legacy chip strip removed; kept as no-op for compatibility with existing calls.
    for ((cat, v) in settingsCategoryChips) {
      val sel = cat == settingsCategory
      v.background = bg(if (sel) ACC2 else SURF2, 18)
      v.setTextColor(if (sel) Color.WHITE else TXT)
    }
  }

  private fun filteredSection(parent: LinearLayout, cat: String, vararg keywords: String, build: (LinearLayout) -> Unit) {
    if (!settingsCatAllowed(cat)) return
    if (!settingsQueryMatch(*keywords)) return
    val tmp = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    build(tmp)
    while (tmp.childCount > 0) {
      val v = tmp.getChildAt(0); tmp.removeViewAt(0); parent.addView(v)
    }
  }



  private fun fetchModels(key: String, done: (List<String>) -> Unit) {
    Thread {
      val out = ArrayList<String>()
      try {
        val r = OkHttpClient().newCall(Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key=$key").build()).execute()
        val body = r.body?.string() ?: ""
        val arr = JSONObject(body).optJSONArray("models")
        if (arr != null) for (i in 0 until arr.length()) {
          val m = arr.getJSONObject(i); val methods = m.optJSONArray("supportedGenerationMethods")
          var live = false
          if (methods != null) for (k in 0 until methods.length()) if (methods.getString(k) == "bidiGenerateContent") live = true
          if (live) out.add(m.optString("name").removePrefix("models/"))
        }
      } catch (_: Exception) {}
      runOnUiThread { done(out) }
    }.start()
  }

  // ---------- start / stop / permissions ----------
  private fun toggle() {
    val now = SystemClock.elapsedRealtime()
    if (now - lastToggle < 900L) return
    lastToggle = now
    startBtn.isEnabled = false
    startBtn.postDelayed({ startBtn.isEnabled = true }, 900L)
    val vs = VoiceService.instance
    if (Bus.assistantOn) {
      if (vs != null) vs.setAssistantEnabled(false) else {
        Prefs.plain(this).edit().putBoolean("saara_enabled", false).apply()
        Bus.assistantOn = false
        BubbleStandbyService.start(this)
      }
      refresh()
      return
    }
    pendingAssistantWake = true
    if (!has(Manifest.permission.RECORD_AUDIO)) {
      pendingStart = true
      requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)
      return
    }
    startSaara()
  }

  private fun startSaara() {
    if (ModelRouter.brainAKey(this).isBlank() && ModelRouter.brainBKey(this).isBlank()) { toast("Paste your Gemini API key (Brain A) in Settings and tap Save"); select(3); return }
    Prefs.plain(this).edit().putBoolean("saara_enabled", true).apply()
    BubbleStandbyService.stop(this)
    val i = Intent(this, VoiceService::class.java)
    val cmd = pendingAssistantText
    if (cmd != null) i.putExtra(VoiceService.ASSISTANT_COMMAND, cmd)
    if (pendingAssistantWake) i.putExtra(VoiceService.ASSISTANT_WAKE, true)
    pendingAssistantText = null
    pendingAssistantWake = false
    startForegroundService(i)
  }

  override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    if (pendingStart && has(Manifest.permission.RECORD_AUDIO)) { pendingStart = false; startSaara() }
    if (pendingCam && has(Manifest.permission.CAMERA)) { pendingCam = false; if (Bus.running) startService(svc("CAM_START").putExtra("front", camFront)) }
    if (requestCode == 5) {
      if (has(Manifest.permission.READ_PHONE_STATE)) { toast("Incoming call announcements enabled"); VoiceService.instance?.refreshCalls() }
      else toast("Phone permission was not granted, so call announcements stay off")
    }
    if (requestCode == 4) {
      if (has(Manifest.permission.READ_CONTACTS)) { toast("Contacts access granted"); rebuildContacts() }
      else {
        toast("Contacts permission was not granted")
        if (!shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
          contactsHandler.post { if (!isFinishing) AlertDialog.Builder(this).setMessage("Enable Contacts permission in Android App Settings to load your contacts.")
            .setPositiveButton("Open settings") { _, _ -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            .setNegativeButton("Later", null).show() }
        }
      }
    }
    refresh()
  }

  // ---------- live refresh ----------
  private fun refresh() {
    if (curTab == 3) rebuildSettings()
    for (u in updaters) try { u() } catch (_: Exception) {}
    statusTv.text = Bus.status + (if (Bus.camOn) "  •  camera live" else "") + (if (Bus.screenOn) "  •  screen live" else "")
    startBtn.text = if (Bus.assistantOn) "Stop" else "Start"
    startBtn.background = bg(if (Bus.assistantOn) 0xFFB3261E.toInt() else ACC2, 20)
    val micOn = VoiceService.instance?.isMicOn() ?: false
    muteChip.text = if (micOn) "🎤 Mic: ON" else "🎤 Mic: OFF"
    muteChip.background = bg(if (micOn) ACC2 else SURF2, 18)
    camChip.text = if (Bus.camOn) "📷 Camera: ON" else "📷 Camera"
    camChip.background = bg(if (Bus.camOn) ACC2 else SURF2, 18)
    flipChip.visibility = if (Bus.camOn) View.VISIBLE else View.GONE
    screenChip.text = if (Bus.screenOn) (if (Bus.screenAuto) "🖥 Screen: AUTO" else "🖥 Screen: ON") else "🖥 Screen"
    screenChip.background = bg(if (Bus.screenOn) ACC2 else SURF2, 18)
    updateComposerButtons()
    if (Bus.pendingReplyPreview.isNotBlank()) showReplyBanner() else hideReplyBanner()

    val snap = synchronized(Bus) { ArrayList(Bus.msgs) }
    if (snap.isEmpty() && chatList.childCount > 0) { chatList.removeAllViews(); shown.clear(); lastId = 0; firstId = Long.MAX_VALUE; noMore = false }
    val nearBottom = chatScroll.scrollY + chatScroll.height >= chatList.height - dp(140)
    var changed = false
    for (m in snap) {
      if (Bus.isChatNoise(m.role, m.text)) continue
      val t = shown[m.id]
      if (t != null) {
        val s = fmtBody(parseMsgAttachments(m.text).second.ifBlank { m.text }, m)
        if (t.text.toString() != s) { t.text = formatChatText(s); changed = true }
      }
      else if (m.id > lastId) {
        val prev = snap.lastOrNull { it.id < m.id && !Bus.isChatNoise(it.role, it.text) }
        if (prev == null || !sameDay(prev.ts, m.ts)) chatList.addView(dateLabel(m.ts), rowLp())
        val (row, tvw) = msgRow(m); chatList.addView(row, rowLp()); shown[m.id] = tvw
        lastId = m.id; if (m.id < firstId) firstId = m.id; changed = true
      }
    }
    emptyView.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    if (changed && nearBottom) chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
  }

  override fun onResume() {
    super.onResume(); visible = true; Bus.listen(busListener); refresh()
    SaaraNotifications.requestRebindIfPossible(this)
    if (!Bus.assistantOn) {
      BubbleStandbyService.start(this)
    } else {
      BubbleStandbyService.stop(this)
      VoiceService.instance?.refreshBubble()
    }
    if (curTab == 3) rebuildSettings(force = true)
    Bus.ping()
  }
  override fun onPause() { visible = false; Bus.unlisten(busListener); super.onPause() }
  override fun onDestroy() { contactsHandler.removeCallbacks(contactsDebounce); contactsExecutor.shutdownNow(); knowledgeExecutor.shutdownNow(); super.onDestroy() }
}
