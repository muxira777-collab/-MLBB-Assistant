package com.mlbbassistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlinx.coroutines.runBlocking
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var busy = false
    private var lastFrame = 0L
    private var knownHeroNames: List<String> = emptyList()
    private val vision by lazy { OfflineHeroVision(this) }
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override fun onCreate() {
        super.onCreate()
        val channel = "mlbb_capture"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(channel, "MLBB ekran tahlili", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(this, channel).setContentTitle("MLBB Assistant ekranni taniyapti")
                .setContentText("Faqat ekrandagi ko‘rinadigan matn tahlil qilinadi").setSmallIcon(android.R.drawable.ic_menu_search).build()
        else Notification.Builder(this).setContentTitle("MLBB Assistant ekran tahlili")
            .setSmallIcon(android.R.drawable.ic_menu_search).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(42, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(42, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("capture_state", MODE_PRIVATE)
        prefs.edit().putString("status", "Ekran ruxsati qabul qilindi, xizmat ishga tushmoqda...").apply()
        val resultCode = intent?.getIntExtra("resultCode", 0) ?: 0
        val data: Intent? = extractProjectionIntent(intent)
        if (data == null || resultCode == 0) {
            prefs.edit().putString("status", "XATO: ekran ulashish ruxsati kelmadi. Ilovadan qayta boshlang.").apply()
            stopSelf(); return START_NOT_STICKY
        }
        try {
            val managerProjection = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = managerProjection.getMediaProjection(resultCode, data)
            knownHeroNames = MlbbDatabase.load(this).heroes.map { it.name }
            Thread {
                runBlocking {
                    vision.prepare { state ->
                        getSharedPreferences("capture_state", MODE_PRIVATE).edit().putString("ai_status", state).apply()
                    }
                }
            }.start()
            startCapture()
            prefs.edit().putString("status", "Ekran tasviri faol. Draft ekrani ko‘rinishini kutyapman...").apply()
        } catch (e: Exception) {
            prefs.edit().putString("status", "XATO: " + e.javaClass.simpleName + ": " + (e.message ?: "capture ishga tushmadi")).apply()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun extractProjectionIntent(source: Intent?): Intent? {
        return if (Build.VERSION.SDK_INT >= 33) source?.getParcelableExtra("data", Intent::class.java)
        else source?.getParcelableExtra<Intent>("data")
    }

    private fun startCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi
        thread = HandlerThread("mlbb-screen-ocr").also { it.start() }
        handler = Handler(thread!!.looper)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader?.setOnImageAvailableListener({ source ->
            val now = System.currentTimeMillis()
            if (busy || now - lastFrame < 1400) {
                source.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            busy = true
            lastFrame = now
            try {
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * width
                val full = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(plane.buffer)
                val bitmap = Bitmap.createBitmap(full, 0, 0, width, height)
                full.recycle()
                image.close()
                getSharedPreferences("capture_state", MODE_PRIVATE).edit().putString("status", "Ekran tasviri olindi, OCR tahlil qilmoqda...").apply()
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { result ->
                        val visibleText = result.textBlocks.flatMap { block -> block.lines.map { it.text } }
                        val normalized = visibleText.joinToString(" ").lowercase().replace(Regex("[^a-z0-9 ]"), " ")
                        val detected = knownHeroNames.filter { heroName ->
                            val name = heroName.lowercase().replace(Regex("[^a-z0-9 ]"), " ").trim()
                            name.length >= 3 && Regex("\\b" + Regex.escape(name) + "\\b").containsMatchIn(normalized)
                        }.distinct().take(10)
                        getSharedPreferences("capture_state", MODE_PRIVATE).edit()
                            .putString("detected", detected.joinToString(","))
                            .putString("ocr_text", visibleText.take(30).joinToString(" | "))
                            .putString("status", if (visibleText.isEmpty()) "OCR ishlayapti, lekin o‘qiladigan matn topilmadi." else "OCR faol: " + visibleText.size + " qator o‘qildi; " + detected.size + " ta hero nomi mos keldi.")
                            .putLong("updated", System.currentTimeMillis()).apply()
                        Thread {
                            try {
                                val modelStatus = getSharedPreferences("capture_state", MODE_PRIVATE).getString("ai_status", "").orEmpty()
                                if (modelStatus.startsWith("Offline portret AI tayyor")) {
                                    val left = classifySide(bitmap, true)
                                    val right = classifySide(bitmap, false)
                                    getSharedPreferences("capture_state", MODE_PRIVATE).edit()
                                        .putString("vision_left", left.joinToString(",") { "${it.first}|${it.second}" })
                                        .putString("vision_right", right.joinToString(",") { "${it.first}|${it.second}" })
                                        .putString("ai_status", "AI tahlili: chap ${left.size}/5, o‘ng ${right.size}/5 portret topildi.")
                                        .apply()
                                }
                            } catch (e: Exception) {
                                getSharedPreferences("capture_state", MODE_PRIVATE).edit()
                                    .putString("ai_status", "Portret AI xatosi: " + (e.message ?: e.javaClass.simpleName)).apply()
                            } finally {
                                bitmap.recycle()
                                busy = false
                            }
                        }.start()
                    }
                    .addOnFailureListener { error ->
                        getSharedPreferences("capture_state", MODE_PRIVATE).edit()
                            .putString("status", "OCR XATOSI: " + (error.message ?: error.javaClass.simpleName)).apply()
                        bitmap.recycle()
                        busy = false
                    }
            } catch (e: Exception) {
                getSharedPreferences("capture_state", MODE_PRIVATE).edit().putString("status", "CAPTURE XATOSI: " + (e.message ?: e.javaClass.simpleName)).apply()
                image.close()
                busy = false
            }
        }, handler)
        // Android 14+ requires the MediaProjection callback to be registered
        // before createVirtualDisplay(), otherwise screen capture can fail.
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                getSharedPreferences("capture_state", MODE_PRIVATE).edit()
                    .putString("status", "Ekran ulashish to‘xtatildi. Qayta boshlash uchun ruxsat bering.")
                    .apply()
                stopSelf()
            }
        }, handler)
        virtualDisplay = projection?.createVirtualDisplay(
            "MLBB Assistant Capture", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, handler
        )
        if (virtualDisplay == null) {
            throw IllegalStateException("VirtualDisplay yaratilmadi — ekran ulashish ruxsati yoki Android cheklovi")
        }
        getSharedPreferences("capture_state", MODE_PRIVATE).edit()
            .putString("status", "EKRAN TASVIRI FAOL: har 1.4 soniyada kadr olinadi.")
            .apply()
    }


    /**
     * First-pass portrait crops for the common landscape draft layout.
     * Use square crops centered in the outer side columns; the previous
     * implementation fed wide 22%-screen rectangles to a square portrait model.
     * This is still a layout heuristic and must be validated on-device.
     */
    private fun classifySide(frame: Bitmap, leftSide: Boolean): List<Pair<String, Float>> {
        val w = frame.width
        val h = frame.height
        val cropSize = minOf((w * 0.135f).toInt(), (h * 0.135f).toInt()).coerceAtLeast(2)
        val centerX = (w * if (leftSide) 0.105f else 0.895f).toInt()
        val x0 = (centerX - cropSize / 2).coerceIn(0, w - cropSize)
        val topMargin = (h * 0.17f).toInt()
        val usableHeight = (h * 0.66f).toInt()
        val found = mutableListOf<Pair<String, Float>>()
        for (slot in 0 until 5) {
            val centerY = topMargin + ((slot + 0.5f) * usableHeight / 5f).toInt()
            val y0 = (centerY - cropSize / 2).coerceIn(0, h - cropSize)
            val crop = Bitmap.createBitmap(frame, x0, y0, cropSize, cropSize)
            try {
                val prediction = vision.predict(crop)
                prediction.hero?.let { found.add(it to prediction.confidence) }
            } finally {
                crop.recycle()
            }
        }
        return found
    }

    override fun onDestroy() {
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
        thread?.quitSafely()
        recognizer.close()
        vision.close()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
