package com.saara.assistant
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Telephony
import android.text.Html
import okhttp3.OkHttpClient
import okhttp3.Dns
import okhttp3.Request
import java.util.concurrent.TimeUnit as JTimeUnit
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException

/** Everything Saara can do on the phone, natively (no Termux needed). */
object Tools {
  fun declarations(): JSONArray = JSONArray("""[{"functionDeclarations":[
{"name":"device_control","description":"Phone controls. action is one of: torch_on, torch_off, volume_up, volume_down, volume_set (level 0-100), open_app (target = app name, e.g. WhatsApp, WhatsApp Business, Instagram, Camera), open_camera, take_photo (opens the camera AND presses the shutter by itself; text = front for a selfie), call (target = contact name or number), answer_call, end_call, reject_call, sms (target + text), read_sms (target optional contact/name/number, limit), read_call_log (target optional, limit), read_contacts (target query optional, limit), wifi_panel, bluetooth_panel. open_app returns the new screen contents. PRE-TASK: before acting, check relevant memory/rules and current device/app context. For direct person actions (call/message/contact lookup), ALWAYS use read_contacts/read_sms/read_call_log or direct device actions rather than relying only on cached memory. Ask once only for destructive/irreversible steps or genuinely unclear targets; clear calls, messages, reads, app opens, taps and typing can proceed.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING"},"target":{"type":"STRING"},"text":{"type":"STRING"},"level":{"type":"NUMBER"},"limit":{"type":"NUMBER"},"confirmed":{"type":"BOOLEAN"}},"required":["action"]}},
{"name":"ui_action","description":"Control screen via accessibility. EVERY op returns new screen. op: dump_ui,dump_small,hit_map,markers_show,markers_hide,list_fields,find_text,dismiss_popup,tap_text,tap_id,tap_xy,tap_key,double_tap,multi_tap,long_press,swipe,drag,fling,draw,gesture_path,pinch,multi_touch,multi_chord,double_tap_drag_zoom,rotate_gesture,touch_down,hold_frame,touch_up,edge_swipe,stylus_gesture,slider_drag,type,clear_text,select_all,copy_text,paste,enter,scroll_down,scroll_up,wait,wait_text,back,home,recents,notifications,quick_settings,screenshot,split_screen,shutter,flip_camera. hit_map returns unified accessibility hit-map (bounds/center/clickable/parentClickable/offscreen/occluded/safeZone). markers_show/hide toggles live numbered overlay markers. dump_ui returns numbered targets (i) with bounds for visual grounding. tap_xy supports count/interval_ms/hold_ms. swipe/drag support x,y,x2,y2,direction,speed(fast/slow),duration_ms. draw/gesture_path takes points [[x,y],...]. pinch/multi_touch supports direction in/out, x,y,gap,duration_ms. tap_text/find_text auto scroll-to-find. dismiss_popup handles common banners. dry_run=true previews action without executing. For keyboard typing prefer focused field; for keys use tap_key or dump_ui+tap_xy. Try alternate UI paths on failure, but if a result says ACTION_BLOCKED or VOICE_FEEDBACK_REQUIRED or retry limit reached, do NOT retry the same action; explain the issue to the user clearly and ask how to proceed. FORM RULES: for 2+ inputs call list_fields, fill one field at a time, verify target, no bulk dump into one field unless allow_bulk=true. If ambiguous, ask user to clarify.","parameters":{"type":"OBJECT","properties":{"op":{"type":"STRING"},"text":{"type":"STRING"},"id":{"type":"STRING"},"key":{"type":"STRING"},"x":{"type":"NUMBER"},"y":{"type":"NUMBER"},"x2":{"type":"NUMBER"},"y2":{"type":"NUMBER"},"direction":{"type":"STRING"},"speed":{"type":"STRING"},"ms":{"type":"NUMBER"},"duration_ms":{"type":"NUMBER"},"hold_ms":{"type":"NUMBER"},"interval_ms":{"type":"NUMBER"},"count":{"type":"NUMBER"},"gap":{"type":"NUMBER"},"timeout":{"type":"NUMBER"},"replace":{"type":"BOOLEAN"},"dry_run":{"type":"BOOLEAN"},"force":{"type":"BOOLEAN"},"limit":{"type":"NUMBER"},"points":{"type":"ARRAY","items":{"type":"ARRAY","items":{"type":"NUMBER"}}},"field_index":{"type":"NUMBER"},"field_id":{"type":"STRING"},"field_label":{"type":"STRING"},"allow_bulk":{"type":"BOOLEAN"},"confirmed":{"type":"BOOLEAN"}},"required":["op"]}},
{"name":"remember","description":"Save a concise user fact for improvement. Store brief, categorized, non-conversational facts; consolidate related details under clear headwords (personal/work/preferences/shop). Prioritize new over stale data and update/remove obsolete facts on correction. Call quietly; do not announce. category = personal | work | preferences | shop | general.","parameters":{"type":"OBJECT","properties":{"fact":{"type":"STRING"},"category":{"type":"STRING"}},"required":["fact"]}},
{"name":"recall","description":"Search everything you have learned about the user (older than the list in your instructions). query = keywords.","parameters":{"type":"OBJECT","properties":{"query":{"type":"STRING"}},"required":["query"]}},
{"name":"remember_task","description":"Save which tool steps worked for a repeated mobile task so future attempts improve. goal = the task, method = concise working steps. Never include contacts, messages, ledger data, URLs, or screen text.","parameters":{"type":"OBJECT","properties":{"goal":{"type":"STRING"},"method":{"type":"STRING"}},"required":["goal","method"]}},
{"name":"recall_task","description":"Recall which tool steps worked or failed for a similar mobile task. Stored locally on this phone.","parameters":{"type":"OBJECT","properties":{"query":{"type":"STRING"}},"required":["query"]}},
{"name":"list_learned_guides","description":"List guides/workflows the user taught Saara (from images, PDFs, files, web/video URLs). query optional to filter.","parameters":{"type":"OBJECT","properties":{"query":{"type":"STRING"}}}},
{"name":"get_learned_guide","description":"Get full details and steps for a learned guide by id or query. Use this before executing a task that matches a taught guide.","parameters":{"type":"OBJECT","properties":{"id":{"type":"NUMBER"},"query":{"type":"STRING"}}}},
{"name":"save_learned_guide","description":"Save a learned guide/workflow locally when the user teaches instructions. steps should be an ordered list separated by newlines or semicolons. source_type: image|pdf|file|url|video_url|manual.","parameters":{"type":"OBJECT","properties":{"title":{"type":"STRING"},"source_type":{"type":"STRING"},"source_uri":{"type":"STRING"},"summary":{"type":"STRING"},"steps":{"type":"STRING"},"extracted_text":{"type":"STRING"}},"required":["title","summary","steps"]}},
{"name":"guide_plan_next","description":"Get the next bounded checkpoint for a learned guide (prevents thinking loops on large guides). Use this to execute one checkpoint at a time. Pass completed_step when a checkpoint is done.","parameters":{"type":"OBJECT","properties":{"id":{"type":"NUMBER"},"query":{"type":"STRING"},"goal":{"type":"STRING"},"completed_step":{"type":"NUMBER"},"reset":{"type":"BOOLEAN"}},"required":[]}},
{"name":"request_screen_share","description":"Ask Android for screen-capture permission and start live screen sharing when a task needs to see the current screen. The user sees a permission prompt and must tap Allow. Sharing requested this way stops automatically when the task ends.","parameters":{"type":"OBJECT","properties":{}}},
{"name":"stop_screen_share","description":"Stop live screen sharing when the task no longer needs to see the screen.","parameters":{"type":"OBJECT","properties":{}}},
{"name":"capture_screen_context","description":"Capture current screen once (with user permission prompt if needed) and return/summarize what is on screen: active app, forms, chats, invoices, errors, and suggested next steps.","parameters":{"type":"OBJECT","properties":{"mode":{"type":"STRING","description":"context|ocr"}}}},
{"name":"screen_ocr_extract","description":"Capture screen and extract structured form/invoice/bill fields as JSON/text. Use before autofill or when user asks to read details from screen.","parameters":{"type":"OBJECT","properties":{}}},
{"name":"scan_screen_codes","description":"One-shot explicit scan of current screen for QR/barcode. NEVER run continuously. Use only when user asks to scan/read QR/barcode on screen. Returns decoded values and type-specific next actions.","parameters":{"type":"OBJECT","properties":{"source":{"type":"STRING","description":"screen (default)"},"mode":{"type":"STRING","description":"one_shot (default)"}}}},
{"name":"camera_vision","description":"Camera Vision actions. action: open (open Camera Vision screen), describe (open Camera Vision and describe), list_faces, delete_face (id or label), remember_face (opens Camera Vision; user must label explicitly), set_appsheet_webhook (url), get_appsheet_webhook, analyze_invoice_prompt, analyze_daybook_prompt. Face enrollment is local and consent-based. Financial/AppSheet writes require confirmation before external submission.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING"},"label":{"type":"STRING"},"id":{"type":"NUMBER"},"url":{"type":"STRING"},"confirmed":{"type":"BOOLEAN"}},"required":["action"]}},
{"name":"shop_record","description":"Shop-owner ledger. kind = purchase (price the user BOUGHT stock at), sale (price SOLD at), cancellation (cancelled / returned order, price = refunded unit price), price (list or MRP price note). item, price per unit, qty, party = supplier or customer name, note.","parameters":{"type":"OBJECT","properties":{"item":{"type":"STRING"},"kind":{"type":"STRING"},"price":{"type":"NUMBER"},"qty":{"type":"NUMBER"},"party":{"type":"STRING"},"note":{"type":"STRING"}},"required":["item","kind","price"]}},
{"name":"shop_report","description":"Read the shop ledger: purchase / sale prices, quantities, cancellations and margin per item. item optional (empty = all items).","parameters":{"type":"OBJECT","properties":{"item":{"type":"STRING"}}}},
{"name":"schedule_task","description":"Schedule a task or reminder for later. text = what to do/say when it fires. Give in_minutes OR at (HH:mm 24h, or yyyy-MM-dd HH:mm). repeat = none | hourly | daily | weekly.","parameters":{"type":"OBJECT","properties":{"text":{"type":"STRING"},"in_minutes":{"type":"NUMBER"},"at":{"type":"STRING"},"repeat":{"type":"STRING"},"confirmed":{"type":"BOOLEAN"}},"required":["text"]}},
{"name":"list_tasks","description":"List scheduled tasks.","parameters":{"type":"OBJECT","properties":{}}},
{"name":"cancel_task","description":"Cancel a scheduled task by id. Cancellation needs confirmation.","parameters":{"type":"OBJECT","properties":{"id":{"type":"NUMBER"},"confirmed":{"type":"BOOLEAN"}},"required":["id"]}},
{"name":"reply_notification","description":"Reply to an incoming notification by key/sender (WhatsApp, WhatsApp Business, Telegram, SMS app notifications, etc.). Use when user asks to reply to a received message/notification. If key is unknown, provide sender/name; tool will target latest matching cached notification. Works via Notification access without opening app.","parameters":{"type":"OBJECT","properties":{"key":{"type":"STRING"},"sender":{"type":"STRING"},"text":{"type":"STRING"},"confirmed":{"type":"BOOLEAN"}},"required":["text"]}},
{"name":"send_direct_message","description":"Send a message directly without opening apps when possible. channel: sms | whatsapp | whatsapp_business | telegram. target=contact name or number. For sms sends via SMS manager. For WhatsApp/Telegram uses latest notification reply action for that sender/chat (no app open) and reports if no replyable notification exists.","parameters":{"type":"OBJECT","properties":{"channel":{"type":"STRING"},"target":{"type":"STRING"},"text":{"type":"STRING"},"confirmed":{"type":"BOOLEAN"}},"required":["channel","target","text"]}},
{"name":"fetch_url","description":"Fetch a public webpage or Google Sheet shared as 'Anyone with the link' and return its readable text.","parameters":{"type":"OBJECT","properties":{"url":{"type":"STRING"}},"required":["url"]}},
{"name":"web_assist","description":"Web research and guided web task execution. action: fetch (url) read page; open/task (url, goal/title, mode=internal|chrome) opens Saara Internal Browser web task (default) for portal/research/multi-step forms; task_status/status returns active web task; pause_task pauses automation but keeps checkpoint; resume_task resumes from next step; take_over/cancel_task hands control to user; save_procedure/list_procedures/search_hint/research/compare as before. Internal browser automation is safe DOM only and fail-closed: on CAPTCHA/login/2FA/OTP/password/UPI/PIN/payment/secure field it pauses for manual control. Never capture/autofill secrets.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING"},"url":{"type":"STRING"},"urls":{"type":"STRING"},"mode":{"type":"STRING"},"title":{"type":"STRING"},"goal":{"type":"STRING"},"steps":{"type":"STRING"},"query":{"type":"STRING"},"q":{"type":"STRING"},"reason":{"type":"STRING"}},"required":["action"]}},
{"name":"web_research","description":"Headless background web research (no foreground browser). Searches web, fetches top sources, extracts clean content, and returns cited summary with title+URL. Read-only. Never fabricates blocked/login/CAPTCHA pages.","parameters":{"type":"OBJECT","properties":{"query":{"type":"STRING"},"maxSources":{"type":"NUMBER"}},"required":["query"]}},
{"name":"fetch_url_content","description":"Headless background URL fetch/extract (no foreground browser). Returns structured title/headings/text/tables/blockedReason. Uses static fetch first; offscreen DOM fallback only for JS-shell pages. Read-only. Never fabricates blocked/login/CAPTCHA pages.","parameters":{"type":"OBJECT","properties":{"url":{"type":"STRING"}},"required":["url"]}},
{"name":"browser_control","description":"Control Saara Internal Browser (default browser). Use for web search/research/forms/data entry/navigation. Actions: open/navigate (url or query), back, forward, reload, scroll (direction=up/down, amount), click_text (text), click_selector (selector), type/fill (selector/label,text) NON-SENSITIVE fields only, press_key (key=Enter/Tab/Backspace/Escape), zoom (in/out/reset), tap_xy (x,y), double_tap (x,y or text), swipe (direction), extract (mode=text/links/forms), get_state/get_result. Never type/capture password/OTP/PIN/UPI/card/CVV; fail closed on sensitive fields.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING"},"url":{"type":"STRING"},"query":{"type":"STRING"},"goal":{"type":"STRING"},"text":{"type":"STRING"},"selector":{"type":"STRING"},"label":{"type":"STRING"},"direction":{"type":"STRING"},"amount":{"type":"NUMBER"},"x":{"type":"NUMBER"},"y":{"type":"NUMBER"},"key":{"type":"STRING"},"mode":{"type":"STRING"}},"required":["action"]}},
{"name":"connector","description":"Universal background connector (no foreground UI). Actions: list, health, execute, config_set, config_get. connector_id: google_sheets (extensible). For execute provide connector_action (read/append/update/health) and params JSON object (spreadsheet_id, range, values/row/csv, confirmed). Writes require confirmed=true for updates/bulk append. Config stored securely; secrets redacted in logs.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING"},"connector_id":{"type":"STRING"},"connector_action":{"type":"STRING"},"params":{"type":"OBJECT"},"config":{"type":"OBJECT"},"confirmed":{"type":"BOOLEAN"}},"required":["action"]}},
{"name":"read_saara_self_state","description":"Read Saara's real app settings/state/capabilities. Use for questions like current settings, status, wake phrases, speaker focus, rules, auto-reply toggles, models, chat/session counts. section optional: all|status|settings|permissions|rules|history|models|capabilities.","parameters":{"type":"OBJECT","properties":{"section":{"type":"STRING"}}}},
{"name":"saara_app_control","description":"Read or control Saara app settings/rules/models/history via voice. Actions: read_settings, read_clipboard, daily_briefing, export_action_audit, save_call_note, skill_store_list, skill_store_add, skill_store_get, skill_store_delete, guidance_hint, device_handoff, queue_set, queue_next, queue_status, queue_clear, task_pause, task_resume, task_checkpoint, task_rollback, export_structured, inspect_table, set_session_timeout, toggle_session_timeout, read_language, set_language, get_companion_mode, set_companion_mode, get_voice_settings, set_mode_voice, list_wake_phrases, add_wake_phrase, remove_wake_phrase, toggle_only_my_voice, toggle_verify_every_input, toggle_bypass_manual_tap, toggle_ignore_media_noise, set_voice_strictness, set_voice_match_threshold, enroll_voice, clear_voice_sample, test_voice_match, toggle_bubble_mic_gate, list_automation_rules, add_automation_rule, edit_automation_rule, delete_automation_rule, toggle_auto_reply_master, toggle_ai_auto_reply, list_reply_rules, add_reply_rule, edit_reply_rule, delete_reply_rule, list_pre_action_rules, add_pre_action_rule, edit_pre_action_rule, delete_pre_action_rule, clear_chat_history, clear_recent_session_state, detect_supported_models, set_model_settings, save_model_settings, clean_duplicates, list_behaviors, start_behavior_recording, stop_behavior_recording, replay_behavior, delete_behavior, get_power_mode, set_power_mode, power_status, acquire_power_lease, release_power_lease. Destructive actions require confirmed=true.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING"},"section":{"type":"STRING"},"value":{"type":"STRING"},"enabled":{"type":"BOOLEAN"},"seconds":{"type":"NUMBER"},"percent":{"type":"NUMBER"},"id":{"type":"NUMBER"},"name":{"type":"STRING"},"text":{"type":"STRING"},"trigger":{"type":"STRING"},"condition":{"type":"STRING"},"ruleAction":{"type":"STRING"},"cooldownMs":{"type":"NUMBER"},"apps":{"type":"STRING"},"senders":{"type":"STRING"},"blockedSenders":{"type":"STRING"},"chatType":{"type":"STRING"},"keywords":{"type":"STRING"},"quietStart":{"type":"STRING"},"quietEnd":{"type":"STRING"},"screenOffOnly":{"type":"BOOLEAN"},"mode":{"type":"STRING"},"instruction":{"type":"STRING"},"replyData":{"type":"STRING"},"vipSenders":{"type":"STRING"},"muteSenders":{"type":"STRING"},"primaryModel":{"type":"STRING"},"fallbackModels":{"type":"STRING"},"autoReplyModel":{"type":"STRING"},"visionModel":{"type":"STRING"},"complexModel":{"type":"STRING"},"autoFallback":{"type":"BOOLEAN"},"smartSelection":{"type":"BOOLEAN"},"retryCount":{"type":"NUMBER"},"retryDelayMs":{"type":"NUMBER"},"capability":{"type":"STRING"},"confirmed":{"type":"BOOLEAN"}},"required":["action"]}}
]}]""")

