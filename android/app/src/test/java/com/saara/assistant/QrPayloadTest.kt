package com.saara.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayloadTest {
  @Test
  fun routesUpiPayment() {
    val kind = QrPayload.classify("upi://pay?pa=shop@upi&pn=Shop&am=199.50")
    assertEquals(QrPayload.Kind.UPI_PAYMENT, kind)
    val action = QrPayload.actionSummary(kind, "upi://pay?pa=shop@upi&pn=Shop&am=199.50")
    assertTrue(action.contains("confirmation_required"))
    assertTrue(action.contains("open_upi_app"))
  }

  @Test
  fun routesUrl() {
    val kind = QrPayload.classify("https://example.com/path?q=1")
    assertEquals(QrPayload.Kind.URL, kind)
    assertEquals("open_browser|copy_link|dismiss", QrPayload.actionSummary(kind, "https://example.com/path?q=1"))
  }

  @Test
  fun routesPlainTextOnly() {
    val kind = QrPayload.classify("Hello world this is plain text")
    assertEquals(QrPayload.Kind.TEXT, kind)
    assertEquals("extract_text_only|copy", QrPayload.actionSummary(kind, "Hello world"))
  }

  @Test
  fun routesWifiAndBarcodeId() {
    assertEquals(QrPayload.Kind.WIFI, QrPayload.classify("WIFI:T:WPA;S:MyNet;P:pass;;"))
    assertEquals(QrPayload.Kind.BARCODE_ID, QrPayload.classify("ABC123456789"))
  }
}
