package ai.mansour.assistant

import android.Manifest
import android.app.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.content.ContentValues
import android.provider.MediaStore
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.speech.*
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private lateinit var status: TextView
    private lateinit var input: EditText
    private lateinit var runButton: Button
    private val worker = "https://mansour-ai.toolino-ai.workers.dev/v1/interpret"
    private val micRequest = 100
    private var wakeMode = false
    private var awaitingWakeCommand = false
    private var startBackgroundAfterPermission = false
    private var selectedBitmap: Bitmap? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 30, 24, 24)
        }
        root.setBackgroundColor(0xff07152f.toInt())
        root.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_mansour)
            contentDescription = "نشان منصور AI"
            layoutParams = LinearLayout.LayoutParams(128, 128)
        })
        root.addView(TextView(this).apply {
            text = "منصور AI"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(0xff1565c0.toInt())
        })
        status = TextView(this).apply {
            text = "سلام! من منصورم. فرمانت را بنویس یا دکمه صحبت را بزن."
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(8, 22, 8, 22)
        }
        root.addView(status)
        input = EditText(this).apply {
            hint = "مثلاً گوگل را باز کن"
            textSize = 17f
            setSingleLine(false)
        }
        root.addView(input)
        root.addView(Button(this).apply {
            text = "🎙 صحبت کن"
            setOnClickListener { wakeMode = false; listen() }
        })
        root.addView(Button(this).apply {
            text = "فعال‌سازی هی منصور (تا وقتی برنامه باز است)"
            setOnClickListener {
                wakeMode = !wakeMode
                if (wakeMode) {
                    say("حالت هی منصور فعال شد. برنامه را باز نگه دار و بگو هی منصور.")
                    handler.postDelayed({ if (wakeMode) listen() }, 900)
                } else {
                    recognizer?.cancel()
                    say("شنود فرمان متوقف شد.")
                }
            }
        })
        root.addView(Button(this).apply {
            text = "فعال‌سازی «هی منصور» در پس‌زمینه"
            setOnClickListener {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    startBackgroundAfterPermission = true
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest)
                } else startWakeService()
            }
        })
        root.addView(Button(this).apply {
            text = "توقف دستیار پس‌زمینه"
            setOnClickListener { stopService(Intent(this@MainActivity, WakeWordService::class.java)); say("دستیار پس‌زمینه متوقف شد.") }
        })
        runButton = Button(this).apply {
            text = "اجرای فرمان"
            setOnClickListener { handle(input.text.toString()) }
        }
        root.addView(runButton)
        root.addView(Button(this).apply {
            text = "انتخاب عکس برای ویرایش"
            setOnClickListener { openGallery() }
        })
        root.addView(Button(this).apply {
            text = "چرخاندن عکس"
            setOnClickListener { editPhoto(true) }
        })
        root.addView(Button(this).apply {
            text = "سیاه‌وسفید کردن عکس"
            setOnClickListener { editPhoto(false) }
        })
        root.addView(Button(this).apply {
            text = "ذخیره عکس ویرایش‌شده"
            setOnClickListener { savePhoto() }
        })
        root.addView(Button(this).apply {
            text = "راهنمای فرمان‌ها"
            setOnClickListener {
                say("می‌توانی بگویی گوگل را باز کن، یوتیوب را باز کن، واتساپ را باز کن، تلگرام را باز کن، گالری را باز کن، تماس با شماره، یا یادآوری.")
            }
        })
        root.addView(TextView(this).apply {
            text = "نسخه ۱.۱ آزمایشی\nبرای ارسال پیامک یا تماس، تأیید نهایی با خودت است. بیدارباش دائمی هنوز فعال نیست."
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(4, 22, 4, 4)
        })
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
        handleWakeIntent(intent)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            handler.postDelayed({ if (wakeMode) listen() }, 700)
        } else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest)
    }

    private var lastTapAt = 0L
    private var firstTapX = 0f
    private var firstTapY = 0f
    private var tapDownAt = 0L

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                tapDownAt = android.os.SystemClock.uptimeMillis()
                if (lastTapAt == 0L) {
                    firstTapX = event.x
                    firstTapY = event.y
                }
            }
            android.view.MotionEvent.ACTION_UP -> {
                val now = android.os.SystemClock.uptimeMillis()
                val quickTap = now - tapDownAt < 250
                val nearFirstTap = kotlin.math.abs(event.x - firstTapX) < 90f &&
                    kotlin.math.abs(event.y - firstTapY) < 90f
                if (quickTap && lastTapAt > 0L && now - lastTapAt < 450 && nearFirstTap) {
                    lastTapAt = 0L
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        startWakeService()
                    } else {
                        startBackgroundAfterPermission = true
                        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest)
                    }
                    return true
                }
                lastTapAt = if (quickTap) now else 0L
                if (lastTapAt != 0L) {
                    firstTapX = event.x
                    firstTapY = event.y
                }
            }
            android.view.MotionEvent.ACTION_CANCEL -> {
                tapDownAt = 0L
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("fa", "IR"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                runOnUiThread { status.text = "صدای فارسی روی گوشی نصب نیست؛ از تنظیمات گفتار گوشی آن را نصب کن." }
            }
        }
    }

    private fun say(message: String) {
        status.text = message
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "mansour")
    }

    private fun startWakeService() {
        try {
            val serviceIntent = Intent(this, WakeWordService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
            say("منصور در پس‌زمینه فعال شد. اعلان دائمی را روشن نگه دار و بگو هی منصور.")
        } catch (_: Exception) { say("شروع دستیار پس‌زمینه ممکن نشد. مجوز میکروفون و اعلان‌ها را بررسی کن.") }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
    }

    private fun handleWakeIntent(intent: Intent?) {
        val command = intent?.getStringExtra("voice_command")?.trim().orEmpty()
        if (command.isNotEmpty()) {
            input.setText(command)
            handler.post { handle(command) }
            intent?.removeExtra("voice_command")
        }
    }

    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), micRequest)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            say("تشخیص گفتار در این گوشی در دسترس نیست.")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { status.text = "گوش می‌کنم؛ صحبت کن..." }
            override fun onResults(r: Bundle?) {
                val spoken = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (wakeMode) {
                    val normalized = spoken.replace('ي', 'ی').replace('ك', 'ک').replace("‌", " ").trim()
                    val match = Regex("(?:هی|های|ای)\\s*منصور", RegexOption.IGNORE_CASE).find(normalized)
                    val command = when {
                        match != null -> normalized.substring(match.range.last + 1).trim()
                        awaitingWakeCommand -> normalized
                        else -> ""
                    }
                    if (match != null && command.isEmpty()) {
                        awaitingWakeCommand = true
                        say("بله، گوش می‌کنم. فرمانت را بگو.")
                    } else if (command.isNotEmpty()) {
                        awaitingWakeCommand = false
                        input.setText(command)
                        handle(command)
                    }
                    handler.postDelayed({ if (wakeMode) listen() }, 1800)
                } else {
                    input.setText(spoken)
                    handle(spoken)
                }
            }
            override fun onError(e: Int) {
                if (wakeMode) handler.postDelayed({ if (wakeMode) listen() }, 1200)
                else say("تشخیص صدا انجام نشد. دوباره تلاش کن.")
            }
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(a: Int, b: Bundle?) {}
            override fun onPartialResults(b: Bundle?) {}
            override fun onRmsChanged(v: Float) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "فرمانت را بگو")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        recognizer?.startListening(intent)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == micRequest && results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED) {
            if (startBackgroundAfterPermission) { startBackgroundAfterPermission = false; startWakeService() } else listen()
        } else if (requestCode == micRequest) { startBackgroundAfterPermission = false; say("برای فرمان صوتی باید اجازه میکروفون را بدهی.") }
    }

    private fun handle(raw: String) {
        val command = raw.trim()
        if (command.isEmpty()) { say("اول فرمانت را بنویس یا صحبت کن."); return }
        val s = command.lowercase(Locale.ROOT)
        when {
            s.contains("گوگل") -> openUrl("https://www.google.com")
            s.contains("یوتیوب") -> openUrl("https://m.youtube.com")
            s.contains("واتساپ") -> openPackage("com.whatsapp")
            s.contains("تلگرام") -> openPackage("org.telegram.messenger")
            s.contains("گالری") || s.contains("عکس‌ها") -> openGallery()
            s.contains("دوربین") || s.contains("عکس بگیر") -> launch(Intent("android.media.action.IMAGE_CAPTURE"))
            s.contains("تماس") -> {
                val number = Regex("[+0-9۰-۹]{5,}").find(command)?.value
                if (number == null) say("شماره تلفن را هم بگو؛ مثلاً تماس با ۰۹۱۲۱۲۳۴۵۶۷")
                else launch(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number.map { if (it in '۰'..'۹') ('0'.code + it.code - '۰'.code).toChar() else it }.joinToString(""))))
            }
            s.contains("پیامک") || s.contains("پیام بده") -> {
                val i = Intent(Intent.ACTION_SENDTO).apply {
                    data = Uri.parse("smsto:")
                    putExtra("sms_body", command)
                }
                launch(i)
            }
            s.startsWith("یادآوری") -> reminder(command.removePrefix("یادآوری").trim().ifEmpty { "وقت یادآوری است" })
            else -> askAI(command)
        }
    }

    private fun askAI(command: String) {
        say("دارم فرمانت را بررسی می‌کنم...")
        thread {
            var connection: HttpURLConnection? = null
            try {
                val body = org.json.JSONObject().put("command", "لطفاً فقط به فارسی روان و طبیعی پاسخ بده. درخواست کاربر: " + command).toString()
                connection = URL(worker).openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val result = stream.bufferedReader().use { it.readText() }
                runOnUiThread {
                    val answer = if (code in 200..299) {
                        try {
                            val json = org.json.JSONObject(result)
                            json.optString("response").ifBlank { json.optString("answer").ifBlank { json.optString("text").ifBlank { json.optString("message").ifBlank { result } } } }
                        } catch (_: Exception) { result }
                    } else "خطای سرور ($code). دوباره تلاش کن."
                    say(answer)
                    if (wakeMode) handler.postDelayed({ if (wakeMode) listen() }, 2500)
                }
            } catch (e: Exception) {
                runOnUiThread { say("ارتباط با هوش مصنوعی برقرار نشد. اینترنت را بررسی کن.") }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun openGallery() {
        val picker = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
        try { startActivityForResult(picker, 20) } catch (_: Exception) { say("گالری در دسترس نیست.") }
    }

    @Deprecated("Legacy activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data?.data != null) {
            try {
                contentResolver.openInputStream(data.data!!).use { selectedBitmap = BitmapFactory.decodeStream(it) }
                say("عکس انتخاب شد. حالا می‌توانی آن را بچرخانی یا سیاه‌وسفید کنی.")
            } catch (_: Exception) { say("خواندن عکس ممکن نشد.") }
        }
    }

    private fun editPhoto(rotate: Boolean) {
        val source = selectedBitmap
        if (source == null) { say("اول یک عکس از گالری انتخاب کن."); return }
        selectedBitmap = if (rotate) {
            val matrix = Matrix().apply { postRotate(90f) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } else {
            val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(output)
            val paint = android.graphics.Paint()
            val matrix = android.graphics.ColorMatrix().apply { setSaturation(0f) }
            paint.colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
            canvas.drawBitmap(source, 0f, 0f, paint)
            output
        }
        say(if (rotate) "عکس ۹۰ درجه چرخانده شد." else "عکس سیاه‌وسفید شد.")
    }

    private fun savePhoto() {
        val bitmap = selectedBitmap
        if (bitmap == null) { say("هنوز عکسی برای ذخیره انتخاب نکرده‌ای."); return }
        thread {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "Mansour_Edit_" + System.currentTimeMillis() + ".jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MansourAI")
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException()
                contentResolver.openOutputStream(uri).use { out ->
                    if (out == null || !bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)) throw IllegalStateException()
                }
                runOnUiThread { say("عکس ویرایش‌شده در پوشه تصاویر منصور ذخیره شد.") }
            } catch (_: Exception) { runOnUiThread { say("ذخیره عکس انجام نشد.") } }
        }
    }

    private fun openUrl(url: String) = launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun openPackage(packageName: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) say("این برنامه نصب نیست.") else launch(intent)
    }

    private fun launch(intent: Intent) {
        try { startActivity(intent) } catch (_: Exception) { say("امکان اجرای این فرمان وجود ندارد.") }
    }

    private fun reminder(message: String) {
        val alarm = getSystemService(ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, ReminderReceiver::class.java).putExtra("message", message)
        val pending = PendingIntent.getBroadcast(this, (System.currentTimeMillis() % Int.MAX_VALUE).toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 60000, pending)
        say("یادآوری ثبت شد و یک دقیقه دیگر نمایش داده می‌شود.")
    }

    override fun onPause() {
        recognizer?.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        wakeMode = false
        awaitingWakeCommand = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("mansour", "یادآوری منصور", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, "mansour") else Notification.Builder(context)
        val notification = builder.setContentTitle("یادآوری منصور")
            .setContentText(intent.getStringExtra("message") ?: "وقت یادآوری است")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }
}
