package com.mlbbassistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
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
import android.view.Surface
import android.view.WindowManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Foreground MediaProjection service that watches the screen during Mobile Legends Ranked draft.
 *
 * Key fixes in v1.3.0:
 * 1. Dynamically resizes VirtualDisplay + ImageReader when rotating from Portrait (app) -> Landscape (MLBB).
 * 2. Uses OfflineHeroVision.isReady boolean instead of a broken UI-status string prefix check.
 * 3. Trims dark letterbox bars before computing draft-slot crop regions.
 * 4. Skips blank/uniform slots via fast luminance variance check and stops early on confident hits.
 * 5. Stabilizes detections across frames so animations do not erase confirmed picks.
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var displayManager: DisplayManager? = null
    private val aiExecutor = Executors.newSingleThreadExecutor()

    private var captureWidth = 0
    private var captureHeight = 0
    private var captureDensity = 0
    private var lastRotation = -1
    private var lastResetSeq = -1
    private var lastFrameMs = 0L

    @Volatile private var busy = false
    @Volatile private var destroyed = false

    private var knownHeroes: List<Pair<String, String>> = emptyList() // (displayName, normalizedKey)
    private val vision by lazy { OfflineHeroVision(this) }
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    // Per-side slot memory: slot index -> (heroName, confidence, missCount)
    private data class SlotMemory(val name: String, val confidence: Float, val misses: Int)
    private val leftMemory = mutableMapOf<Int, SlotMemory>()
    private val rightMemory = mutableMapOf<Int, SlotMemory>()

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (!destroyed && projection != null) {
                captureHandler?.post { ensureDisplaySizeMatches() }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val channel = "mlbb_capture"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(channel, "MLBB ekran tahlili", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, channel)
                .setContentTitle("MLBB Assistant ekranni kuzatmoqda")
                .setContentText("Draft paytida qahramonlar avtomatik aniqlanadi")
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("MLBB Assistant ekranni kuzatmoqda")
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .build()
        }
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(42, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(42, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = AssistantPrefs.prefs(this)
        val resultCode = intent?.getIntExtra("resultCode", 0) ?: 0
        val data: Intent? = extractProjectionIntent(intent)
        if (data == null || resultCode == 0) {
            prefs.edit()
                .putBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, false)
                .putString(AssistantPrefs.KEY_STATUS, "XATO: ekran ulashish ruxsati kelmadi. Ilovadan qayta boshlang.")
                .apply()
            stopSelf()
            return START_NOT_STICKY
        }

        // Clean up any previous capture session before starting a new one.
        tearDownProjection()
        synchronized(leftMemory) { leftMemory.clear(); rightMemory.clear() }
        lastResetSeq = prefs.getInt(AssistantPrefs.KEY_RESET_SEQ, 0)

        try {
            val mpManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mpManager.getMediaProjection(resultCode, data)
            knownHeroes = MlbbDatabase.load(this).heroes.map { hero ->
                hero.name to normalizeOcrText(hero.name)
            }
            prefs.edit()
                .putBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, true)
                .putString(AssistantPrefs.KEY_STATUS, "FAOL: AI tayyorlanmoqda, MLBB ni oching...")
                .apply()

            aiExecutor.execute {
                runBlocking { vision.prepare() }
            }
            startCapture()
        } catch (e: Exception) {
            prefs.edit()
                .putBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, false)
                .putString(AssistantPrefs.KEY_STATUS, "XATO: ${e.javaClass.simpleName}: ${e.message ?: "capture ishga tushmadi"}")
                .apply()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun extractProjectionIntent(source: Intent?): Intent? =
        if (Build.VERSION.SDK_INT >= 33) source?.getParcelableExtra("data", Intent::class.java)
        else source?.getParcelableExtra("data")

    private fun currentScreenSize(): Triple<Int, Int, Int> {
        val metrics = DisplayMetrics()
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val display = wm.defaultDisplay
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        var w = metrics.widthPixels.coerceAtLeast(1)
        var h = metrics.heightPixels.coerceAtLeast(1)
        // Downscale oversized resolutions (keeping exact aspect ratio) for low RAM and fast AI scans.
        val maxDim = 1600f
        val largest = maxOf(w, h).toFloat()
        if (largest > maxDim) {
            val scale = maxDim / largest
            w = (w * scale).roundToInt().coerceAtLeast(2)
            h = (h * scale).roundToInt().coerceAtLeast(2)
        }
        // Keep even dimensions for encoder/ImageReader compatibility.
        if (w % 2 != 0) w -= 1
        if (h % 2 != 0) h -= 1
        return Triple(w, h, metrics.densityDpi)
    }

    private fun currentRotation(): Int {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        return wm.defaultDisplay.rotation
    }

    private fun startCapture() {
        captureThread = HandlerThread("mlbb-screen-capture").also { it.start() }
        captureHandler = Handler(captureThread!!.looper)
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        displayManager?.registerDisplayListener(displayListener, captureHandler)

        val (w, h, density) = currentScreenSize()
        captureWidth = w
        captureHeight = h
        captureDensity = density
        lastRotation = currentRotation()

        reader = createImageReader(w, h)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                AssistantPrefs.prefs(this@ScreenCaptureService).edit()
                    .putBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, false)
                    .putString(AssistantPrefs.KEY_STATUS, "Ekran ulashish to‘xtatildi. Qayta boshlash uchun ruxsat bering.")
                    .apply()
                stopSelf()
            }
        }, captureHandler)

        virtualDisplay = projection?.createVirtualDisplay(
            "MLBB Assistant Capture",
            w,
            h,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader?.surface,
            null,
            captureHandler
        )
        if (virtualDisplay == null) {
            throw IllegalStateException("VirtualDisplay yaratilmadi — ekran ulashish ruxsatini tekshiring")
        }
        val orient = if (w > h) "Landscape" else "Portrait"
        AssistantPrefs.prefs(this).edit()
            .putBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, true)
            .putString(AssistantPrefs.KEY_FRAME_INFO, "$orient ${w}×${h} • kutilmoqda")
            .putString(AssistantPrefs.KEY_STATUS, "FAOL: MLBB Ranked Draft ekraniga kiring")
            .apply()
    }

    private fun ensureDisplaySizeMatches() {
        val vd = virtualDisplay ?: return
        val (w, h, density) = currentScreenSize()
        val rot = currentRotation()
        if (w == captureWidth && h == captureHeight && rot == lastRotation) return
        if (busy) return
        try {
            val oldReader = reader
            val newReader = createImageReader(w, h)
            vd.resize(w, h, density)
            vd.setSurface(newReader.surface)
            reader = newReader
            captureWidth = w
            captureHeight = h
            captureDensity = density
            lastRotation = rot
            oldReader?.close()
            val orient = if (w > h) "Landscape" else "Portrait"
            AssistantPrefs.prefs(this).edit()
                .putString(AssistantPrefs.KEY_FRAME_INFO, "$orient ${w}×${h} • o‘lcham yangilandi")
                .apply()
        } catch (e: Exception) {
            AssistantPrefs.prefs(this).edit()
                .putString(AssistantPrefs.KEY_FRAME_INFO, "Resize xato: ${e.message ?: e.javaClass.simpleName}")
                .apply()
        }
    }

    private fun createImageReader(w: Int, h: Int): ImageReader {
        val ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        ir.setOnImageAvailableListener({ source ->
            val now = System.currentTimeMillis()
            if (destroyed) {
                source.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            if (busy || now - lastFrameMs < 1800L) {
                source.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            val (expectedW, expectedH, _) = currentScreenSize()
            if (expectedW != captureWidth || expectedH != captureHeight) {
                source.acquireLatestImage()?.close()
                captureHandler?.post { ensureDisplaySizeMatches() }
                return@setOnImageAvailableListener
            }
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            busy = true
            lastFrameMs = now
            val bitmap = try {
                val plane = image.planes[0]
                val buf = plane.buffer
                buf.rewind()
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = (rowStride - pixelStride * image.width).coerceAtLeast(0)
                val fullWidth = image.width + rowPadding / pixelStride
                val full = Bitmap.createBitmap(fullWidth, image.height, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(buf)
                if (fullWidth == image.width) full
                else Bitmap.createBitmap(full, 0, 0, image.width, image.height).also { full.recycle() }
            } catch (e: Exception) {
                AssistantPrefs.prefs(this).edit()
                    .putString(AssistantPrefs.KEY_STATUS, "CAPTURE XATOSI: ${e.message ?: e.javaClass.simpleName}")
                    .apply()
                busy = false
                null
            } finally {
                image.close()
            } ?: return@setOnImageAvailableListener

            aiExecutor.execute {
                processFrame(bitmap)
            }
        }, captureHandler)
        return ir
    }

    private fun processFrame(bitmap: Bitmap) {
        if (destroyed) {
            bitmap.recycle()
            busy = false
            return
        }
        val started = System.currentTimeMillis()
        try {
            val prefs = AssistantPrefs.prefs(this)
            val resetSeq = prefs.getInt(AssistantPrefs.KEY_RESET_SEQ, 0)
            if (resetSeq != lastResetSeq) {
                synchronized(leftMemory) { leftMemory.clear(); rightMemory.clear() }
                lastResetSeq = resetSeq
            }

            // Detect real content rectangle (trims black letterbox bars on ultrawide/portrait frames).
            val bounds = detectContentBounds(bitmap)
            val contentW = bounds.width()
            val contentH = bounds.height()
            val isLandscapeContent = contentW > contentH * 1.15f

            // Run OCR and Portrait AI on the same frame; finish both before releasing bitmap.
            var ocrLines: List<String> = emptyList()
            var ocrDetected: List<String> = emptyList()
            var ocrPhase = ""
            try {
                val task = recognizer.process(InputImage.fromBitmap(bitmap, 0))
                val result = com.google.android.gms.tasks.Tasks.await(task)
                ocrLines = result.textBlocks.flatMap { b -> b.lines.map { it.text } }
                val normalized = normalizeOcrText(ocrLines.joinToString(" "))
                ocrPhase = detectDraftPhase(normalized)
                ocrDetected = knownHeroes.filter { (_, key) ->
                    key.length >= 3 && Regex("\\b" + Regex.escape(key) + "\\b").containsMatchIn(normalized)
                }.map { it.first }.distinct().take(10)
            } catch (_: Exception) {
                // Keep Portrait AI running even if OCR fails on a frame.
            }

            var cropCount = 0
            if (vision.isReady && isLandscapeContent) {
                val leftScan = scanSide(bitmap, bounds, leftSide = true)
                val rightScan = scanSide(bitmap, bounds, leftSide = false)
                cropCount = leftScan.cropsTested + rightScan.cropsTested
                val leftStable = updateSlotMemory(leftMemory, leftScan.slots)
                val rightStable = updateSlotMemory(rightMemory, rightScan.slots)

                prefs.edit()
                    .putString(AssistantPrefs.KEY_VISION_LEFT, AssistantPrefs.encodeVision(leftStable))
                    .putString(AssistantPrefs.KEY_VISION_RIGHT, AssistantPrefs.encodeVision(rightStable))
                    .apply()
            }

            val elapsed = System.currentTimeMillis() - started
            val orientLabel = if (isLandscapeContent) "Landscape" else "Portrait (MLBB ni oching)"
            val aiNote = when {
                !vision.isReady -> "AI tayyor emas"
                !isLandscapeContent -> "O‘yin landscape kutilmoqda"
                else -> "AI: ${leftMemory.size}/5 chap • ${rightMemory.size}/5 o‘ng"
            }
            val statusMsg = if (isLandscapeContent) {
                if (ocrPhase.isNotBlank()) "FAOL ($ocrPhase) • $aiNote"
                else "FAOL • $aiNote"
            } else {
                "FAOL • O‘yinni oching (landscape kutilmoqda)"
            }

            prefs.edit()
                .putBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, true)
                .putString(AssistantPrefs.KEY_STATUS, statusMsg)
                .putString(AssistantPrefs.KEY_OCR_PHASE, ocrPhase)
                .putString(AssistantPrefs.KEY_DETECTED_OCR, ocrDetected.joinToString(","))
                .putString(AssistantPrefs.KEY_OCR_TEXT, ocrLines.take(25).joinToString(" | "))
                .putString(
                    AssistantPrefs.KEY_FRAME_INFO,
                    "$orientLabel ${contentW}×${contentH} • ${elapsed}ms • $cropCount crop"
                )
                .putLong(AssistantPrefs.KEY_UPDATED, System.currentTimeMillis())
                .apply()
        } catch (e: Exception) {
            AssistantPrefs.prefs(this).edit()
                .putString(AssistantPrefs.KEY_STATUS, "TAHLIL XATOSI: ${e.message ?: e.javaClass.simpleName}")
                .apply()
        } finally {
            bitmap.recycle()
            busy = false
        }
    }

    private data class SideScanResult(val slots: Map<Int, Pair<String, Float>>, val cropsTested: Int)

    private fun scanSide(frame: Bitmap, bounds: Rect, leftSide: Boolean): SideScanResult {
        val cw = bounds.width()
        val ch = bounds.height()
        // Common MLBB landscape draft positions (left/right outer columns, 5 vertical hero slots).
        // Primary offset tested first; secondary offsets/scales tested only if needed.
        val xFractions = if (leftSide) listOf(0.062f, 0.095f, 0.132f) else listOf(0.938f, 0.905f, 0.868f)
        val yFractions = listOf(0.18f, 0.34f, 0.50f, 0.66f, 0.82f)
        val baseSize = (ch * 0.145f).toInt().coerceAtLeast(36)
        val sizes = listOf(baseSize, (baseSize * 1.18f).toInt(), (baseSize * 0.84f).toInt())

        val slots = mutableMapOf<Int, Pair<String, Float>>()
        val usedHeroes = mutableSetOf<String>()
        var tested = 0

        for ((row, yf) in yFractions.withIndex()) {
            var bestName: String? = null
            var bestConf = 0f

            outer@ for (xf in xFractions) {
                for ((sizeIdx, rawSize) in sizes.withIndex()) {
                    // Only test secondary scales on the primary column to stay super fast.
                    if (sizeIdx > 0 && xf != xFractions.first()) continue
                    val cropSize = rawSize.coerceAtMost(min(cw, ch) - 2).coerceAtLeast(28)
                    val cx = (bounds.left + cw * xf).toInt().coerceIn(cropSize / 2, frame.width - cropSize / 2)
                    val cy = (bounds.top + ch * yf).toInt().coerceIn(cropSize / 2, frame.height - cropSize / 2)
                    val crop = Bitmap.createBitmap(frame, cx - cropSize / 2, cy - cropSize / 2, cropSize, cropSize)
                    try {
                        if (isMostlyUniform(crop)) continue
                        tested++
                        val pred = vision.predict(crop, minConfidence = 0.60f)
                        val name = pred.hero
                        if (name != null && name !in usedHeroes && pred.confidence > bestConf) {
                            bestName = name
                            bestConf = pred.confidence
                            if (bestConf >= 0.86f) break@outer
                        }
                    } finally {
                        crop.recycle()
                    }
                }
                if (bestConf >= 0.78f) break
            }

            if (bestName != null && bestConf >= 0.60f) {
                slots[row] = bestName to bestConf
                usedHeroes += bestName
            }
        }
        return SideScanResult(slots, tested)
    }

    private fun updateSlotMemory(
        memory: MutableMap<Int, SlotMemory>,
        observed: Map<Int, Pair<String, Float>>
    ): List<Pair<String, Float>> = synchronized(memory) {
        val next = mutableMapOf<Int, SlotMemory>()
        for (row in 0 until 5) {
            val obs = observed[row]
            val prev = memory[row]
            if (obs != null) {
                val keepConf = if (prev != null && prev.name == obs.first) {
                    maxOf(obs.second, prev.confidence * 0.92f)
                } else obs.second
                next[row] = SlotMemory(obs.first, keepConf, misses = 0)
            } else if (prev != null && prev.misses < 3) {
                // Keep confirmed hero across brief animations/popups (up to 3 missed frames).
                next[row] = prev.copy(misses = prev.misses + 1)
            }
        }
        memory.clear()
        memory.putAll(next)
        val seen = mutableSetOf<String>()
        (0 until 5).mapNotNull { row ->
            val m = memory[row] ?: return@mapNotNull null
            if (seen.add(m.name)) m.name to m.confidence else null
        }
    }

    /**
     * Quick check to skip pure-black or flat solid-color empty slots before running ONNX.
     */
    private fun isMostlyUniform(bitmap: Bitmap): Boolean {
        val stepX = (bitmap.width / 8).coerceAtLeast(1)
        val stepY = (bitmap.height / 8).coerceAtLeast(1)
        var sum = 0L
        var sumSq = 0L
        var count = 0L
        var y = stepY / 2
        while (y < bitmap.height) {
            var x = stepX / 2
            while (x < bitmap.width) {
                val p = bitmap.getPixel(x, y)
                val lum = (((p shr 16) and 255) * 30 + ((p shr 8) and 255) * 59 + (p and 255) * 11) / 100
                sum += lum
                sumSq += lum * lum
                count++
                x += stepX
            }
            y += stepY
        }
        if (count == 0L) return true
        val mean = sum.toDouble() / count
        val variance = (sumSq.toDouble() / count) - mean * mean
        return mean < 14.0 || variance < 110.0
    }

    /**
     * Detects dark outer letterbox bars (e.g. if a landscape game is letterboxed inside a portrait frame).
     */
    private fun detectContentBounds(bitmap: Bitmap): Rect {
        val w = bitmap.width
        val h = bitmap.height
        val sampleStep = 16
        fun rowHasContent(y: Int): Boolean {
            var bright = 0
            var x = 0
            while (x < w) {
                val p = bitmap.getPixel(x, y)
                val lum = (((p shr 16) and 255) + ((p shr 8) and 255) + (p and 255)) / 3
                if (lum > 18) bright++
                x += sampleStep
            }
            return bright >= 3
        }
        fun colHasContent(x: Int): Boolean {
            var bright = 0
            var y = 0
            while (y < h) {
                val p = bitmap.getPixel(x, y)
                val lum = (((p shr 16) and 255) + ((p shr 8) and 255) + (p and 255)) / 3
                if (lum > 18) bright++
                y += sampleStep
            }
            return bright >= 3
        }
        var top = 0
        while (top < h / 3 && !rowHasContent(top)) top += 8
        var bottom = h - 1
        while (bottom > h * 2 / 3 && !rowHasContent(bottom)) bottom -= 8
        var left = 0
        while (left < w / 4 && !colHasContent(left)) left += 8
        var right = w - 1
        while (right > w * 3 / 4 && !colHasContent(right)) right -= 8

        if (right - left < w / 2 || bottom - top < h / 2) return Rect(0, 0, w, h)
        return Rect(left, top, right + 1, bottom + 1)
    }

    private fun detectDraftPhase(normalizedText: String): String = when {
        normalizedText.contains("ban") && normalizedText.contains("hero") -> "BAN"
        normalizedText.contains("your turn") || normalizedText.contains("choosing") || normalizedText.contains("select hero") -> "PICK"
        normalizedText.contains("draft pick") || normalizedText.contains("pick phase") -> "DRAFT"
        normalizedText.contains("adjust") || normalizedText.contains("battle starts") -> "TAYYORGARLIK"
        else -> ""
    }

    private fun normalizeOcrText(raw: String): String =
        raw.lowercase()
            .replace(".", "")
            .replace("'", "")
            .replace("’", "")
            .replace("-", " ")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun tearDownProjection() {
        try {
            displayManager?.unregisterDisplayListener(displayListener)
        } catch (_: Exception) {}
        virtualDisplay?.release()
        virtualDisplay = null
        reader?.close()
        reader = null
        projection?.stop()
        projection = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
    }

    override fun onDestroy() {
        destroyed = true
        AssistantPrefs.prefs(this).edit()
            .putBoolean(AssistantPrefs.KEY_CAPTURE_ACTIVE, false)
            .apply()
        tearDownProjection()
        aiExecutor.shutdownNow()
        try { recognizer.close() } catch (_: Exception) {}
        try { vision.close() } catch (_: Exception) {}
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
