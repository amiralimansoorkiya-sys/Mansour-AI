package ai.mansour.assistant

import android.app.*
import android.content.Intent
import android.os.*
import android.speech.*
import android.util.Log

class WakeWordService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private var listening = false
    private var restartQueued = false
    private var awaitingCommand = false
    private val channelId = "mansour_assistant"
    private val restartTask = Runnable {
        restartQueued = false
        if (active) startRecognition()
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(41, buildServiceNotification())
        active = true
        scheduleRestart(900)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            active = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (active && !listening) scheduleRestart(300)
        return START_STICKY
    }

    private fun scheduleRestart(delay: Long) {
        if (!active || restartQueued) return
        restartQueued = true
        handler.postDelayed(restartTask, delay)
    }

    private fun startRecognition() {
        if (!active || listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showCommandNotification("تشخیص گفتار روی این گوشی در دسترس نیست.")
            stopSelf()
            return
        }
        try {
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { listening = true }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false }
                override fun onError(error: Int) {
                    listening = false
                    Log.w("MansourWake", "Recognition error: $error")
                    scheduleRestart(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1800 else 1000)
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    val normalized = spoken.replace('ي', 'ی').replace('ك', 'ک')
                        .replace("‌", " ").trim()
                    val match = Regex("(?:هی|های|ای)\\s*منصور", RegexOption.IGNORE_CASE).find(normalized)
                    val command = when {
                        match != null -> normalized.substring(match.range.last + 1).trim()
                        awaitingCommand -> normalized
                        else -> ""
                    }
                    if (match != null && command.isEmpty()) {
                        awaitingCommand = true
                        showCommandNotification("بله، گوش می‌کنم. فرمانت را بگو.")
                    } else if (command.isNotEmpty()) {
                        awaitingCommand = false
                        val open = Intent(this@WakeWordService, MainActivity::class.java).apply {
                            putExtra("voice_command", command)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        val pending = PendingIntent.getActivity(this@WakeWordService, 42, open,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                        val notification = Notification.Builder(this@WakeWordService, channelId)
                            .setSmallIcon(R.drawable.ic_mansour)
                            .setContentTitle("منصور آماده است")
                            .setContentText("فرمان دریافت شد: $command")
                            .setContentIntent(pending).setAutoCancel(true).build()
                        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(42, notification)
                    }
                    scheduleRestart(700)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer?.startListening(speechIntent)
        } catch (e: Exception) {
            listening = false
            Log.e("MansourWake", "Speech start failed", e)
            scheduleRestart(1600)
        }
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(
            channelId, "دستیار منصور", NotificationManager.IMPORTANCE_LOW
        ).apply { description = "اعلان فعال بودن دستیار صوتی منصور" })
    }

    private fun buildServiceNotification(): Notification {
        val stop = PendingIntent.getService(this, 43,
            Intent(this, WakeWordService::class.java).setAction("STOP"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_mansour)
            .setContentTitle("منصور در حال گوش‌دادن است")
            .setContentText("برای توقف، از دکمه توقف استفاده کن.")
            .addAction(Notification.Action.Builder(null, "توقف", stop).build())
            .setOngoing(true).build()
    }

    private fun showCommandNotification(message: String) {
        val notification = Notification.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_mansour)
            .setContentTitle("منصور AI").setContentText(message).setAutoCancel(true).build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(44, notification)
    }

    override fun onDestroy() {
        active = false
        listening = false
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
