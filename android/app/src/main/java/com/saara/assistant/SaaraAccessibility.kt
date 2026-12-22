package com.saara.assistant
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

/** Visual grounding + touch automation. Every action returns the new screen so the AI can keep going without asking the user. */
class SaaraAccessibility : AccessibilityService() {
  companion object { @Volatile var instance: SaaraAccessibility? = null }
  @Volatile private var markerOverlay: MarkerOverlay? = null
  override fun onServiceConnected() { instance = this }
  override fun onAccessibilityEvent(e: AccessibilityEvent?) { try { BehaviorRecorder.onAccessibilityEvent(e) } catch (_: Exception) {} }
  override fun onInterrupt() {}
  override fun onUnbind(intent: android.content.Intent?): Boolean {
    try { android.os.Handler(android.os.Looper.getMainLooper()).post { try { markerOverlay?.hide() } catch (_: Exception) {}; markerOverlay = null } } catch (_: Exception) {}
    instance = null; return super.onUnbind(intent)
  }

  private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }
  private fun sw(): Int = resources.displayMetrics.widthPixels
  private fun sh(): Int = resources.displayMetrics.heightPixels
  private fun bounds(n: AccessibilityNodeInfo): Rect { val b = Rect(); n.getBoundsInScreen(b); return b }

  /** Runs one UI operation (blocking, call from a worker thread). Always returns a text result for the model. */
  fun handle(m: JSONObject): String {
    val op = m.optString("op", "unknown")
    val t0 = System.currentTimeMillis()
    val appPkg = try { rootInActiveWindow?.packageName?.toString().orEmpty() } catch (_: Exception) { "" }
    val r = try { dispatch(m) } catch (e: Exception) { "error: ${e.message}" }
    val ms = (System.currentTimeMillis() - t0).coerceAtLeast(0)
    val ok = !(r.startsWith("error") || r.startsWith("not found") || r.startsWith("unknown op") || r.startsWith("ACTION_BLOCKED") || r.startsWith("BLOCKED_BULK") || r.startsWith("AMBIGUOUS_FIELD") || r.startsWith("MULTIPLE_FIELDS"))
    try { Db.get(this).uiPerfUpsert(appPkg, op, ok, ms) } catch (_: Exception) {}
    return r
  }

  /** Fail-closed pause reason for sensitive/secure screens. Never reads or returns secrets. */
  fun sensitiveScreenBlockReason(): String? {
    return try {
      val root = rootInActiveWindow
      val pkg = root?.packageName?.toString().orEmpty().lowercase(Locale.ROOT)
      if (root == null) {
        // A null/hidden root can indicate FLAG_SECURE or a restricted window.
        return "Secure/restricted screen detected (screen content unavailable). Automation paused for manual control."
      }
      val fields = collectEditableFields()
      val hasPassword = fields.any { f ->
        try { f.node.isPassword } catch (_: Exception) { false } ||
          listOf(f.label, f.hint, f.desc, f.shortId).joinToString(" ").lowercase(Locale.ROOT).let { t ->
            listOf("password", "passcode", "pin", "upi pin", "otp", "cvv").any { t.contains(it) }
          }
      }
      val sensitivePkg = listOf("upi", "bank", "phonepe", "paytm", "gpay", "google.pay", "bhim", "paypal", "stripe", "razorpay").any { pkg.contains(it) }
      val screenText = dump(1200).lowercase(Locale.ROOT)
      val secureCue = listOf("enter upi pin", "upi pin", "enter pin", "otp", "one time password", "password", "cvv", "biometric").any { screenText.contains(it) }
      when {
        hasPassword && sensitivePkg -> "Sensitive payment/secure field detected. PIN/password/OTP/biometric entry must be done manually."
        hasPassword && secureCue -> "Secure credential field detected. Automation paused for manual control."
        sensitivePkg && secureCue -> "Sensitive payment screen detected. Explicit manual control required for secure steps."
        else -> null
      }
    } catch (_: Exception) { null }
  }

  private fun looksLikeSecretField(f: FieldInfo): Boolean {
    val hay = "${f.label} ${f.hint} ${f.desc} ${f.shortId}".lowercase()
    return listOf("password","passcode","pin","otp","one time","cvv","cvc","card number","secret","upi pin").any { hay.contains(it) }
  }

  private fun validateInputFormat(field: FieldInfo, value: String): String? {
    val hay = "${field.label} ${field.hint} ${field.desc} ${field.shortId}".lowercase()
    val v = value.trim()
    if (v.isBlank()) return null
    if (listOf("email","e-mail").any { hay.contains(it) } && "@" !in v) return "format_warning: email field but value has no '@'"
    if (listOf("phone","mobile","contact").any { hay.contains(it) } && Regex("""\d""").containsMatchIn(v) && v.filter { it.isDigit() }.length < 8) return "format_warning: phone/mobile field but value looks too short"
    if (listOf("amount","price","total","rs","₹").any { hay.contains(it) } && !Regex("""\d""").containsMatchIn(v)) return "format_warning: amount field but value has no number"
    return null
  }

  private fun dispatch(m: JSONObject): String {
    val w = sw().toFloat(); val h = sh().toFloat()
    val op = m.optString("op")
    if (m.optBoolean("dry_run", false)) {
      return "DRY_RUN: op=$op target=${m.optString("text").ifBlank { m.optString("id").ifBlank { m.optString("field_label") } }} args=${m.toString().take(300)}. No action executed."
    }
    when (op) {
      "dump_ui" -> return dump(12000)
      "dump_small" -> return dump(3000)
      "hit_map" -> return hitMapJson(m.optInt("limit", 250).coerceIn(20, 500), m.optJSONArray("ocr_targets"), m.optJSONArray("vision_targets"))
      "markers_show" -> { Prefs.plain(this).edit().putBoolean("f_marker_overlay", true).apply(); return hitMapJson(120, m.optJSONArray("ocr_targets"), m.optJSONArray("vision_targets")) }
      "markers_hide" -> { Prefs.plain(this).edit().putBoolean("f_marker_overlay", false).apply(); android.os.Handler(android.os.Looper.getMainLooper()).post { try { markerOverlay?.hide() } catch (_: Exception) {} }; return "markers hidden" }
      "list_fields" -> return listFieldsResult()
      "find_text" -> {
        val t = m.optString("text").trim()
        if (t.isBlank()) return "error: text is required"
        val n = nodeForText(t) ?: run {
          // dynamic scroll-to-find
          repeat(3) { if (!scrollNode(true)) return@repeat; sleep(120); nodeForText(t)?.let { return@run it } }
          null
        }
        if (n == null) return "not found: '$t' after scroll-to-find. Try dump_ui/list_fields or alternate label."
        val b = bounds(n)
        val id = n.viewIdResourceName?.substringAfter('/') ?: ""
        return "found '$t' id='${id.ifBlank { "-" }}' bounds=${b.left},${b.top},${b.right},${b.bottom} center=${b.centerX()},${b.centerY()} clickable=${n.isClickable} editable=${n.isEditable}. Screen now: " + dump(1800)
      }
      "dismiss_popup" -> {
        val keys = listOf("Allow", "While using the app", "Only this time", "OK", "Ok", "Got it", "Close", "Dismiss", "Not now", "No thanks", "Cancel", "Accept", "I agree", "Continue")
        for (k in keys) { if (tapTextSmart(k)) return settled("dismissed popup via '$k'") }
        return "no common popup button found. Screen now: " + dump(2500)
      }
      "tap_text" -> {
        val t = m.optString("text")
        if (t.isBlank()) return "error: text is required"
        if (tapTextSmart(t)) return settled("tapped '$t'")
        // Self-heal: scroll and retry once before giving up.
        scrollNode(true); sleep(120)
        return if (tapTextSmart(t)) settled("tapped '$t' (after scroll self-heal)")
        else "not found: '$t' after retries+self-heal. Call dump_ui or list_fields, try a shorter label, scroll_up/down, or use tap_xy with bounds."
      }
      "tap_id" -> {
        val id = m.optString("id").trim()
        if (id.isBlank()) return "error: id is required"
        if (tapIdSmart(id)) return settled("tapped id '$id'")
        scrollNode(true); sleep(120)
        return if (tapIdSmart(id)) settled("tapped id '$id' (after scroll self-heal)")
        else "not found: id '$id' after retries+self-heal. Call dump_ui or list_fields and use the short id shown there."
      }
      "tap_xy" -> {
        if (!m.has("x") || !m.has("y")) return "error: x and y are required"
        val count = m.optInt("count", 1).coerceIn(1, 20)
        val interval = m.optLong("interval_ms", 55).coerceIn(15, 2000)
        val hold = m.optLong("hold_ms", 55).coerceIn(20, 5000)
        val x = m.optDouble("x").toFloat(); val y = m.optDouble("y").toFloat()
        if (x < 0 || y < 0 || x > sw() || y > sh()) return "error: x,y offscreen (${x.toInt()},${y.toInt()}) screen=${sw()}x${sh()}"
        val overlay = pointBlockedByOverlay(x,y)
        if (overlay != null && !m.optBoolean("force", false)) return "ACTION_BLOCKED: target ($x,$y) is under $overlay safe-zone. Move target or use force=true."
        repeat(count) { i -> tapXY(x, y, hold); if (i < count - 1) sleep(interval) }
        return settled("tapped xy ($count)")
      }
      "tap_key" -> return tapKey(m.optString("text").ifBlank { m.optString("key") })
      "double_tap" -> {
        val t = m.optString("text")
        val count = m.optInt("count", 2).coerceIn(2, 20)
        if (t.isNotBlank()) {
          val n = nodeForText(t) ?: return "not found: '$t'"
          val b = bounds(n); multiTap(b.exactCenterX(), b.exactCenterY(), count, m.optLong("interval_ms", 55))
        } else multiTap(m.optDouble("x").toFloat(), m.optDouble("y").toFloat(), count, m.optLong("interval_ms", 55))
        return settled("double/multi tapped ($count)")
      }
      "multi_tap" -> {
        val count = m.optInt("count", 3).coerceIn(1, 30)
        val interval = m.optLong("interval_ms", 50).coerceIn(10, 2000)
        multiTap(m.optDouble("x").toFloat(), m.optDouble("y").toFloat(), count, interval)
        return settled("multi tapped ($count)")
      }
      "long_press" -> {
        val dur = m.optLong("duration_ms", m.optLong("ms", 800)).coerceIn(200, 10000)
        val t = m.optString("text")
        if (t.isNotBlank()) {
          val n = allRoots().firstNotNullOfOrNull { r -> find(r) { hay(it).contains(t, true) && it.isVisibleToUser }.firstOrNull() }
            ?: return "not found: '$t'"
          val b = bounds(n); gesture(b.exactCenterX(), b.exactCenterY(), b.exactCenterX()+1f, b.exactCenterY()+1f, dur)
        } else gesture(m.optDouble("x").toFloat(), m.optDouble("y").toFloat(), m.optDouble("x").toFloat()+1f, m.optDouble("y").toFloat()+1f, dur)
        return settled("long pressed ${dur}ms")
      }
      "swipe", "drag" -> {
        val dur = m.optLong("duration_ms", m.optLong("ms", when(m.optString("speed").lowercase()){ "fast"->120L; "slow"->700L; else->300L })).coerceIn(20, 10000)
        if (m.has("x2")) swipeGesture(m.optDouble("x").toFloat(), m.optDouble("y").toFloat(), m.optDouble("x2").toFloat(), m.optDouble("y2").toFloat(), dur)
        else when (m.optString("direction").lowercase()) {
          "up" -> swipeGesture(w / 2, h * 0.75f, w / 2, h * 0.25f, dur)
          "down" -> swipeGesture(w / 2, h * 0.25f, w / 2, h * 0.75f, dur)
          "left" -> swipeGesture(w * 0.85f, h / 2, w * 0.15f, h / 2, dur)
          "right" -> swipeGesture(w * 0.15f, h / 2, w * 0.85f, h / 2, dur)
          else -> return "error: direction must be up/down/left/right or give x,y,x2,y2"
        }
        return settled("swiped/dragged ${dur}ms")
      }
      "draw", "gesture_path" -> {
        val pts = m.optJSONArray("points") ?: return "error: points array required [[x,y],...]"
        val list = ArrayList<Pair<Float, Float>>()
        for (i in 0 until pts.length()) {
          val p = pts.optJSONArray(i) ?: continue
          if (p.length() >= 2) list.add(p.optDouble(0).toFloat() to p.optDouble(1).toFloat())
        }
        val dur = m.optLong("duration_ms", m.optLong("ms", 500)).coerceIn(30, 15000)
        if (list.size < 2) return "error: need at least 2 points"
        drawPath(list, dur)
        return settled("drew path (${list.size} points, ${dur}ms)")
      }
      "pinch", "multi_touch" -> {
        val dur = m.optLong("duration_ms", m.optLong("ms", 350)).coerceIn(30, 10000)
        val cx = m.optDouble("x", (w/2).toDouble()).toFloat()
        val cy = m.optDouble("y", (h/2).toDouble()).toFloat()
        val gap = m.optDouble("gap", (w*0.15)).toFloat()
        val dir = m.optString("direction", "out").lowercase() // out=zoom in, in=zoom out
        val ok = if (dir == "in") {
          multiTouch(cx-gap, cy, cx-gap/3, cy, cx+gap, cy, cx+gap/3, cy, dur)
        } else {
          multiTouch(cx-gap/3, cy, cx-gap, cy, cx+gap/3, cy, cx+gap, cy, dur)
        }
        return settled("multi-touch/pinch $dir ${dur}ms ok=$ok")
      }
      "double_tap_drag_zoom" -> {
        val dur = m.optLong("duration_ms", 450).coerceIn(60, 5000)
        val cx = m.optDouble("x", (w/2).toDouble()).toFloat()
        val cy = m.optDouble("y", (h/2).toDouble()).toFloat()
        val dist = m.optDouble("distance", (h*0.2)).toFloat()
        val dir = m.optString("direction", "in").lowercase() // in=zoom in, out=zoom out
        tapXY(cx, cy, 55); sleep(60); tapXY(cx, cy, 55)
        val y2 = if (dir == "in") cy - dist else cy + dist
        swipeGesture(cx, cy, cx, y2, dur)
        return settled("double_tap_drag_zoom $dir ${dur}ms")
      }
      "rotate_gesture" -> {
        val dur = m.optLong("duration_ms", 500).coerceIn(80, 10000)
        val cx = m.optDouble("x", (w/2).toDouble()).toFloat()
        val cy = m.optDouble("y", (h/2).toDouble()).toFloat()
        val r = m.optDouble("radius", (w*0.12)).toFloat()
        val dir = m.optString("direction", "cw").lowercase()
        val ok = if (dir == "cw") {
          multiTouch(cx-r, cy, cx, cy-r, cx+r, cy, cx, cy+r, dur)
        } else {
          multiTouch(cx-r, cy, cx, cy+r, cx+r, cy, cx, cy-r, dur)
        }
        return settled("rotate_gesture $dir ok=$ok")
      }
      "fling" -> {
        val dur = m.optLong("duration_ms", 120).coerceIn(20, 1000)
        if (m.has("x2")) swipeGesture(m.optDouble("x").toFloat(), m.optDouble("y").toFloat(), m.optDouble("x2").toFloat(), m.optDouble("y2").toFloat(), dur)
        else when (m.optString("direction").lowercase()) {
          "up" -> swipeGesture(w/2, h*0.78f, w/2, h*0.18f, dur)
          "down" -> swipeGesture(w/2, h*0.22f, w/2, h*0.82f, dur)
          "left" -> swipeGesture(w*0.85f, h/2, w*0.15f, h/2, dur)
          "right" -> swipeGesture(w*0.15f, h/2, w*0.85f, h/2, dur)
          else -> return "error: direction must be up/down/left/right or give x,y,x2,y2"
        }
        return settled("fling ${dur}ms")
      }
      "edge_swipe" -> {
        val edge = m.optString("edge", "left").lowercase()
        val dur = m.optLong("duration_ms", 220).coerceIn(40, 2000)
        val (x1,y1,x2,y2) = when (edge) {
          "right" -> listOf(w-2f, h*0.5f, w*0.55f, h*0.5f)
          "top" -> listOf(w*0.5f, 2f, w*0.5f, h*0.45f)
          "bottom" -> listOf(w*0.5f, h-2f, w*0.5f, h*0.55f)
          else -> listOf(2f, h*0.5f, w*0.45f, h*0.5f)
        }
        swipeGesture(x1,y1,x2,y2,dur)
        return settled("edge_swipe $edge ${dur}ms")
      }
      "slider_drag" -> {
        val dur = m.optLong("duration_ms", 300).coerceIn(40, 5000)
        val x1 = m.optDouble("x", 0.0).toFloat(); val y1 = m.optDouble("y", 0.0).toFloat()
        val x2 = m.optDouble("x2", 0.0).toFloat(); val y2 = m.optDouble("y2", 0.0).toFloat()
        swipeGesture(x1,y1,x2,y2,dur)
        return settled("slider_drag ${dur}ms")
      }
      "stylus_gesture" -> {
        val pts = m.optJSONArray("points") ?: return "error: points array required [[x,y],...]"
        val list = ArrayList<Pair<Float, Float>>()
        for (i in 0 until pts.length()) { val p = pts.optJSONArray(i) ?: continue; if (p.length()>=2) list.add(p.optDouble(0).toFloat() to p.optDouble(1).toFloat()) }
        val dur = m.optLong("duration_ms", 400).coerceIn(30, 15000)
        if (list.size < 2) return "error: need at least 2 points"
        drawPath(list, dur)
        return settled("stylus_gesture (${list.size} points, ${dur}ms)")
      }
      "multi_chord" -> {
        val touches = m.optJSONArray("points") ?: return "error: points required for chord"
        val dur = m.optLong("duration_ms", m.optLong("ms", 120)).coerceIn(20, 5000)
        val strokes = ArrayList<GestureDescription.StrokeDescription>()
        for (i in 0 until minOf(touches.length(), 5)) {
          val p = touches.optJSONArray(i) ?: continue
          if (p.length() < 2) continue
          val x = clampX(p.optDouble(0).toFloat()); val y = clampY(p.optDouble(1).toFloat())
          val x2 = if (p.length() >= 4) clampX(p.optDouble(2).toFloat()) else x+1f
          val y2 = if (p.length() >= 4) clampY(p.optDouble(3).toFloat()) else y+1f
          val path = Path().apply { moveTo(x,y); lineTo(x2,y2) }
          strokes.add(GestureDescription.StrokeDescription(path, 0, dur))
        }
        if (strokes.isEmpty()) return "error: no valid chord points"
        val b = GestureDescription.Builder(); strokes.forEach { b.addStroke(it) }
        val ok = dispatchGesture(b.build(), null, null); sleep(dur + 20)
        return settled("multi_chord ${strokes.size} points ${dur}ms ok=$ok")
      }
      "touch_down", "hold_frame", "touch_up" -> {
        // AccessibilityService gesture API is atomic; simulate hold as a single long press gesture.
        val dur = m.optLong("duration_ms", m.optLong("ms", if (op=="touch_down") 800 else if (op=="hold_frame") 1200 else 60)).coerceIn(30, 10000)
        val x = m.optDouble("x", (w/2).toDouble()).toFloat(); val y = m.optDouble("y", (h/2).toDouble()).toFloat()
        val ok = gesture(x,y,x+1f,y+1f,dur)
        return settled("$op simulated_hold ${dur}ms ok=$ok (Accessibility gestures are atomic; for cross-frame hold use long_press with duration_ms)")
      }
      "type" -> return typeAction(m, clear = false)
      "clear_text" -> return typeAction(m, clear = true)
      "select_all" -> return selectAllAction(m)
      "copy_text" -> return copyAction(m)
      "paste" -> return pasteAction(m)
      "wait_text" -> return waitText(m.optString("text"), m.optLong("timeout", 4000))
      "enter" -> return enterAction(m)
      "back" -> { performGlobalAction(GLOBAL_ACTION_BACK); return settled("back") }
      "home" -> { performGlobalAction(GLOBAL_ACTION_HOME); return settled("home") }
      "recents" -> { performGlobalAction(GLOBAL_ACTION_RECENTS); return settled("recents opened") }
      "notifications" -> { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); return settled("notification panel opened") }
      "quick_settings" -> { performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); return settled("quick settings opened") }
      "screenshot" -> {
        return if (android.os.Build.VERSION.SDK_INT >= 28) {
          try { performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT); settled("screenshot requested") } catch (_: Exception) { "error: screenshot not supported on this device/version" }
        } else "error: screenshot requires Android 9+"
      }
      "split_screen" -> {
        return if (android.os.Build.VERSION.SDK_INT >= 24) {
          try { performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN); settled("split screen toggled") } catch (_: Exception) { "error: split screen not supported" }
        } else "error: split screen requires Android 7+"
      }
      "scroll_down" -> { if (!scrollNode(true)) gesture(w / 2, h * 0.75f, w / 2, h * 0.30f, 350); return settled("scrolled down") }
      "scroll_up" -> { if (!scrollNode(false)) gesture(w / 2, h * 0.30f, w / 2, h * 0.75f, 350); return settled("scrolled up") }
      "wait" -> { sleep(m.optLong("ms", 1000).coerceIn(100, 10000)); return "waited. Screen now: " + dump(3000) }
      "shutter" -> return shutter()
      "flip_camera" -> return flipCamera()
      "answer_call" -> return answerCallUi()
      else -> return "unknown op: $op"
    }
  }

  /** Short pause so the UI settles, then returns what is on screen now. */
  private fun screenSig(): String {
    val r = root() ?: return "no-screen"
    val sb = StringBuilder()
    sb.append(r.packageName ?: "").append('|')
    var n = 0
    fun walk(x: AccessibilityNodeInfo) {
      if (n > 40 || !x.isVisibleToUser) return
      val t = ((x.text ?: x.contentDescription)?.toString() ?: "").trim()
      if (t.isNotBlank()) { sb.append(t.take(30)).append('#'); n++ }
      for (i in 0 until x.childCount) x.getChild(i)?.let { walk(it) }
    }
    walk(r)
    return sb.toString().hashCode().toString()
  }

  private fun settled(msg: String): String {
    val before = screenSig()
    sleep(220)
    val after = screenSig()
    val changed = before != after
    return "$msg. state_changed=$changed sig=$after. Screen now: " + dump(3000)
  }

  // ---------- hit-map / safe-zone ----------
  private data class HitTarget(
    val i: Int, val text: String, val id: String, val desc: String, val b: Rect,
    val clickable: Boolean, val editable: Boolean, val parentClickable: Boolean,
    val source: String, val visible: Boolean, val offscreen: Boolean, val occluded: Boolean,
    val safeZone: Boolean
  )

  private fun statusBarH(): Int = (24 * resources.displayMetrics.density).toInt()
  private fun navBarH(): Int = (48 * resources.displayMetrics.density).toInt()
  private fun isInSafeZone(x: Float, y: Float): Boolean {
    val w = sw().toFloat(); val h = sh().toFloat()
    if (x < 2 || y < 2 || x > w - 2 || y > h - 2) return false
    // avoid status/nav edges; keyboard often occupies lower area but we can't know exactly; keep small margin
    if (y < statusBarH() * 0.5f) return false
    if (y > h - (navBarH() * 0.25f)) return false
    return true
  }
  private fun isSafeTap(x: Float, y: Float, reasonOut: (String) -> Unit = {}): Boolean {
    val w = sw().toFloat(); val h = sh().toFloat()
    if (x < 0 || y < 0 || x > w || y > h) { reasonOut("offscreen"); return false }
    if (!isInSafeZone(x, y)) { reasonOut("edge/system bar safe-zone"); return false }
    return true
  }

  private fun occludes(a: Rect, b: Rect): Boolean {
    if (Rect.intersects(a,b)) {
      val inter = Rect(a); inter.intersect(b)
      val areaI = inter.width() * inter.height()
      val areaB = b.width() * b.height().coerceAtLeast(1)
      return areaI > areaB * 0.6 && a != b
    }
    return false
  }

  private fun buildHitTargets(limit: Int = 400): List<HitTarget> {
    val out = ArrayList<HitTarget>()
    val nodes = ArrayList<Pair<AccessibilityNodeInfo,String>>()
    fun walk(n: AccessibilityNodeInfo, src: String) {
      if (!n.isVisibleToUser) return
      nodes.add(n to src)
      for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, src) }
    }
    val roots = allRoots()
    roots.forEachIndexed { idx, r -> walk(r, if (idx == 0) "accessibility" else "accessibility_window") }
    // collect candidates
    data class Raw(val node: AccessibilityNodeInfo, val src: String, val b: Rect, val text: String, val id: String, val desc: String)
    val raws = ArrayList<Raw>()
    for ((n, src) in nodes) {
      val t = n.text?.toString()?.trim().orEmpty()
      val d = n.contentDescription?.toString()?.trim().orEmpty()
      val id = n.viewIdResourceName?.substringAfter('/') ?: ""
      val b = bounds(n)
      val meaningful = t.isNotBlank() || d.isNotBlank() || n.isClickable || n.isEditable
      if (!meaningful) continue
      if (b.width() <= 0 || b.height() <= 0) continue
      raws.add(Raw(n, src, b, t.take(80), id, d.take(80)))
      if (raws.size >= limit) break
    }
    // later nodes in traversal are often on top; mark occlusion conservatively
    for (i in raws.indices) {
      val r = raws[i]
      val offscreen = r.b.left < -10 || r.b.top < -10 || r.b.right > sw()+10 || r.b.bottom > sh()+10
      var occluded = false
      for (j in i + 1 until raws.size) {
        if (occludes(raws[j].b, r.b)) { occluded = true; break }
      }
      val clickableParent = clickableAncestor(r.node) != null
      val cx = r.b.exactCenterX(); val cy = r.b.exactCenterY()
      val safe = isInSafeZone(cx, cy)
      out.add(HitTarget(i, r.text, r.id, r.desc, r.b, r.node.isClickable, r.node.isEditable, clickableParent, r.src, r.node.isVisibleToUser, offscreen, occluded, safe))
    }
    return out
  }

  private fun hitMapJson(limit: Int = 250, ocr: JSONArray? = null, vision: JSONArray? = null): String {
    val targets = buildHitTargets(limit)
    val a = JSONArray()
    targets.forEach { t ->
      val b = t.b
      a.put(JSONObject()
        .put("i", t.i).put("src", t.source)
        .put("t", t.text).put("id", t.id).put("desc", t.desc)
        .put("b", "${b.left},${b.top},${b.right},${b.bottom}")
        .put("cx", b.centerX()).put("cy", b.centerY())
        .put("clickable", t.clickable).put("editable", t.editable).put("parentClickable", t.parentClickable)
        .put("visible", t.visible).put("offscreen", t.offscreen).put("occluded", t.occluded).put("safeZone", t.safeZone))
    }
    // Merge OCR/Vision candidates when provided (unified hit-map engine input).
    fun mergeExtra(arr: JSONArray?, src: String) {
      if (arr == null) return
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val bStr = o.optString("b", "")
        val parts = bStr.split(",")
        val b = if (parts.size == 4) Rect(parts[0].trim().toIntOrNull()?:0, parts[1].trim().toIntOrNull()?:0, parts[2].trim().toIntOrNull()?:0, parts[3].trim().toIntOrNull()?:0) else null
        val cx = o.optInt("cx", b?.centerX() ?: -1)
        val cy = o.optInt("cy", b?.centerY() ?: -1)
        val off = b?.let { it.right < 0 || it.bottom < 0 || it.left > sw() || it.top > sh() } ?: false
        val safe = isInSafeZone(cx.toFloat(), cy.toFloat())
        a.put(JSONObject()
          .put("i", a.length()).put("src", src)
          .put("t", o.optString("t", o.optString("text","")))
          .put("id", o.optString("id","")).put("desc", o.optString("desc", o.optString("label","")))
          .put("b", bStr).put("cx", cx).put("cy", cy)
          .put("clickable", o.optBoolean("clickable", true)).put("editable", o.optBoolean("editable", false))
          .put("parentClickable", o.optBoolean("parentClickable", false))
          .put("visible", true).put("offscreen", off).put("occluded", false).put("safeZone", safe)
          .put("score", o.optDouble("score", 0.0)))
      }
    }
    mergeExtra(ocr, "ocr")
    mergeExtra(vision, "vision")
    try {
      if ((Prefs.on(this, "f_marker_overlay", false) || Prefs.on(this, "markers_show", false))) {
        val markers = ArrayList<MarkerOverlay.Marker>()
        for (i in 0 until a.length()) {
          val o = a.optJSONObject(i) ?: continue
          if (o.optBoolean("offscreen", false) || !o.optBoolean("safeZone", true)) continue
          val parts = o.optString("b").split(",")
          if (parts.size == 4) markers.add(MarkerOverlay.Marker(o.optInt("i"), parts[0].trim().toIntOrNull()?:0, parts[1].trim().toIntOrNull()?:0, parts[2].trim().toIntOrNull()?:0, parts[3].trim().toIntOrNull()?:0))
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
          try { (markerOverlay ?: MarkerOverlay(this).also { markerOverlay = it }).show(markers) } catch (_: Exception) {}
        }
      }
    } catch (_: Exception) {}
    val pkg = try { root()?.packageName?.toString().orEmpty() } catch (_: Exception) { "" }
    return "app=$pkg screen=${sw()}x${sh()} targets=${targets.size} merged_total=${a.length()} " + a.toString().take(12000)
  }

  // ---------- reading the screen ----------
  private fun root(): AccessibilityNodeInfo? {
    repeat(6) { rootInActiveWindow?.let { return it }; sleep(100) }
    return null
  }
  private fun allRoots(): List<AccessibilityNodeInfo> {
    val out = ArrayList<AccessibilityNodeInfo>()
    rootInActiveWindow?.let { out.add(it) }
    try { windows?.forEach { w -> w.root?.let { r -> if (out.none { it == r }) out.add(r) } } } catch (_: Exception) {}
    return out
  }
  private fun hay(n: AccessibilityNodeInfo): String =
    listOf(n.text, n.contentDescription, n.viewIdResourceName, n.hintText).joinToString(" ") { it?.toString() ?: "" }

  private fun find(n: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo> = ArrayList(), f: (AccessibilityNodeInfo) -> Boolean): List<AccessibilityNodeInfo> {
    if (f(n)) out.add(n)
    for (i in 0 until n.childCount) n.getChild(i)?.let { find(it, out, f) }
    return out
  }

  /** Compact UI tree with bounds so Gemini can ground icons/buttons. t=text/desc, id=view id, c=clickable, e=editable, b=l,t,r,b */
  private fun dump(limit: Int): String {
    val r = root() ?: return "screen not readable right now (no active window). Try again, or call home."
    val a = JSONArray()
    var count = 0
    fun walk(n: AccessibilityNodeInfo) {
      if (count > 400 || !n.isVisibleToUser) return
      val t = (n.text ?: n.contentDescription)?.toString()?.take(80)
      if (!t.isNullOrBlank() || n.isClickable || n.isEditable) {
        val b = bounds(n)
        a.put(JSONObject().put("i", count).put("t", t ?: "").put("id", n.viewIdResourceName?.substringAfter('/') ?: "")
          .put("c", n.isClickable).put("e", n.isEditable).put("b", "${b.left},${b.top},${b.right},${b.bottom}"))
        count++
      }
      for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it) }
    }
    walk(r)
    try {
      if ((Prefs.on(this, "f_marker_overlay", false) || Prefs.on(this, "markers_show", false))) {
        val markers = MarkerOverlay.fromDumpJson(a)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
          try {
            val mo = (markerOverlay ?: MarkerOverlay(this).also { markerOverlay = it })
            mo.show(markers)
          } catch (_: Exception) {}
        }
      } else {
        android.os.Handler(android.os.Looper.getMainLooper()).post { try { markerOverlay?.hide() } catch (_: Exception) {} }
      }
    } catch (_: Exception) {}
    return "app=${r.packageName} screen=${sw()}x${sh()} " + a.toString().take(limit)
  }

  // ---------- structured editable fields (for accurate multi-field form filling) ----------
  private data class FieldInfo(
    val index: Int,
    val node: AccessibilityNodeInfo,
    val resId: String,
    val shortId: String,
    val desc: String,
    val hint: String,
    val value: String,
    val label: String,
    val bounds: Rect,
    val focused: Boolean
  )
  private data class LabelSource(val text: String, val bounds: Rect)

  private fun collectEditableFields(): List<FieldInfo> {
    val roots = allRoots()
    if (roots.isEmpty()) return emptyList()
    val nodes = ArrayList<AccessibilityNodeInfo>()
    fun walk(n: AccessibilityNodeInfo) {
      if (!n.isVisibleToUser) return
      if (n.isEditable) nodes.add(n)
      for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it) }
    }
    roots.forEach { walk(it) }
    val sorted = nodes.distinctBy { System.identityHashCode(it) }
      .sortedWith(compareBy({ bounds(it).top }, { bounds(it).left }))
    val labelSources = collectLabelSources(roots)
    return sorted.mapIndexed { idx, n ->
      val b = bounds(n)
      val res = n.viewIdResourceName ?: ""
      val hint = n.hintText?.toString()?.trim().orEmpty()
      val raw = n.text?.toString()?.trim().orEmpty()
      val showingHint = try { if (Build.VERSION.SDK_INT >= 26) n.isShowingHintText else false } catch (_: Exception) { false }
      val value = if (showingHint) "" else raw
      val desc = n.contentDescription?.toString()?.trim().orEmpty()
      FieldInfo(idx, n, res, res.substringAfterLast('/'), desc, hint, value, nearbyLabelFor(b, labelSources, hint, desc), b, n.isFocused || n.isAccessibilityFocused)
    }
  }

  private fun collectLabelSources(roots: List<AccessibilityNodeInfo>): List<LabelSource> {
    val out = ArrayList<LabelSource>()
    fun walk(n: AccessibilityNodeInfo) {
      if (!n.isVisibleToUser) return
      if (!n.isEditable) {
        val t = ((n.text ?: n.contentDescription)?.toString() ?: "").trim().replace("\n", " ")
        if (t.isNotEmpty() && t.length <= 120) out.add(LabelSource(t, bounds(n)))
      }
      for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it) }
    }
    roots.forEach { walk(it) }
    return out
  }

  private fun nearbyLabelFor(fb: Rect, sources: List<LabelSource>, hint: String, desc: String): String {
    var best = ""
    var bestScore = Int.MAX_VALUE
    for (s in sources) {
      val sb = s.bounds
      if (sb.isEmpty || fb.isEmpty) continue
      val verticalGap = fb.top - sb.bottom
      val horizontalGap = fb.left - sb.right
      val horizOverlap = kotlin.math.min(fb.right, sb.right) - kotlin.math.max(fb.left, sb.left)
      val vertOverlap = kotlin.math.min(fb.bottom, sb.bottom) - kotlin.math.max(fb.top, sb.top)
      val score = when {
        verticalGap in -24..160 && horizOverlap > -40 -> kotlin.math.max(0, verticalGap) + kotlin.math.abs(sb.left - fb.left) / 4
        horizontalGap in -24..160 && vertOverlap > -24 -> kotlin.math.max(0, horizontalGap) + kotlin.math.abs(sb.top - fb.top) / 4 + 20
        sb.top >= fb.top - 40 && sb.bottom <= fb.bottom + 40 && sb.left < fb.left + 20 -> (fb.left - sb.right).coerceAtLeast(0) + 40
        else -> Int.MAX_VALUE
      }
      if (score < bestScore) { bestScore = score; best = s.text }
    }
    if (bestScore != Int.MAX_VALUE) return best
    return hint.ifBlank { desc }
  }

  private fun listFieldsResult(): String {
    val fields = collectEditableFields()
    val app = root()?.packageName?.toString() ?: "unknown"
    val arr = JSONArray()
    for (f in fields) {
      arr.put(JSONObject()
        .put("index", f.index)
        .put("id", f.shortId)
        .put("resource_id", f.resId)
        .put("label", f.label)
        .put("hint", f.hint)
        .put("desc", f.desc)
        .put("value", f.value)
        .put("focused", f.focused)
        .put("bounds", "${f.bounds.left},${f.bounds.top},${f.bounds.right},${f.bounds.bottom}"))
    }
    return "app=$app screen=${sw()}x${sh()} editable_fields=${fields.size} fields=" + arr.toString()
  }

  private sealed class FieldResolution {
    data class Ok(val field: FieldInfo) : FieldResolution()
    data class Fail(val message: String) : FieldResolution()
  }

  private fun resolveFieldTarget(m: JSONObject, fields: List<FieldInfo>): FieldResolution {
    val hasIndex = m.has("field_index")
    val byIndex = if (hasIndex) m.optInt("field_index", -1) else -1
    val byId = listOf(m.optString("field_id"), m.optString("target_id")).firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    val byLabel = listOf(m.optString("field_label"), m.optString("label"), m.optString("target"), m.optString("field")).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    if (fields.isEmpty()) return FieldResolution.Fail("no editable field found on screen. " + dump(3000))

    if (hasIndex) {
      val f = fields.firstOrNull { it.index == byIndex }
      return if (f != null) FieldResolution.Ok(f) else FieldResolution.Fail("field_index $byIndex not found. " + listFieldsResult())
    }
    if (byId.isNotEmpty()) {
      val q = byId.trimStart('/')
      val matches = fields.filter {
        val sid = it.shortId
        sid == q || sid.equals(q, true) || it.resId == q || it.resId.endsWith(q) || sid.contains(q, true)
      }
      val exact = matches.filter { it.shortId.equals(q, true) || it.resId.endsWith("/$q") || it.resId == q }
      val pick = if (exact.size == 1) exact else matches
      return when {
        pick.size == 1 -> FieldResolution.Ok(pick[0])
        pick.size > 1 -> FieldResolution.Fail("AMBIGUOUS_FIELD: field_id '$byId' matches multiple fields: " + summarizeFields(pick) + ". Ask user to clarify or specify field_index. " + listFieldsResult())
        else -> FieldResolution.Fail("field_id '$byId' not found. " + listFieldsResult())
      }
    }
    if (byLabel.isNotBlank()) {
      val q = byLabel.trim()
      val scored = fields.map { f ->
        val haystack = listOf(f.label, f.hint, f.desc, f.shortId, f.value).joinToString(" ")
        val rank = when {
          f.label.equals(q, true) || f.hint.equals(q, true) || f.desc.equals(q, true) || f.shortId.equals(q, true) -> 0
          f.label.startsWith(q, true) || f.hint.startsWith(q, true) || f.desc.startsWith(q, true) -> 1
          haystack.contains(q, true) -> 2
          q.length >= 3 && (f.label.contains(q, true) || f.hint.contains(q, true)) -> 2
          else -> 9
        }
        f to rank
      }.filter { it.second < 9 }.sortedBy { it.second }
      val bestRank = scored.firstOrNull()?.second
      val best = if (bestRank != null) scored.filter { it.second == bestRank }.map { it.first } else emptyList()
      return when {
        best.size == 1 -> FieldResolution.Ok(best[0])
        best.size > 1 -> FieldResolution.Fail("AMBIGUOUS_FIELD: '$byLabel' could match multiple fields: " + summarizeFields(best) + ". STOP and ask the user to clarify which field to use (or specify field_index). Do not guess. " + listFieldsResult())
        else -> FieldResolution.Fail("No field matching '$byLabel'. " + listFieldsResult())
      }
    }

    if (fields.size == 1) return FieldResolution.Ok(fields[0])
    return FieldResolution.Fail("MULTIPLE_FIELDS: ${fields.size} editable fields are visible. You MUST target the exact field using field_index, field_id, or field_label before typing. Do not guess or dump data into one field. " + listFieldsResult())
  }

  private fun summarizeFields(fs: List<FieldInfo>): String = fs.joinToString("; ") { f ->
    val name = f.label.ifBlank { f.hint.ifBlank { f.desc.ifBlank { f.shortId.ifBlank { "-" } } } }
    "#${f.index}[id=${f.shortId.ifBlank { "-" }} label='$name' value='${f.value.take(30)}' bounds=${f.bounds.left},${f.bounds.top},${f.bounds.right},${f.bounds.bottom}]"
  }
  private fun describeField(f: FieldInfo): String {
    val name = f.label.ifBlank { f.hint.ifBlank { f.desc.ifBlank { "-" } } }
    return "field#${f.index}(id=${f.shortId.ifBlank { "-" }}, label='$name', hint='${f.hint.ifBlank { "-" }}', desc='${f.desc.ifBlank { "-" }}', value='${f.value.take(60)}', focused=${f.focused}, bounds=${f.bounds.left},${f.bounds.top},${f.bounds.right},${f.bounds.bottom})"
  }

  private fun focusField(f: FieldInfo) {
    try { f.node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (_: Exception) {}
    try { f.node.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (_: Exception) {}
    sleep(120)
  }

  private fun isPlaceholderText(n: AccessibilityNodeInfo, raw: String): Boolean {
    val t = raw.trim()
    if (t.isEmpty()) return false
    try { if (Build.VERSION.SDK_INT >= 26 && n.isShowingHintText) return true } catch (_: Exception) {}
    val hint = try { n.hintText?.toString()?.trim().orEmpty() } catch (_: Exception) { "" }
    if (hint.isNotBlank() && t.equals(hint, true)) return true
    val common = setOf("message", "type a message", "type a message...", "search", "search...", "type here", "write a message", "enter text", "say something", "write something", "search or type url", "search or type web address")
    if (t.lowercase(Locale.ROOT) in common) return true
    if (hint.isBlank() && t.length <= 40 && t.lowercase(Locale.ROOT).matches(Regex("(message|search|type.*message|write.*message|enter.*text).*"))) return true
    return false
  }

  private data class SetTextResult(val ok: Boolean, val finalValue: String)
  private fun performSetText(n: AccessibilityNodeInfo, text: String, replace: Boolean): SetTextResult {
    val rawCur = try { n.text?.toString() ?: "" } catch (_: Exception) { "" }
    val placeholder = isPlaceholderText(n, rawCur)
    val cur = if (placeholder) "" else rawCur
    val wantReplace = replace || placeholder || cur.isEmpty()
    val full = if (wantReplace) text else if (text.startsWith(cur)) text else cur + text
    var ok = try {
      n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, full)
      })
    } catch (_: Exception) { false }
    if (ok) try { select(n, full.length, full.length) } catch (_: Exception) {}
    if (!ok) {
      // Fallback: focus, clear placeholder/old content when replacing, then paste intended text only.
      try { n.performAction(AccessibilityNodeInfo.ACTION_FOCUS) } catch (_: Exception) {}
      try { n.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (_: Exception) {}
      sleep(60)
      if (wantReplace) {
        try {
          val lenNow = try { n.text?.toString()?.length ?: rawCur.length } catch (_: Exception) { rawCur.length }
          if (lenNow > 0) select(n, 0, lenNow)
        } catch (_: Exception) {}
        ok = try {
          if (text.isEmpty()) n.performAction(AccessibilityNodeInfo.ACTION_CUT) || n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "") })
          else {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("saara", text))
            n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
          }
        } catch (_: Exception) { false }
      } else {
        try { select(n, cur.length, cur.length) } catch (_: Exception) {}
        ok = try {
          (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("saara", text))
          n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (_: Exception) { false }
      }
    }
    sleep(120)
    val finalVal = try { n.text?.toString() ?: full } catch (_: Exception) { full }
    return SetTextResult(ok && (text.isEmpty() || finalVal.contains(text.take(20)) || finalVal == full), if (isPlaceholderText(n, finalVal)) "" else finalVal)
  }

  private fun typeAction(m: JSONObject, clear: Boolean): String {
    val fields = collectEditableFields()
    val field = when (val r = resolveFieldTarget(m, fields)) {
      is FieldResolution.Ok -> r.field
      is FieldResolution.Fail -> return r.message
    }
    focusField(field)
    val pre = "Target verified: ${describeField(field)}."
    val text = if (clear) "" else m.optString("text")
    val replace = m.optBoolean("replace", false) || clear
    val allowBulk = m.optBoolean("allow_bulk", false)

    if (!clear && looksLikeSecretField(field)) {
      return "ACTION_BLOCKED_SENSITIVE: target looks like a secret field (password/PIN/OTP/CVV). Saara will not auto-enter secrets. Ask user to enter manually. $pre " + listFieldsResult()
    }
    val fmt = if (!clear) validateInputFormat(field, text) else null

    if (!clear && !allowBulk && fields.size > 1) {
      val lines = text.replace("\r\n", "\n").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
      if (lines.size > 1) {
        return "BLOCKED_BULK: refusing to enter multi-line/multi-value text into a single field while ${fields.size} editable fields are visible. Enter values one field at a time: target each field (field_index/field_id/field_label), verify, and type only that field's value. If the user explicitly wants this exact multi-line text in this single targeted field, retry with allow_bulk=true. $pre " + listFieldsResult()
      }
    }

    val result = performSetText(field.node, text, replace)
    val name = field.label.ifBlank { field.hint.ifBlank { field.shortId.ifBlank { "#${field.index}" } } }
    return if (result.ok) {
      val entered = if (clear) "(cleared)" else "'${text.take(120)}'"
      val warn = if (fmt != null) " $fmt." else ""
      settled("$pre Entered $entered into field '$name' [index ${field.index}]. Field now contains: '${result.finalValue.take(150)}'.$warn")
    } else {
      "$pre error: this field would not accept text. " + listFieldsResult()
    }
  }

  private fun selectAllAction(m: JSONObject): String {
    val fields = collectEditableFields()
    val field = when (val r = resolveFieldTarget(m, fields)) { is FieldResolution.Ok -> r.field; is FieldResolution.Fail -> return r.message }
    focusField(field)
    val len = try { (field.node.text?.toString() ?: "").length } catch (_: Exception) { 0 }
    if (len == 0) return "Target verified: ${describeField(field)}. The field is empty."
    select(field.node, 0, len)
    return settled("Target verified: ${describeField(field)}. Selected all text in this field.")
  }

  private fun copyAction(m: JSONObject): String {
    val text = m.optString("text")
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    if (text.isNotBlank()) {
      cm.setPrimaryClip(ClipData.newPlainText("Saara", text))
      return "copied ${text.length} character(s) to the clipboard"
    }
    val fields = collectEditableFields()
    val field = when {
      m.has("field_index") || m.optString("field_id").isNotBlank() || m.optString("field_label").isNotBlank() || m.optString("label").isNotBlank() || m.optString("target").isNotBlank() || m.optString("field").isNotBlank() ->
        when (val r = resolveFieldTarget(m, fields)) { is FieldResolution.Ok -> r.field; is FieldResolution.Fail -> return r.message }
      else -> fields.firstOrNull { it.focused } ?: fields.singleOrNull() ?: return "no focused/unique field. Specify field_index/field_id/field_label, or provide text to copy. " + listFieldsResult()
    }
    focusField(field)
    return try {
      if (field.node.performAction(AccessibilityNodeInfo.ACTION_COPY)) "copied the selected text from ${describeField(field)}"
      else "could not copy from ${describeField(field)}. Select text first, or provide text to copy."
    } catch (_: Exception) { "could not copy from ${describeField(field)}" }
  }

  private fun pasteAction(m: JSONObject): String {
    val fields = collectEditableFields()
    val field = when (val r = resolveFieldTarget(m, fields)) { is FieldResolution.Ok -> r.field; is FieldResolution.Fail -> return r.message }
    focusField(field)
    return try {
      if (field.node.performAction(AccessibilityNodeInfo.ACTION_PASTE)) settled("Target verified: ${describeField(field)}. Pasted from clipboard into this field.")
      else "Target verified: ${describeField(field)}. This field does not accept paste."
    } catch (_: Exception) { "Target verified: ${describeField(field)}. Paste failed." }
  }

  private fun enterAction(m: JSONObject): String {
    val fields = collectEditableFields()
    val field = when (val r = resolveFieldTarget(m, fields)) { is FieldResolution.Ok -> r.field; is FieldResolution.Fail -> return r.message }
    focusField(field)
    if (Build.VERSION.SDK_INT >= 30) {
      try { if (field.node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return settled("Target verified: ${describeField(field)}. Enter pressed.") } catch (_: Exception) {}
    }
    for (k in listOf("Send", "Search", "Go", "Done", "Next")) if (tapSmart(k)) return settled("Target verified: ${describeField(field)}. Pressed '$k'.")
    return "Target verified: ${describeField(field)}. Enter is not supported here; tap the Send/Search button with tap_text instead."
  }

  // ---------- tapping ----------
  /** Retries after a short settle, then falls back to a clickable node or its view id. */
  private fun tapTextSmart(t: String): Boolean {
    repeat(2) { attempt ->
      if (tapSmart(t)) return true
      if (attempt == 0) sleep(150)
    }
    // dynamic scroll-to-find
    repeat(3) {
      if (tapSmart(t)) return true
      val n = nodeForText(t)
      if (n != null) {
        if (clickNode(n)) return true
        val id = n.viewIdResourceName?.substringAfter('/') ?: ""
        if (id.isNotBlank() && tapId(id)) return true
      }
      if (!scrollNode(true)) return@repeat
      sleep(120)
    }
    val n = nodeForText(t) ?: return false
    if (clickNode(n)) return true
    val id = n.viewIdResourceName?.substringAfter('/') ?: return false
    return id.isNotBlank() && tapId(id)
  }

  private fun tapIdSmart(id: String): Boolean {
    repeat(2) { attempt ->
      if (tapId(id)) return true
      if (attempt == 0) sleep(350)
    }
    return false
  }

  /** Self-healing: text/description/id/hint match on every window; click the clickable ancestor, else tap the bounds centre. */
  private fun tapSmart(t: String): Boolean {
    val q = t.trim()
    if (q.isEmpty()) return false
    for (r in allRoots()) {
      val cands = LinkedHashMap<Int, AccessibilityNodeInfo>()
      (r.findAccessibilityNodeInfosByText(q) ?: emptyList()).forEach { cands[System.identityHashCode(it)] = it }
      find(r) { hay(it).contains(q, true) }.forEach { cands[System.identityHashCode(it)] = it }
      val sorted = cands.values.asSequence()
        .filter { it.isVisibleToUser && !bounds(it).isEmpty }
        .sortedWith(compareBy<AccessibilityNodeInfo>(
          { matchRank(it, q) },
          { if (it.isClickable) 0 else if (clickableAncestor(it) != null) 1 else 2 },
          { -bounds(it).width() * bounds(it).height() }
        ))
        .toList()
      for (n in sorted) if (clickNode(n)) return true
    }
    return false
  }

  private fun tapId(id: String): Boolean {
    val q = id.trim().trimStart('@')
    if (q.isEmpty()) return false
    for (r in allRoots()) {
      val cands = find(r) {
        val vid = it.viewIdResourceName ?: return@find false
        val short = vid.substringAfterLast('/')
        it.isVisibleToUser && (short == q || short.equals(q, true) || vid.endsWith(q) || short.contains(q, true))
      }.sortedWith(compareBy<AccessibilityNodeInfo>(
        { if ((it.viewIdResourceName ?: "").substringAfterLast('/') == q) 0 else 1 },
        { if (it.isClickable) 0 else if (clickableAncestor(it) != null) 1 else 2 }
      ))
      for (n in cands) if (clickNode(n)) return true
    }
    return false
  }

  private fun matchRank(n: AccessibilityNodeInfo, q: String): Int {
    val text = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()
    val id = n.viewIdResourceName ?: ""
    return when {
      text.equals(q, true) -> 0
      text.startsWith(q, true) -> 1
      text.contains(q, true) -> 2
      id.substringAfterLast('/').equals(q, true) -> 3
      id.contains(q, true) -> 4
      else -> 5
    }
  }

  private fun clickableAncestor(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    var p = n.parent
    while (p != null) { if (p.isClickable) return p; p = p.parent }
    return null
  }

  private fun nodeForText(t: String): AccessibilityNodeInfo? {
    val q = t.trim()
    for (r in allRoots()) {
      val cands = LinkedHashMap<Int, AccessibilityNodeInfo>()
      (r.findAccessibilityNodeInfosByText(q) ?: emptyList()).forEach { cands[System.identityHashCode(it)] = it }
      find(r) { hay(it).contains(q, true) }.forEach { cands[System.identityHashCode(it)] = it }
      cands.values.filter { it.isVisibleToUser && !bounds(it).isEmpty }
        .minByOrNull { matchRank(it, q) }?.let { return it }
    }
    return null
  }

  private fun clickNode(n: AccessibilityNodeInfo): Boolean {
    var p: AccessibilityNodeInfo? = n
    while (p != null && !p.isClickable) p = p.parent
    if (p != null && p.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
    val b = bounds(n)
    return !b.isEmpty && tapXY(b.exactCenterX(), b.exactCenterY())
  }
  private fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long): Boolean {
    val p = Path().apply { moveTo(clampX(x1), clampY(y1)); lineTo(clampX(x2), clampY(y2)) }
    val ok = dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur.coerceIn(10, 10000))).build(), null, null)
    sleep(dur.coerceIn(10, 10000) + 20)
    return ok
  }
  private fun clampX(x: Float) = x.coerceIn(2f, (sw() - 2).coerceAtLeast(2).toFloat())
  private fun clampY(y: Float) = y.coerceIn(2f, (sh() - 2).coerceAtLeast(2).toFloat())
  private fun pointBlockedByOverlay(cx: Float, cy: Float): String? {
    return try {
      if (!Prefs.on(this, "f_bubble", true)) return null
      val sp = Prefs.plain(this)
      val d = resources.displayMetrics.density
      val size = (56 * d).toInt()
      val bx = sp.getInt("bubble_x", sw() - size)
      val by = sp.getInt("bubble_y", (sh() * 0.35f).toInt())
      val r = Rect(bx - 8, by - 8, bx + size + 8, by + size + 8)
      if (r.contains(cx.toInt(), cy.toInt())) "bubble_overlay" else null
    } catch (_: Exception) { null }
  }

  private fun tapXY(x: Float, y: Float, holdMs: Long = 60): Boolean {
    val cx = clampX(x); val cy = clampY(y)
    if (!isInSafeZone(cx, cy)) {
      // still allow clamped taps; edge/system bars are risky but sometimes needed
    }
    val ok = gesture(cx, cy, cx + 1f, cy + 1f, holdMs.coerceIn(30, 5000))
    sleep(30)
    return ok
  }
  private fun doubleTap(x: Float, y: Float) { tapXY(x, y, 55); sleep(45); tapXY(x, y, 55) }
  private fun multiTap(x: Float, y: Float, count: Int, intervalMs: Long = 60L) {
    repeat(count.coerceIn(1, 10)) { i -> tapXY(x, y, 55); if (i < count - 1) sleep(intervalMs.coerceIn(20, 1000)) }
  }
  private fun swipeGesture(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
    return gesture(x1, y1, x2, y2, durationMs.coerceIn(20, 10000))
  }
  private fun drawPath(points: List<Pair<Float, Float>>, durationMs: Long): Boolean {
    if (points.size < 2) return false
    val p = Path()
    p.moveTo(clampX(points.first().first), clampY(points.first().second))
    for (i in 1 until points.size) p.lineTo(clampX(points[i].first), clampY(points[i].second))
    val ok = dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, durationMs.coerceIn(30, 15000))).build(), null, null)
    sleep(durationMs.coerceIn(30, 15000) + 20)
    return ok
  }
  private fun multiTouch(x1: Float, y1: Float, x2: Float, y2: Float, x1b: Float, y1b: Float, x2b: Float, y2b: Float, durationMs: Long): Boolean {
    val p1 = Path().apply { moveTo(clampX(x1), clampY(y1)); lineTo(clampX(x2), clampY(y2)) }
    val p2 = Path().apply { moveTo(clampX(x1b), clampY(y1b)); lineTo(clampX(x2b), clampY(y2b)) }
    val s1 = GestureDescription.StrokeDescription(p1, 0, durationMs.coerceIn(30, 10000))
    val s2 = GestureDescription.StrokeDescription(p2, 0, durationMs.coerceIn(30, 10000))
    val ok = dispatchGesture(GestureDescription.Builder().addStroke(s1).addStroke(s2).build(), null, null)
    sleep(durationMs.coerceIn(30, 10000) + 20)
    return ok
  }

  private fun waitText(t: String, timeoutMs: Long): String {
    val q = t.trim()
    if (q.isEmpty()) return "error: text is required"
    val timeout = timeoutMs.coerceIn(500, 15000)
    val end = System.currentTimeMillis() + timeout
    while (System.currentTimeMillis() < end) {
      if (nodeForText(q) != null) return settled("found '$q'")
      sleep(250)
    }
    return "not found: '$q' after ${timeout}ms. Screen now: " + dump(3000)
  }

  private fun tapKey(raw: String): String {
    val k = raw.trim()
    if (k.isBlank()) return "error: key/text is required"
    val key = k.lowercase()
    val candidates = when (key) {
      "space", " " -> listOf("space", "spacebar")
      "enter", "return", "go", "search", "done", "send" -> listOf(k, "enter", "return", "go", "search", "done", "send")
      "backspace", "delete", "del" -> listOf("backspace", "delete", "del")
      else -> listOf(k, key.uppercase())
    }
    for (c in candidates) if (tapTextSmart(c)) return settled("tapped key '$k'")
    // Fallback: find smallest visible clickable node whose text/desc exactly matches key (keyboard keys)
    for (r in allRoots()) {
      val n = find(r) {
        if (!it.isVisibleToUser) return@find false
        val b = bounds(it); if (b.isEmpty || b.width() > sw() * 0.35) return@find false
        val t = ((it.text ?: it.contentDescription)?.toString() ?: "").trim()
        t.equals(k, true) || (k.length == 1 && t.equals(k, true))
      }.minByOrNull { val b = bounds(it); b.width() * b.height() }
      if (n != null && clickNode(n)) return settled("tapped key '$k'")
    }
    return "not found: keyboard key '$k'. Use dump_ui to locate key bounds and tap_xy center, or type text directly into the field."
  }

  private fun scrollNode(forward: Boolean): Boolean {
    val r = root() ?: return false
    val n = find(r) { it.isScrollable && it.isVisibleToUser }.maxByOrNull { val b = bounds(it); b.width() * b.height() } ?: return false
    return n.performAction(if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
  }
  private fun select(n: AccessibilityNodeInfo, s: Int, e: Int) {
    try {
      n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, s)
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, e)
      })
    } catch (_: Exception) {}
  }


  // ---------- camera ----------
  private fun shutter(): String {
    val w = sw(); val h = sh()
    val keys = listOf("shutter", "take photo", "take picture", "take a photo", "capture", "center_button", "photo_button")
    for (r in allRoots()) for (k in keys) {
      for (n in find(r) { it.isVisibleToUser && hay(it).contains(k, true) && bounds(it).centerY() > h * 0.55 })
        if (clickNode(n)) return settled("shutter pressed (matched '$k'). Photo taken")
    }
    // Round/square clickable button near the bottom centre = shutter on almost every camera app.
    for (r in allRoots()) {
      val c = find(r) { n ->
        val b = bounds(n)
        n.isVisibleToUser && n.isClickable && b.width() >= w * 0.12 && b.width() <= w * 0.4 &&
          b.height() >= b.width() * 3 / 4 && b.height() <= b.width() * 4 / 3 &&
          b.centerY() > h * 0.6 && abs(b.centerX() - w / 2) < w * 0.15
      }
      val best = c.maxByOrNull { bounds(it).width() }
      if (best != null && clickNode(best)) return settled("shutter pressed (centre button). Photo taken")
    }
    tapXY(w / 2f, h * 0.87f)
    return settled("shutter button was not labelled, so I tapped the bottom-centre of the screen. Photo should be taken")
  }
  private fun flipCamera(): String {
    for (k in listOf("switch camera", "flip camera", "front camera", "selfie", "switch_camera", "camera_switch", "camera_flip", "rotate camera", "flip"))
      if (tapSmart(k)) return settled("camera switched")
    return "camera switch button not found"
  }

  // ---------- calls (last-resort UI path; Tools.answerCall tries Telecom + notification first) ----------
  private fun answerCallUi(): String {
    for (k in listOf("answer", "accept", "pick up", "receive", "jawab", "उत्तर", "उठाएं", "स्वीकार", "रिसीव")) if (tapSmart(k)) return settled("tapped '$k'")
    gesture(sw() / 2f, sh() * 0.82f, sw() / 2f, sh() * 0.35f, 350)
    return settled("answer button not found; tried the swipe-up answer gesture")
  }
}
