package com.mlbbassistant

import android.content.Context
import android.graphics.Bitmap
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.exp

/**
 * On-device MLBB draft-slot portrait classifier (SHAYYZ MobileNetV3-Small ONNX, CC BY 4.0).
 * Thread-safe, verifies SHA-256 checksum, fixes hero slug normalization (e.g. X.Borg),
 * and exposes an explicit [isReady] flag so capture code never relies on fragile UI strings.
 */
class OfflineHeroVision(private val context: Context) {
    data class Prediction(val hero: String?, val confidence: Float, val reason: String)

    companion object {
        private const val BASE = "https://huggingface.co/shayyzhf/shayyz-mlbb-draft-classifier/resolve/main/"
        private const val MODEL_URL = BASE + "model.onnx?download=true"
        private const val MANIFEST_URL = BASE + "manifest.json?download=true"
        private const val MODEL_NAME = "draft_classifier.onnx"
        private const val MANIFEST_NAME = "draft_manifest.json"
        private const val EXPECTED_REVISION = "87f29aa7f9e0"
        private const val EXPECTED_SIZE = 6_634_541L
        private const val EXPECTED_SHA256 = "87f29aa7f9e074ec6817a6041400ab8817271661f5f86d7b278c8c3e6e8b92cd"
        private const val INPUT_NAME = "input"
        private const val OUTPUT_NAME = "logits"
        private val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        private val prepareMutex = Mutex()
        private const val INPUT_SIZE = 224
        private const val PLANE_SIZE = INPUT_SIZE * INPUT_SIZE

        private fun normalizeHeroKey(raw: String): String =
            raw.lowercase()
                .replace(" ", "")
                .replace("-", "")
                .replace("'", "")
                .replace("’", "")
                .replace(".", "")
                .trim()

        suspend fun ensureDownloaded(context: Context, onProgress: (String) -> Unit = {}): Boolean {
            val helper = OfflineHeroVision(context.applicationContext)
            return try {
                helper.prepare(onProgress)
            } finally {
                helper.close()
            }
        }
    }

    private val dir = File(context.applicationContext.filesDir, "hero_vision").apply { mkdirs() }
    private val modelFile = File(dir, MODEL_NAME)
    private val manifestFile = File(dir, MANIFEST_NAME)

    @Volatile private var session: OrtSession? = null
    @Volatile private var labels: List<String> = emptyList()
    @Volatile private var labelToHero: Map<String, String> = emptyMap()
    @Volatile var isReady: Boolean = false
        private set
    @Volatile var status: String = "Draft AI modeli hali tayyor emas"
        private set

    // Reused inference buffers (guarded by synchronized predict()).
    private val pixelBuffer = IntArray(PLANE_SIZE)
    private val tensorBuffer = FloatArray(3 * PLANE_SIZE)

    private fun publishState(ready: Boolean, message: String, onProgress: (String) -> Unit) {
        isReady = ready
        status = message
        AssistantPrefs.prefs(context).edit()
            .putBoolean(AssistantPrefs.KEY_AI_READY, ready)
            .putString(AssistantPrefs.KEY_AI_STATUS, message)
            .apply()
        onProgress(message)
    }

    suspend fun prepare(onProgress: (String) -> Unit = {}): Boolean = withContext(Dispatchers.IO) {
        prepareMutex.withLock {
            try {
                if (isReady && session != null) {
                    onProgress(status)
                    return@withLock true
                }
                if (!manifestFile.exists() || manifestFile.length() < 500L) {
                    publishState(false, "AI yorliqlari yuklanmoqda...", onProgress)
                    downloadWithRedirects(MANIFEST_URL, manifestFile)
                }
                val manifest = JSONObject(manifestFile.readText())
                val revision = manifest.optString("revision")
                require(revision == EXPECTED_REVISION) {
                    manifestFile.delete()
                    "Model manifest versiyasi mos emas: $revision"
                }
                val input = manifest.getJSONObject("input")
                require(input.optInt("width") == INPUT_SIZE && input.optInt("height") == INPUT_SIZE) {
                    "Model input o‘lchami mos emas"
                }
                val modelMeta = manifest.optJSONObject("model")
                val expectedSize = modelMeta?.optLong("sizeBytes", EXPECTED_SIZE) ?: EXPECTED_SIZE
                val expectedSha = modelMeta?.optString("sha256", EXPECTED_SHA256).orEmpty().ifBlank { EXPECTED_SHA256 }

                val modelValid = modelFile.exists() &&
                    modelFile.length() == expectedSize &&
                    sha256(modelFile) == expectedSha

                if (!modelValid) {
                    modelFile.delete()
                    publishState(false, "Portret AI modeli yuklanmoqda (6.6 MB)...", onProgress)
                    downloadWithRedirects(MODEL_URL, modelFile)
                    require(modelFile.length() == expectedSize && sha256(modelFile) == expectedSha) {
                        modelFile.delete()
                        "Model fayli SHA-256 tekshiruvidan o‘tmadi"
                    }
                }

                val array = manifest.getJSONArray("labels")
                val loadedLabels = (0 until array.length()).map { array.getString(it) }
                require(loadedLabels.size == 135 && loadedLabels.contains("unknown") && loadedLabels.contains("empty")) {
                    "Model yorliqlari noto‘g‘ri: ${loadedLabels.size}"
                }

                val dbNames = MlbbDatabase.load(context).heroes.map { it.name }
                val dbByKey = dbNames.associateBy { normalizeHeroKey(it) }
                val mapped = loadedLabels.mapNotNull { slug ->
                    if (slug == "empty" || slug == "unknown") null
                    else dbByKey[normalizeHeroKey(slug)]?.let { slug to it }
                }.toMap()

                val env = OrtEnvironment.getEnvironment()
                session?.close()
                val options = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                val newSession = env.createSession(modelFile.absolutePath, options)
                labels = loadedLabels
                labelToHero = mapped
                session = newSession
                publishState(true, "Tayyor (${mapped.size} qahramon • 6.6 MB offline)", onProgress)
                true
            } catch (e: Exception) {
                session?.close()
                session = null
                publishState(false, "Xato: ${e.message ?: e.javaClass.simpleName}", onProgress)
                false
            }
        }
    }

