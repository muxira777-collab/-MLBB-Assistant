package com.mlbbassistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class FloatingAssistantService : Service() {
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    private var statusView: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("capture_state", MODE_PRIVATE)
            val detected = prefs.getString("detected", "").orEmpty()
            val status = prefs.getString("status", "ekran tahlili yoqilmagan").orEmpty()
            val raw = prefs.getString("ocr_text", "").orEmpty()
            val updated = prefs.getLong("updated", 0L)
            val age = if (updated == 0L) "hali ekran tahlili yoqilmagan" else "yangilangan: " + ((System.currentTimeMillis() - updated) / 1000) + " soniya oldin"
            statusView?.text = status + "\n" +
                (if (detected.isBlank()) "Hero nomlari: topilmadi" else "Topilgan hero: $detected") +
                (if (raw.isBlank()) "" else "\nOCR matni: " + raw.take(180)) + "\n" + age
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val channelId = "mlbb_assistant_overlay"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channelId, "MLBB Assistant", NotificationManager.IMPORTANCE_LOW))
        val notification = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(this, channelId).setContentTitle("MLBB Assistant faol")
                .setContentText("Ekran matni va draft holatini tahlil qiladi").setSmallIcon(android.R.drawable.ic_dialog_info).build()
        else Notification.Builder(this).setContentTitle("MLBB Assistant faol").setSmallIcon(android.R.drawable.ic_dialog_info).build()
        startForeground(41, notification)
        showPanel()
        handler.post(refresh)
    }

    private fun showPanel() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 16, 22, 16)
            setBackgroundColor(0xEE151D32.toInt())
        }
        root.addView(TextView(this).apply { text = "MLBB ASSISTANT • OCR"; setTextColor(0xFF4DE0C1.toInt()); textSize = 14f })
        statusView = TextView(this).apply { setTextColor(-1); textSize = 12f; setPadding(0, 10, 0, 12) }
        root.addView(statusView)
        root.addView(TextView(this).apply {
            text = "✕ YOPISH"; setTextColor(0xFF4DE0C1.toInt()); textSize = 13f
            setOnClickListener { stopSelf() }
        })
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = 16; y = 180 }
        panel = root
        windowManager?.addView(root, params)
    }
    override fun onDestroy() {
        handler.removeCallbacks(refresh)
        panel?.let { windowManager?.removeView(it) }
        panel = null
        statusView = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
