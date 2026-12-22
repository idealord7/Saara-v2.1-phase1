package com.saara.assistant

import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue

data class BrowserCommand(
  val id: String = "bc_" + System.currentTimeMillis() + "_" + (0..999).random(),
  val action: String,
  val args: JSONObject = JSONObject(),
  val createdMs: Long = System.currentTimeMillis()
)

object BrowserControl {
  private val queue = ConcurrentLinkedQueue<BrowserCommand>()
  @Volatile private var lastResult: String = "no browser command result"
  @Volatile private var lastUrl: String = ""
  @Volatile private var lastTitle: String = ""

  fun enqueue(action: String, args: JSONObject = JSONObject()): String {
    val cmd = BrowserCommand(action = action, args = args)
    queue.add(cmd)
    while (queue.size > 20) queue.poll()
    return cmd.id
  }

  fun poll(): BrowserCommand? = queue.poll()
  fun peek(): BrowserCommand? = queue.peek()
  fun hasPending(): Boolean = queue.isNotEmpty()

  fun setResult(result: String) { lastResult = result.take(4000) }
  fun getResult(): String = lastResult

  fun setPage(url: String, title: String) { lastUrl = url; lastTitle = title.take(200) }
  fun pageUrl(): String = lastUrl
  fun pageTitle(): String = lastTitle
}
