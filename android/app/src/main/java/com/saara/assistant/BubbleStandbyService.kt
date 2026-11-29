package com.saara.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings

/**
 * Ultra-low-power standby: only the floating bubble is visible.
 * No mic/camera/wake/network/screen/call listeners run here.
 */
class BubbleStandbyService : Service() {
  companion object {
    const val ACTION_STOP_STANDBY = "STOP_STANDBY"
    @Volatile var instance: BubbleStandbyService? = null

    fun start(c: Context) {
      if (Bus.assistantOn) return
      if (!Settings.canDrawOverlays(c)) return
      try {
        val i = Intent(c, BubbleStandbyService::class.java)
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
      } catch (_: Exception) {}
    }

    fun stop(c: Context) {
      try { c.stopService(Intent(c, BubbleStandbyService::class.java)) } catch (_: Exception) {}
    }

    fun isRunning() = instance != null
  }

  private var chatHead: ChatHeadOverlay? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    instance = this
    Bus.init(this)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP_STANDBY) { stopSelf(); return START_NOT_STICKY }
    // If assistant turned on, do not stay in standby.
    if (Bus.assistantOn) { stopSelf(); return START_NOT_STICKY }
    startFg()
    showBubble()
    return START_STICKY
  }

  private fun startFg() {
    val nm = getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(NotificationChannel("saara_standby", "Saara standby", NotificationManager.IMPORTANCE_MIN))
    val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val n = Notification.Builder(this, "saara_standby")
      .setContentTitle("Saara · off")
      .setContentText("Floating bubble only. Tap to open Saara.")
      .setSmallIcon(android.R.drawable.ic_btn_speak_now)
      .setContentIntent(open)
      .setOngoing(true)
      .build()
    try {
      if (Build.VERSION.SDK_INT >= 34) {
        startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
      } else {
        startForeground(2, n)
      }
    } catch (_: Exception) {
      try { startForeground(2, n) } catch (_: Exception) {}
    }
  }

  fun showBubble() {
    if (!Settings.canDrawOverlays(this)) return
    if (chatHead == null) chatHead = ChatHeadOverlay(this, object : ChatHeadOverlay.Callbacks {
      override fun onOpenApp() {
        try { startActivity(Intent(this@BubbleStandbyService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)) } catch (_: Exception) {}
      }
      override fun onSendText(text: String) { turnOnAndSend(text) }
      override fun onMicToggle() { turnOn() }
      override fun onScreenToggle() { turnOn() }
      override fun onAssistantToggle() { turnOn() }
      override fun onCloseRequested() { /* keep standby bubble per requirement; ignore close in off mode */ }
      override fun isMicOn(): Boolean = false
      override fun isScreenOn(): Boolean = false
      override fun isActive(): Boolean = false
      override fun isSpeaking(): Boolean = false
      override fun isAssistantOn(): Boolean = false
      override fun statusText(): String = "Off · tap ON"
      override fun recentMessages(limit: Int): List<Msg> = synchronized(Bus) { Bus.msgs.takeLast(limit).map { Msg(it.id, it.role, it.text, it.ts) } }
    })
    chatHead?.show()
  }

  private fun turnOn() {
    Bus.assistantOn = true
    Prefs.plain(this).edit().putBoolean("saara_enabled", true).apply()
    val i = Intent(this, VoiceService::class.java).putExtra(VoiceService.ASSISTANT_WAKE, true)
    try {
      if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
    } catch (_: Exception) {}
    stopSelf()
  }

  private fun turnOnAndSend(text: String) {
    Bus.assistantOn = true
    Prefs.plain(this).edit().putBoolean("saara_enabled", true).apply()
    val i = Intent(this, VoiceService::class.java)
      .putExtra(VoiceService.ASSISTANT_COMMAND, text)
      .putExtra(VoiceService.ASSISTANT_WAKE, true)
    try {
      if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
    } catch (_: Exception) {}
    stopSelf()
  }

  override fun onDestroy() {
    chatHead?.hide(); chatHead = null
    instance = null
    super.onDestroy()
  }
}
