package com.saara.assistant

object UiActionCapability {
  data class ActionSpec(val op: String, val group: String, val description: String)

  val actions: List<ActionSpec> = listOf(
    ActionSpec("dump_ui","inspect","Dump visible UI tree with numbered targets and bounds"),
    ActionSpec("dump_small","inspect","Small UI dump"),
    ActionSpec("hit_map","inspect","Unified hit-map with bounds/occlusion/offscreen/safe-zone"),
    ActionSpec("markers_show","inspect","Show live numbered overlay markers"),
    ActionSpec("markers_hide","inspect","Hide live numbered overlay markers"),
    ActionSpec("list_fields","inspect","List editable fields with labels/hints/bounds"),
    ActionSpec("find_text","inspect","Find text on screen with scroll-to-find"),
    ActionSpec("dismiss_popup","recovery","Dismiss common popup/banner dialogs"),
    ActionSpec("tap_text","tap","Tap by visible text/desc"),
    ActionSpec("tap_id","tap","Tap by resource id"),
    ActionSpec("tap_xy","tap","Tap exact coordinates; supports count/interval_ms/hold_ms"),
    ActionSpec("tap_key","tap","Tap keyboard key"),
    ActionSpec("double_tap","tap","Double tap text or coordinates"),
    ActionSpec("multi_tap","tap","Multi tap coordinates"),
    ActionSpec("long_press","gesture","Long press text or coordinates with duration_ms"),
    ActionSpec("swipe","gesture","Swipe/drag by direction or coordinates; speed/duration supported"),
    ActionSpec("drag","gesture","Drag from x,y to x2,y2"),
    ActionSpec("fling","gesture","Momentum fling by direction or coordinates"),
    ActionSpec("draw","gesture","Draw path points"),
    ActionSpec("gesture_path","gesture","Draw gesture path points"),
    ActionSpec("pinch","gesture","Two-finger pinch in/out"),
    ActionSpec("multi_touch","gesture","Two-finger multi-touch gesture"),
    ActionSpec("multi_chord","gesture","Simultaneous 2-5 point chord touch"),
    ActionSpec("double_tap_drag_zoom","gesture","One-handed zoom by double tap and drag"),
    ActionSpec("rotate_gesture","gesture","Two-finger rotate/twist"),
    ActionSpec("touch_down","gesture","Start hold touch at coordinates"),
    ActionSpec("hold_frame","gesture","Continue/check held touch across frames"),
    ActionSpec("touch_up","gesture","Release held touch"),
    ActionSpec("edge_swipe","gesture","Swipe from screen edge"),
    ActionSpec("stylus_gesture","gesture","Stylus-like path gesture"),
    ActionSpec("slider_drag","gesture","Drag slider by bounds or coordinates"),
    ActionSpec("type","text","Type into targeted field with validation"),
    ActionSpec("clear_text","text","Clear targeted field"),
    ActionSpec("select_all","text","Select all in targeted field"),
    ActionSpec("copy_text","text","Copy from targeted field"),
    ActionSpec("paste","text","Paste into targeted field"),
    ActionSpec("enter","text","Press enter/submit"),
    ActionSpec("wait","wait","Wait fixed ms"),
    ActionSpec("wait_text","wait","Wait for text to appear"),
    ActionSpec("scroll_down","scroll","Scroll down/container-aware"),
    ActionSpec("scroll_up","scroll","Scroll up/container-aware"),
    ActionSpec("back","system","Global back"),
    ActionSpec("home","system","Global home"),
    ActionSpec("recents","system","Recent apps"),
    ActionSpec("notifications","system","Open notifications"),
    ActionSpec("quick_settings","system","Open quick settings"),
    ActionSpec("screenshot","system","Take screenshot (supported devices)"),
    ActionSpec("split_screen","system","Toggle split screen (supported devices)"),
    ActionSpec("shutter","camera","Camera shutter"),
    ActionSpec("flip_camera","camera","Flip camera"),
    ActionSpec("answer_call","call","Answer call UI"),
  )

  fun forPrompt(): String {
    return buildString {
      append("UI ACTION CAPABILITIES (real, supported only):\n")
      actions.groupBy { it.group }.forEach { (g, items) ->
        append("- ").append(g).append(": ").append(items.joinToString(", ") { it.op }).append('\n')
      }
      append("Rules: never invent unsupported ops. Verify with state_changed/screen dump after actions. Use dry_run=true for preview.")
    }
  }

  enum class ContextKind { MAP, FEED, FORM, GAME, INTERRUPT, GENERIC }

  fun detectContext(goal: String, screenText: String): ContextKind {
    val g = (goal + " " + screenText).lowercase()
    return when {
      listOf("captcha","otp","2fa","login","sign in","password","flag_secure","permission","allow","cookie").any { g.contains(it) } -> ContextKind.INTERRUPT
      listOf("map","zoom","pinch","rotate","location","canvas").any { g.contains(it) } -> ContextKind.MAP
      listOf("game","tap fast","hold","joystick","shoot","jump").any { g.contains(it) } -> ContextKind.GAME
      listOf("form","field","name","email","phone","address","amount","submit","type","fill").any { g.contains(it) } -> ContextKind.FORM
      listOf("feed","scroll","list","post","reel","timeline","portal","results").any { g.contains(it) } -> ContextKind.FEED
      else -> ContextKind.GENERIC
    }
  }

  fun suggest(goal: String, screenText: String): List<String> {
    return when (detectContext(goal, screenText)) {
      ContextKind.MAP -> listOf("pinch","double_tap_drag_zoom","rotate_gesture","drag","tap_xy","dump_ui")
      ContextKind.FEED -> listOf("scroll_down","scroll_up","fling","find_text","tap_text","dismiss_popup","dump_ui")
      ContextKind.FORM -> listOf("list_fields","tap_text","type","select_all","copy_text","paste","enter","wait_text")
      ContextKind.GAME -> listOf("tap_xy","multi_tap","touch_down","hold_frame","touch_up","multi_chord","swipe","fling")
      ContextKind.INTERRUPT -> listOf("dismiss_popup","wait_text","dump_ui","back")
      ContextKind.GENERIC -> listOf("dump_ui","find_text","tap_text","tap_xy","scroll_down")
    }
  }
}
