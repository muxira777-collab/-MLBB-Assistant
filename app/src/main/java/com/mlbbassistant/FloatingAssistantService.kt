package com.mlbbassistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class FloatingAssistantService : Service() {
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    override fun onCreate() {
        super.onCreate()
        val channelId = "mlbb_assistant_overlay"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channelId, "MLBB Assistant", NotificationManager.IMPORTANCE_LOW))
        val notification: Notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId).setContentTitle("MLBB Assistant faol").setContentText("Suzuvchi yordamchi panel ishlayapti").setSmallIcon(android.R.drawable.ic_dialog_info).build() else Notification.Builder(this).setContentTitle("MLBB Assistant faol").setSmallIcon(android.R.drawable.ic_dialog_info).build()
        startForeground(41, notification)
        showPanel()
    }
    private fun showPanel() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 16, 22, 16); setBackgroundColor(0xEE151D32.toInt()) }
        root.addView(TextView(this).apply { text = "MLBB ASSISTANT  •  BETA"; setTextColor(0xFF4DE0C1.toInt()); textSize = 14f })
        root.addView(TextView(this).apply { text = "Suzuvchi panel yoqildi. Draftni hozircha ilova ichida qo‘lda belgilang. Avtomatik ekran tanish keyingi bosqichda."; setTextColor(-1); textSize = 12f; setPadding(0, 10, 0, 12) })
        root.addView(TextView(this).apply { text = "✕ YOPISH"; setTextColor(0xFF4DE0C1.toInt()); textSize = 13f; setOnClickListener { stopSelf() } })
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.END; x = 16; y = 180 }
        panel = root
        windowManager?.addView(root, params)
    }
    override fun onDestroy() { panel?.let { windowManager?.removeView(it) }; panel = null; stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}