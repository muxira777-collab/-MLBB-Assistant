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
    private val database by lazy { MlbbDatabase.load(this) }

    private val refresh = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("capture_state", MODE_PRIVATE)
            val detected = prefs.getString("detected", "").orEmpty()
            val status = prefs.getString("status", "Ekran tahlili yoqilmagan").orEmpty()
            val aiStatus = prefs.getString("ai_status", "Portret AI yuklanmoqda").orEmpty()
            val left = parseSide(prefs.getString("vision_left", "").orEmpty())
            val right = parseSide(prefs.getString("vision_right", "").orEmpty())
            val localSide = prefs.getString("local_side", "Chap").orEmpty()
            val allies = if (localSide == "Chap") left else right
            val enemies = if (localSide == "Chap") right else left
            val enemyNames = enemies.map { it.first }.toSet()
            val allyNames = allies.map { it.first }.toSet()
            val role = prefs.getString("preferred_role", "Tank / Roam").orEmpty()
            val roleLabel = if (role.contains("Mage", true)) "Mage / Mid" else "Tank / Roam"

            val lines = mutableListOf<String>()
            lines += "⚡ MLBB ASSISTANT"
            lines += if (status.contains("FAOL", true) || status.contains("OCR faol", true))
                "● EKRAN KUZATILMOQDA" else "○ EKRAN: $status"
            lines += if (aiStatus.startsWith("Offline portret AI tayyor"))
                "● PORTRET AI TAYYOR" else "○ AI: $aiStatus"
            lines += "━━━━━━━━━━━━"
            lines += "🛡 BIZ: ${allies.size}/5  •  ⚔ RAQIB: ${enemies.size}/5"
            if (allies.isNotEmpty()) lines += "🟢 Biz: " + allies.joinToString { it.first }
            if (enemies.isNotEmpty()) lines += "🔴 Raqib: " + enemies.joinToString { it.first }
            if (enemies.isNotEmpty()) {
                val recs = database.recommend(enemyNames, allyNames, roleLabel).take(3)
                lines += "━━━━━━━━━━━━"
                lines += "🎯 SIZGA TAVSIYA (${roleLabel})"
                if (recs.isEmpty()) lines += "Aniq counter topilmadi"
                recs.forEachIndexed { index, score ->
                    val marker = when (index) { 0 -> "⭐"; 1 -> "➜"; else -> "•" }
                    lines += "$marker ${score.hero.name}"
                }
                val firstHero = recs.firstOrNull()?.hero?.name ?: if (roleLabel.startsWith("Mage")) "Vexana" else "Tigreal"
                val early = database.recommendItems(enemyNames, "Early game", firstHero).take(2)
                val late = database.recommendItems(enemyNames, "Late game", firstHero).take(2)
                if (early.isNotEmpty()) lines += "🟡 BOSHLANISH: " + early.joinToString { it.name }
                if (late.isNotEmpty()) lines += "🔵 OXIRI: " + late.joinToString { it.name }
                val talents = database.talentsFor(roleLabel)
                if (talents.isNotEmpty()) lines += "🔮 TALENT: " + talents.joinToString("  ›  ") { it.name }
            } else {
                lines += "🎯 Raqib portretlari aniqlanishi kutilmoqda"
                if (detected.isNotBlank()) lines += "OCR: $detected"
            }
            lines += "━━━━━━━━━━━━"
            lines += "⚙ Tomon: $localSide  •  Rol: $roleLabel"
            statusView?.text = lines.joinToString("\n")
            handler.postDelayed(this, 1800)
        }
    }

    private fun parseSide(raw: String): List<Pair<String, Float>> =
        raw.split(",").mapNotNull { entry ->
            val parts = entry.split("|")
            if (parts.size < 2) null else {
                val confidence = parts[1].toFloatOrNull() ?: 0f
                if (confidence < 0.52f) null else parts[0] to confidence
            }
        }.distinctBy { it.first }.take(5)

    override fun onCreate() {
        super.onCreate()
        val channelId = "mlbb_assistant_overlay"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(channelId, "MLBB Assistant", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(this, channelId).setContentTitle("MLBB Assistant faol")
                .setContentText("Draft, counter-pick va build tavsiyalari").setSmallIcon(android.R.drawable.ic_dialog_info).build()
        else Notification.Builder(this).setContentTitle("MLBB Assistant faol")
            .setSmallIcon(android.R.drawable.ic_dialog_info).build()
        startForeground(41, notification)
        showPanel()
        handler.post(refresh)
    }

    private fun showPanel() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 16, 22, 16)
            setBackgroundColor(0xF2182035.toInt())
        }
        root.addView(TextView(this).apply {
            text = "⚡ MLBB ASSISTANT"
            setTextColor(0xFF4DE0C1.toInt()); textSize = 14f
        })
        statusView = TextView(this).apply {
            setTextColor(-1); textSize = 12f; setPadding(0, 10, 0, 12)
        }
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