package com.jarvis.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.net.Uri
import android.os.*
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.TextView
import java.text.Normalizer
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader

class JarvisService : Service(), TextToSpeech.OnInitListener {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var overlayView: android.view.View? = null
    private var windowManager: WindowManager? = null
    private var wakeHeard = false
    private var recognitionActive = false
    private val handler = Handler(Looper.getMainLooper())
    private val conversation = JSONArray()

    companion object {
        const val CHANNEL_ID = "jarvis_channel"
        const val ACTION_RESUME = "com.jarvis.assistant.RESUME_LISTENING"
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        tts = TextToSpeech(this, this)
        startForeground(1, buildNotification("JARVIS е готов"))
        showOverlay()
        startListening()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RESUME && !recognitionActive) startListening()
        return START_STICKY
    }

    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        overlayView?.let { windowManager?.removeView(it) }
        super.onDestroy()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("bg", "BG"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) tts?.language = Locale.US
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "JARVIS асистент", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Поддържа гласовия асистент активен"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val pending = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID).setContentTitle("JARVIS").setContentText(text)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentIntent(pending).setOngoing(true).build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setContentTitle("JARVIS").setContentText(text)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentIntent(pending).setOngoing(true).build()
        }
    }

    private fun showOverlay() {
        if (!android.provider.Settings.canDrawOverlays(this)) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay, null)
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 24
            y = 120
        }
        windowManager?.addView(overlayView, params)
    }

    private fun setStatus(status: String) {
        overlayView?.findViewById<TextView>(R.id.overlayStatus)?.text = "JARVIS • $status"
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus("ГЛАСЪТ НЕ Е НАЛИЧЕН")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                recognitionActive = true
                setStatus("СЛУША")
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { recognitionActive = false }
            override fun onError(error: Int) {
                recognitionActive = false
                setStatus("ГОТОВ")
                handler.postDelayed({ startListening() }, 800)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle) {
                val words = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.joinToString(" ").orEmpty()
                if (containsWakeWord(words)) wakeHeard = true
            }
            override fun onResults(results: Bundle) {
                recognitionActive = false
                val words = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.joinToString(" ").orEmpty()
                processSpeech(words)
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bg-BG")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        }
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            recognitionActive = false
            handler.postDelayed({ startListening() }, 1000)
        }
    }

    private fun containsWakeWord(text: String): Boolean {
        val normalized = normalize(text)
        return normalized.contains("джарвис") || normalized.contains("jarvis")
    }

    private fun processSpeech(words: String) {
        if (!containsWakeWord(words) && !wakeHeard) {
            handler.postDelayed({ startListening() }, 300)
            return
        }
        wakeHeard = false
        val command = normalize(words)
            .replace("хей", "")
            .replace("hey", "")
            .replace("джарвис", "")
            .replace("jarvis", "")
            .trim()
        setStatus("МИСЛИ")
        if (command.isBlank()) {
            speakOnMain("На линия съм, шефе.")
        } else {
            processCommand(command)
        }
    }

    private fun processCommand(command: String) {
        when {
            command.contains("настройк") || command.contains("settings") -> speakOnMain(openSettings())
            command.contains("батери") -> speakOnMain(batteryAnswer())
            command.contains("колко е час") || command.contains("кажи часа") -> speakOnMain(timeAnswer())
            command.contains("камера") || command.contains("снимай") -> openCamera()
            command.contains("пусни музика") || command.contains("пусни музиката") -> openAppByName("spotify")
            command.contains("youtube") || command.contains("ютуб") -> openKnownApp("YouTube", "com.google.android.youtube")
            command.contains("spotify") || command.contains("спотифай") -> openKnownApp("Spotify", "com.spotify.music")
            command.contains("roblox") || command.contains("роблок") -> openKnownApp("Roblox", "com.robloxclient")
            command.contains("viber") || command.contains("вайбер") -> openKnownApp("Viber", "com.viber.voip")
            command.contains("maps") || command.contains("мапс") || command.contains("карти") || command.contains("google maps") -> openKnownApp("Google Maps", "com.google.android.apps.maps")
            command.startsWith("отвори ") || command.startsWith("отвори приложението ") || command.startsWith("пусни ") || command.startsWith("стартирай ") -> {
                val appName = command.removePrefix("отвори приложението ").removePrefix("отвори ").removePrefix("стартирай ").removePrefix("пусни ").trim()
                if (appName.isBlank()) speakOnMain("Кажи името на приложението, което да отворя.") else openAppByName(appName)
            }
            else -> askOpenAI(command)
        }
    }

    private fun normalize(text: String): String {
        return Normalizer.normalize(text.lowercase(Locale("bg", "BG")), Normalizer.Form.NFD)
            .replace("\\p{Mn}+".toRegex(), "")
            .replace(Regex("[.!?,;:]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    @Suppress("DEPRECATION")
    private fun openAppByName(requestedName: String) {
        val wanted = normalize(requestedName)
        val apps = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PackageManager.MATCH_ALL
        ).distinctBy { it.activityInfo.packageName }
        val match = apps.firstOrNull { normalize(it.loadLabel(packageManager).toString()) == wanted }
            ?: apps.firstOrNull { normalize(it.loadLabel(packageManager).toString()).contains(wanted) }
            ?: apps.firstOrNull { wanted.contains(normalize(it.loadLabel(packageManager).toString())) && normalize(it.loadLabel(packageManager).toString()).length > 2 }
        if (match == null) {
            speakOnMain("Не намерих приложение с име $requestedName. Избери го от списъка в JARVIS.")
            return
        }
        val launch = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName)
        if (launch == null) {
            speakOnMain("Намерих приложението, но Android не ми дава бутон за стартиране.")
            return
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launch)
        speakOnMain("Отварям ${match.loadLabel(packageManager)}.")
    }

    private fun openSettings(): String {
        startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Отворих настройките."
    }

    private fun openCamera() {
        try {
            startActivity(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            speakOnMain("Отворих камерата.")
        } catch (_: Exception) {
            speakOnMain("Не успях да отворя камерата.")
        }
    }

    private fun openKnownApp(label: String, packageName: String) {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launch)
            speakOnMain("Отварям $label.")
        } else {
            openAppByName(label)
        }
    }

    private fun batteryAnswer(): String {
        val battery = (getSystemService(BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return "Батерията е $battery процента."
    }

    private fun timeAnswer(): String {
        val time = java.text.SimpleDateFormat("HH:mm", Locale("bg", "BG")).format(java.util.Date())
        return "Часът е $time."
    }

    private fun askOpenAI(prompt: String) {
        val apiKey = getSharedPreferences("jarvis", Context.MODE_PRIVATE).getString("openai_api_key", "").orEmpty().trim()
        if (apiKey.isBlank()) {
            speakOnMain("За да отговарям на въпроси, въведи OpenAI API ключ в приложението.")
            return
        }

        recognizer?.cancel()
        recognitionActive = false
        setStatus("МИСЛИ")

        Thread {
            try {
                val messages = JSONArray()
                val system = JSONObject()
                system.put("role", "system")
                system.put("content", "Отговаряй кратко и естествено на български език. Не казвай, че си филмов персонаж. Ти си личен асистент с име JARVIS.")
                messages.put(system)
                for (index in 0 until conversation.length()) messages.put(conversation.get(index))
                val user = JSONObject()
                user.put("role", "user")
                user.put("content", prompt)
                messages.put(user)

                val body = JSONObject()
                body.put("model", "gpt-4o-mini")
                body.put("messages", messages)
                body.put("temperature", 0.7)

                val connection = (URL("https://api.openai.com/v1/chat/completions").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                val responseCode = connection.responseCode
                val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
                val responseText = BufferedReader(InputStreamReader(stream)).use { it.readText() }
                connection.disconnect()

                val answer = if (responseCode in 200..299) {
                    JSONObject(responseText)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                        .trim()
                } else {
                    "Не успях да се свържа с ChatGPT. Провери API ключа и интернет връзката."
                }

                conversation.put(user)
                val assistant = JSONObject()
                assistant.put("role", "assistant")
                assistant.put("content", answer)
                conversation.put(assistant)
                while (conversation.length() > 20) conversation.remove(0)
                speakOnMain(answer)
            } catch (_: Exception) {
                speakOnMain("Възникна грешка при връзката с ChatGPT.")
            }
        }.start()
    }

    private fun speakOnMain(text: String) {
        handler.post {
            setStatus("ГОВОРИ")
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_${System.currentTimeMillis()}")
            handler.postDelayed({
                setStatus("ГОТОВ")
                handler.postDelayed({ if (!recognitionActive) startListening() }, 600)
            }, (text.length * 55L).coerceIn(1400L, 10000L))
        }
    }
}
