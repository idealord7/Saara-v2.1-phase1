package com.saara.assistant

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object ScreenCodeScanner {
  data class CodeResult(
    val format: String,
    val rawValue: String,
    val valueType: String,
    val bounds: Rect?,
    val payloadKind: String
  )

  fun scanBitmap(bitmap: Bitmap, mode: String = "one_shot"): List<CodeResult> {
    // One-shot only. No callbacks/loops retained.
    val results = LinkedHashMap<String, CodeResult>()
    fun addAll(list: List<CodeResult>) {
      for (r in list) {
        val key = "${r.format}|${r.rawValue}|${r.bounds?.flattenToString() ?: ""}"
        if (r.rawValue.isNotBlank()) results[key] = r
      }
    }
    addAll(scanOnce(bitmap))
    if (results.isEmpty() && mode != "single_pass") {
      // bounded multi-pass crop fallback
      val w = bitmap.width; val h = bitmap.height
      val crops = listOf(
        Rect(0, 0, w, h),
        Rect(0, 0, w, (h * 0.6f).toInt().coerceAtLeast(1)),
        Rect(0, (h * 0.2f).toInt(), w, (h * 0.8f).toInt().coerceAtMost(h)),
        Rect((w * 0.1f).toInt(), (h * 0.1f).toInt(), (w * 0.9f).toInt().coerceAtMost(w), (h * 0.9f).toInt().coerceAtMost(h)),
        Rect((w * 0.2f).toInt(), (h * 0.2f).toInt(), (w * 0.8f).toInt().coerceAtMost(w), (h * 0.8f).toInt().coerceAtMost(h))
      )
      for (r in crops) {
        val safe = Rect(r.left.coerceIn(0,w-1), r.top.coerceIn(0,h-1), r.right.coerceIn(r.left+1,w), r.bottom.coerceIn(r.top+1,h))
        if (safe.width() < 80 || safe.height() < 80) continue
        val crop = try { Bitmap.createBitmap(bitmap, safe.left, safe.top, safe.width(), safe.height()) } catch (_: Exception) { null } ?: continue
        try { addAll(scanOnce(crop)) } finally { if (crop != bitmap) try { crop.recycle() } catch (_: Exception) {} }
        if (results.isNotEmpty()) break
      }
    }
    return results.values.toList()
  }

  private fun scanOnce(bitmap: Bitmap): List<CodeResult> {
    val latch = CountDownLatch(1)
    val out = ArrayList<CodeResult>()
    try {
      val scanner = BarcodeScanning.getClient()
      val image = InputImage.fromBitmap(bitmap, 0)
      scanner.process(image)
        .addOnSuccessListener { barcodes ->
          for (b in barcodes) {
            val raw = b.rawValue?.trim().orEmpty()
            if (raw.isBlank()) continue
            out.add(CodeResult(
              format = formatName(b.format),
              rawValue = raw,
              valueType = valueTypeName(b.valueType),
              bounds = b.boundingBox,
              payloadKind = classify(raw, b.valueType)
            ))
          }
        }
        .addOnFailureListener { _ -> }
        .addOnCompleteListener { try { scanner.close() } catch (_: Exception) {}; latch.countDown() }
      latch.await(5, TimeUnit.SECONDS)
    } catch (_: Exception) {
      // no scan; return empty
    }
    return out
  }

  fun classify(raw: String, valueType: Int = -1): String {
    val byRaw = QrPayload.classify(raw).name
    if (byRaw != "TEXT") return byRaw
    return when (valueType) {
      Barcode.TYPE_WIFI -> "WIFI"
      Barcode.TYPE_URL -> "URL"
      Barcode.TYPE_CONTACT_INFO -> "CONTACT"
      Barcode.TYPE_EMAIL, Barcode.TYPE_PHONE, Barcode.TYPE_SMS, Barcode.TYPE_GEO, Barcode.TYPE_CALENDAR_EVENT, Barcode.TYPE_DRIVER_LICENSE -> "STRUCTURED"
      else -> byRaw
    }
  }

  private fun structuredKind(valueType: Int): String = when (valueType) {
    Barcode.TYPE_WIFI -> "WIFI"
    Barcode.TYPE_URL -> "URL"
    Barcode.TYPE_CONTACT_INFO -> "CONTACT"
    Barcode.TYPE_EMAIL, Barcode.TYPE_PHONE, Barcode.TYPE_SMS, Barcode.TYPE_GEO, Barcode.TYPE_CALENDAR_EVENT, Barcode.TYPE_DRIVER_LICENSE -> "STRUCTURED"
    else -> "TEXT"
  }

  private fun formatName(format: Int): String = when (format) {
    Barcode.FORMAT_QR_CODE -> "QR_CODE"
    Barcode.FORMAT_AZTEC -> "AZTEC"
    Barcode.FORMAT_DATA_MATRIX -> "DATA_MATRIX"
    Barcode.FORMAT_PDF417 -> "PDF417"
    Barcode.FORMAT_CODE_128 -> "CODE_128"
    Barcode.FORMAT_CODE_39 -> "CODE_39"
    Barcode.FORMAT_CODE_93 -> "CODE_93"
    Barcode.FORMAT_CODABAR -> "CODABAR"
    Barcode.FORMAT_EAN_13 -> "EAN_13"
    Barcode.FORMAT_EAN_8 -> "EAN_8"
    Barcode.FORMAT_ITF -> "ITF"
    Barcode.FORMAT_UPC_A -> "UPC_A"
    Barcode.FORMAT_UPC_E -> "UPC_E"
    else -> "UNKNOWN"
  }

  private fun valueTypeName(valueType: Int): String = when (valueType) {
    Barcode.TYPE_URL -> "URL"
    Barcode.TYPE_WIFI -> "WIFI"
    Barcode.TYPE_TEXT -> "TEXT"
    Barcode.TYPE_CONTACT_INFO -> "CONTACT"
    Barcode.TYPE_EMAIL -> "EMAIL"
    Barcode.TYPE_PHONE -> "PHONE"
    Barcode.TYPE_SMS -> "SMS"
    Barcode.TYPE_GEO -> "GEO"
    Barcode.TYPE_CALENDAR_EVENT -> "CALENDAR"
    Barcode.TYPE_DRIVER_LICENSE -> "DRIVER_LICENSE"
    Barcode.TYPE_ISBN -> "ISBN"
    Barcode.TYPE_PRODUCT -> "PRODUCT"
    else -> "UNKNOWN"
  }

  fun toJson(results: List<CodeResult>): String {
    val arr = JSONArray()
    results.forEach { r ->
      val b = r.bounds
      arr.put(JSONObject()
        .put("format", r.format)
        .put("rawValue", r.rawValue)
        .put("valueType", r.valueType)
        .put("payloadKind", r.payloadKind)
        .put("bounds", if (b == null) JSONObject.NULL else JSONObject().put("l", b.left).put("t", b.top).put("r", b.right).put("b", b.bottom)))
    }
    return arr.toString()
  }
}