    private fun downloadWithRedirects(startUrl: String, target: File) {
        val temp = File(target.parentFile, target.name + ".part")
        var currentUrl = startUrl
        var redirects = 0
        try {
            while (true) {
                val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 25_000
                    readTimeout = 120_000
                    setRequestProperty("User-Agent", "MLBB-Assistant-Android/1.3.0")
                }
                try {
                    connection.connect()
                    val code = connection.responseCode
                    if (code in 301..308) {
                        val next = connection.getHeaderField("Location")
                            ?: error("HTTP $code redirect manzili yo‘q")
                        redirects++
                        require(redirects <= 5) { "Juda ko‘p redirect" }
                        currentUrl = URL(URL(currentUrl), next).toString()
                        continue
                    }
                    require(code in 200..299) { "Model server HTTP $code" }
                    connection.inputStream.use { input ->
                        temp.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                    }
                    require(temp.length() > 100L) { "Yuklangan fayl bo‘sh" }
                    if (target.exists()) target.delete()
                    check(temp.renameTo(target)) { "Model faylini saqlab bo‘lmadi" }
                    return
                } finally {
                    connection.disconnect()
                }
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Synchronized
    fun predict(bitmap: Bitmap, minConfidence: Float = 0.62f): Prediction {
        val active = session ?: return Prediction(null, 0f, "Model tayyor emas")
        if (labels.isEmpty() || !isReady) return Prediction(null, 0f, "Model tayyor emas")
        val scaled = if (bitmap.width == INPUT_SIZE && bitmap.height == INPUT_SIZE) bitmap
        else Bitmap.createScaledBitmap(bitmap, INPUT_SIZE, INPUT_SIZE, true)
        try {
            scaled.getPixels(pixelBuffer, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
        for (i in 0 until PLANE_SIZE) {
            val p = pixelBuffer[i]
            val r = ((p shr 16) and 255) / 255f
            val g = ((p shr 8) and 255) / 255f
            val b = (p and 255) / 255f
            tensorBuffer[i] = (r - mean[0]) / std[0]
            tensorBuffer[PLANE_SIZE + i] = (g - mean[1]) / std[1]
            tensorBuffer[2 * PLANE_SIZE + i] = (b - mean[2]) / std[2]
        }
        val env = OrtEnvironment.getEnvironment()
        return OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(tensorBuffer),
            longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
        ).use { tensor ->
            active.run(mapOf(INPUT_NAME to tensor)).use { result ->
                val logits = (result[OUTPUT_NAME].orElseThrow().value as Array<FloatArray>)[0]
                var maxLogit = Float.NEGATIVE_INFINITY
                var bestIdx = 0
                for (i in logits.indices) {
                    if (logits[i] > maxLogit) {
                        maxLogit = logits[i]
                        bestIdx = i
                    }
                }
                var sumExp = 0.0
                for (i in logits.indices) {
                    sumExp += exp((logits[i] - maxLogit).toDouble())
                }
                val confidence = (1.0 / sumExp.coerceAtLeast(1e-12)).toFloat()
                val slug = labels.getOrNull(bestIdx) ?: return Prediction(null, confidence, "Noma’lum sinf")
                if (slug == "empty" || slug == "unknown") {
                    return Prediction(null, confidence, slug)
                }
                val hero = labelToHero[slug]
                    ?: return Prediction(null, confidence, "Bazadan topilmadi: $slug")
                if (confidence < minConfidence) {
                    return Prediction(null, confidence, "Ishonch past: $hero")
                }
                Prediction(hero, confidence, "SHAYYZ draft AI")
            }
        }
    }

    @Synchronized
    fun close() {
        isReady = false
        session?.close()
        session = null
    }
}
