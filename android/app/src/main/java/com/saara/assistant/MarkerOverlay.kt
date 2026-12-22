package com.saara.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import org.json.JSONArray

class MarkerOverlay(private val c: Context) {
  data class Marker(val i: Int, val l: Int, val t: Int, val r: Int, val b: Int)

  private class MarkerView(ctx: Context) : View(ctx) {
    var markers: List<Marker> = emptyList()
    private val box = Paint().apply { color = 0x55FF3B30.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f }
    private val fill = Paint().apply { color = 0xCC1A73E8.toInt(); style = Paint.Style.FILL }
    private val txt = Paint().apply { color = Color.WHITE; textSize = 28f; isAntiAlias = true }
    override fun onDraw(canvas: Canvas) {
      super.onDraw(canvas)
      markers.forEach { m ->
        canvas.drawRect(m.l.toFloat(), m.t.toFloat(), m.r.toFloat(), m.b.toFloat(), box)
        val cx = m.l + 18f; val cy = m.t + 24f
        canvas.drawCircle(cx, cy, 18f, fill)
        canvas.drawText(m.i.toString(), cx - 8f, cy + 8f, txt)
      }
    }
  }

  private val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
  private var v: MarkerView? = null

  fun show(markers: List<Marker>) {
    if (!Settings.canDrawOverlays(c)) return
    if (!(Prefs.on(c, "f_marker_overlay", false) || Prefs.on(c, "markers_show", false))) { hide(); return }
    val view = v ?: MarkerView(c).also {
      val lp = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
      )
      try { wm.addView(it, lp); v = it } catch (_: Exception) { return }
    }
    view.markers = markers.take(40)
    view.invalidate()
  }

  fun hide() {
    v?.let { try { wm.removeView(it) } catch (_: Exception) {} }
    v = null
  }

  companion object {
    fun fromDumpJson(arr: JSONArray): List<Marker> {
      val out = ArrayList<Marker>()
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val b = o.optString("b")
        val parts = b.split(',')
        if (parts.size != 4) continue
        val l = parts[0].toIntOrNull() ?: continue
        val t = parts[1].toIntOrNull() ?: continue
        val r = parts[2].toIntOrNull() ?: continue
        val bb = parts[3].toIntOrNull() ?: continue
        out.add(Marker(o.optInt("i", i), l, t, r, bb))
      }
      return out
    }
  }
}
