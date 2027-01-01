package ai.mansour.assistant

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.*
import android.util.Log
import java.util.Locale

class WakeWordService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private val channelId = "mansour_assistant"

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(41, buildServiceNotification())
        active = true
        beginListening()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun beginListening() {
        if (!active) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showCommandNotification("تشخیص گفتار روی این گوشی در دسترس نیست.")
            stopSelf()
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) { scheduleNext(1200) }
                override fun onResults(results: Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    val normalized = spoken.replace("‌", " ").trim()
                    val index = normalized.indexOf("هی منصور", ignoreCase = true)
                    if (index >= 0) {
                        val command = normalized.substring(index + "هی منصور".length).trim()
                        if (command.isNotEmpty()) {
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
                                .setContentIntent(pending)
                                .setAutoCancel(true).build()
                            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(42, notification)
                        } else {
                            showCommandNotification("بله، گوش می‌کنم. برای اجرای فرمان روی اعلان بزن.")
                        }
                    }
                    scheduleNext(500)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e("MansourWake", "Speech start failed", e)
            scheduleNext(1800)
        }
    }

    private fun scheduleNext(delay: Long) {
        if (active) handler.postDelayed({ beginListening() }, delay)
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
            .setContentText("برای توقف، اعلان را باز کن و سرویس را متوقف کن.")
            .addAction(Notification.Action.Builder(null, "توقف", stop).build())
            .setOngoing(true).build()
    }

    private fun showCommandNotification(message: String) {
        val n = Notification.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_mansour)
            .setContentTitle("منصور AI")
            .setContentText(message).setAutoCancel(true).build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(44, n)
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
