package com.saara.assistant

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Transparent helper for screen-capture permission and on-demand screen context capture. */
class ScreenAskActivity : Activity() {
  @Suppress("DEPRECATION")
  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    Bus.init(this)
    val auto = intent?.getBooleanExtra("auto", false) == true
    val mode = intent?.getStringExtra("mode") ?: "share" // share | capture | ocr
    try {
      if (mode == "share" && Bus.screenOn) {
        finish(); overridePendingTransition(0, 0)
        return
      }
      val vs = VoiceService.instance
      if (vs != null && vs.hasCachedScreenPermission()) {
        // Reuse already-granted session permission; avoid repeated system popup.
        val code = vs.cachedScreenPermCode()
        val data = vs.cachedScreenPermData()
        if (code != 0 && data != null) {
          dispatch(code, data, mode, auto, reused = true)
          finish(); overridePendingTransition(0, 0)
          return
        }
      }
      val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
      startActivityForResult(mpm.createScreenCaptureIntent(), 10)
    } catch (t: Throwable) {
      Crash.save(this, t, "ScreenAskActivity.request")
      Bus.add("system", "Screen sharing could not start: ${t.message}", true)
      finish()
    }
  }

  private fun dispatch(code: Int, data: Intent, mode: String, auto: Boolean, reused: Boolean) {
    when (mode) {
      "capture", "ocr" -> {
        if (!reused) Bus.add("system", if (mode == "ocr") "Capturing screen for OCR…" else "Capturing screen context…", true)
        startService(Intent(this, VoiceService::class.java).setAction("SCREEN_CAPTURE").putExtra("code", code).putExtra("data", data).putExtra("mode", mode))
      }
      else -> {
        if (!reused) Bus.add("system", if (auto) "Screen sharing allowed for this task. Starting live frames…" else "Screen sharing allowed. Starting live frames…", true)
        startService(Intent(this, VoiceService::class.java).setAction("SCREEN_START").putExtra("code", code).putExtra("data", data).putExtra("auto", auto))
      }
    }
  }

  @Suppress("DEPRECATION")
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    super.onActivityResult(requestCode, resultCode, data)
    if (requestCode == 10) {
      val auto = intent?.getBooleanExtra("auto", false) == true
      val mode = intent?.getStringExtra("mode") ?: "share" // share | capture | ocr
      if (resultCode == RESULT_OK && data != null) {
        VoiceService.instance?.cacheScreenPermission(resultCode, data)
        dispatch(resultCode, data, mode, auto, reused = false)
      } else {
        Bus.add("system", "Screen sharing/capture was not allowed.", true)
      }
    }
    finish()
    overridePendingTransition(0, 0)
  }
}
