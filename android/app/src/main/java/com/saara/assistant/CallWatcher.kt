package com.saara.assistant

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.Executor

/**
 * Announces incoming calls locally, listens for "answer" / "reject", then answers via Telecom
 * and turns on the loudspeaker when no Bluetooth output is connected. Caller details never go to Gemini.
 */
class CallWatcher(
  private val ctx: Context,
  private val onCallStarted: (String) -> Unit,
  private val onCallAnswered: () -> Unit,
  private val onCallEnded: () -> Unit
) {
  private val main = Handler(Looper.getMainLooper())
  private val executor = Executor { r -> main.post(r) }
  @Volatile private var running = false
  @Volatile private var ringing = false
  @Volatile private var answered = false
  @Volatile private var number = ""
  private var lastState = TelephonyManager.CALL_STATE_IDLE
  private var telephonyCallback: Any? = null
  private var legacyListener: PhoneStateListener? = null
  private var tts: TextToSpeech? = null
  @Volatile private var ttsReady = false
  private var recognizer: SpeechRecognizer? = null
  private var listenDeadline: Runnable? = null
  private var listenRetry: Runnable? = null
  @Volatile private var listenUntil = 0L
  @Volatile private var listeningWanted = false
  private var speakerForced = false
  private val LISTEN_WINDOW_MS = 55_000L
  private val LISTEN_RETRY_MS = 450L

  private fun voiceControlEnabled(): Boolean = Prefs.on(ctx, "f_call_voice_control", true)

  fun refreshConfig() {
    if (!voiceControlEnabled()) {
      listeningWanted = false
      listenUntil = 0L
      stopListening()
      stopTts()
    }
  }

  private val phoneReceiver = object : BroadcastReceiver() {
    override fun onReceive(c: Context?, i: Intent?) {
      val state = i?.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
      i.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.takeIf { it.isNotBlank() }?.let { number = it }
      when (state) {
        TelephonyManager.EXTRA_STATE_RINGING -> handleState(TelephonyManager.CALL_STATE_RINGING)
        TelephonyManager.EXTRA_STATE_OFFHOOK -> handleState(TelephonyManager.CALL_STATE_OFFHOOK)
        TelephonyManager.EXTRA_STATE_IDLE -> handleState(TelephonyManager.CALL_STATE_IDLE)
      }
    }
  }

  fun start() {
    if (running) return
    running = true
    initTts()
    val tm = ctx.getSystemService(TelephonyManager::class.java)
    try {
      if (Build.VERSION.SDK_INT >= 31) {
        telephonyCallback = registerPhoneCallback(tm)
      } else {
        @Suppress("DEPRECATION")
        val l = object : PhoneStateListener() {
          @Deprecated("Deprecated in Java")
          override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            if (!phoneNumber.isNullOrBlank()) number = phoneNumber
            handleState(state)
          }
        }
        @Suppress("DEPRECATION")
        tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
        legacyListener = l
      }
    } catch (_: Exception) {}
    try {
      val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
      ContextCompat.registerReceiver(ctx, phoneReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
    } catch (_: Exception) {
      try { ctx.registerReceiver(phoneReceiver, IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)) } catch (_: Exception) {}
    }
  }

  fun stop() {
    running = false
    ringing = false
    answered = false
    listeningWanted = false
    listenUntil = 0L
    number = ""
    main.removeCallbacksAndMessages(null)
    stopListening()
    stopTts()
    if (speakerForced) {
      try { (ctx.getSystemService(AudioManager::class.java)).isSpeakerphoneOn = false } catch (_: Exception) {}
      speakerForced = false
    }
    try { telephonyCallback?.let { unregisterPhoneCallback(it) } } catch (_: Exception) {}
    telephonyCallback = null
    try {
      @Suppress("DEPRECATION")
      legacyListener?.let { ctx.getSystemService(TelephonyManager::class.java).listen(it, PhoneStateListener.LISTEN_NONE) }
    } catch (_: Exception) {}
    legacyListener = null
    try { ctx.unregisterReceiver(phoneReceiver) } catch (_: Exception) {}
    tts?.shutdown(); tts = null; ttsReady = false
  }

  @androidx.annotation.RequiresApi(31)
  private fun registerPhoneCallback(tm: TelephonyManager): Any {
    val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
      override fun onCallStateChanged(state: Int) { handleState(state) }
    }
    tm.registerTelephonyCallback(executor, cb)
    return cb
  }

  @androidx.annotation.RequiresApi(31)
  private fun unregisterPhoneCallback(cb: Any) {
    ctx.getSystemService(TelephonyManager::class.java).unregisterTelephonyCallback(cb as TelephonyCallback)
  }

  private fun handleState(state: Int) {
    if (!running) return
    if (state == lastState) return
    lastState = state
    when (state) {
      TelephonyManager.CALL_STATE_RINGING -> if (!ringing) {
        ringing = true
        answered = false
        try { Automation.onEvent(ctx, "incoming_call", org.json.JSONObject().put("number", number)) } catch (_: Exception) {}
        if (voiceControlEnabled()) main.postDelayed({ announce() }, 650L)
      }
      TelephonyManager.CALL_STATE_OFFHOOK -> if (ringing && !answered) {
        answered = true
        listeningWanted = false
        stopListening()
        stopTts()
        onCallAnswered()
        main.postDelayed({ speakerIfNoBluetooth() }, 1200L)
      }
      TelephonyManager.CALL_STATE_IDLE -> if (ringing || answered) {
        val wasMissed = ringing && !answered
        ringing = false
        answered = false
        listeningWanted = false
        val n = number
        number = ""
        stopListening()
        stopTts()
        restoreSpeaker()
        if (wasMissed) try { Automation.onEvent(ctx, "missed_call", org.json.JSONObject().put("number", n).put("event","missed_call")) } catch (_: Exception) {}
        onCallEnded()
      }
    }
  }

  private fun announce() {
    if (!running || !ringing || answered) return
    if (!voiceControlEnabled()) return
    val caller = callerLabel()
    onCallStarted(caller)
    val who = if (caller.isBlank()) "an unknown number" else caller
    listeningWanted = true
    listenUntil = System.currentTimeMillis() + LISTEN_WINDOW_MS
    speak("Incoming call from $who. Say answer, reject, or reject and send message.", thenListen = true)
    Bus.ping()
  }

  private fun callerLabel(): String {
    val info = SaaraNotifications.callInfo()
    val pieces = listOfNotNull(info?.first, info?.second).map { it.trim() }.filter { it.isNotBlank() }
    val infoNumber = pieces.firstOrNull { looksLikeNumber(it) }
    val n = number.ifBlank { infoNumber.orEmpty() }
    if (n.isNotBlank()) contactName(n)?.let { return it }
    val name = pieces.firstOrNull { !looksLikeNumber(it) && !genericCallText(it) }
    if (name != null) return name
    if (n.isNotBlank()) return n
    return ""
  }

  private fun looksLikeNumber(s: String) = Regex("^[+]?[0-9][0-9 ()-]{4,}$").matches(s.trim())
  private fun genericCallText(s: String) = s.lowercase(Locale.ROOT).let {
    it == "incoming call" || it == "call" || it.contains("incoming") && !it.any { ch -> ch.isDigit() }
  }

  private fun contactName(n: String): String? {
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
    return try {
      val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n))
      ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0)?.takeIf { name -> name.isNotBlank() } else null
      }
    } catch (_: Exception) { null }
  }

  private fun initTts() {
    if (tts != null) return
    tts = TextToSpeech(ctx.applicationContext) { status ->
      main.post {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) try { tts?.language = appLocale() } catch (_: Exception) {}
      }
    }
  }

  private fun speak(text: String, thenListen: Boolean) {
    val t = tts
    if (t == null || !ttsReady) {
      if (thenListen) main.postDelayed({ if (ringing && !answered) startListening() }, 900L)
      return
    }
    t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(utteranceId: String?) {}
      override fun onDone(utteranceId: String?) {
        main.post { if (thenListen && ringing && !answered) startListening() }
      }
      override fun onError(utteranceId: String?) {
        main.post { if (thenListen && ringing && !answered) startListening() }
      }
    })
    try { t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "saara_call") } catch (_: Exception) {
      if (thenListen) main.postDelayed({ if (ringing && !answered) startListening() }, 700L)
    }
  }

  private fun stopTts() {
    try { tts?.stop() } catch (_: Exception) {}
  }

  private fun shouldKeepListening(): Boolean =
    voiceControlEnabled() && running && ringing && !answered && listeningWanted && System.currentTimeMillis() < listenUntil

  private fun scheduleListenRetry(delayMs: Long = LISTEN_RETRY_MS) {
    if (!shouldKeepListening()) return
    listenRetry?.let { main.removeCallbacks(it) }
    val r = Runnable {
      if (shouldKeepListening()) startListening()
    }
    listenRetry = r
    main.postDelayed(r, delayMs)
  }

  private fun startListening() {
    if (!shouldKeepListening() || recognizer != null) return
    if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { scheduleListenRetry(1000); return }
    val r = try { SpeechRecognizer.createSpeechRecognizer(ctx) } catch (_: Exception) { scheduleListenRetry(1000); return }
    recognizer = r
    r.setRecognitionListener(object : RecognitionListener {
      override fun onReadyForSpeech(params: Bundle?) {}
      override fun onBeginningOfSpeech() {}
      override fun onRmsChanged(rmsdB: Float) {}
      override fun onBufferReceived(buffer: ByteArray?) {}
      override fun onEndOfSpeech() {}
      override fun onEvent(eventType: Int, params: Bundle?) {}
      override fun onError(error: Int) {
        finishListening(recognizerRef = r)
        when (error) {
          SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
          SpeechRecognizer.ERROR_CLIENT -> {
            if (shouldKeepListening()) scheduleListenRetry(700)
          }
          else -> if (shouldKeepListening()) scheduleListenRetry(LISTEN_RETRY_MS)
        }
      }
      override fun onResults(results: Bundle?) {
        val handled = inspect(results)
        finishListening(recognizerRef = r)
        if (!handled && shouldKeepListening()) scheduleListenRetry(LISTEN_RETRY_MS)
      }
      override fun onPartialResults(partialResults: Bundle?) { inspect(partialResults) }
    })
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag())
      putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
      putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
      putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
      putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
      putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
      putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
    }
    try { r.startListening(intent) } catch (_: Exception) { finishListening(recognizerRef = r); scheduleListenRetry(700); return }
    listenDeadline?.let { main.removeCallbacks(it) }
    val deadline = Runnable {
      if (shouldKeepListening()) {
        // Keep session alive while ringing; restart recognition if it got stuck.
        finishListening(recognizerRef = r)
        scheduleListenRetry(300)
      }
    }
    listenDeadline = deadline
    main.postDelayed(deadline, 8000L) // per-recognition watchdog; overall window enforced by listenUntil
  }

  private fun inspect(bundle: Bundle?): Boolean {
    if (!ringing || answered) return false
    val heard = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.joinToString(" ").orEmpty().lowercase(Locale.ROOT)
    if (heard.isBlank()) return false
    return when {
      rejectsWithMessage(heard) -> { listeningWanted = false; stopListening(); rejectAndSendMessage(); true }
      answers(heard) -> { listeningWanted = false; stopListening(); answerCall(); true }
      rejects(heard) -> { listeningWanted = false; stopListening(); rejectCall(); true }
      else -> false
    }
  }

  private fun answers(s: String) = Regex("\\b(answer|accept|pick up|receive|yes|yeah|yep|ok|okay|sure|haan|han|ha)\\b").containsMatchIn(s) ||
    listOf("जवाब", "उत्तर", "स्वीकार", "उठाओ", "फोन उठाओ", "हाँ", "हां", "উত্তর", "রিসিভ", "ধরো", "কল ধরো", "হ্যাঁ").any { s.contains(it) }

  private fun rejectsWithMessage(s: String): Boolean {
    val hasReject = rejects(s)
    val hasMsg = Regex("\\b(message|msg|sms|text|reply|send message|send a message)\\b").containsMatchIn(s) ||
      listOf("मैसेज", "संदेश", "মেসেজ", "বার্তা", "ম্যাসেজ").any { s.contains(it) }
    return hasReject && hasMsg
  }

  private fun rejects(s: String) = Regex("\\b(reject|decline|hang up|hangup|end call|cut|no|nope|cancel|busy|not now)\\b").containsMatchIn(s) ||
    listOf("काट", "अस्वीकार", "नहीं", "रिजेक्ट", "ব্যস্ত", "কাট", "রিজেক্ট", "না").any { s.contains(it) }

  private fun finishListening(recognizerRef: SpeechRecognizer? = null) {
    listenDeadline?.let { main.removeCallbacks(it) }
    listenDeadline = null
    listenRetry?.let { main.removeCallbacks(it) }
    listenRetry = null
    val r = recognizerRef ?: recognizer
    if (recognizerRef == null || recognizerRef === recognizer) recognizer = null
    try { r?.setRecognitionListener(null) } catch (_: Exception) {}
    try { r?.stopListening() } catch (_: Exception) {}
    try { r?.cancel() } catch (_: Exception) {}
    try { r?.destroy() } catch (_: Exception) {}
  }

  private fun stopListening() {
    listeningWanted = false
    listenUntil = 0L
    finishListening()
  }

  @Suppress("MissingPermission")
  private fun answerCall() {
    stopTts()
    val ok = try {
      if (Build.VERSION.SDK_INT >= 26 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
        ctx.getSystemService(TelecomManager::class.java).acceptRingingCall()
        true
      } else false
    } catch (_: Exception) { false }
    val answeredNow = ok || SaaraNotifications.callAction(listOf("answer", "accept", "pick up", "receive", "जवाब", "उत्तर", "उठाएं", "स्वीकार", "रिसीव"))
    if (answeredNow) {
      Bus.add("system", "Answering the call.", true)
      if (!answered) {
        answered = true
        onCallAnswered()
        main.postDelayed({ speakerIfNoBluetooth() }, 1400L)
      }
    } else Bus.add("system", "Could not answer automatically. Answer it on the phone.", true)
  }

  @Suppress("MissingPermission")
  private fun rejectCall() {
    stopTts()
    val ok = try {
      if (Build.VERSION.SDK_INT >= 28 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
        ctx.getSystemService(TelecomManager::class.java).endCall()
      } else false
    } catch (_: Exception) { false }
    val rejected = ok || SaaraNotifications.callAction(listOf("decline", "reject", "hang up", "hangup", "end call", "disconnect", "काट", "अस्वीकार", "रिजेक्ट"))
    Bus.add("system", if (rejected) "Rejecting the call." else "Could not reject automatically. Reject it on the phone.", true)
  }

  @Suppress("MissingPermission")
  private fun rejectAndSendMessage() {
    rejectCall()
    val target = number.ifBlank { SaaraNotifications.callInfo()?.second.orEmpty() }.trim()
    if (target.isBlank()) {
      Bus.add("system", "Call rejected, but I couldn't find the caller number to send a message.", true)
      return
    }
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
      Bus.add("system", "Call rejected. SMS permission is missing, so I couldn't send a message.", true)
      return
    }
    try {
      val sms = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(android.telephony.SmsManager::class.java) else android.telephony.SmsManager.getDefault()
      val msg = "Can't talk now, I'll call you back."
      val parts = sms.divideMessage(msg)
      if (parts.size <= 1) sms.sendTextMessage(target, null, msg, null, null)
      else sms.sendMultipartTextMessage(target, null, parts, null, null)
      Bus.add("system", "Sent message: \"$msg\"", true)
    } catch (e: Exception) {
      Bus.add("system", "Call rejected, but sending message failed: ${e.message}", true)
    }
  }

  private fun speakerIfNoBluetooth() {
    if (!running || !answered) return
    try {
      val am = ctx.getSystemService(AudioManager::class.java)
      val bt = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
          it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
          it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
          it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
      }
      if (bt) {
        Bus.add("system", "Bluetooth audio is connected, so the call stays on Bluetooth.", true)
        return
      }
      if (!am.isSpeakerphoneOn) {
        am.isSpeakerphoneOn = true
        speakerForced = true
        Bus.add("system", "Loudspeaker is ON for the call.", true)
      }
    } catch (_: Exception) {}
  }

  private fun restoreSpeaker() {
    if (!speakerForced) return
    try { (ctx.getSystemService(AudioManager::class.java)).isSpeakerphoneOn = false } catch (_: Exception) {}
    speakerForced = false
  }

  private fun languageTag(): String = when (Prefs.plain(ctx).getString("lang", "auto")) {
    "bn" -> "bn-IN"
    "hi" -> "hi-IN"
    else -> Locale.getDefault().toLanguageTag().ifBlank { "en-IN" }
  }

  private fun appLocale(): Locale = when (Prefs.plain(ctx).getString("lang", "auto")) {
    "bn" -> Locale("bn", "IN")
    "hi" -> Locale("hi", "IN")
    else -> Locale.getDefault()
  }
}
