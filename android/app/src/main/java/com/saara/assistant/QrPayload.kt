package com.saara.assistant

object QrPayload {
  enum class Kind { UPI_PAYMENT, URL, CONTACT, WIFI, STRUCTURED, APP_DEEPLINK, BARCODE_ID, TEXT }

  fun classify(raw: String): Kind {
    val v = raw.trim()
    val lower = v.lowercase()
    return when {
      lower.startsWith("upi://") || lower.startsWith("tez://upi/") || (lower.startsWith("upi") && lower.contains("pa=")) -> Kind.UPI_PAYMENT
      lower.startsWith("http://") || lower.startsWith("https://") -> Kind.URL
      lower.startsWith("mailto:") || lower.startsWith("tel:") || lower.startsWith("smsto:") || lower.startsWith("sms:") || lower.startsWith("geo:") -> Kind.APP_DEEPLINK
      lower.startsWith("wifi:") -> Kind.WIFI
      lower.startsWith("mecard:") || lower.startsWith("begin:vcard") -> Kind.CONTACT
      lower.startsWith("intent:") || lower.contains("://") -> Kind.APP_DEEPLINK
      v.matches(Regex("^[0-9A-Za-z\\-_.]{8,}$")) && !v.contains(' ') -> Kind.BARCODE_ID
      else -> Kind.TEXT
    }
  }

  fun actionSummary(kind: Kind, raw: String): String {
    return when (kind) {
      Kind.UPI_PAYMENT -> "confirmation_required:open_upi_app|copy|cancel"
      Kind.URL -> "open_browser|copy_link|dismiss"
      Kind.CONTACT, Kind.WIFI, Kind.STRUCTURED, Kind.APP_DEEPLINK -> "type_action_with_confirmation|copy|dismiss"
      Kind.BARCODE_ID, Kind.TEXT -> "extract_text_only|copy"
    }
  }
}