  fun shopReport(c: Context, item: String): String {
    val (rows, summary) = Db.get(c).shopSummary(item, 10)
    val totalCount = Db.get(c).shopRows(item, 5000).size
    if (rows.isEmpty() && totalCount == 0) return "no ledger entries" + (if (item.isNotBlank()) " for $item" else "")
    val sb = StringBuilder()
    sb.append(summary).append("\n")
    val grouped = rows.groupBy { it.item.lowercase() }
    for ((name, list) in grouped) {
      val p = list.filter { it.kind == "purchase" }; val s = list.filter { it.kind == "sale" }; val x = list.filter { it.kind == "cancellation" }
      val pq = p.sumOf { it.qty }; val sq = s.sumOf { it.qty }
      val avgP = if (pq > 0) p.sumOf { it.price * it.qty } / pq else 0.0
      val avgS = if (sq > 0) s.sumOf { it.price * it.qty } / sq else 0.0
      sb.append("- ").append(name).append(": bought ").append(pq).append(" @avg ").append("%.2f".format(avgP))
        .append("; sold ").append(sq).append(" @avg ").append("%.2f".format(avgS))
        .append("; cancelled ").append(x.sumOf { it.qty })
      if (pq > 0 && sq > 0) sb.append("; margin/unit ").append("%.2f".format(avgS - avgP))
      val pr = list.firstOrNull { it.kind == "price" }; if (pr != null) sb.append("; listed ").append(pr.price)
      sb.append("\n")
    }
    if (totalCount > rows.size) sb.append("- older records: ").append(totalCount - rows.size).append(" summarized (not listed)\n")
    return sb.toString().take(3500)
  }


