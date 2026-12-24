package com.jarvis.assistant

import android.Manifest
import android.animation.ObjectAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: android.content.SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("jarvis", Context.MODE_PRIVATE)

        findViewById<Button>(R.id.overlayButton).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                Toast.makeText(this, "Плаващият прозорец е разрешен", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<Button>(R.id.notificationButton).setOnClickListener {
            startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        }
        findViewById<Button>(R.id.micButton).setOnClickListener { requestPermissionsAndStart() }
        findViewById<EditText>(R.id.apiKeyInput).setText(prefs.getString("openai_api_key", ""))
        findViewById<Button>(R.id.saveApiKeyButton).setOnClickListener {
            val key = findViewById<EditText>(R.id.apiKeyInput).text.toString().trim()
            if (key.isBlank()) {
                Toast.makeText(this, "Въведи API ключ.", Toast.LENGTH_SHORT).show()
            } else {
                prefs.edit().putString("openai_api_key", key).apply()
                Toast.makeText(this, "API ключът е запазен на телефона.", Toast.LENGTH_SHORT).show()
            }
        }

        animateReactor()
        updateInfo()
        showInstalledApps()
        requestPermissionsAndStart()
    }

    override fun onResume() {
        super.onResume()
        if (::prefs.isInitialized) {
            updateInfo()
            showInstalledApps()
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                ContextCompat.startForegroundService(this, Intent(this, JarvisService::class.java).setAction(JarvisService.ACTION_RESUME))
            }
        }
    }

    private fun animateReactor() {
        val pulse = findViewById<View>(R.id.reactorPulse)
        ObjectAnimator.ofFloat(pulse, "scaleX", 0.88f, 1.07f).apply {
            duration = 1300
            repeatMode = ObjectAnimator.REVERSE
            repeatCount = ObjectAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
        ObjectAnimator.ofFloat(pulse, "scaleY", 0.88f, 1.07f).apply {
            duration = 1300
            repeatMode = ObjectAnimator.REVERSE
            repeatCount = ObjectAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    private fun updateInfo() {
        val battery = (getSystemService(BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        val connection = when {
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Мобилни данни"
            else -> "Няма връзка"
        }
        val time = SimpleDateFormat("HH:mm", Locale("bg", "BG")).format(Date())
        val date = SimpleDateFormat("dd MMMM yyyy", Locale("bg", "BG")).format(Date())
        val notifications = JarvisNotificationListener.latestCount
        findViewById<TextView>(R.id.infoText).text = "БАТЕРИЯ  $battery%     •     МРЕЖА  $connection\nЧАС  $time     •     ДАТА  $date\nИЗВЕСТИЯ  $notifications"
    }

    @Suppress("DEPRECATION")
    private fun showInstalledApps() {
        val grid = findViewById<GridLayout>(R.id.installedApps)
        val apps = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PackageManager.MATCH_ALL
        ).distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase(Locale("bg", "BG")) }

        grid.removeAllViews()
        findViewById<TextView>(R.id.appCount).text = "Намерени приложения: ${apps.size}"
        val iconSize = (resources.displayMetrics.density * 28).toInt()
        for (app in apps) {
            val tile = TextView(this).apply {
                text = app.loadLabel(packageManager).toString()
                setTextColor(Color.rgb(205, 241, 252))
                textSize = 11f
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(5, 12, 5, 10)
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.app_tile)
                val icon = app.loadIcon(packageManager)
                icon.setBounds(0, 0, iconSize, iconSize)
                setCompoundDrawables(null, icon, null, null)
                compoundDrawablePadding = 7
                contentDescription = "Отвори $text"
                setOnClickListener { launchApp(app) }
            }
            val params = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(4, 4, 4, 4)
            }
            grid.addView(tile, params)
        }
    }

    private fun launchApp(app: ResolveInfo) {
        val launchIntent = packageManager.getLaunchIntentForPackage(app.activityInfo.packageName)
        if (launchIntent == null) {
            Toast.makeText(this, "Това приложение няма бутон за стартиране", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(launchIntent)
    }

    private fun requestPermissionsAndStart() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.RECORD_AUDIO)
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 100)
        } else {
            ContextCompat.startForegroundService(this, Intent(this, JarvisService::class.java))
            findViewById<TextView>(R.id.statusText).text = "СЛУША"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) requestPermissionsAndStart()
    }
}
