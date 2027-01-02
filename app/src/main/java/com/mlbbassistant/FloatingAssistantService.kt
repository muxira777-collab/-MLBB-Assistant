package com.mlbbassistant

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Draggable, collapsible in-game floating assistant overlay for Mobile Legends: Bang Bang.
 * Features:
 * - Drag header/bubble anywhere on screen
 * - Collapse to compact pill so it never blocks gameplay or hero picking
 * - Switch ALL 5 lanes (All, Roam, Mid, Gold, EXP, Jungle) and team side (Chap / O'ng)
 * - Toggle between Draft counter-pick badges and Early/Mid/Late item builds + talents
 */
class FloatingAssistantService : Service() {
    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var bubbleView: TextView? = null
    private var panelView: LinearLayout? = null
    private var headerTitle: TextView? = null
    private var bodyContainer: LinearLayout? = null
    private var draftTabBtn: TextView? = null
    private var buildTabBtn: TextView? = null
    private var sideBtn: TextView? = null
    private var laneButtons: MutableMap<String, TextView> = mutableMapOf()
    private var layoutParams: WindowManager.LayoutParams? = null

    private var collapsed = false
    private var activeTab = "DRAFT" // DRAFT or BUILD
    private val handler = Handler(Looper.getMainLooper())
    private val database by lazy { MlbbDatabase.load(this) }

    private val refresh = object : Runnable {
        override fun run() {
            renderState()
            handler.postDelayed(this, 1300L)
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    private fun roundedBg(fillColor: Int, radiusDp: Int = 12, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != 0 && strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    override fun onCreate() {
        super.onCreate()
        val channelId = "mlbb_assistant_overlay"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "MLBB Assistant Overlay", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, channelId)
                .setContentTitle("MLBB Assistant faol")
                .setContentText("Counter-pick, ishoralar va early/late build")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("MLBB Assistant faol")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()
        }
        startForeground(41, notification)
        buildOverlay()
        handler.post(refresh)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDrag(target: View, onClick: (() -> Unit)? = null) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        target.setOnTouchListener { _, event ->
            val lp = layoutParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = lp.x
                    initialY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    // Gravity is TOP|END so moving right decreases x offset.
                    lp.x = (initialX - dx).coerceAtLeast(0)
                    lp.y = (initialY + dy).coerceAtLeast(0)
                    rootView?.let { windowManager?.updateViewLayout(it, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onClick?.invoke()
                    true
                }
                else -> false
            }
        }
    }

    private fun smallButton(label: String, textColor: Int, bgColor: Int = 0xFF25314F.toInt(), onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(textColor)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBg(bgColor, 8)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { onClick() }
        }

    private fun buildOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Collapsed floating pill
        val bubble = TextView(this).apply {
            text = "⚡ MLBB"
            setTextColor(0xFF0B1020.toInt())
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBg(0xF04DE0C1.toInt(), 18, 0xFF0B1020.toInt(), 1)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            visibility = View.GONE
        }
        attachDrag(bubble) {
            collapsed = false
            updateVisibility()
        }

        // Expanded floating panel
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(0xEA0F172A.toInt(), 14, 0xAA4DE0C1.toInt(), 1)
            setPadding(dp(10), dp(8), dp(10), dp(9))
        }

        // Top draggable header row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "⚡ MLBB AI"
            setTextColor(0xFF4DE0C1.toInt())
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(0, dp(2), dp(8), dp(2))
        }
        headerTitle = title
        header.addView(title)

        val btnReset = smallButton("↻", 0xFFFFD36E.toInt()) {
            AssistantPrefs.clearDraftState(this)
            renderState()
        }
        val btnOpen = smallButton("↗", 0xFFFFFFFF.toInt()) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        val btnMin = smallButton("—", 0xFF4DE0C1.toInt()) {
            collapsed = true
            updateVisibility()
        }
        val btnClose = smallButton("✕", 0xFFFF6B6B.toInt()) { stopSelf() }

        listOf(btnReset, btnOpen, btnMin, btnClose).forEach { btn ->
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(4) }
            header.addView(btn, lp)
        }
        attachDrag(title)
        panel.addView(header)

        // Tab & Team Side row
        val controlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(4))
        }
        draftTabBtn = smallButton("🎯 Draft", 0xFFFFFFFF.toInt()) {
            activeTab = "DRAFT"
            renderState()
        }.also {
            controlRow.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(4) })
        }
        buildTabBtn = smallButton("🛡 Build", 0xFFFFFFFF.toInt()) {
            activeTab = "BUILD"
            renderState()
        }.also {
            controlRow.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(4) })
        }
        sideBtn = smallButton("Chap", 0xFF4DE0C1.toInt()) {
            val prefs = AssistantPrefs.prefs(this)
            val cur = prefs.getString(AssistantPrefs.KEY_LOCAL_SIDE, AssistantPrefs.SIDE_LEFT)
            val next = if (cur == AssistantPrefs.SIDE_LEFT) AssistantPrefs.SIDE_RIGHT else AssistantPrefs.SIDE_LEFT
            prefs.edit().putString(AssistantPrefs.KEY_LOCAL_SIDE, next).apply()
            renderState()
        }.also {
            controlRow.addView(it)
        }
        panel.addView(controlRow)

        // Lane switcher (All 5 lanes + All)
        val laneScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(2), 0, dp(5))
        }
        val laneRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        laneButtons.clear()
        AssistantPrefs.ALL_ROLES.forEach { role ->
            val short = AssistantPrefs.roleShortLabel(role)
            val btn = TextView(this).apply {
                text = short
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener {
                    AssistantPrefs.prefs(this@FloatingAssistantService).edit()
                        .putString(AssistantPrefs.KEY_PREFERRED_ROLE, role)
                        .apply()
                    renderState()
                }
            }
            laneButtons[role] = btn
            laneRow.addView(
                btn,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { rightMargin = dp(4) }
            )
        }
        laneScroll.addView(laneRow)
        panel.addView(laneScroll)

        // Dynamic content container
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(2), dp(2), 0)
        }
        bodyContainer = body
        panel.addView(body)

        root.addView(bubble)
        root.addView(panel, LinearLayout.LayoutParams(dp(260), LinearLayout.LayoutParams.WRAP_CONTENT))

        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(10)
            y = dp(56)
        }
        rootView = root
        bubbleView = bubble
        panelView = panel
        layoutParams = params
        windowManager?.addView(root, params)
    }

    private fun updateVisibility() {
        bubbleView?.visibility = if (collapsed) View.VISIBLE else View.GONE
        panelView?.visibility = if (collapsed) View.GONE else View.VISIBLE
    }

    private fun addLine(text: String, color: Int = 0xFFE5E7EB.toInt(), sizeSp: Float = 11f, bold: Boolean = false, topPadDp: Int = 2) {
        val body = bodyContainer ?: return
        body.addView(TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = sizeSp
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(topPadDp), 0, 0)
        })
    }

    private fun renderState() {
        val prefs = AssistantPrefs.prefs(this)
        val captureActive = prefs.getBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, false)
        val aiReady = prefs.getBoolean(AssistantPrefs.KEY_AI_READY, false)
        val status = prefs.getString(AssistantPrefs.KEY_STATUS, "Ekran tahlili o‘chiq").orEmpty()
        val ocrDetected = AssistantPrefs.parseNameSet(prefs.getString(AssistantPrefs.KEY_DETECTED_OCR, "").orEmpty())
        val localSide = prefs.getString(AssistantPrefs.KEY_LOCAL_SIDE, AssistantPrefs.SIDE_LEFT) ?: AssistantPrefs.SIDE_LEFT
        val role = AssistantPrefs.normalizeRole(prefs.getString(AssistantPrefs.KEY_PREFERRED_ROLE, "Barchasi"))
        val selectedBuildHero = prefs.getString(AssistantPrefs.KEY_SELECTED_HERO, "").orEmpty()

        val enemies = AssistantPrefs.mergedEnemies(this, minConfidence = 0.58f)
        val allies = AssistantPrefs.mergedAllies(this, minConfidence = 0.58f)
        val recs = database.recommend(enemies, allies, role, limit = 4)

        // Update collapsed bubble badge
        bubbleView?.text = when {
            enemies.isNotEmpty() && recs.isNotEmpty() -> "⚡ ${recs.first().hero.name} (${enemies.size}/5)"
            enemies.isNotEmpty() -> "⚡ Raqib ${enemies.size}/5"
            captureActive && aiReady -> "⚡ AI ●"
            else -> "⚡ MLBB"
        }

        // Update header & toggle button highlights
        val dot = when {
            captureActive && aiReady -> "🟢"
            captureActive || aiReady -> "🟡"
            else -> "🔴"
        }
        headerTitle?.text = "$dot MLBB AI • ${AssistantPrefs.roleShortLabel(role)}"
        draftTabBtn?.background = roundedBg(if (activeTab == "DRAFT") 0xFF8B6CFF.toInt() else 0xFF25314F.toInt(), 8)
        draftTabBtn?.gravity = Gravity.CENTER
        buildTabBtn?.background = roundedBg(if (activeTab == "BUILD") 0xFF8B6CFF.toInt() else 0xFF25314F.toInt(), 8)
        buildTabBtn?.gravity = Gravity.CENTER
        sideBtn?.text = if (localSide == AssistantPrefs.SIDE_LEFT) "Biz:◀" else "Biz:▶"

        laneButtons.forEach { (r, btn) ->
            val selected = r == role
            btn.background = roundedBg(if (selected) 0xFF4DE0C1.toInt() else 0xFF1E293B.toInt(), 8)
            btn.setTextColor(if (selected) 0xFF0B1020.toInt() else 0xFFCBD5E1.toInt())
        }

        val body = bodyContainer ?: return
        body.removeAllViews()

        if (activeTab == "DRAFT") {
            if (!captureActive && enemies.isEmpty()) {
                addLine("⚠ Ekran tahlili yoqilmagan — ilovadan boshlang.", 0xFFFFD36E.toInt(), 10.5f)
            } else {
                val aiTag = if (aiReady) "AI tayyor" else "AI yuklanmoqda..."
                addLine("$aiTag • Biz ${allies.size}/5 | Raqib ${enemies.size}/5", 0xFF94A3B8.toInt(), 10f)
            }
            if (enemies.isNotEmpty()) {
                addLine("🔴 Raqib: ${enemies.joinToString()}", 0xFFFF8A8A.toInt(), 10.5f, bold = true, topPadDp = 3)
            }
            if (allies.isNotEmpty()) {
                addLine("🟢 Biz: ${allies.joinToString()}", 0xFF6EE7B7.toInt(), 10f, topPadDp = 1)
            }
            if (enemies.isEmpty() && ocrDetected.isNotEmpty()) {
                addLine("OCR: ${ocrDetected.joinToString()}", 0xFFFFD36E.toInt(), 10f, topPadDp = 2)
            }

            val threats = database.analyzeThreats(enemies)
            if (threats.tags.isNotEmpty()) {
                addLine("⚠ ${threats.tags.take(3).joinToString(" • ")}", 0xFFFFD36E.toInt(), 10f, bold = true, topPadDp = 3)
            }

            addLine(
                if (enemies.isEmpty()) "🔥 Meta pick (${AssistantPrefs.roleShortLabel(role)}):"
                else "🎯 Counter tavsiyalar (${AssistantPrefs.roleShortLabel(role)}):",
                0xFF4DE0C1.toInt(), 11f, bold = true, topPadDp = 5
            )
            recs.forEach { item ->
                val badgeColor = when {
                    item.badge.startsWith("★") -> 0xFF4DE0C1.toInt()
                    item.badge.startsWith("▲") -> 0xFF93C5FD.toInt()
                    item.badge.startsWith("🔥") -> 0xFFFFD36E.toInt()
                    else -> 0xFFE2E8F0.toInt()
                }
                val wrText = item.hero.meta?.let { " [${it.tier}]" }.orEmpty()
                val counterNote = if (item.counteredEnemies.isNotEmpty()) {
                    " → ${item.counteredEnemies.take(2).joinToString()} qarshi"
                } else ""
                addLine(
                    "${item.badge} ${item.hero.name}$wrText$counterNote",
                    badgeColor,
                    11f,
                    bold = item.counteredEnemies.isNotEmpty(),
                    topPadDp = 2
                )
            }
            if (enemies.isEmpty()) {
                addLine(status.take(58), 0xFF64748B.toInt(), 9.5f, topPadDp = 4)
            }
        } else {
            // BUILD TAB: Early -> Mid -> Late items + Emblem/Talents
            val targetHero = when {
                selectedBuildHero.isNotBlank() && database.findHero(selectedBuildHero) != null -> selectedBuildHero
                recs.isNotEmpty() -> recs.first().hero.name
                else -> "Tigreal"
            }
            val plan = database.recommendBuildPlan(enemies, targetHero, role)
            val emblem = database.emblemFor(role, targetHero)
            val talents = database.talentsFor(role, targetHero)

            addLine("⚔ Build: $targetHero", 0xFF4DE0C1.toInt(), 11.5f, bold = true, topPadDp = 2)
            if (plan.threats.tags.isNotEmpty()) {
                addLine("⚠ ${plan.threats.tags.take(3).joinToString(" • ")}", 0xFFFFD36E.toInt(), 10f, topPadDp = 2)
            }
            plan.boots?.let { b ->
                addLine("🥾 ${b.name}", 0xFFFDE68A.toInt(), 10.5f, bold = true, topPadDp = 4)
            }
            addLine("🟡 BOSHLANISH (Early):", 0xFFFFD36E.toInt(), 10.5f, bold = true, topPadDp = 3)
            addLine(plan.early.joinToString(" → ") { it.name }.ifBlank { "—" }, 0xFFFFFFFF.toInt(), 10.5f, topPadDp = 1)
            addLine("🟣 O‘RTA (Mid):", 0xFFC4B5FD.toInt(), 10.5f, bold = true, topPadDp = 3)
            addLine(plan.mid.joinToString(" → ") { it.name }.ifBlank { "—" }, 0xFFFFFFFF.toInt(), 10.5f, topPadDp = 1)
            addLine("🔵 OXIRI (Late):", 0xFF7DD3FC.toInt(), 10.5f, bold = true, topPadDp = 3)
            addLine(plan.late.joinToString(" → ") { it.name }.ifBlank { "—" }, 0xFFFFFFFF.toInt(), 10.5f, topPadDp = 1)
            addLine("🔮 ${emblem.name}: ${talents.joinToString(" › ") { it.name }}", 0xFF6EE7B7.toInt(), 10f, topPadDp = 4)
            plan.notes.firstOrNull()?.let { note ->
                addLine("💡 $note", 0xFFFFD36E.toInt(), 10f, topPadDp = 3)
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(refresh)
        rootView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {}
        }
        rootView = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}