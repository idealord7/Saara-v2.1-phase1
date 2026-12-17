package com.saara.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

object GuideIngestor {
  data class Draft(
    val title: String,
    val sourceType: String,
    val sourceUri: String,
    val summary: String,
    val steps: List<String>,
    val extractedText: String,
    val warnings: List<String> = emptyList()
  ) {
    fun stepsJson(): String = JSONArray().also { arr -> steps.forEach { arr.put(it) } }.toString()
  }

  fun isVideoUrl(url: String): Boolean {
    val u = url.lowercase(Locale.ROOT)
    return listOf("youtube.com/watch", "youtu.be/", "youtube.com/shorts/", "instagram.com/reel/", "instagram.com/p/", "instagram.com/tv/", "tiktok.com/", "vimeo.com/", "dailymotion.com/").any { u.contains(it) }
  }

  fun isWebUrl(text: String): Boolean = Regex("""^https?://\S+$""", RegexOption.IGNORE_CASE).matches(text.trim())

  fun detectSourceType(uri: Uri, mime: String?, name: String?): String {
    val m = (mime ?: "").lowercase(Locale.ROOT)
    val n = (name ?: uri.lastPathSegment ?: "").lowercase(Locale.ROOT)
    return when {
      m.startsWith("image/") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".heic") -> "image"
      m == "application/pdf" || n.endsWith(".pdf") -> "pdf"
      m.startsWith("text/") || n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".csv") || n.endsWith(".json") || n.endsWith(".xml") || n.endsWith(".html") || n.endsWith(".htm") -> "file"
      else -> "file"
    }
  }

  fun displayName(c: Context, uri: Uri): String {
    return try {
      c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
        if (cur.moveToFirst()) cur.getString(0) ?: "" else ""
      } ?: ""
    } catch (_: Exception) { "" }
  }

  fun ingestUri(c: Context, uri: Uri, mimeHint: String? = null, userNote: String = ""): Draft {
    val mime = mimeHint ?: try { c.contentResolver.getType(uri) } catch (_: Exception) { null }
    val name = displayName(c, uri)
    val type = detectSourceType(uri, mime, name)
    return when (type) {
      "image" -> ingestImage(c, uri, name, userNote)
      "pdf" -> ingestPdf(c, uri, name, userNote)
      else -> ingestFile(c, uri, name, mime, userNote)
    }
  }

  fun ingestUrl(c: Context, url: String, userNote: String = ""): Draft {
    val clean = url.trim()
    return if (isVideoUrl(clean)) ingestVideoUrl(c, clean, userNote) else ingestWebUrl(c, clean, userNote)
  }

  private fun ingestImage(c: Context, uri: Uri, name: String, userNote: String): Draft {
    val b64 = readImageB64(c, uri, 1400) ?: throw RuntimeException("Could not read image")
    val prompt = buildExtractPrompt("image/screenshot", name.ifBlank { uri.lastPathSegment ?: "image" }, userNote,
      "Extract any instructions, tutorial steps, form-filling guide, workflow, rules, or actionable information visible in this image. If it is a UI screenshot, describe the exact UI steps/buttons/fields in order.")
    val raw = ScreenAnalyzer.geminiVisionBlocking(c, prompt, b64)
    return parseStructured(raw, "image", uri.toString(), name.ifBlank { "Image guide" })
  }

  private fun ingestPdf(c: Context, uri: Uri, name: String, userNote: String): Draft {
    val warnings = mutableListOf<String>()
    val pages = renderPdfPages(c, uri, maxPages = 6, maxDim = 1280)
    if (pages.isEmpty()) {
      // Try plain text read as fallback (some providers)
      val text = tryReadText(c, uri, 120000)
      if (text.isNotBlank()) return structureText(c, "pdf", uri.toString(), name.ifBlank { "PDF guide" }, text, userNote, warnings)
      throw RuntimeException("Could not read PDF. The file may be locked, corrupted, or unsupported.")
    }
    // Analyze pages (first page with full prompt, others as continuation) - batch up to 4 images by combining textually? 
    // Gemini generateContent supports one inline image in our current wrapper; do per-page extraction then merge.
    val pageTexts = mutableListOf<String>()
    val limit = minOf(pages.size, 4) // keep latency/cost reasonable
    for (i in 0 until limit) {
      val b64 = bitmapToB64(pages[i], 80)
      val prompt = buildExtractPrompt("PDF page ${i + 1} of ${pages.size}", name.ifBlank { "PDF" }, userNote,
        "Extract instructions/steps/rules/field mappings from this PDF page. Keep order. If no instructions, extract key actionable information.")
      val raw = ScreenAnalyzer.geminiVisionBlocking(c, prompt, b64)
      if (raw.isNotBlank()) pageTexts.add("Page ${i + 1}:\n${raw.take(3000)}")
    }
    if (pages.size > limit) warnings.add("Only the first $limit of ${pages.size} PDF pages were analyzed. Share key pages/screenshots if important steps are later.")
    val merged = pageTexts.joinToString("\n\n").take(14000)
    if (merged.isBlank()) throw RuntimeException("No readable content was extracted from this PDF.")
    return structureText(c, "pdf", uri.toString(), name.ifBlank { "PDF guide" }, merged, userNote, warnings)
  }

  private fun ingestFile(c: Context, uri: Uri, name: String, mime: String?, userNote: String): Draft {
    val text = tryReadText(c, uri, 160000)
    if (text.isBlank()) throw RuntimeException("This file type is not readable as text. Supported directly: text/CSV/JSON/XML/HTML/MD, images, PDFs. For other files, share a screenshot or paste the instructions.")
    return structureText(c, "file", uri.toString(), name.ifBlank { "File guide" }, text, userNote, emptyList())
  }

  private fun ingestWebUrl(c: Context, url: String, userNote: String): Draft {
    val fetched = Tools.fetchUrlText(url)
    if (fetched.startsWith("error:")) throw RuntimeException(fetched)
    val content = fetched.removePrefix("Fetched from $url").trim().take(14000)
    val warnings = mutableListOf<String>()
    if (content.contains("enable javascript", true) || content.length < 120) warnings.add("The page may require JavaScript/login or had limited readable content. If steps are missing, share a screenshot or paste the guide.")
    return structureText(c, "url", url, titleFromUrl(url), content, userNote, warnings)
  }

  private fun ingestVideoUrl(c: Context, url: String, userNote: String): Draft {
    val warnings = mutableListOf<String>()
    val meta = StringBuilder()
    val lower = url.lowercase(Locale.ROOT)
    // YouTube oEmbed metadata (public)
    if (lower.contains("youtube.com") || lower.contains("youtu.be")) {
      val oembed = "https://www.youtube.com/oembed?url=" + Uri.encode(url) + "&format=json"
      val o = Tools.fetchUrlText(oembed)
      if (!o.startsWith("error:")) meta.append("YouTube oEmbed:\n").append(o.take(4000)).append("\n\n")
      else warnings.add("YouTube oEmbed metadata could not be fetched (${o.take(120)}).")
    }
    // Fetch page content/description
    val page = Tools.fetchUrlText(url)
    if (!page.startsWith("error:")) {
      meta.append("Page content:\n").append(page.take(9000))
    } else {
      warnings.add("Video page content could not be fetched: ${page.removePrefix("error:").trim()}")
    }
    val hasUseful = meta.contains("description", true) || meta.contains("transcript", true) || meta.contains("step", true)
    if (!hasUseful) {
      warnings.add("Captions/transcript were not directly accessible from this video link. I did not guess the steps.")
    }
    val text = if (meta.isBlank()) "Video URL: $url\nNo metadata/transcript could be read." else meta.toString().take(14000)
    val draft = structureText(c, "video_url", url, titleFromUrl(url), text, userNote, warnings, video = true)
    // If no real steps were extracted, make the limitation explicit in summary.
    if (draft.steps.isEmpty() || (draft.steps.size == 1 && draft.steps[0].contains("could not", true))) {
      return draft.copy(
        summary = (draft.summary.ifBlank { "Video link saved." } + " Captions/transcript not directly accessible; provide a transcript, screenshots, or summary for exact steps.").trim(),
        steps = draft.steps.ifEmpty { listOf("Open the video and obtain captions/transcript or key screenshots.", "Share the transcript/screenshots with Saara and ask to learn the guide.", "Then ask Saara to follow the learned steps.") },
        warnings = (draft.warnings + "Transcript/captions not fully accessible; steps may be incomplete.").distinct()
      )
    }
    return draft
  }

  private fun structureText(c: Context, sourceType: String, sourceUri: String, titleHint: String, text: String, userNote: String, warnings: List<String>, video: Boolean = false): Draft {
    val prompt = """
You are extracting a reusable guide/workflow for a mobile assistant named Saara.
Return ONLY valid JSON with this shape:
{"title":"short title","summary":"1-3 sentence summary","steps":["step 1","step 2"],"extracted_text":"concise key details/rules/fields"}
Rules:
- steps must be actionable, ordered, and faithful to the source.
- Do NOT invent missing steps.
- If the source is a video link/page without accessible transcript/captions, say so in summary and return steps as an empty array or only clearly-supported steps.
- Keep extracted_text concise but include important fields/rules/values.
- If content is not a guide, still extract useful actionable info as steps when possible.
Source type: $sourceType
Title hint: $titleHint
User note: ${userNote.ifBlank { "(none)" }}
Source:
${text.take(12000)}
""".trim()
    val raw = try {
      ModelRouter.generateContentWithFallback(c, ModelTask.COMPLEX, prompt, temperature = 0.1, maxOutputTokens = 1400).text
    } catch (e: Exception) {
      // Fallback: store raw extracted text as a single-step/note guide.
      val fallbackSummary = "Extracted content saved from $sourceType source. Structuring failed: ${e.message?.take(120)}"
      return Draft(titleHint.ifBlank { "Learned guide" }, sourceType, sourceUri, fallbackSummary,
        extractLooseSteps(text), text.take(8000), warnings + "Automatic structuring failed; saved extracted text.")
    }
    return parseStructured(raw, sourceType, sourceUri, titleHint, warnings, video)
  }

  private fun parseStructured(raw: String, sourceType: String, sourceUri: String, titleHint: String, warnings: List<String> = emptyList(), video: Boolean = false): Draft {
    val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    return try {
      val obj = JSONObject(cleaned)
      val title = obj.optString("title").trim().ifBlank { titleHint.ifBlank { "Learned guide" } }.take(160)
      val summary = obj.optString("summary").trim().take(1000)
      val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
      val steps = (0 until stepsArr.length()).mapNotNull { i ->
        val v = stepsArr.opt(i)
        when (v) {
          is String -> v.trim().takeIf { it.isNotBlank() }
          is JSONObject -> listOf(v.optString("step"), v.optString("text"), v.optString("action"), v.optString("detail")).firstOrNull { it.isNotBlank() }?.trim()
          else -> v?.toString()?.trim()
        }
      }.filter { it.isNotBlank() }.take(40)
      val extracted = obj.optString("extracted_text").trim().ifBlank { obj.optString("notes").trim() }.take(12000)
      Draft(title, sourceType, sourceUri, summary, steps, extracted, warnings)
    } catch (_: Exception) {
      // Not JSON; treat as plain text.
      val steps = extractLooseSteps(cleaned)
      Draft(titleHint.ifBlank { "Learned guide" }, sourceType, sourceUri, cleaned.lineSequence().firstOrNull { it.isNotBlank() }?.take(220) ?: "", steps, cleaned.take(8000), warnings)
    }
  }

  private fun extractLooseSteps(text: String): List<String> {
    val lines = text.lines().map { it.trim() }
      .map { it.removePrefix("- ").removePrefix("* ").replace(Regex("^\\d+[.)]\\s*"), "").trim() }
      .filter { it.length in 4..280 }
    val numbered = lines.filter { it.isNotBlank() }
    return if (numbered.size >= 2) numbered.take(30) else emptyList()
  }

  private fun buildExtractPrompt(kind: String, name: String, userNote: String, extra: String): String = """
You are extracting a reusable guide/workflow for a mobile assistant named Saara.
Source kind: $kind
Name: $name
User note: ${userNote.ifBlank { "(none)" }}
$extra

Return ONLY valid JSON:
{"title":"short title","summary":"1-3 sentence summary","steps":["step 1","step 2"],"extracted_text":"concise key details/rules/fields"}
Do not invent missing steps. Keep it faithful and actionable.
""".trim()

  private fun readImageB64(c: Context, uri: Uri, maxDim: Int): String? {
    val bytes = c.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val scaled = scaleBmp(bmp, maxDim)
    return bitmapToB64(scaled, 80)
  }

  private fun bitmapToB64(bmp: Bitmap, quality: Int): String {
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
  }

  private fun scaleBmp(bmp: Bitmap, maxDim: Int): Bitmap {
    val m = maxOf(bmp.width, bmp.height)
    if (m <= maxDim) return bmp
    val s = maxDim.toFloat() / m.toFloat()
    return Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
  }

  private fun renderPdfPages(c: Context, uri: Uri, maxPages: Int, maxDim: Int): List<Bitmap> {
    val out = mutableListOf<Bitmap>()
    var pfd: ParcelFileDescriptor? = null
    var renderer: PdfRenderer? = null
    try {
      pfd = c.contentResolver.openFileDescriptor(uri, "r") ?: return emptyList()
      renderer = PdfRenderer(pfd)
      val count = minOf(renderer.pageCount, maxPages)
      for (i in 0 until count) {
        val page = renderer.openPage(i)
        val scale = maxDim.toFloat() / maxOf(page.width, page.height).toFloat()
        val w = (page.width * scale).toInt().coerceAtLeast(320)
        val h = (page.height * scale).toInt().coerceAtLeast(320)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // white background for transparent PDFs
        android.graphics.Canvas(bmp).drawColor(android.graphics.Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        page.close()
        out.add(bmp)
      }
    } catch (_: Exception) {
      // return what we got
    } finally {
      try { renderer?.close() } catch (_: Exception) {}
      try { pfd?.close() } catch (_: Exception) {}
    }
    return out
  }

  private fun tryReadText(c: Context, uri: Uri, maxChars: Int): String {
    return try {
      c.contentResolver.openInputStream(uri)?.use { ins ->
        val bytes = ins.readBytes().take(maxChars + 1024).toByteArray()
        val s = bytes.toString(Charsets.UTF_8)
        // if looks binary, reject
        val control = s.count { ch -> ch.code < 32 && ch != '\n' && ch != '\r' && ch != '\t' }
        if (s.isNotEmpty() && control.toDouble() / s.length.toDouble() > 0.02) "" else s.take(maxChars)
      } ?: ""
    } catch (_: Exception) { "" }
  }

  private fun titleFromUrl(url: String): String {
    return try {
      val u = Uri.parse(url)
      val host = (u.host ?: "").removePrefix("www.")
      val last = u.lastPathSegment?.takeIf { it.isNotBlank() && it.length < 60 } ?: ""
      listOf(host, last).filter { it.isNotBlank() }.joinToString(" / ").ifBlank { "Web guide" }
    } catch (_: Exception) { "Web guide" }
  }
}
