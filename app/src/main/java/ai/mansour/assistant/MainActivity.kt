package ai.mansour.assistant

import android.app.*
import android.content.*
import android.os.*
import android.speech.*
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.*
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private lateinit var status: TextView
    private lateinit var input: EditText
    private val worker = "https://mansour-ai.toolino-ai.workers.dev/v1/interpret"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(24,36,24,24) }
        root.addView(TextView(this).apply { text = "منصور AI"; textSize = 30f; gravity = Gravity.CENTER; setTextColor(0xff1565c0.toInt()) })
        status = TextView(this).apply { text = "سلام! من منصورم. فرمانت را بنویس یا صحبت کن."; textSize = 18f; gravity = Gravity.CENTER; setPadding(8,28,8,28) }
        root.addView(status)
        input = EditText(this).apply { hint = "مثلاً گوگل را باز کن"; textSize = 17f }
        root.addView(input)
        root.addView(Button(this).apply { text = "🎙 صحبت کن"; setOnClickListener { listen() } })
        root.addView(Button(this).apply { text = "اجرای فرمان"; setOnClickListener { handle(input.text.toString()) } })
        root.addView(Button(this).apply { text = "انتخاب عکس از گالری"; setOnClickListener { val i=Intent(Intent.ACTION_GET_CONTENT).apply { type="image/*" }; startActivityForResult(i, 20) } })
        root.addView(TextView(this).apply { text = "برای پیامک، متن آماده می‌شود و ارسال نهایی با تأیید خودت است."; textSize = 13f; gravity=Gravity.CENTER; setPadding(4,24,4,4) })
        setContentView(root)
    }
    override fun onInit(code: Int) { if (code == TextToSpeech.SUCCESS) tts?.language = Locale("fa","IR") }
    private fun say(s:String) { status.text=s; tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "mansour") }
    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { say("تشخیص گفتار در این گوشی در دسترس نیست."); return }
        recognizer?.destroy()
        recognizer=SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object: RecognitionListener {
            override fun onReadyForSpeech(p:Bundle?) { status.text="گوش می‌کنم..." }
            override fun onResults(r:Bundle?) { val s=r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty(); input.setText(s); handle(s) }
            override fun onError(e:Int) { say("صدای واضحی دریافت نکردم. دوباره تلاش کن.") }
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(b:ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(a:Int,b:Bundle?) {}
            override fun onPartialResults(b:Bundle?) {}
            override fun onRmsChanged(v:Float) {}
        })
        val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM); putExtra(RecognizerIntent.EXTRA_LANGUAGE,"fa-IR"); putExtra(RecognizerIntent.EXTRA_PROMPT,"فرمانت را بگو") }
        recognizer?.startListening(intent)
    }
    private fun handle(raw:String) {
        val s=raw.trim()
        if(s.isEmpty()) return
        when {
            s.contains("گوگل") -> openUrl("https://www.google.com")
            s.contains("یوتیوب") -> openUrl("https://m.youtube.com")
            s.contains("واتساپ") -> openPackage("com.whatsapp")
            s.contains("تلگرام") -> openPackage("org.telegram.messenger")
            s.contains("گالری") -> { startActivity(Intent(Intent.ACTION_VIEW).setType("image/*")) }
            s.contains("پیامک") || s.contains("پیام بده") -> {
                val i=Intent(Intent.ACTION_SENDTO).apply { data=android.net.Uri.parse("smsto:"); putExtra("sms_body",s) }
                startActivity(i)
            }
            s.startsWith("یادآوری") -> reminder(s.removePrefix("یادآوری").trim())
            else -> Thread {
                try {
                    val body=org.json.JSONObject().put("command",s).toString()
                    val conn=java.net.URL(worker).openConnection() as java.net.HttpURLConnection
                    conn.requestMethod="POST"; conn.connectTimeout=15000; conn.readTimeout=20000
                    conn.setRequestProperty("Content-Type","application/json"); conn.doOutput=true
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val result=conn.inputStream.bufferedReader().use { it.readText() }
                    runOnUiThread { say("فرمان به هوش مصنوعی ارسال شد. پاسخ: $result") }
                    conn.disconnect()
                } catch (_:Exception) { runOnUiThread { say("ارتباط با هوش مصنوعی برقرار نشد. اینترنت را بررسی کن.") } }
            }.start()
        }
    }
    private fun openUrl(url:String) { startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url))) }
    private fun openPackage(p:String) { val i=packageManager.getLaunchIntentForPackage(p); if(i!=null) startActivity(i) else say("این برنامه نصب نیست.") }
    private fun reminder(msg:String) {
        val alarm=getSystemService(ALARM_SERVICE) as AlarmManager
        val i=Intent(this, ReminderReceiver::class.java).putExtra("message",msg)
        val pi=PendingIntent.getBroadcast(this, (System.currentTimeMillis()%Int.MAX_VALUE).toInt(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.set(AlarmManager.RTC_WAKEUP,System.currentTimeMillis()+60000,pi)
        say("یادآوری برای یک دقیقه دیگر تنظیم شد.")
    }
    override fun onDestroy() { recognizer?.destroy(); tts?.shutdown(); super.onDestroy() }
}
class ReminderReceiver: BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val nm=context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if(Build.VERSION.SDK_INT>=26) nm.createNotificationChannel(NotificationChannel("mansour","یادآوری منصور",NotificationManager.IMPORTANCE_DEFAULT))
        val n=Notification.Builder(context,if(Build.VERSION.SDK_INT>=26) "mansour" else "").setContentTitle("یادآوری منصور").setContentText(intent.getStringExtra("message") ?: "وقت یادآوری است").setSmallIcon(android.R.drawable.ic_dialog_info).build()
        nm.notify(1,n)
    }
}