  /** Fetch public web pages and public Google Sheets without blocking the UI. Call from a worker thread. */
  fun fetchUrlText(rawUrl: String): String {
    val raw = rawUrl.trim()
    if (raw.isBlank()) return "error: URL is empty"
    val parsed = try { Uri.parse(raw) } catch (_: Exception) { return "error: invalid URL" }
    val scheme = parsed.scheme?.lowercase()
    val host = parsed.host?.lowercase()
    if (scheme !in listOf("http", "https") || host.isNullOrBlank()) return "error: only valid http/https links are supported"
    if (host == "localhost" || host.endsWith(".local") || host == "127.0.0.1" || host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("169.254.") || host.matches(Regex("^172\\.(1[6-9]|2[0-9]|3[01])\\..*"))) {
      return "error: local/private network URLs are blocked"
    }
    var target = raw
    val sheet = Regex("/spreadsheets/d/([A-Za-z0-9_-]+)").find(parsed.encodedPath ?: "")
    if (sheet != null && host.contains("google.com")) {
      val fragmentGid = Regex("(?:^|&)gid=([0-9]+)").find(parsed.fragment ?: "")?.groupValues?.get(1)
      val gid = parsed.getQueryParameter("gid") ?: fragmentGid ?: "0"
      target = "https://docs.google.com/spreadsheets/d/${sheet.groupValues[1]}/export?format=csv&gid=${Uri.encode(gid)}"
    }
    val client = OkHttpClient.Builder().followRedirects(true).callTimeout(25, JTimeUnit.SECONDS)
      .dns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
          val addresses: List<InetAddress> = InetAddress.getAllByName(hostname).toList()
          if (addresses.isEmpty() || addresses.any { address ->
              address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
                address.isSiteLocalAddress || address.isMulticastAddress
            }) {
            throw UnknownHostException("private or local network address blocked")
          }
          return addresses
        }
      }).build()
    return try {
      val request = Request.Builder().url(target).header("User-Agent", "SaaraAndroid/2.2.2").get().build()
      client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return "error: server returned HTTP ${response.code}. The page may require sign-in or sharing permission."
        val body = response.body?.string()?.take(2_000_000).orEmpty()
        if (body.isBlank()) return "error: the page returned no readable content"
        if (sheet != null && (body.contains("accounts.google.com", true) || body.contains("Sign in", true) && body.contains("<html", true))) {
          return "error: this Google Sheet is private. Change General access to 'Anyone with the link' or connect Google OAuth."
        }
        val type = response.header("Content-Type", "").orEmpty().lowercase()
        val text = if (type.contains("text/html") || body.contains("<html", true) || body.contains("<!doctype html", true)) {
          val clean = body.replace(Regex("(?is)<(script|style|noscript)[^>]*>.*?</\\1>"), " ")
          Html.fromHtml(clean, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("[\\t ]+"), " ").replace(Regex("\\n{3,}"), "\\n\\n").trim()
        } else body.trim()
        if (text.isBlank()) "error: no readable text was found" else "Fetched from $raw\\n\\n" + text.take(12000)
      }
    } catch (e: Exception) { "error: ${e.message ?: "could not fetch URL"}. Check internet access and whether the page is public." }
  }

  fun off(n: String) = "$n is switched OFF in the Saara app. Ask the user to turn it on in the Features section of the app."
  fun need(n: String) = "Android permission missing: $n. Ask the user to tap the Grant button for it in the Saara app."
  private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

  fun run(c: Context, name: String, a: JSONObject): String {
    val readOnly = setOf("remember", "recall", "remember_task", "recall_task", "shop_report", "list_tasks", "list_learned_guides", "get_learned_guide", "guide_plan_next", "web_research", "fetch_url_content")
    if (TaskControl.isStop(Bus.lastUser) && name !in readOnly && name != "stop_screen_share") {
      TaskControl.clear()
      return "STOPPED: the user interrupted the task. Do not continue. Acknowledge briefly and wait for a new instruction."
    }
    val confirmation = TaskControl.confirmationFor(name, a)
    if (confirmation != null && !TaskControl.isApproved()) return TaskControl.request(confirmation, TaskControl.actionKey(name, a))

    val sensitive = DualBrainCoordinator.isSensitivePaymentAction(name, a, Bus.lastUser)
    val secretEntry = DualBrainCoordinator.isSecretEntryAction(a) || (name == "ui_action" && DualBrainCoordinator.isSensitiveFieldTarget(a))
    if (secretEntry) {
      DualBrainCoordinator.emitCallback("sensitive_blocked", "local", Bus.lastUser, "Blocked secret/credential entry automation ($name).")
      return "ACTION_BLOCKED_SENSITIVE: Saara cannot automate or capture PINs, passwords, OTPs, CVV, or biometric prompts. Please enter it manually; I can continue after you confirm."
    }
    if (name == "ui_action" && sensitive) {
      val screenBlock = try { SaaraAccessibility.instance?.sensitiveScreenBlockReason() } catch (_: Exception) { null }
      if (!screenBlock.isNullOrBlank()) {
        DualBrainCoordinator.emitCallback("sensitive_screen_blocked", "local", Bus.lastUser, screenBlock)
        return "ACTION_BLOCKED_SENSITIVE: $screenBlock Please do it manually; I can continue after you confirm."
      }
    }
    if (sensitive) {
      val optIn = Prefs.on(c, "f_allow_payment_sensitive", Prefs.on(c, "f_sensitive_payment_assist", false))
      if (!optIn) {
        DualBrainCoordinator.emitCallback("sensitive_opt_in_required", "local", Bus.lastUser, "Sensitive/payment assistance is OFF.")
        return "ACTION_BLOCKED_SENSITIVE: Payment/sensitive app assistance is OFF. Enable 'Allow Payment & Sensitive App Assistance' in Settings to continue."
      }
      val confirmOn = Prefs.on(c, "f_confirm_sensitive_actions", true)
      val actionKey = "sensitive:" + TaskControl.actionKey(name, a)
      if (confirmOn && !TaskControl.isApprovedAction(actionKey)) {
        val target = a.optString("target").ifBlank { a.optString("text").ifBlank { a.optString("label").ifBlank { a.optString("field_label") } } }.take(60)
        val amount = Regex("""(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.[0-9]+)?)|\b([0-9][0-9,]*(?:\.[0-9]+)?)\s*(?:rs\.?|inr|rupees|₹)\b""", RegexOption.IGNORE_CASE)
          .find((Bus.lastUser + " " + a.toString()))?.value?.trim().orEmpty()
        val appPkg = try { SaaraAccessibility.instance?.rootInActiveWindow?.packageName?.toString().orEmpty() } catch (_: Exception) { "" }
        val summary = buildString {
          append("Sensitive action needs explicit approval: action=$name")
          if (appPkg.isNotBlank()) append(", app=$appPkg")
          if (target.isNotBlank()) append(", target=$target")
          if (amount.isNotBlank()) append(", amount=$amount")
          append(". Request='${Bus.lastUser.take(100)}'. Reply Approve to continue this action only, or Cancel.")
        }
        DualBrainCoordinator.emitCallback("sensitive_confirm", "local", Bus.lastUser, summary)
        return TaskControl.request(summary, actionKey)
      } else if (!confirmOn) {
        Bus.diag("safety", "Sensitive-action confirmation skipped (setting OFF).")
      }
    }

    try { Db.get(c).recall(Bus.lastUser, 6) } catch (_: Exception) {} // pre-task memory touch/prune
    val goal = Bus.lastUser.take(500)
    if (name !in readOnly) {
      try {
        val confirmOn = Prefs.on(c, "f_confirm_sensitive_actions", true)
        if (DualBrainCoordinator.shouldPeerReview(c, name, a, goal)) {
          val confirmed = a.optBoolean("confirmed", false)
          Bus.diag("DUAL-BRAIN", "peerReview tool=$name confirmed=$confirmed confirmOn=$confirmOn goal=${goal.take(80)}")
          val screen = "" // screen snapshot text not directly available here; reviewer uses goal/args
          val review = DualBrainCoordinator.peerReviewBeforeAction(c, goal, name, a, screen.take(1200))
          if (review.needsUser || !review.approved) {
            val isSensitive = a.optBoolean("sensitive", false) || DualBrainCoordinator.isSensitivePaymentAction(name, a, Bus.lastUser)
            if (!confirmOn || (confirmed && !isSensitive)) {
              Bus.diag("DUAL-BRAIN", "peerReview bypassed: confirmOn=$confirmOn confirmed=$confirmed sensitive=$isSensitive")
            } else {
              DualBrainCoordinator.emitCallback("needs_user_confirmation", review.reviewer.ifBlank { "B" }, goal, review.message)
              return "ACTION_BLOCKED_BY_PEER_REVIEW: ${review.message}. Ask the user clearly and wait for confirmation/correction before retrying."
            }
          }
        }
      } catch (_: Exception) { /* local fallback handled in coordinator */ }
    }
    val started = System.currentTimeMillis()
    val result = try {
      when (name) {
        "device_control" -> { Db.get(c).usage("action", a.optString("action")); if (a.optString("action") == "open_app") Db.get(c).usage("app", a.optString("target")); device(c, a) }
        "ui_action" -> ui(c, a)
        "remember" -> { Db.get(c).factAdd(a.optString("category", "general"), a.optString("fact")); "saved" }
        "recall" -> Db.get(c).recall(a.optString("query")).joinToString("\n") { "- [${it.cat}] ${it.text}" }.ifBlank { "nothing found" }
        "remember_task" -> TaskLearning.remember(c, a.optString("goal"), a.optString("method"))
        "recall_task" -> TaskLearning.recall(c, a.optString("query"))
        "list_learned_guides" -> {
          val q = a.optString("query").trim()
          val list = Db.get(c).guidesFor(q, 20)
          if (list.isEmpty()) "No learned guides found" + if (q.isNotBlank()) " for '$q'" else "."
          else list.joinToString("\n") { g -> "#${g.id} [${g.sourceType}] ${g.title} — ${g.summary.take(120)}" }
        }
        "get_learned_guide" -> {
          val id = a.optLong("id", 0L)
          val q = a.optString("query").trim()
          val g = when {
            id > 0 -> Db.get(c).guideGet(id)
            q.isNotBlank() -> Db.get(c).guidesFor(q, 1).firstOrNull()
            else -> null
          }
          if (g == null) "No matching learned guide found. Use list_learned_guides or provide id/query."
          else buildString {
            append("Guide #").append(g.id).append(" [").append(g.sourceType).append("]\n")
            append("Title: ").append(g.title).append('\n')
            if (g.sourceUri.isNotBlank()) append("Source: ").append(g.sourceUri).append('\n')
            if (g.summary.isNotBlank()) append("Summary: ").append(g.summary).append('\n')
            val steps = Db.get(c).parseGuideSteps(g.stepsJson)
            if (steps.isNotEmpty()) {
              append("Steps:\n")
              steps.forEachIndexed { i, s -> append(i + 1).append(". ").append(s).append('\n') }
            }
            if (g.extractedText.isNotBlank()) append("Extracted details:\n").append(g.extractedText.take(4000)).append('\n')
            append("Execution rule: follow steps in order, verify screen/state before each step, respect confirmations/safety, and report clearly if a step fails.")
          }.take(6000)
        }
        "save_learned_guide" -> {
          val title = a.optString("title").trim().ifBlank { "Learned guide" }
          val sourceType = a.optString("source_type").trim().ifBlank { "manual" }
          val sourceUri = a.optString("source_uri").trim()
          val summary = a.optString("summary").trim()
          val stepsRaw = a.optString("steps").trim()
          val extracted = a.optString("extracted_text").trim()
          val steps = stepsRaw.lines().flatMap { it.split(";") }
            .map { it.trim().removePrefix("-").removePrefix("*").trim().replace(Regex("^\\d+[.)]\\s*"), "") }
            .filter { it.isNotBlank() }
          val id = Db.get(c).guideAdd(title, sourceType, sourceUri, summary, JSONArray(steps).toString(), extracted)
          "Saved learned guide #$id: $title (${steps.size} steps)"
        }
        "guide_plan_next" -> {
          val id = a.optLong("id", 0L)
          val q = a.optString("query").trim()
          val goal = a.optString("goal").ifBlank { Bus.lastUser }
          val completed = if (a.has("completed_step")) a.optInt("completed_step", -1) else null
          val reset = a.optBoolean("reset", false)
          val g = when {
            id > 0 -> Db.get(c).guideGet(id)
            q.isNotBlank() -> Db.get(c).guidesFor(q, 1).firstOrNull()
            else -> Db.get(c).guidesFor(goal, 1).firstOrNull()
          } ?: return "No matching learned guide found. Use list_learned_guides first."
          if (reset) DualBrainCoordinator.resetGuideProgress(g.id)
          DualBrainCoordinator.planGuideNext(c, g, goal, completed)
        }
        "request_screen_share" -> when {
          !Prefs.on(c, "f_share", true) -> off("Camera & screen sharing")
          !Bus.running -> "Saara is not started. Ask the user to tap Start, then try again."
          Bus.screenOn -> "screen sharing is already on"
          !canLaunch(c) -> LAUNCH_HINT
          else -> {
            Bus.add("system", "Screen sharing is needed for this task. Opening the Android permission prompt…", true)
            launch(c, Intent(c, ScreenAskActivity::class.java).putExtra("auto", true))
            "screen sharing prompt opened; ask the user to tap Allow"
          }
        }
        "stop_screen_share" -> {
          if (Bus.screenOn) c.startService(Intent(c, VoiceService::class.java).setAction("SCREEN_STOP"))
          "screen sharing stopped"
        }
        "capture_screen_context" -> {
          if (!Prefs.on(c, "f_share", true)) off("Camera & screen sharing")
          else if (!Bus.running) "Saara is not started. Ask the user to tap Start, then try again."
          else if (!canLaunch(c)) LAUNCH_HINT
          else {
            val mode = a.optString("mode", "context").ifBlank { "context" }
            launch(c, Intent(c, ScreenAskActivity::class.java).putExtra("mode", if (mode == "ocr") "ocr" else "capture"))
            "screen capture prompt opened; after Allow Saara will analyze the screen"
          }
        }
        "screen_ocr_extract" -> {
          if (!Prefs.on(c, "f_share", true)) off("Camera & screen sharing")
          else if (!Bus.running) "Saara is not started. Ask the user to tap Start, then try again."
          else if (!canLaunch(c)) LAUNCH_HINT
          else { launch(c, Intent(c, ScreenAskActivity::class.java).putExtra("mode", "ocr")); "screen OCR prompt opened; after Allow Saara will extract structured fields" }
        }
        "scan_screen_codes" -> {
          val mode = a.optString("mode", "one_shot").ifBlank { "one_shot" }
          val vs = VoiceService.instance
          val code = vs?.cachedScreenPermCode() ?: 0
          val data = vs?.cachedScreenPermData()
          when {
            !Prefs.on(c, "f_screen_code_scan", true) -> off("Screen QR/Barcode scan")
            !Prefs.on(c, "f_share", true) -> off("Camera & screen sharing")
            !Bus.running -> "Saara is not started. Ask the user to tap Start, then try again."
            code == 0 || data == null -> "Screen QR/barcode scan unavailable: screen sharing/capture permission not active. Ask user to allow screen sharing once (Share screen), then run scan again. No background scanning started."
            else -> {
              val sec = try { SaaraAccessibility.instance?.sensitiveScreenBlockReason() } catch (_: Exception) { null }
              val decision = ScreenAccessRouter.decideForRead(
                explicitVisual = true, ocrOrQr = true,
                tier1HasContent = false, tier1Actionable = false,
                mediaprojectionActive = Bus.screenOn,
                mediaprojectionPermAvailable = (code != 0 && data != null),
                sensitiveBlocked = sec != null,
                userDeniedRecently = false
              )
              ScreenAccessRouter.logDecision(c, "scan_screen_codes", decision)
              if (!decision.canProceed) {
                decision.handoffMessage ?: "Screen scan blocked: ${sec ?: decision.reason}"
              } else {
                // Tier 2 on-demand: if screen share is already active, use its latest frame to avoid creating/stopping
                // a second MediaProjection (which can drop WhatsApp/active share session).
                val bytes = if (Bus.screenOn) {
                  try { VoiceService.instance?.latestScreenFrame() } catch (_: Exception) { null }
                } else {
                  try {
                    try { VoiceService.instance?.beginOneShotScreenCapture() } catch (_: Exception) {}
                    ScreenCapture.captureOnce(c, code, data)
                  } catch (_: Exception) { null } finally {
                    try { VoiceService.instance?.endOneShotScreenCapture() } catch (_: Exception) {}
                    ScreenAccessRouter.logDecision(c, "scan_screen_codes", decision, releaseReason = "task_completed")
                  }
                }
                if (bytes == null || bytes.isEmpty()) {
                  if (Bus.screenOn) "Screen scan unavailable: screen share is active but no frame is ready yet. Wait 1-2 seconds and ask to scan again. Active screen share was not stopped."
                  else "Screen scan failed: could not capture current screen (may be FLAG_SECURE/protected or capture unavailable). No retry loop started."
                } else {
                  val bmp = try { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) } catch (_: Exception) { null }
                  if (bmp == null) "Screen scan failed: captured frame could not be decoded."
                  else {
                    val results = try { ScreenCodeScanner.scanBitmap(bmp, mode) } finally { try { bmp.recycle() } catch (_: Exception) {} }
                    if (results.isEmpty()) "No QR/barcode found on current screen (one-shot scan completed)."
                    else {
                      val sb = StringBuilder()
                      sb.append("QR/Barcode scan (one-shot): ").append(results.size).append(" result(s)\n")
                      results.forEachIndexed { i, r ->
                        sb.append(i + 1).append(") [").append(r.format).append("/").append(r.payloadKind).append("] ").append(r.rawValue.take(500)).append('\n')
                        when (r.payloadKind) {
                          "UPI_PAYMENT" -> {
                            val uri = r.rawValue.trim()
                            val payee = Regex("""(?:^|[?&])pn=([^&]+)""").find(uri)?.groupValues?.getOrNull(1)?.let { android.net.Uri.decode(it) } ?: "(unknown)"
                            val amt = Regex("""(?:^|[?&])am=([^&]+)""").find(uri)?.groupValues?.getOrNull(1)?.let { android.net.Uri.decode(it) } ?: "(not specified)"
                            sb.append("   ACTION (confirmation required, no auto-launch): Payee=").append(payee).append(" Amount=").append(amt)
                              .append(" | Options: [Open UPI App] [Copy] [Cancel]. Payment/sensitive gate applies (default OFF) and per-action approval required.\n")
                            Bus.add("system", "QR Payment detected (confirmation required). Payee: $payee, Amount: $amt. No app opened automatically. Reply 'Open UPI app for scanned QR' to proceed with explicit confirmation, or 'Copy scanned QR'.", true)
                          }
                          "URL" -> {
                            sb.append("   ACTION: [Open in Browser] [Copy Link] [Dismiss]. URL=").append(r.rawValue.take(300)).append('\n')
                            Bus.add("system", "QR URL detected: ${r.rawValue.take(300)}\nActions: Open in Browser / Copy Link / Dismiss (no auto-open).", true)
                          }
                          "CONTACT", "WIFI", "STRUCTURED", "APP_DEEPLINK" -> {
                            sb.append("   ACTION: type-specific prompt available. [Open/Use with confirmation] [Copy] [Dismiss].\n")
                            Bus.add("system", "QR/Barcode (${r.payloadKind}) detected: ${r.rawValue.take(300)}\nActions: Copy / Open (with confirmation) / Dismiss.", true)
                          }
                          else -> { sb.append("   ACTION: extracted text only. [Copy]\n") }
                        }
                      }
                      sb.append("Note: one-shot scan only; no background scanning.")
                      sb.toString().trim()
                    }
                  }
                }
              }
            }
          }
        }
        "shop_record" -> {
          val kind = a.optString("kind").lowercase().let { k -> when { k.startsWith("pur") || k.startsWith("buy") || k.startsWith("bought") -> "purchase"; k.startsWith("sal") || k.startsWith("sell") || k.startsWith("sold") -> "sale"; k.startsWith("can") || k.startsWith("ret") || k.startsWith("ref") -> "cancellation"; else -> "price" } }
          Db.get(c).shopAdd(a.optString("item"), kind, a.optDouble("price", 0.0), a.optDouble("qty", 1.0), a.optString("party"), a.optString("note"))
          Db.get(c).usage("action", "shop_$kind")
          "recorded $kind: ${a.optString("item")} @ ${a.optDouble("price", 0.0)} x ${a.optDouble("qty", 1.0)}"
        }
        "shop_report" -> shopReport(c, a.optString("item"))
        "schedule_task" -> Scheduler.add(c, a.optString("text"), a.optDouble("in_minutes", 0.0), a.optString("at"), a.optString("repeat"))
        "list_tasks" -> Scheduler.list(c)
        "cancel_task" -> { Scheduler.cancel(c, a.optLong("id")); "cancelled" }
        "reply_notification" -> if (!Prefs.on(c, "f_notif", false)) off("Notification auto-reply") else SaaraNotifications.reply(a.optString("key"), a.optString("sender"), a.optString("text").trim().ifBlank { return "error: reply text is empty" })
        "send_direct_message" -> sendDirect(c, a)
        "fetch_url" -> fetchUrlText(a.optString("url"))
        "skill_registry" -> {
          when (a.optString("action").trim().lowercase(Locale.ROOT)) {
            "install_repo", "add_repo", "install" -> SkillRegistry.installRepo(c, a.optString("repo_url").ifBlank { a.optString("url") })
            "list_repos" -> SkillRegistry.listRepos(c).let { if (it.isEmpty()) "No skill repos installed." else it.joinToString("\n") }
            "list_skills", "list" -> {
              val q = a.optString("query")
              val items = SkillRegistry.listSkills(c, q)
              if (items.isEmpty()) "No skills found" + if (q.isNotBlank()) " for '$q'." else "."
              else items.joinToString("\n") { s -> "- ${s.id} | ${s.name} | ${s.repo} | ${s.kind} | ${s.summary}" }
            }
            "remove_repo", "remove" -> SkillRegistry.removeRepo(c, a.optString("repo_url").ifBlank { a.optString("url").ifBlank { a.optString("id") } })
            "hydrate_skill", "hydrate", "get" -> {
              val id = a.optString("id").trim()
              val q = a.optString("query").trim()
              val meta = SkillRegistry.listSkills(c, q).firstOrNull { id.isBlank() || it.id == id } ?: SkillRegistry.listSkills(c, q).firstOrNull()
              if (meta == null) "No matching skill found. Use skill_registry action=list_skills."
              else {
                val body = SkillRegistry.hydrate(c, meta) ?: "Could not hydrate skill (network/size limit)."
                "SKILL ${meta.name} (${meta.repo})\n$body"
              }
            }
            else -> "error: unknown skill_registry action '${a.optString("action")}'"
          }
        }
        "web_assist" -> webAssist(c, a)
        "web_research" -> {
          val q = a.optString("query").ifBlank { a.optString("q").ifBlank { a.optString("text") } }
          if (q.isBlank()) "error: query required"
          else HeadlessResearcher.webResearch(c, q, a.optInt("maxSources", a.optInt("max_sources", 5))).toString()
        }
        "fetch_url_content" -> {
          val url = a.optString("url").ifBlank { a.optString("text") }
          if (url.isBlank()) "error: url required"
          else {
            val r = HeadlessResearcher.fetchUrlContent(url, c, allowDomFallback = true)
            val o = r.toJson()
            if (r.blockedReason.isNotBlank()) o.put("ok", false).put("error", r.blockedReason).put("message", "Blocked/unreadable page. Do not fabricate. You may offer to open in Internal Browser.") else o.put("ok", true)
            o.toString()
          }
        }
        "browser_control" -> browserControl(c, a)
        "connector" -> connectorTool(c, a)
        "open_url" -> webAssist(c, JSONObject().put("action","open").put("url", a.optString("url").ifBlank { a.optString("text") }).put("goal", a.optString("goal", a.optString("title",""))).put("mode", a.optString("mode","webview")))
        "web_search" -> webAssist(c, JSONObject().put("action","open").put("url", "https://www.google.com/search?q=${Uri.encode(a.optString("query").ifBlank { a.optString("q").ifBlank { a.optString("text") } })}").put("goal", "Search web: ${a.optString("query").ifBlank { a.optString("q").ifBlank { a.optString("text") } }}"))
        "read_saara_self_state" -> SaaraSelfState.snapshot(c, a.optString("section", "all"))
        "camera_vision" -> cameraVision(c, a)
        "saara_app_control" -> saaraAppControl(c, a)
        else -> "unknown tool"
      }
    } catch (e: Exception) { "error: ${e.message}" }
    var ok = !result.startsWith("error") && !result.startsWith("unknown") && !result.startsWith("timeout") && !result.contains("permission missing", true)
    var finalResult = result

    // Mandatory post-action verification/repair loop (bounded)
    if (name !in readOnly) {
      try {
        Bus.diag("DUAL-BRAIN", "verifyAndRepair tool=$name ok=$ok goal=${goal.take(80)}")
        val vr = DualBrainCoordinator.verifyAndRepair(c, goal, name, a, result, ok, maxRounds = 2)
        finalResult = vr.finalResult
        ok = vr.ok
        if (vr.needsUser) {
          DualBrainCoordinator.emitCallback("needs_user_confirmation", vr.reviewer, goal, vr.message)
        }
      } catch (_: Exception) {
        // Deterministic local fallback already inside coordinator; keep original result.
      }
    }

    if (name !in readOnly && Prefs.on(c, "learn_tasks", true)) {
      try { TaskLearning.note(c, Bus.lastUser, name, a, finalResult) } catch (_: Exception) {}
    }
    if (!ok && name !in readOnly) {
      val low = finalResult.lowercase()
      if (low.contains("voice_feedback_required") || low.contains("action_blocked") || low.contains("not found") || low.contains("failed") || low.contains("error") || low.contains("verify")) {
        try { DualBrainCoordinator.emitCallback("tool_failure", ModelRouter.lastBrainUsed(c), Bus.lastUser, "$name failed: ${finalResult.take(180)}") } catch (_: Exception) {}
      }
    }
    if (Prefs.on(c, "f_post_verify", true) && name in setOf("ui_action","device_control","send_direct_message","reply_notification","request_screen_share","stop_screen_share")) {
      try { PostTaskVerifier.verify(c, Bus.lastUser, name, a.toString(), finalResult, ok) } catch (_: Exception) {}
    }
    try { auditAction(c, name, a, finalResult, ok) } catch (_: Exception) {}
    return finalResult
  }

  private fun redactAudit(s: String): String {
    var out = s
    out = out.replace(Regex("""(?i)(api[_-]?key|token|password|pin|otp|cvv|secret)\s*[:=]\s*[^\s,;]+"""), "\$1=[REDACTED]")
    out = out.replace(Regex("""\b\d{4,8}\b"""), "[REDACTED_NUM]")
    return out
  }

  private fun auditAction(c: Context, name: String, a: JSONObject, result: String, ok: Boolean) {
    val skip = setOf("remember", "recall", "read_saara_self_state")
    if (name in skip) return
    val ts = System.currentTimeMillis()
    val args = redactAudit(a.toString()).take(500)
    val res = redactAudit(result).take(500)
    val line = JSONObject().put("ts", ts).put("ok", ok).put("tool", name).put("args", args).put("result", res).toString()
    val p = Prefs.plain(c)
    val key = "action_audit_v1"
    val arr = try { org.json.JSONArray(p.getString(key, "[]")) } catch (_: Exception) { org.json.JSONArray() }
    arr.put(line)
    val outArr = org.json.JSONArray()
    val start = (arr.length() - 120).coerceAtLeast(0)
    for (i in start until arr.length()) outArr.put(arr.opt(i))
    p.edit().putString(key, outArr.toString()).apply()
    try { Db.get(c).usage("audit", name) } catch (_: Exception) {}
  }

  fun exportAuditPublic(c: Context, limit: Int = 80): String = exportAudit(c, limit)

  private fun exportAudit(c: Context, limit: Int = 80): String {
    val p = Prefs.plain(c)
    val arr = try { org.json.JSONArray(p.getString("action_audit_v1", "[]")) } catch (_: Exception) { org.json.JSONArray() }
    if (arr.length() == 0) return "No action audit entries yet."
    val sb = StringBuilder("Saara Action Audit (redacted)\n")
    val start = (arr.length() - limit.coerceIn(1, 120)).coerceAtLeast(0)
    for (i in start until arr.length()) {
      val raw = arr.optString(i)
      val o = try { JSONObject(raw) } catch (_: Exception) { null }
      if (o == null) { sb.append("- ").append(raw.take(200)).append('\n'); continue }
      val ts = java.text.SimpleDateFormat("dd MMM HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(o.optLong("ts")))
      sb.append("- [").append(ts).append("] ").append(if (o.optBoolean("ok")) "OK" else "FAIL")
        .append(" ").append(o.optString("tool"))
        .append(" | args=").append(o.optString("args").take(160))
        .append(" | result=").append(o.optString("result").take(180)).append('\n')
    }
    return sb.toString().take(8000)
  }

  /** Tool output that may be returned to Gemini. Sensitive local DB contents are limited/redacted. */
  fun modelResult(name: String, result: String): String {
    if (name in setOf("recall", "recall_task")) {
      return redact(result).take(2500).ifBlank { "nothing found" }
    }
    if (name in setOf("shop_report", "shop_record", "list_tasks", "fetch_url")) {
      return "Completed on this phone. Private local contents were kept on the device."
    }
    if (name == "read_saara_self_state") return result.take(7000)
    if (name == "saara_app_control") return result.take(3500)
    if (name in setOf("device_control", "reply_notification", "send_direct_message")) return result.take(6000)
    // User explicitly asked for on-device reads/actions (contacts/messages/call log/notifications).
    // Keep output bounded but do not replace with a generic privacy placeholder.
    return redact(result).take(6000)
  }

  private fun redact(s: String): String = s
    .replace(Regex("\\b[+0-9][0-9 ()-]{7,}\\b"), "[number]")
    .replace(Regex("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", RegexOption.IGNORE_CASE), "[email]")

  private fun launch(c: Context, i: Intent) {
    val ctx: Context = SaaraAccessibility.instance ?: c
    ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  }
  private fun canLaunch(c: Context) = SaaraAccessibility.instance != null || Settings.canDrawOverlays(c)
  private val LAUNCH_HINT = "Android blocks opening apps from the background. Ask the user to enable Floating bubble (Display over other apps) or Screen automation in the Saara app."

  /** The screen after an action, so the model can continue the task itself. */
  private fun screen(c: Context, waitMs: Long = 1000): String {
    val inst = SaaraAccessibility.instance ?: return ""
    if (!Prefs.on(c, "f_ui")) return ""
    Thread.sleep(waitMs)
    return " Screen now: " + inst.handle(JSONObject().put("op", "dump_small"))
  }

  @Suppress("DEPRECATION")
  private fun smsMgr(c: Context): SmsManager =
    if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java) else SmsManager.getDefault()

  private data class ContactCandidate(val name: String, val number: String, val score: Int, val exact: Boolean)

  private fun normContactName(s: String): String {
    var t = s.lowercase(Locale.ROOT).trim()
    t = t.replace(Regex("[^a-z0-9\\s]"), " ")
    t = t.replace(Regex("\\b(mr|mrs|ms|dr|sir|md|mohd|mohammad|muhammad)\\b"), " ")
    t = t.replace(Regex("\\s+"), " ").trim()
    return t
  }
  private fun phoneticKey(s: String): String {
    var t = normContactName(s).replace(" ", "")
    if (t.isEmpty()) return t
    val reps = listOf(
      "ph" to "f", "sh" to "s", "ch" to "c", "kh" to "k", "gh" to "g", "th" to "t",
      "ee" to "i", "oo" to "u", "ou" to "u", "ow" to "o", "aa" to "a",
      "v" to "w", "z" to "j", "y" to "i"
    )
    for ((a,b) in reps) t = t.replace(a,b)
    t = t.replace(Regex("[aeiouh]+"), "")
    t = t.replace(Regex("(.)\\1+"), "$1")
    return t
  }
  private fun levenshtein(a: String, b: String): Int {
    if (a == b) return 0; if (a.isEmpty()) return b.length; if (b.isEmpty()) return a.length
    val dp = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
      var prev = dp[0]; dp[0] = i
      for (j in 1..b.length) {
        val tmp = dp[j]
        val cost = if (a[i - 1] == b[j - 1]) 0 else 1
        dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
        prev = tmp
      }
    }
    return dp[b.length]
  }
  private fun contactScore(query: String, name: String): Int {
    val qn = normContactName(query); val nn = normContactName(name)
    if (qn.isBlank() || nn.isBlank()) return 0
    if (qn == nn) return 1000
    if (nn == qn.replace(" ", "")) return 980
    if (nn.startsWith(qn) || qn.startsWith(nn)) return 900
    if (nn.contains(qn) || qn.contains(nn)) return 850
    val qp = phoneticKey(query); val np = phoneticKey(name)
    if (qp.isNotBlank() && qp == np) return 820
    val dist = levenshtein(qn, nn)
    val maxLen = maxOf(qn.length, nn.length).coerceAtLeast(1)
    val sim = 1.0 - (dist.toDouble() / maxLen.toDouble())
    val phoneticBonus = if (qp.isNotBlank() && np.isNotBlank() && (np.contains(qp) || qp.contains(np) || levenshtein(qp, np) <= 1)) 80 else 0
    return (sim * 700).toInt() + phoneticBonus
  }

  private fun resolveContact(c: Context, target: String): ContactCandidate? {
    if (Regex("^[+0-9 ()-]{5,}$").matches(target)) return ContactCandidate(target, target.replace(" ", ""), 1000, true)
    if (!has(c, Manifest.permission.READ_CONTACTS)) return null
    val ph = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
    val all = ArrayList<Pair<String,String>>()
    c.contentResolver.query(ph, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { cur ->
      while (cur.moveToNext()) {
        val name = cur.getString(0).orEmpty(); val num = cur.getString(1).orEmpty()
        if (name.isNotBlank() || num.isNotBlank()) all.add(name to num)
      }
    }
    if (all.isEmpty()) return null
    val scored = all.map { (name, num) ->
      val qNorm = normContactName(target); val nNorm = normContactName(name)
      val exact = qNorm.isNotBlank() && qNorm == nNorm
      ContactCandidate(name, num, contactScore(target, name), exact)
    }.sortedByDescending { it.score }
    return scored.firstOrNull()
  }

  private fun number(c: Context, target: String): String? = resolveContact(c, target)?.takeIf { it.exact || it.score >= 850 }?.number

  private fun fmtTs(ms: Long): String = if (ms <= 0L) "unknown time" else SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(ms))

  private fun readContacts(c: Context, q: String, limit: Int): String {
    if (!has(c, Manifest.permission.READ_CONTACTS)) return need("Contacts")
    val l = limit.coerceIn(1, 50)
    val out = ArrayList<String>()
    val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
    val proj = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
    val sel = if (q.isBlank()) null else "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?"
    val args = if (q.isBlank()) null else arrayOf("%$q%", "%$q%")
    try {
      c.contentResolver.query(uri, proj, sel, args, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC LIMIT $l")?.use { cur ->
        while (cur.moveToNext()) { val name = cur.getString(0).orEmpty(); val num = cur.getString(1).orEmpty(); if (name.isNotBlank() || num.isNotBlank()) out.add("${name.ifBlank { "Unknown" }}: $num") }
      }
    } catch (_: Exception) {
      c.contentResolver.query(uri, proj, sel, args, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")?.use { cur ->
        var n = 0
        while (cur.moveToNext() && n < l) { val name = cur.getString(0).orEmpty(); val num = cur.getString(1).orEmpty(); if (name.isNotBlank() || num.isNotBlank()) { out.add("${name.ifBlank { "Unknown" }}: $num"); n++ } }
      }
    }
    if (out.isEmpty() && q.isNotBlank()) {
      val fuzzy = ArrayList<ContactCandidate>()
      c.contentResolver.query(uri, proj, null, null, null)?.use { cur ->
        while (cur.moveToNext()) {
          val name = cur.getString(0).orEmpty(); val num = cur.getString(1).orEmpty()
          val s = contactScore(q, name)
          if (s >= 650) fuzzy.add(ContactCandidate(name, num, s, s >= 1000))
        }
      }
      val best = fuzzy.sortedByDescending { it.score }.take(5)
      if (best.isNotEmpty()) return "No exact contacts found for '$q'. Closest matches:\n" + best.joinToString("\n") { "${it.name}: ${it.number} (score ${it.score})" } + "\nAsk user to confirm which one."
    }
    return if (out.isEmpty()) "No contacts found" + if (q.isNotBlank()) " for '$q'" else "" else out.joinToString("\n")
  }

  private fun readCallLog(c: Context, target: String, limit: Int): String {
    if (!has(c, Manifest.permission.READ_CALL_LOG)) return need("Call log")
    val l = limit.coerceIn(1, 30)
    val uri = CallLog.Calls.CONTENT_URI
    val proj = arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION)
    val sel = if (target.isBlank()) null else "${CallLog.Calls.CACHED_NAME} LIKE ? OR ${CallLog.Calls.NUMBER} LIKE ?"
    val args = if (target.isBlank()) null else arrayOf("%$target%", "%$target%")
    val out = ArrayList<String>()
    try {
      c.contentResolver.query(uri, proj, sel, args, CallLog.Calls.DATE + " DESC LIMIT $l")?.use { cur ->
        while (cur.moveToNext()) {
          val name = cur.getString(0).orEmpty(); val num = cur.getString(1).orEmpty()
          val type = when (cur.getInt(2)) { CallLog.Calls.INCOMING_TYPE -> "incoming"; CallLog.Calls.OUTGOING_TYPE -> "outgoing"; CallLog.Calls.MISSED_TYPE -> "missed"; CallLog.Calls.REJECTED_TYPE -> "rejected"; else -> "call" }
          val who = if (name.isNotBlank()) "$name ($num)" else num.ifBlank { "unknown" }
          out.add("$type · $who · ${fmtTs(cur.getLong(3))} · ${cur.getLong(4)}s")
        }
      }
    } catch (_: Exception) {
      try {
        val q = android.os.Bundle().apply { putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, null); putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, sel); putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args); putStringArray(android.content.ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(CallLog.Calls.DATE)); putInt(android.content.ContentResolver.QUERY_ARG_SORT_DIRECTION, android.content.ContentResolver.QUERY_SORT_DIRECTION_DESCENDING); putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, l) }
        c.contentResolver.query(uri, proj, q, null)?.use { cur ->
          while (cur.moveToNext()) {
            val name = cur.getString(0).orEmpty(); val num = cur.getString(1).orEmpty()
            val type = when (cur.getInt(2)) { CallLog.Calls.INCOMING_TYPE -> "incoming"; CallLog.Calls.OUTGOING_TYPE -> "outgoing"; CallLog.Calls.MISSED_TYPE -> "missed"; CallLog.Calls.REJECTED_TYPE -> "rejected"; else -> "call" }
            val who = if (name.isNotBlank()) "$name ($num)" else num.ifBlank { "unknown" }
            out.add("$type · $who · ${fmtTs(cur.getLong(3))} · ${cur.getLong(4)}s")
          }
        }
      } catch (_: Exception) {
        c.contentResolver.query(uri, proj, sel, args, CallLog.Calls.DATE + " DESC")?.use { cur ->
          var n = 0
          while (cur.moveToNext() && n < l) {
            val name = cur.getString(0).orEmpty(); val num = cur.getString(1).orEmpty()
            val type = when (cur.getInt(2)) { CallLog.Calls.INCOMING_TYPE -> "incoming"; CallLog.Calls.OUTGOING_TYPE -> "outgoing"; CallLog.Calls.MISSED_TYPE -> "missed"; CallLog.Calls.REJECTED_TYPE -> "rejected"; else -> "call" }
            val who = if (name.isNotBlank()) "$name ($num)" else num.ifBlank { "unknown" }
            out.add("$type · $who · ${fmtTs(cur.getLong(3))} · ${cur.getLong(4)}s"); n++
          }
        }
      }
    }
    return if (out.isEmpty()) "No call log entries found" + if (target.isNotBlank()) " for '$target'" else "" else out.joinToString("\n")
  }

  private fun readSms(c: Context, target: String, limit: Int): String {
    if (!has(c, Manifest.permission.READ_SMS)) return need("SMS read")
    val l = limit.coerceIn(1, 30)
    val uri = Telephony.Sms.CONTENT_URI
    val proj = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE)
    val sel = if (target.isBlank()) null else "${Telephony.Sms.ADDRESS} LIKE ? OR ${Telephony.Sms.BODY} LIKE ?"
    val args = if (target.isBlank()) null else arrayOf("%$target%", "%$target%")
    val out = ArrayList<String>()
    try {
      c.contentResolver.query(uri, proj, sel, args, Telephony.Sms.DATE + " DESC LIMIT $l")?.use { cur ->
        while (cur.moveToNext()) {
          val addr = cur.getString(0).orEmpty(); val body = cur.getString(1).orEmpty().replace("\n", " ").take(180)
          val type = when (cur.getInt(3)) { Telephony.Sms.MESSAGE_TYPE_INBOX -> "in"; Telephony.Sms.MESSAGE_TYPE_SENT -> "out"; else -> "sms" }
          out.add("$type · ${addr.ifBlank { "unknown" }} · ${fmtTs(cur.getLong(2))} · $body")
        }
      }
    } catch (_: Exception) {
      c.contentResolver.query(uri, proj, sel, args, Telephony.Sms.DATE + " DESC")?.use { cur ->
        var n = 0
        while (cur.moveToNext() && n < l) {
          val addr = cur.getString(0).orEmpty(); val body = cur.getString(1).orEmpty().replace("\n", " ").take(180)
          val type = when (cur.getInt(3)) { Telephony.Sms.MESSAGE_TYPE_INBOX -> "in"; Telephony.Sms.MESSAGE_TYPE_SENT -> "out"; else -> "sms" }
          out.add("$type · ${addr.ifBlank { "unknown" }} · ${fmtTs(cur.getLong(2))} · $body"); n++
        }
      }
    }
    return if (out.isEmpty()) "No SMS messages found" + if (target.isNotBlank()) " for '$target'" else "" else out.joinToString("\n")
  }


  private fun reqConfirm(action: String, detail: String): String =
    "CONFIRMATION REQUIRED: $detail has NOT been done. Ask the user to confirm clearly. After confirmation, retry saara_app_control with action='$action' and confirmed=true."

  private fun syncSettingsUi() {
    try { Bus.ping() } catch (_: Exception) {}
  }

  private fun dailyBriefing(c: Context): String {
    val db = Db.get(c)
    val now = System.currentTimeMillis()
    val sb = StringBuilder()
    sb.append("Daily briefing (${java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", java.util.Locale.getDefault()).format(java.util.Date(now))})\n")
    try {
      val run = TaskRunStore.get(c)
      if (run.goal.isNotBlank() && run.status !in setOf("done","stopped","idle")) {
        sb.append("- Pending task: ${run.goal.take(120)}")
        if (run.step > 0) sb.append(" (step ${run.step})")
        if (run.blocker.isNotBlank()) sb.append(" | blocker: ${run.blocker.take(80)}")
        sb.append('\n')
      }
    } catch (_: Exception) {}
    try {
      val st = db.sessionState()
      if (st.activeGoal.isNotBlank() || st.pending.isNotBlank()) {
        sb.append("- Last session: ${st.activeGoal.ifBlank { st.pending }.take(120)}")
        if (st.lastError.isNotBlank()) sb.append(" | issue: ${st.lastError.take(80)}")
        sb.append('\n')
      }
    } catch (_: Exception) {}
    try {
      val tasks = db.tasks().take(8)
      if (tasks.isNotEmpty()) {
        sb.append("- Saved tasks/reminders:\n")
        tasks.forEach { t ->
          val due = if (t.whenMs > 0) java.text.SimpleDateFormat("dd MMM hh:mm a", java.util.Locale.getDefault()).format(java.util.Date(t.whenMs)) else "no time"
          sb.append("  • ${t.text.take(100)} (due $due)\n")
        }
      }
    } catch (_: Exception) {}
    try {
      val recent = db.chatRecent(6)
      if (recent.isNotEmpty()) {
        sb.append("- Recent chat context:\n")
        recent.forEach { m -> sb.append("  • ${m.role}: ${m.text.take(90)}\n") }
      }
    } catch (_: Exception) {}
    if (sb.lines().size <= 2) sb.append("- No pending items found. Ask me to check messages/calls/calendar with permissions enabled.\n")
    sb.append("Action suggestions: resume pending task, reply to important messages, or set a reminder.")
    return sb.toString().take(3500)
  }

  private fun connectorTool(c: Context, a: JSONObject): String {
    val action = a.optString("action").trim().lowercase(Locale.ROOT)
    return when (action) {
      "list" -> ConnectorRegistry.listStatus(c).toString()
      "health", "status" -> {
        val id = a.optString("connector_id").ifBlank { a.optString("id") }
        val conn = ConnectorRegistry.get(id) ?: return "error: connector_id required"
        val r = conn.healthCheck(c)
        (if (r.ok) "ok: " else "error: ") + r.message
      }
      "config_get", "get_config" -> {
        val id = a.optString("connector_id").ifBlank { a.optString("id") }
        if (id.equals("google_sheets", true) || id == "gsheets") {
          val p = Prefs.plain(c); val s = Prefs.secure(c)
          val hasBearer = !s.getString("connector_gsheets_bearer_token", "") .isNullOrBlank()
          val hasApiKey = !s.getString("connector_gsheets_api_key", "").isNullOrBlank()
          return JSONObject()
            .put("connector_id", "google_sheets")
            .put("spreadsheet_id", p.getString("connector_gsheets_spreadsheet_id", ""))
            .put("default_range", p.getString("connector_gsheets_default_range", "Sheet1!A1:Z100"))
            .put("has_bearer_token", hasBearer)
            .put("has_api_key", hasApiKey)
            .toString()
        }
        "error: unknown connector_id"
      }
      "config_set", "set_config" -> {
        val id = a.optString("connector_id").ifBlank { a.optString("id") }
        val cfg = a.optJSONObject("config") ?: a.optJSONObject("params") ?: JSONObject()
        if (id.equals("google_sheets", true) || id == "gsheets") {
          val p = Prefs.plain(c).edit(); val s = Prefs.secure(c).edit()
          if (cfg.has("spreadsheet_id")) p.putString("connector_gsheets_spreadsheet_id", cfg.optString("spreadsheet_id").trim())
          if (cfg.has("default_range")) p.putString("connector_gsheets_default_range", cfg.optString("default_range").trim())
          if (cfg.has("bearer_token")) s.putString("connector_gsheets_bearer_token", cfg.optString("bearer_token").trim())
          if (cfg.has("api_key")) s.putString("connector_gsheets_api_key", cfg.optString("api_key").trim())
          p.apply(); s.apply()
          return "google_sheets config saved (secrets stored securely, redacted from logs)."
        }
        "error: unknown connector_id"
      }
      "execute", "run" -> {
        val id = a.optString("connector_id").ifBlank { a.optString("id") }
        val connAction = a.optString("connector_action").ifBlank { a.optString("op") }
        val params = a.optJSONObject("params") ?: JSONObject().also { p ->
          // allow flat params for convenience
          listOf("spreadsheet_id","range","values","row","rows","csv","confirmed").forEach { k -> if (a.has(k)) p.put(k, a.opt(k)) }
        }
        if (a.has("confirmed")) params.put("confirmed", a.optBoolean("confirmed", false))
        val r = ConnectorRegistry.execute(c, id, connAction, params)
        val body = if (r.data.length() > 0) "\n" + r.data.toString().take(3000) else ""
        return (if (r.ok) "ok: " else "error: ") + r.message + body
      }
      else -> "error: unknown connector action '$action' (use list/health/config_set/config_get/execute)"
    }
  }

  private fun browserControl(c: Context, a: JSONObject): String {
    val action = a.optString("action").trim().lowercase(Locale.ROOT)
    if (action.isBlank()) return "error: action required"
    // Open browser if requested or no browser known
    if (action in setOf("open", "navigate", "open_url", "search")) {
      val q = a.optString("query").ifBlank { a.optString("q") }
      val rawUrl = a.optString("url").ifBlank { if (q.isNotBlank()) "https://www.google.com/search?q=${Uri.encode(q)}" else "" }
      val url = when {
        rawUrl.startsWith("http://") || rawUrl.startsWith("https://") -> rawUrl
        rawUrl.contains(".") && !rawUrl.contains(" ") -> "https://$rawUrl"
        rawUrl.isNotBlank() -> "https://www.google.com/search?q=${Uri.encode(rawUrl)}"
        q.isNotBlank() -> "https://www.google.com/search?q=${Uri.encode(q)}"
        else -> "https://www.google.com"
      }
      val goal = a.optString("goal", a.optString("title", q)).trim()
      try {
        val i = Intent(c, InternalBrowserActivity::class.java).putExtra("url", url).putExtra("goal", goal).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        launch(c, i)
        BrowserControl.setPage(url, "")
        BrowserControl.setResult("opened $url")
        return "Opened Saara Internal Browser: $url" + if (goal.isNotBlank()) " (goal: ${goal.take(80)})" else ""
      } catch (e: Exception) { return "error: ${e.message}" }
    }

    // Sensitive-input guard for typed content
    if (action in setOf("type", "fill", "input", "set_value")) {
      val selector = (a.optString("selector") + " " + a.optString("hint") + " " + a.optString("label") + " " + a.optString("field")).lowercase(Locale.ROOT)
      val text = a.optString("text", a.optString("value"))
      if (WebTaskGuard.isSensitiveInputSig(selector)) {
        return "blocked: sensitive field detected ($selector). Manual control required. I cannot type passwords/OTP/PIN/UPI/card secrets."
      }
      if (Regex("""\b\d{4,8}\b""").containsMatchIn(text) && (selector.contains("otp") || selector.contains("pin") || selector.contains("cvv"))) {
        return "blocked: secret-like input blocked. Manual control required."
      }
    }

    if (action == "get_state" || action == "state" || action == "status") {
      val s = WebTaskStore.get()
      return "Browser state url=${BrowserControl.pageUrl().ifBlank { s.url }} title=${BrowserControl.pageTitle()} task=${s.state} step=${s.stepIndex+1}/${s.steps.size.coerceAtLeast(1)} blocker=${s.blocker} last=${BrowserControl.getResult()}"
    }
    if (action == "get_result" || action == "result") {
      return BrowserControl.getResult()
    }
    val id = BrowserControl.enqueue(action, a)
    // ensure browser is open
    try {
      val cur = WebTaskStore.get().url
      val i = Intent(c, InternalBrowserActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      if (cur.isNotBlank()) i.putExtra("url", cur)
      launch(c, i)
    } catch (_: Exception) {}
    return "browser_command_queued:$id action=$action (Internal Browser will execute when active). Use browser_control action=get_state to read result/page."
  }

  private fun webAssist(c: Context, a: JSONObject): String {
    val action = a.optString("action").trim().lowercase(Locale.ROOT)
    return when (action) {
      "fetch", "read" -> {
        val url = a.optString("url").trim()
        val r = HeadlessResearcher.fetchUrlContent(url, c, allowDomFallback = true)
        if (r.blockedReason.isNotBlank()) "error: ${r.blockedReason} (url=$url). Do not fabricate. You may offer to open in Internal Browser."
        else "Fetched (headless): ${r.finalUrl}\nTitle: ${r.title}\n\n${r.text.take(12000)}"
      }
      "open", "open_url", "task", "start_task", "browser_task" -> {
        val url = a.optString("url").trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return "error: provide valid http/https URL"
        val mode = a.optString("mode", "webview").lowercase(Locale.ROOT)
        if (mode == "chrome") {
          if (!canLaunch(c)) return LAUNCH_HINT
          launch(c, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
          return "Opened in Chrome: $url"
        }
        if (!canLaunch(c)) return LAUNCH_HINT
        val goal = a.optString("goal", a.optString("title", a.optString("query",""))).trim()
        val i = Intent(c, InternalBrowserActivity::class.java).putExtra("url", url).putExtra("goal", goal).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        launch(c, i)
        "Opened in Saara Internal Browser: $url" + (if (goal.isNotBlank()) " (task: ${goal.take(80)})" else "")
      }
      "save_procedure", "save_steps" -> {
        val title = a.optString("title").trim().ifBlank { a.optString("url").trim() }
        val steps = a.optString("steps").trim()
        if (steps.isBlank()) return "error: steps required"
        val url = a.optString("url").trim()
        val text = "Web procedure: $title" + (if (url.isNotBlank()) " ($url)" else "") + " — " + steps.take(1800)
        Db.get(c).factAdd("web_procedures", text, source = "web_research")
        "Saved web procedure: ${title.take(80)}"
      }
      "list_procedures", "recall_procedures" -> {
        val q = a.optString("query").trim().lowercase(Locale.ROOT)
        val all = Db.get(c).facts().filter { it.cat.equals("web_procedures", true) || it.cat.equals("lessons_learned", true) || it.text.startsWith("Web procedure:", true) }
        val hits = if (q.isBlank()) all.take(10) else all.filter { it.text.lowercase(Locale.ROOT).contains(q) }.take(10)
        if (hits.isEmpty()) "No saved web procedures found" + if (q.isNotBlank()) " for '$q'" else "" else hits.joinToString("\n") { "- ${it.text.take(220)}" }
      }
      "search_hint" -> {
        val q = a.optString("query").trim()
        if (q.isBlank()) return "error: query required"
        val url = "https://www.google.com/search?q=" + Uri.encode(q)
        "Suggested search URL: $url (use web_assist action=open or fetch after choosing a reliable result)."
      }
      "task_status", "status" -> {
        val s = WebTaskStore.get()
        if (s.id.isBlank()) return "No active web task."
        val steps = s.steps.mapIndexed { i, st -> "${i+1}. [${st.status}] ${st.title}" }.joinToString(" | ")
        return "WebTask state=${s.state} goal=${s.goal.take(120)} url=${s.url} step=${s.stepIndex+1}/${s.steps.size} blocker=${s.blocker} steps=$steps"
      }
      "pause_task", "pause" -> {
        val s = WebTaskStore.pause(a.optString("reason", "Paused by user"))
        "Web task paused: ${s.blocker}"
      }
      "resume_task", "resume" -> {
        val s = WebTaskStore.get()
        if (s.id.isBlank()) return "No web task to resume."
        WebTaskStore.resume()
        val i = Intent(c, InternalBrowserActivity::class.java).putExtra("webTaskId", s.id).putExtra("url", s.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { launch(c, i) } catch (_: Exception) {}
        "Web task resumed from step ${s.stepIndex + 1}. Internal browser opening/attached."
      }
      "take_over", "cancel_task" -> {
        val s = WebTaskStore.handoff(a.optString("reason", "Manual control taken by user"))
        "Web task handed to manual control: ${s.blocker}"
      }
      "research", "compare" -> {
        val q = a.optString("query", a.optString("q", "")).trim()
        val urlsRaw = a.optString("urls", "").trim()
        val url = a.optString("url").trim()
        val urls = (if (urlsRaw.isNotBlank()) urlsRaw.split('\n', ',', ' ') else emptyList()).map { it.trim() }.filter { it.startsWith("http://") || it.startsWith("https://") }.toMutableList()
        if (url.startsWith("http://") || url.startsWith("https://")) urls.add(0, url)
        if (urls.isEmpty() && q.isNotBlank()) {
          return HeadlessResearcher.webResearch(c, q, a.optInt("maxSources", 5)).toString()
        }
        val sb = StringBuilder()
        if (q.isNotBlank()) {
          sb.append("Research query: ").append(q).append('\n')
        }
        if (urls.isEmpty()) {
          sb.append("No source URLs provided. Use web_research for headless search, or pass URLs to compare.")
          return sb.toString()
        }
        val picked = urls.distinct().take(3)
        picked.forEachIndexed { i, u ->
          sb.append("\nSource ").append(i + 1).append(": ").append(u).append('\n')
          val r = HeadlessResearcher.fetchUrlContent(u, c, allowDomFallback = true)
          if (r.blockedReason.isNotBlank()) sb.append("BLOCKED: ").append(r.blockedReason).append(" (do not fabricate; may open in Internal Browser)").append('\n')
          else sb.append("Title: ").append(r.title).append("\n").append(r.text.take(1800)).append('\n')
        }
        sb.append("\nInstruction: summarize in 3-6 bullets, list source links, compare key differences, and suggest next action. If blocked/missing, say what to verify.")
        return sb.toString().take(7000)
      }
      else -> "error: unknown web_assist action '$action'"
    }
  }

  private fun cameraVision(c: Context, a: JSONObject): String {
    val action = a.optString("action").trim().lowercase(Locale.ROOT)
    return when (action) {
      "open", "open_vision", "open_camera_vision", "describe", "analyze", "what_do_you_see" -> {
        if (!canLaunch(c)) LAUNCH_HINT else { launch(c, Intent(c, CameraVisionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Camera Vision opened. Use Describe, Pick Image, or Live mode." }
      }
      "list_faces" -> {
        val faces = try { Db.get(c).faces() } catch (_: Exception) { emptyList() }
        if (faces.isEmpty()) "No enrolled faces stored locally." else faces.joinToString("\n") { "#${it.id} ${it.label} · ${java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(it.ts))}" }
      }
      "delete_face" -> {
        val id = a.optLong("id", 0L)
        val label = a.optString("label").trim()
        val face = when {
          id > 0 -> Db.get(c).faces().firstOrNull { it.id == id }
          label.isNotBlank() -> Db.get(c).faceByLabel(label)
          else -> null
        } ?: return "No matching face found. Provide id or label."
        try { java.io.File(face.imagePath).delete() } catch (_: Exception) {}
        Db.get(c).faceDelete(face.id)
        "Done: Deleted enrolled face ${face.label}"
      }
      "remember_face", "enroll_face" -> {
        if (!canLaunch(c)) LAUNCH_HINT else { launch(c, Intent(c, CameraVisionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Camera Vision opened. Capture/pick a face and tap Remember Face with explicit consent." }
      }
      "set_appsheet_webhook" -> {
        val url = a.optString("url").trim()
        if (!url.startsWith("https://") && !url.startsWith("http://")) return "error: provide a valid http/https webhook URL"
        Prefs.plain(c).edit().putString("appsheet_webhook_url", url).apply()
        "AppSheet webhook saved locally."
      }
      "get_appsheet_webhook" -> Prefs.plain(c).getString("appsheet_webhook_url", "").orEmpty().ifBlank { "No AppSheet webhook configured." }
      "analyze_invoice_prompt", "analyze_daybook_prompt" -> {
        if (!canLaunch(c)) LAUNCH_HINT else { launch(c, Intent(c, CameraVisionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Camera Vision opened. Select ${if (action.contains("invoice")) "Invoice / Bill to Vyapar" else "Day Book to AppSheet"} mode, then capture/pick and analyze." }
      }
      else -> "error: unknown camera_vision action '$action'"
    }
  }

  private fun saaraAppControl(c: Context, a: JSONObject): String {
    val action = a.optString("action").trim().lowercase(Locale.ROOT)
    val confirmed = a.optBoolean("confirmed", false)
    val db = Db.get(c)
    val p = Prefs.plain(c)
    fun onOff(b: Boolean) = if (b) "ON" else "OFF"

    val destructive = setOf("clear_chat_history", "clear_recent_session_state", "clear_voice_sample", "delete_automation_rule", "delete_reply_rule", "delete_pre_action_rule", "delete_behavior", "clean_duplicates", "skill_store_delete", "queue_clear")
    if (action in destructive && !confirmed) {
      return when (action) {
        "clear_chat_history" -> reqConfirm(action, "clear all saved chat history")
        "clear_recent_session_state" -> reqConfirm(action, "clear recent session state")
        "clear_voice_sample" -> reqConfirm(action, "clear enrolled voice sample")
        "delete_automation_rule" -> reqConfirm(action, "delete automation rule #${a.optLong("id")}")
        "delete_reply_rule" -> reqConfirm(action, "delete replying rule #${a.optLong("id")}")
        "delete_pre_action_rule" -> reqConfirm(action, "delete pre-action rule #${a.optLong("id")}")
        "delete_behavior" -> reqConfirm(action, "delete behavior #${a.optLong("id")}")
        "clean_duplicates" -> reqConfirm(action, "clean duplicate/near-duplicate memory and rules")
        else -> reqConfirm(action, action)
      }
    }

    return when (action) {
      "read_settings", "read_all", "read_status" -> SaaraSelfState.snapshot(c, a.optString("section", "all"))
      "read_clipboard" -> SaaraSelfState.readClipboard(c)
      "daily_briefing", "briefing" -> dailyBriefing(c)
      "export_action_audit", "action_audit" -> exportAudit(c, a.optInt("limit", 80))
      "save_call_note" -> {
        val who = a.optString("name", a.optString("sender", "")).trim()
        val note = a.optString("text", a.optString("value", "")).trim()
        val follow = a.optString("instruction", "").trim()
        if (note.isBlank()) return "error: text (call note/action items) required"
        val ts = System.currentTimeMillis()
        val line = "Call note${if (who.isNotBlank()) " ($who)" else ""}: ${note.take(500)}${if (follow.isNotBlank()) " | Follow-up: ${follow.take(200)}" else ""}"
        Db.get(c).factAdd("call_notes", line, source = "call_assistant")
        if (follow.isNotBlank()) {
          val whenMs = ts + 24L*60L*60L*1000L
          try { Db.get(c).taskAdd(whenMs, "Follow-up${if (who.isNotBlank()) " $who" else ""}: ${follow.take(140)}", 0L) } catch (_: Exception) {}
        }
        "Saved call note${if (follow.isNotBlank()) " and follow-up reminder" else ""}."
      }
      "skill_store_list" -> {
        val q = a.optString("query","").trim().lowercase(Locale.ROOT)
        val all = Db.get(c).facts().filter { it.cat == "skill_store" }
        val hits = if (q.isBlank()) all.take(20) else all.filter { it.text.lowercase(Locale.ROOT).contains(q) }.take(20)
        if (hits.isEmpty()) "No custom skills/playbooks saved." else hits.joinToString("\n") { "- #${it.id} ${it.text.take(180)}" }
      }
      "skill_store_add" -> {
        val name = a.optString("name","").trim()
        val steps = a.optString("text", a.optString("instruction","")).trim()
        if (name.isBlank() || steps.isBlank()) return "error: name and text/steps required"
        val payload = JSONObject().put("name", name.take(80)).put("steps", steps.take(2000)).put("createdAt", System.currentTimeMillis()).toString()
        Db.get(c).factAdd("skill_store", payload, source = "user_skill_store")
        "Saved custom skill/playbook: ${name.take(80)}"
      }
      "skill_store_get" -> {
        val id = a.optLong("id", 0L)
        val q = a.optString("name", a.optString("query","")).trim().lowercase(Locale.ROOT)
        val all = Db.get(c).facts().filter { it.cat == "skill_store" }
        val hit = when { id > 0 -> all.firstOrNull { it.id == id }; q.isNotBlank() -> all.firstOrNull { it.text.lowercase(Locale.ROOT).contains(q) }; else -> null }
        hit?.text?.take(4000) ?: "No matching skill/playbook found."
      }
      "skill_store_delete" -> {
        val id = a.optLong("id", 0L)
        if (id <= 0) return "error: id required"
        if (!a.optBoolean("confirmed", false)) return reqConfirm(action, "delete custom skill/playbook #$id")
        Db.get(c).factDelete(id)
        "Deleted custom skill/playbook #$id"
      }
      "guidance_hint" -> {
        val text = a.optString("text", a.optString("instruction", "")).trim()
        if (text.isBlank()) return "error: text required"
        Bus.setStatus("Guidance: ${text.take(60)}")
        Bus.add("system", "AR/Guidance hint: ${text.take(300)}", true)
        "Guidance hint shown: ${text.take(120)}"
      }
      "device_handoff" -> {
        val goal = a.optString("text", a.optString("instruction", TaskRunStore.get(c).goal)).trim()
        val note = a.optString("value", "").trim()
        val pkg = JSONObject()
          .put("type", "saara_device_handoff")
          .put("goal", goal.take(500))
          .put("note", note.take(500))
          .put("task_state", TaskRunStore.summary(c))
          .put("createdAt", System.currentTimeMillis())
          .toString()
        try {
          val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
          cm.setPrimaryClip(android.content.ClipData.newPlainText("Saara handoff", pkg))
        } catch (_: Exception) {}
        "Device handoff package created (copied to clipboard). Share it to PC/browser agent: ${pkg.take(800)}"
      }
      "queue_set" -> {
        val items = a.optString("text", a.optString("value", "")).split('\n', ',', ';').map { it.trim() }.filter { it.isNotBlank() }.take(200)
        if (items.isEmpty()) return "error: provide queue items in text (newline/comma separated)"
        val o = JSONObject().put("items", org.json.JSONArray(items)).put("index", 0).put("status", "active").put("createdAt", System.currentTimeMillis())
        Prefs.plain(c).edit().putString("task_queue_v1", o.toString()).apply()
        "Queue saved: ${items.size} items. Use queue_next to get next item."
      }
      "queue_next" -> {
        val o = try { JSONObject(Prefs.plain(c).getString("task_queue_v1", "{}")) } catch (_: Exception) { JSONObject() }
        val arr = o.optJSONArray("items") ?: org.json.JSONArray()
        val i = o.optInt("index", 0)
        if (i >= arr.length()) return "Queue complete (${arr.length()} items)."
        val item = arr.optString(i)
        o.put("index", i + 1); o.put("status", "active"); Prefs.plain(c).edit().putString("task_queue_v1", o.toString()).apply()
        "Queue item ${i + 1}/${arr.length()}: $item"
      }
      "queue_status" -> {
        val o = try { JSONObject(Prefs.plain(c).getString("task_queue_v1", "{}")) } catch (_: Exception) { JSONObject() }
        val arr = o.optJSONArray("items") ?: org.json.JSONArray()
        "Queue status: ${o.optInt("index",0)}/${arr.length()} done, status=${o.optString("status","idle")}"
      }
      "queue_clear" -> {
        if (!a.optBoolean("confirmed", false)) return reqConfirm(action, "clear task queue")
        Prefs.plain(c).edit().remove("task_queue_v1").apply()
        "Queue cleared."
      }
      "task_pause" -> { TaskRunStore.update(c, status="paused", lastStep="paused by user"); "Task paused. Use resume command/button to continue." }
      "task_resume" -> { "Resume via bubble ▶ or say 'resume last task'. Current: " + TaskRunStore.summary(c) }
      "task_checkpoint" -> { TaskRunStore.update(c, status=a.optString("value","active").ifBlank{"active"}, lastStep=a.optString("text","checkpoint").take(180), blocker=""); "Checkpoint saved: " + TaskRunStore.summary(c) }
      "task_rollback" -> { TaskRunStore.update(c, status="paused", blocker="rolled back to last checkpoint", lastStep="rollback requested"); "Rolled back to last saved checkpoint state. " + TaskRunStore.summary(c) }
      "export_structured" -> {
        val format = a.optString("mode", a.optString("format", "json")).trim().lowercase(Locale.ROOT)
        val data = a.optString("text", a.optString("value", "")).trim()
        if (data.isBlank()) return "error: text/data required"
        val payload = when (format) {
          "csv" -> data
          "appsheet", "sheets", "webhook" -> JSONObject().put("type","saara_export").put("format",format).put("rows",data).put("createdAt",System.currentTimeMillis()).toString()
          else -> JSONObject().put("type","saara_export").put("format","json").put("data",data).put("createdAt",System.currentTimeMillis()).toString()
        }
        try { val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; cm.setPrimaryClip(android.content.ClipData.newPlainText("Saara export", payload)) } catch (_: Exception) {}
        "Structured export prepared ($format) and copied to clipboard: ${payload.take(1200)}"
      }
      "inspect_table" -> {
        val url = a.optString("url","").trim()
        val raw = if (url.startsWith("http://") || url.startsWith("https://")) fetchUrlText(url) else a.optString("text","").trim()
        if (raw.isBlank()) return "error: provide url or text"
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        val rows = lines.filter { it.contains("|") || it.contains("\t") || Regex("""\s{2,}""").containsMatchIn(it) }.take(80)
        val out = if (rows.isEmpty()) lines.take(40) else rows
        return "Table/structured lines (${out.size}):\n" + out.joinToString("\n").take(5000)
      }

      "set_session_timeout" -> {
        val sec = a.optInt("seconds", a.optInt("value", -1)).coerceIn(0, 999)
        p.edit().putInt(VoiceService.PREF_SESSION_TIMEOUT_SEC, sec).putBoolean(VoiceService.PREF_SESSION_TIMEOUT_ENABLED, sec > 0).apply()
        VoiceService.instance?.refreshWakeConfig(); syncSettingsUi()
        if (sec <= 0) "Session timeout turned OFF." else "Session timeout set to ${sec}s."
      }
      "toggle_session_timeout" -> {
        val enabled = if (a.has("enabled")) a.optBoolean("enabled") else !(p.getBoolean(VoiceService.PREF_SESSION_TIMEOUT_ENABLED, true) && p.getInt(VoiceService.PREF_SESSION_TIMEOUT_SEC, VoiceService.DEFAULT_SESSION_TIMEOUT_SEC) > 0)
        var sec = p.getInt(VoiceService.PREF_SESSION_TIMEOUT_SEC, VoiceService.DEFAULT_SESSION_TIMEOUT_SEC).coerceIn(0, 999)
        if (enabled && sec <= 0) sec = VoiceService.DEFAULT_SESSION_TIMEOUT_SEC
        p.edit().putBoolean(VoiceService.PREF_SESSION_TIMEOUT_ENABLED, enabled).putInt(VoiceService.PREF_SESSION_TIMEOUT_SEC, sec).apply()
        VoiceService.instance?.refreshWakeConfig(); syncSettingsUi()
        if (enabled) "Session timeout ON (${sec}s)." else "Session timeout OFF."
      }

      "read_language" -> "Language priority: ${p.getString("lang", "auto") ?: "auto"}"
      "set_language" -> {
        val v = a.optString("value", a.optString("text", "")).trim().lowercase(Locale.ROOT)
        val lang = when {
          v in setOf("auto","bn","hi","en","hinglish") -> v
          v.contains("bang") || v.contains("ben") -> "bn"
          v.contains("hin") -> "hi"
          v.contains("english") || v == "eng" -> "en"
          v.contains("hinglish") -> "hinglish"
          else -> return "error: invalid language. Use auto, bn, hi, en, or hinglish."
        }
        p.edit().putString("lang", lang).apply(); syncSettingsUi()
        "Language priority set to $lang. Restart Saara to fully apply live prompt behavior."
      }

      "list_wake_phrases" -> "Wake phrases: ${VoiceService.loadWakePhrases(p).joinToString(", ")}"
      "add_wake_phrase" -> {
        val phrase = a.optString("value", a.optString("text", a.optString("name", ""))).trim()
        if (phrase.isBlank()) return "error: wake phrase is required"
        val cur = VoiceService.loadWakePhrases(p)
        if (cur.none { it.equals(phrase, true) }) cur.add(phrase)
        val e = p.edit(); VoiceService.saveWakePhrases(e, cur); e.apply()
        VoiceService.instance?.refreshWakeConfig(); syncSettingsUi()
        "Wake phrase added: $phrase"
      }
      "remove_wake_phrase" -> {
        val phrase = a.optString("value", a.optString("text", a.optString("name", ""))).trim()
        if (phrase.isBlank()) return "error: wake phrase is required"
        val cur = VoiceService.loadWakePhrases(p)
        val removed = cur.removeAll { it.equals(phrase, true) }
        val e = p.edit(); VoiceService.saveWakePhrases(e, cur); e.apply()
        VoiceService.instance?.refreshWakeConfig(); syncSettingsUi()
        if (removed) "Wake phrase removed: $phrase" else "Wake phrase not found: $phrase"
      }

      "toggle_only_my_voice" -> {
        val v = if (a.has("enabled")) a.optBoolean("enabled") else !UserVoiceProfile.onlyUserVoiceEnabled(c)
        p.edit().putBoolean("f_only_user_voice", v).apply(); VoiceService.instance?.refreshSpeakerGuardConfig(); syncSettingsUi()
        "Only Catch My Voice ${onOff(v)}."
      }
      "toggle_verify_every_input" -> {
        val v = if (a.has("enabled")) a.optBoolean("enabled") else !UserVoiceProfile.verifyAllInputsEnabled(c)
        p.edit().putBoolean("f_voice_verify_all", v).apply(); VoiceService.instance?.refreshSpeakerGuardConfig(); syncSettingsUi()
        "Verify every voice input & command ${onOff(v)}."
      }
      "toggle_bypass_manual_tap" -> {
        val v = if (a.has("enabled")) a.optBoolean("enabled") else !UserVoiceProfile.bypassOnManual(c)
        p.edit().putBoolean("f_voice_match_bypass_manual", v).apply(); VoiceService.instance?.refreshSpeakerGuardConfig(); syncSettingsUi()
        "Bypass on manual tap / unmute ${onOff(v)}."
      }
      "toggle_ignore_media_noise" -> {
        val v = if (a.has("enabled")) a.optBoolean("enabled") else !UserVoiceProfile.rejectMediaNoise(c)
        p.edit().putBoolean("f_voice_reject_media", v).apply(); VoiceService.instance?.refreshSpeakerGuardConfig(); syncSettingsUi()
        "Ignore media/TV/background playback noise ${onOff(v)}."
      }
      "set_voice_strictness" -> {
        val v = a.optString("value", a.optString("text", "")).trim().lowercase(Locale.ROOT)
        val preset = when { v.startsWith("relax") -> "relaxed"; v.startsWith("strict") -> "strict"; v.startsWith("bal") -> "balanced"; else -> return "error: strictness must be Relaxed, Balanced, or Strict" }
        val pct = UserVoiceProfile.applyStrictnessPreset(c, preset)
        VoiceService.instance?.refreshSpeakerGuardConfig(); syncSettingsUi()
        "Voice Match Strictness set to ${preset.replaceFirstChar { it.uppercase() }} (${pct}%)."
      }
      "set_voice_match_threshold" -> {
        val pct = a.optInt("percent", a.optInt("value", -1)).coerceIn(0, 100)
        UserVoiceProfile.setThreshold(c, pct)
        p.edit().putString("voice_match_strictness", "custom").apply()
        VoiceService.instance?.refreshSpeakerGuardConfig(); syncSettingsUi()
        "Minimum Voice Match set to ${pct}%."
      }
      "enroll_voice" -> {
        val vs = VoiceService.instance ?: return "Saara service is not running. Start Saara, then ask to enroll voice."
        vs.enrollUserVoice(6, onProgress = { prog -> Bus.add("system", "Voice enrollment ${prog.step}/${prog.total}: ${prog.message}", true) }, onDone = { res ->
          Bus.add("system", if (res.ok) "Voice enrollment complete: ${res.message}" else "Voice enrollment failed: ${res.message}", true)
          syncSettingsUi()
        })
        "Voice enrollment started. Follow the on-screen/audio prompts and speak naturally."
      }
      "clear_voice_sample" -> {
        VoiceService.instance?.clearUserVoiceEnrollment() ?: run { UserVoiceProfile.clear(c); Bus.add("system", "Enrolled voice sample cleared.", true) }
        syncSettingsUi(); "Enrolled voice sample cleared."
      }
      "test_voice_match" -> {
        if (!UserVoiceProfile.exists(c)) return "No voice sample enrolled."
        Thread {
          try { VoiceService.instance?.suspendWakeForEnrollment(); Thread.sleep(350) } catch (_: Exception) {}
          val (pct, err) = VoiceEnrollment.quickCheck(c)
          try { VoiceService.instance?.resumeWakeAfterEnrollment() } catch (_: Exception) {}
          val th = UserVoiceProfile.threshold(c)
          val msg = if (pct == null) "Voice match test failed: ${err ?: "unknown error"}" else "Voice match ${"%.1f".format(pct)}% vs threshold ${th}%: ${if (pct >= th) "ACCEPT" else "REJECT"}"
          Bus.add("system", msg, true)
        }.start()
        "Voice match test started. Speak now for about 3 seconds."
      }

      "toggle_bubble_mic_gate", "set_bubble_mic_gate" -> {
        val v = if (a.has("enabled")) a.optBoolean("enabled") else !Prefs.on(c, "f_bubble_mic_gate", false)
        p.edit().putBoolean("f_bubble_mic_gate", v).apply()
        VoiceService.instance?.applyFeatureGates("bubble_mic_gate")
        syncSettingsUi()
        "Bubble-visibility mic gating ${onOff(v)}. " + if (v) "Mic listens only when the floating bubble is visible on screen (not edge-docked)." else "Mic follows normal mode/mute/power rules."
      }

      "list_automation_rules" -> {
        val rules = db.autoRules()
        if (rules.isEmpty()) "No automation rules." else rules.joinToString("\n") { "#${it.id} ${if (it.enabled) "ON" else "OFF"} ${it.name} · trigger=${it.trigger} · condition=${it.condition} · action=${it.action}" }
      }
      "add_automation_rule" -> {
        val r = AutoRule(0, a.optString("name"), a.optBoolean("enabled", true), a.optString("trigger", "time"), a.optString("condition"), a.optString("ruleAction", a.optString("actionText", a.optString("text"))), a.optLong("cooldownMs", 0L), 0L, System.currentTimeMillis())
        if (r.action.isBlank() && r.trigger.isBlank()) return "error: automation rule needs trigger/action"
        val id = db.autoRuleAdd(r); Automation.scheduleAll(c); syncSettingsUi(); "Automation rule added #$id."
      }
      "edit_automation_rule" -> {
        val id = a.optLong("id", -1L); val ex = db.autoRules().firstOrNull { it.id == id } ?: return "error: automation rule not found"
        val r = AutoRule(id, a.optString("name", ex.name), if (a.has("enabled")) a.optBoolean("enabled") else ex.enabled, a.optString("trigger", ex.trigger), a.optString("condition", ex.condition), a.optString("ruleAction", a.optString("actionText", a.optString("text", ex.action))), if (a.has("cooldownMs")) a.optLong("cooldownMs") else ex.cooldownMs, ex.lastFiredMs, System.currentTimeMillis())
        db.autoRuleUpdate(r); Automation.scheduleAll(c); syncSettingsUi(); "Automation rule #$id updated."
      }
      "delete_automation_rule" -> { val id = a.optLong("id", -1L); db.autoRuleDelete(id); Automation.cancel(c, id); syncSettingsUi(); "Automation rule #$id deleted." }

      "toggle_auto_reply_master" -> {
        val v = if (a.has("enabled")) a.optBoolean("enabled") else !Prefs.on(c, "f_notif", false)
        p.edit().putBoolean("f_notif", v).apply(); syncSettingsUi(); "Notification auto-reply master ${onOff(v)}."
      }
      "toggle_ai_auto_reply" -> {
        val v = if (a.has("enabled")) a.optBoolean("enabled") else !Prefs.on(c, "f_ai_reply", false)
        p.edit().putBoolean("f_ai_reply", v).apply(); syncSettingsUi(); "AI smart auto-reply (Gemini) ${onOff(v)}."
      }

      "list_reply_rules" -> {
        val rules = db.replyRules()
        if (rules.isEmpty()) "No replying rules." else rules.joinToString("\n") { "#${it.id} ${if (it.enabled) "ON" else "OFF"} ${it.name} · apps=${it.apps} · senders=${it.senders} · keywords=${it.keywords} · mode=${it.mode}" }
      }
      "add_reply_rule" -> {
        val r = ReplyRule(0, a.optString("name"), a.optBoolean("enabled", true), a.optString("apps"), a.optString("senders"), a.optString("blockedSenders"), a.optString("chatType", "any"), a.optString("keywords"), a.optString("quietStart"), a.optString("quietEnd"), a.optBoolean("screenOffOnly", false), a.optString("mode", "ai"), a.optString("instruction", a.optString("text")), System.currentTimeMillis(), a.optString("vipSenders"), a.optString("muteSenders"), a.optString("replyData"))
        val id = db.replyRuleAdd(r); syncSettingsUi(); "Replying rule added #$id."
      }
      "edit_reply_rule" -> {
        val id = a.optLong("id", -1L); val ex = db.replyRules().firstOrNull { it.id == id } ?: return "error: replying rule not found"
        val r = ReplyRule(id, a.optString("name", ex.name), if (a.has("enabled")) a.optBoolean("enabled") else ex.enabled, a.optString("apps", ex.apps), a.optString("senders", ex.senders), a.optString("blockedSenders", ex.blockedSenders), a.optString("chatType", ex.chatType), a.optString("keywords", ex.keywords), a.optString("quietStart", ex.quietStart), a.optString("quietEnd", ex.quietEnd), if (a.has("screenOffOnly")) a.optBoolean("screenOffOnly") else ex.screenOffOnly, a.optString("mode", ex.mode), a.optString("instruction", a.optString("text", ex.instruction)), System.currentTimeMillis(), a.optString("vipSenders", ex.vipSenders), a.optString("muteSenders", ex.muteSenders), a.optString("replyData", ex.replyData))
        db.replyRuleUpdate(r); syncSettingsUi(); "Replying rule #$id updated."
      }
      "delete_reply_rule" -> { val id = a.optLong("id", -1L); db.replyRuleDelete(id); syncSettingsUi(); "Replying rule #$id deleted." }

      "list_pre_action_rules" -> {
        val rules = db.rules()
        if (rules.isEmpty()) "No pre-action rules." else rules.joinToString("\n") { "#${it.id} ${if (it.enabled) "ON" else "OFF"} ${it.text}" }
      }
      "add_pre_action_rule" -> {
        val text = a.optString("text", a.optString("value", "")).trim()
        if (text.isBlank()) return "error: rule text is required"
        val id = db.ruleAdd(text); syncSettingsUi(); "Pre-action rule added #$id."
      }
      "edit_pre_action_rule" -> {
        val id = a.optLong("id", -1L); val text = a.optString("text", a.optString("value", "")).trim()
        if (id <= 0L || text.isBlank()) return "error: id and text are required"
        db.ruleUpdate(id, text); syncSettingsUi(); "Pre-action rule #$id updated."
      }
      "delete_pre_action_rule" -> { val id = a.optLong("id", -1L); db.ruleDelete(id); syncSettingsUi(); "Pre-action rule #$id deleted." }

      "clear_chat_history" -> { Bus.clear(); syncSettingsUi(); "Chat history cleared." }
      "clear_recent_session_state" -> { try { db.sessionStateClear(true) } catch (_: Exception) {}; syncSettingsUi(); "Recent session state cleared." }

      "detect_supported_models" -> SaaraSelfState.detectSupportedModels(c)
      "set_model_settings", "save_model_settings" -> {
        val fallbacks = a.optString("fallbackModels").takeIf { it.isNotBlank() }?.split('\n', ',')?.map { it.trim() }?.filter { it.isNotBlank() }
        SaaraSelfState.saveModelSettings(c,
          a.optString("primaryModel", a.optString("value", "")).takeIf { it.isNotBlank() || a.has("primaryModel") || a.has("value") },
          fallbacks,
          a.optString("autoReplyModel").takeIf { a.has("autoReplyModel") },
          a.optString("visionModel").takeIf { a.has("visionModel") },
          a.optString("complexModel").takeIf { a.has("complexModel") },
          if (a.has("autoFallback")) a.optBoolean("autoFallback") else null,
          if (a.has("smartSelection")) a.optBoolean("smartSelection") else null,
          if (a.has("retryCount")) a.optInt("retryCount") else null,
          if (a.has("retryDelayMs")) a.optInt("retryDelayMs") else null
        ).also { syncSettingsUi() }
      }

      "clean_duplicates" -> {
        val fd = db.findDuplicateFacts(); val rd = db.findDuplicateRules()
        val total = fd.sumOf { it.size - 1 } + rd.sumOf { it.size - 1 }
        if (total == 0) "No duplicates found."
        else { val rf = db.cleanDuplicateFacts(); val rr = db.cleanDuplicateRules(); syncSettingsUi(); "Cleaned ${rf + rr} duplicate entries (facts=$rf, rules=$rr)." }
      }
      "list_behaviors" -> {
        val bs = db.behaviors()
        if (bs.isEmpty()) "No recorded behaviors." else bs.joinToString("\n") { "#${it.id} ${it.name} (${BehaviorRecorder.parseSteps(it.stepsJson).size} steps)" }
      }
      "start_behavior_recording", "record_my_steps", "follow_my_steps" -> {
        if (SaaraAccessibility.instance == null) return "Enable Accessibility service to record steps."
        BehaviorRecorder.start(c); syncSettingsUi(); "Behavior recording started. Perform your steps, then say stop recording steps."
      }
      "stop_behavior_recording", "stop_recording_steps" -> {
        if (!BehaviorRecorder.isRecording()) return "No active behavior recording."
        BehaviorRecorder.stopAndSave(c) { syncSettingsUi() }; "Stopping recording and asking for behavior name."
      }
      "replay_behavior", "run_behavior" -> {
        val name = a.optString("name", a.optString("value", a.optString("text", ""))).trim()
        val id = a.optLong("id", -1L)
        val b = if (id > 0L) db.behaviors().firstOrNull { it.id == id } else db.behaviorByName(name)
        if (b == null) return "Behavior not found${if (name.isNotBlank()) ": $name" else ""}."
        BehaviorRecorder.replay(c, b); "Replaying behavior: ${b.name}"
      }
      "delete_behavior" -> { val id = a.optLong("id", -1L); db.behaviorDelete(id); syncSettingsUi(); "Behavior #$id deleted." }

      "get_companion_mode", "companion_mode", "get_persona_mode", "persona_mode" -> {
        val mode = Prefs.plain(c).getString("companion_mode", "normal") ?: "normal"
        "Companion mode: ${if (mode == "girlfriend") "Girlfriend Mode" else "Normal Mode"} ($mode)."
      }
      "set_companion_mode", "set_persona_mode" -> {
        val raw = a.optString("value", a.optString("mode", a.optString("text", ""))).trim().lowercase(Locale.ROOT)
        val mode = when {
          raw.contains("girl") || raw.contains("gf") || raw.contains("partner") || raw.contains("companion") -> "girlfriend"
          raw.contains("normal") || raw.contains("default") || raw.contains("assistant") -> "normal"
          else -> return "error: invalid companion mode '$raw'. Use normal or girlfriend."
        }
        Prefs.plain(c).edit().putString("companion_mode", mode).apply()
        VoiceService.instance?.refreshPersonaMode()
        syncSettingsUi()
        "Companion mode set to ${if (mode == "girlfriend") "Girlfriend Mode" else "Normal Mode"}. Voice will auto-apply for that mode."
      }

      "get_voice_settings", "voice_settings" -> {
        val p = Prefs.plain(c)
        val mode = p.getString("companion_mode", "normal") ?: "normal"
        val normal = p.getString("voice_normal", p.getString("voice", "Aoede")) ?: "Aoede"
        val gf = p.getString("voice_girlfriend", p.getString("voice", "Kore")) ?: "Kore"
        "Voice settings: activeMode=$mode, normalVoice=$normal, girlfriendVoice=$gf. Available voices: Aoede, Kore, Leda, Zephyr, Callirrhoe, Autonoe, Despina, Puck, Charon, Fenrir, Orus."
      }
      "set_mode_voice", "set_voice_for_mode", "set_normal_voice", "set_girlfriend_voice" -> {
        val actionName = action
        val rawMode = a.optString("mode", "").trim().lowercase(Locale.ROOT)
        val rawVoice = a.optString("value", a.optString("text", a.optString("name", ""))).trim()
        val mode = when {
          actionName == "set_normal_voice" || rawMode.contains("normal") || rawMode.contains("default") -> "normal"
          actionName == "set_girlfriend_voice" || rawMode.contains("girl") || rawMode.contains("gf") || rawMode.contains("partner") -> "girlfriend"
          else -> return "error: mode required (normal or girlfriend)"
        }
        val allowed = listOf("Aoede", "Kore", "Leda", "Zephyr", "Callirrhoe", "Autonoe", "Despina", "Puck", "Charon", "Fenrir", "Orus")
        val voice = allowed.firstOrNull { it.equals(rawVoice, true) }
          ?: return "error: invalid voice '$rawVoice'. Allowed: ${allowed.joinToString(", ")}"
        val key = if (mode == "girlfriend") "voice_girlfriend" else "voice_normal"
        Prefs.plain(c).edit().putString(key, voice).putString("voice", voice).apply()
        VoiceService.instance?.refreshVoiceConfig("tool:$mode")
        syncSettingsUi()
        "${if (mode == "girlfriend") "Girlfriend" else "Normal"} mode voice set to $voice. It will auto-apply on reconnect/mode use."
      }

      "get_power_mode", "power_mode" -> "Power mode: ${Power.mode(c).label} (${Power.mode(c).key})."
      "power_status" -> Power.status(c)
      "set_power_mode" -> {
        val raw = a.optString("value", a.optString("mode", a.optString("text", ""))).trim().lowercase(Locale.ROOT)
        val mode = when {
          raw.contains("low") -> Power.Mode.LOW
          raw.contains("medium") || raw.contains("med") -> Power.Mode.MEDIUM
          raw.contains("high") -> Power.Mode.HIGH
          else -> return "error: invalid power mode '$raw'. Use low, medium, or high."
        }
        Power.setMode(c, mode)
        VoiceService.instance?.applyFeatureGates("set_power_mode:${mode.key}")
        syncSettingsUi()
        "Power mode set to ${mode.label}. ${Power.status(c)}"
      }
      "acquire_power_lease" -> {
        val cap = Power.Cap.from(a.optString("capability", a.optString("value", a.optString("name", ""))))
          ?: return "error: capability required (mic, wake, notifications, calls, automation, camera, screen, ws)"
        val ttlMs = (a.optDouble("seconds", 120.0) * 1000.0).toLong().coerceIn(5000L, 30 * 60_000L)
        val token = Power.acquire(cap, a.optString("text", "tool_lease"), ttlMs)
        VoiceService.instance?.applyFeatureGates("acquire:${cap.key}")
        "Acquired ${cap.key} lease for ${ttlMs/1000}s. token=$token. ${Power.status(c)}"
      }
      "release_power_lease" -> {
        val cap = Power.Cap.from(a.optString("capability", a.optString("value", a.optString("name", ""))))
          ?: return "error: capability required"
        Power.release(cap, a.optString("text", null))
        VoiceService.instance?.applyFeatureGates("release:${cap.key}")
        "Released ${cap.key} lease. ${Power.status(c)}"
      }

      else -> "error: unknown saara_app_control action '$action'"
    }
  }

  private fun sendDirect(c: Context, a: JSONObject): String {
    val channel = a.optString("channel").trim().lowercase()
    val target = a.optString("target").trim()
    val text = a.optString("text").trim()
    if (target.isBlank() || text.isBlank()) return "error: target and text are required"
    return when (channel) {
      "sms", "text", "message" -> {
        if (!Prefs.on(c, "f_phone", true)) return off("Phone (calls & SMS)")
        if (!has(c, Manifest.permission.SEND_SMS)) return need("SMS")
        val n = number(c, target) ?: return if (has(c, Manifest.permission.READ_CONTACTS)) "contact not found: $target" else need("Contacts")
        val sm = smsMgr(c)
        sm.sendMultipartTextMessage(n, null, sm.divideMessage(text), null, null)
        "sms sent to $n"
      }
      "whatsapp", "wa", "whatsapp_business", "wa_business", "wab", "telegram", "notification" -> {
        if (!Prefs.on(c, "f_notif", false)) return off("Notification auto-reply")
        val wantPkg = when (channel) {
          "whatsapp", "wa" -> "com.whatsapp"
          "whatsapp_business", "wa_business", "wab" -> "com.whatsapp.w4b"
          "telegram" -> "org.telegram.messenger"
          else -> ""
        }
        val r = SaaraNotifications.replyLatest(target, text, wantPkg)
        if (r == "replied") r else "$r. If no recent replyable notification exists, ask user to send once or enable notification access."
      }
      else -> "unknown channel: $channel (use sms, whatsapp, whatsapp_business, telegram)"
    }
  }

  // ---------- app lookup: handles "WhatsApp Business", Hindi names, typos ----------
  private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9\\u0900-\\u097F]"), "")
  private val ALIASES = listOf(
    "whatsappbusiness" to "com.whatsapp.w4b", "whatsappbussiness" to "com.whatsapp.w4b", "whatsappbiz" to "com.whatsapp.w4b",
    "businesswhatsapp" to "com.whatsapp.w4b", "wabusiness" to "com.whatsapp.w4b", "whatsapp4business" to "com.whatsapp.w4b", "w4b" to "com.whatsapp.w4b",
    "watsappbusiness" to "com.whatsapp.w4b", "व्हाट्सएपबिजनेस" to "com.whatsapp.w4b", "व्हाट्सएपबिज़नेस" to "com.whatsapp.w4b",
    "वॉट्सऐपबिजनेस" to "com.whatsapp.w4b", "व्हाट्सऐपबिजनेस" to "com.whatsapp.w4b", "बिजनेसव्हाट्सएप" to "com.whatsapp.w4b",
    "whatsapp" to "com.whatsapp", "watsapp" to "com.whatsapp", "whatsap" to "com.whatsapp",
    "व्हाट्सएप" to "com.whatsapp", "वॉट्सऐप" to "com.whatsapp", "व्हाट्सऐप" to "com.whatsapp"
  ).sortedByDescending { it.first.length }

  private fun findApp(pm: PackageManager, target: String): Pair<String, Intent>? {
    val t = norm(target)
    if (t.isEmpty()) return null
    // 1) well-known aliases -> exact package
    ALIASES.firstOrNull { t.contains(it.first) }?.let { (_, pkg) ->
      pm.getLaunchIntentForPackage(pkg)?.let { return Pair(pkg, it) }
      return null   // known app but not installed
    }
    // 2) score every launchable app by its label / package
    val apps: List<ResolveInfo> = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
    var best: ResolveInfo? = null; var bestScore = 0
    for (ri in apps) {
      val label = norm(ri.loadLabel(pm).toString()); val pkg = ri.activityInfo.packageName.lowercase()
      val s = when {
        label == t -> 100
        label.startsWith(t) -> 85
        label.contains(t) -> 75
        label.length >= 3 && t.contains(label) -> 65
        pkg.contains(t) -> 50
        else -> 0
      }
      if (s > bestScore || (s == bestScore && s > 0 && label.length < norm(best?.loadLabel(pm)?.toString() ?: "").length)) { best = ri; bestScore = s }
    }
    val b = best ?: return null
    return Pair(b.loadLabel(pm).toString(), Intent().setClassName(b.activityInfo.packageName, b.activityInfo.name))
  }

  // ---------- calls ----------
  private fun answerCall(c: Context): String {
    if (Build.VERSION.SDK_INT >= 26 && has(c, Manifest.permission.ANSWER_PHONE_CALLS)) {
      try { c.getSystemService(TelecomManager::class.java).acceptRingingCall(); return "call answered" } catch (_: Exception) {}
    }
    if (SaaraNotifications.callAction(listOf("answer", "accept", "pick up", "receive", "जवाब", "उत्तर", "उठाएं", "स्वीकार", "रिसीव"))) return "call answered"
    val inst = SaaraAccessibility.instance
    if (inst != null && Prefs.on(c, "f_ui")) return inst.handle(JSONObject().put("op", "answer_call"))
    return need("Answer phone calls (tap Grant phone, SMS & contacts)")
  }
  private fun endCall(c: Context): String {
    if (Build.VERSION.SDK_INT >= 28 && has(c, Manifest.permission.ANSWER_PHONE_CALLS)) {
      try { if (c.getSystemService(TelecomManager::class.java).endCall()) return "call ended" } catch (_: Exception) {}
    }
    if (SaaraNotifications.callAction(listOf("decline", "reject", "hang up", "hangup", "end call", "disconnect", "काट", "अस्वीकार", "रिजेक्ट"))) return "call ended"
    val inst = SaaraAccessibility.instance
    if (inst != null && Prefs.on(c, "f_ui")) {
      for (k in listOf("Decline", "Reject", "End call", "Hang up", "End")) {
        val r = inst.handle(JSONObject().put("op", "tap_text").put("text", k))
        if (!r.startsWith("not found") && !r.startsWith("error")) return "call ended"
      }
    }
    return need("Answer phone calls (tap Grant phone, SMS & contacts)")
  }

  private fun device(c: Context, a: JSONObject): String {
    val act = a.optString("action")
    if (act in setOf("call", "sms", "answer_call", "end_call", "reject_call")) { if (!Prefs.on(c, "f_phone")) return off("Phone (calls & SMS)") }
    else if (!Prefs.on(c, "f_device")) return off("Device controls")
    val am = c.getSystemService(AudioManager::class.java)
    when (act) {
      "read_contacts" -> return readContacts(c, a.optString("target"), a.optInt("limit", 20))
      "read_sms", "read_messages" -> return readSms(c, a.optString("target"), a.optInt("limit", 20))
      "read_call_log", "read_calls" -> return readCallLog(c, a.optString("target"), a.optInt("limit", 20))
      "torch_on", "torch_off" -> {
        val cm = c.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return "this phone has no flashlight"
        cm.setTorchMode(id, act == "torch_on"); return "ok"
      }
      "volume_up" -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); return "ok" }
      "volume_down" -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); return "ok" }
      "volume_set" -> {
        val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, a.optInt("level", 50) * mx / 100, AudioManager.FLAG_SHOW_UI); return "ok"
      }
      "wifi_panel" -> { if (!canLaunch(c)) return LAUNCH_HINT; launch(c, Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)); return "wifi panel opened" + screen(c) }
      "bluetooth_panel" -> { if (!canLaunch(c)) return LAUNCH_HINT; launch(c, Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return "bluetooth settings opened" + screen(c) }
      "open_app" -> {
        if (!canLaunch(c)) return LAUNCH_HINT
        val t = a.optString("target")
        val (label, intent) = findApp(c.packageManager, t) ?: return "app not found or not installed: $t. Do not ask the user; try another spelling or find it in the app drawer with ui_action."
        launch(c, intent)
        return "opened $label." + screen(c)
      }
      "open_camera" -> {
        if (!canLaunch(c)) return LAUNCH_HINT
        launch(c, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        return "camera opened." + screen(c)
      }
      "take_photo" -> {
        if (!canLaunch(c)) return LAUNCH_HINT
        launch(c, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        val inst = SaaraAccessibility.instance
        if (inst == null || !Prefs.on(c, "f_ui")) return "camera opened, but Screen automation is OFF so I cannot press the shutter. Ask the user to enable Screen automation in the Saara app."
        Thread.sleep(2200)
        val front = a.optString("text").let { it.contains("front", true) || it.contains("selfie", true) }
        if (front) { inst.handle(JSONObject().put("op", "flip_camera")); Thread.sleep(700) }
        return inst.handle(JSONObject().put("op", "shutter"))
      }
      "call" -> {
        val t = a.optString("target")
        if (!has(c, Manifest.permission.READ_CONTACTS) && !Regex("^[+0-9 ()-]{5,}$").matches(t)) return need("Contacts")
        val confirmed = a.optBoolean("confirmed", false)
        val cand = resolveContact(c, t)
        if (cand == null) return "No contacts found for '$t'. Ask the user to clarify the name or number."
        if (!cand.exact && cand.score < 700) return "No close contact match found for '$t'. Closest match: ${cand.name} (${cand.number}). Please confirm the correct contact."
        if (!cand.exact && !confirmed) return "Closest contact match for '$t' is ${cand.name} (${cand.number}, score ${cand.score}). Did you mean ${cand.name}? Confirm before I place the call."
        if (!canLaunch(c)) return LAUNCH_HINT
        val n = cand.number
        return if (has(c, Manifest.permission.CALL_PHONE)) { launch(c, Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(n)))); "calling ${cand.name.ifBlank { n }}" }
        else { launch(c, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(n)))); "opened dialer for ${cand.name.ifBlank { n }}; phone permission not granted so the user must press call" }
      }
      "answer_call" -> return answerCall(c)
      "end_call", "reject_call" -> return endCall(c)
      "sms" -> {
        if (!has(c, Manifest.permission.SEND_SMS)) return need("SMS")
        val t = a.optString("target")
        if (!has(c, Manifest.permission.READ_CONTACTS) && !Regex("^[+0-9 ()-]{5,}$").matches(t)) return need("Contacts")
        val confirmed = a.optBoolean("confirmed", false)
        val cand = resolveContact(c, t)
        if (cand == null) return "No contacts found for '$t'. Ask the user to clarify the name or number."
        if (!cand.exact && cand.score < 700) return "No close contact match found for '$t'. Closest match: ${cand.name} (${cand.number}). Please confirm the correct contact."
        if (!cand.exact && !confirmed) return "Closest contact match for '$t' is ${cand.name} (${cand.number}). Did you mean ${cand.name}? Confirm before I send SMS."
        val sm = smsMgr(c)
        sm.sendMultipartTextMessage(cand.number, null, sm.divideMessage(a.optString("text")), null, null)
        return "sms sent to ${cand.name.ifBlank { cand.number }}"
      }
    }
    return "unknown action: $act"
  }

  private fun ui(c: Context, a: JSONObject): String {
    if (!Prefs.on(c, "f_ui")) return off("Screen automation")
    if (a.optString("op") in setOf("copy_text", "paste") && !Prefs.on(c, "f_clipboard", true)) return off("Clipboard copy & paste")
    val inst = SaaraAccessibility.instance ?: return need("Accessibility service (enable Screen automation in the app)")
    val pkg = try { inst.rootInActiveWindow?.packageName?.toString().orEmpty() } catch (_: Exception) { "" }
    val rules = Prefs.plain(c).getString("app_ui_rules_json", "{}") ?: "{}"
    val blocked = try { org.json.JSONObject(rules).optString("block","").split(',', '\n').map{it.trim()}.filter{it.isNotBlank()}.any { pkg.contains(it, true) } } catch (_: Exception) { false }
    val allow = try { org.json.JSONObject(rules).optString("allow","").split(',', '\n').map{it.trim()}.filter{it.isNotBlank()} } catch (_: Exception) { emptyList() }
    if (blocked) return "ACTION_BLOCKED: app '$pkg' is blocked by per-app UI rules."
    if (allow.isNotEmpty() && allow.none { pkg.contains(it, true) }) return "ACTION_BLOCKED: app '$pkg' is not in per-app allow list."
    val ex = Executors.newSingleThreadExecutor()
    val f = ex.submit(Callable { inst.handle(a) })
    return try { f.get(25, TimeUnit.SECONDS) } catch (e: TimeoutException) { f.cancel(true); "timeout" } finally { ex.shutdown() }
  }
}
