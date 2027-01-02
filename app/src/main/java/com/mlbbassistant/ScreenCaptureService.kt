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
                    }
                    .addOnFailureListener { error ->
                        getSharedPreferences("capture_state", MODE_PRIVATE).edit().putString("status", "OCR XATOSI: " + (error.message ?: error.javaClass.simpleName)).apply()
                    }
                    .addOnCompleteListener {
                        bitmap.recycle()
                        busy = false
                    }
            } catch (e: Exception) {
                getSharedPreferences("capture_state", MODE_PRIVATE).edit().putString("status", "CAPTURE XATOSI: " + (e.message ?: e.javaClass.simpleName)).apply()
                image.close()
                busy = false
            }
        }, handler)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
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

    override fun onDestroy() {
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
        thread?.quitSafely()
        recognizer.close()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
