package com.mlbbassistant

import android.content.Context
import android.graphics.Bitmap
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import kotlin.math.exp

/**
 * On-device MLBB portrait classifier. Model files are downloaded once, then inference
 * runs locally with ONNX Runtime. No image is uploaded.
 *
 * The upstream model is MIT-licensed by sansaks-jpg/mlbb-hero-vision.
 */
class OfflineHeroVision(private val context: Context) {
    data class Prediction(val hero: String?, val confidence: Float, val reason: String)

    companion object {
        private const val MODEL_URL = "https://huggingface.co/sansaks/mlbb-hero-vision/resolve/main/hero_student_uint8.onnx?download=true"
        private const val LABELS_URL = "https://huggingface.co/sansaks/mlbb-hero-vision/resolve/main/hero_student_labels.json?download=true"
        private const val MODEL_NAME = "hero_student_uint8.onnx"
        private const val LABELS_NAME = "hero_student_labels.json"
        private val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val std = floatArrayOf(0.229f, 0.224f, 0.225f)
    }

    private val dir = File(context.filesDir, "hero_vision").apply { mkdirs() }
    private val modelFile = File(dir, MODEL_NAME)
    private val labelsFile = File(dir, LABELS_NAME)
    @Volatile private var session: OrtSession? = null
    @Volatile private var labels: List<String> = emptyList()
    @Volatile var status: String = "AI modeli hali yuklanmagan"
        private set

    suspend fun prepare(onProgress: (String) -> Unit = {}): Boolean = withContext(Dispatchers.IO) {
        try {
            if (!modelFile.exists() || modelFile.length() < 10_000_000L) {
                status = "Portret AI modeli yuklanmoqda (taxminan 47 MB)..."
                onProgress(status)
                download(MODEL_URL, modelFile)
            }
            if (!labelsFile.exists() || labelsFile.length() < 100L) {
                status = "Qahramon nomlari bazasi yuklanmoqda..."
                onProgress(status)
                download(LABELS_URL, labelsFile)
            }
            val json = JSONArray(labelsFile.readText())
            labels = (0 until json.length()).map { json.getString(it) }
            require(labels.size >= 136) { "Model yorliqlari to‘liq emas: ${labels.size}" }
            val env = OrtEnvironment.getEnvironment()
            session?.close()
            session = env.createSession(modelFile.absolutePath, OrtSession.SessionOptions())
            status = "Offline portret AI tayyor: ${labels.size} sinf"
            onProgress(status)
            true
        } catch (e: Exception) {
            status = "AI tayyorlanmadi: ${e.message ?: e.javaClass.simpleName}"
            onProgress(status)
            false
        }
    }

    private fun download(address: String, target: File) {
        val temp = File(target.parentFile, target.name + ".part")
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 180_000
            setRequestProperty("User-Agent", "MLBB-Assistant-Android/1.0")
        }
        try {
            connection.connect()
            require(connection.responseCode in 200..299) { "Model server HTTP ${connection.responseCode}" }
            connection.inputStream.use { input -> temp.outputStream().use { output -> input.copyTo(output, 1024 * 1024) } }
            require(temp.length() > 100L) { "Yuklangan fayl bo‘sh" }
            if (target.exists()) target.delete()
            check(temp.renameTo(target)) { "Model faylini saqlab bo‘lmadi" }
        } finally {
            connection.disconnect()
            if (temp.exists()) temp.delete()
        }
    }

    fun predict(bitmap: Bitmap): Prediction {
        val active = session ?: return Prediction(null, 0f, "Offline AI modeli hali yuklanmagan")
        if (labels.isEmpty()) return Prediction(null, 0f, "Hero labels bazasi yo‘q")
        val scaled = Bitmap.createScaledBitmap(bitmap, 224, 224, true)
        val values = FloatArray(3 * 224 * 224)
        val pixels = IntArray(224 * 224)
        scaled.getPixels(pixels, 0, 224, 0, 0, 224, 224)
        scaled.recycle()
        for (y in 0 until 224) for (x in 0 until 224) {
            val p = pixels[y * 224 + x]
            val i = y * 224 + x
            val r = ((p shr 16) and 255) / 255f
            val g = ((p shr 8) and 255) / 255f
            val b = (p and 255) / 255f
            values[i] = (r - mean[0]) / std[0]
            values[224 * 224 + i] = (g - mean[1]) / std[1]
            values[2 * 224 * 224 + i] = (b - mean[2]) / std[2]
        }
        val env = OrtEnvironment.getEnvironment()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(values), longArrayOf(1, 3, 224, 224)).use { tensor ->
            active.run(mapOf("pixel_values" to tensor)).use { result ->
                val logits = (result["logits"].orElseThrow().value as Array<FloatArray>)[0]
                val max = logits.maxOrNull() ?: return Prediction(null, 0f, "Model natija bermadi")
                val exps = logits.map { exp((it - max).toDouble()) }
                val sum = exps.sum().coerceAtLeast(1e-12)
                val best = logits.indices.maxByOrNull { logits[it] } ?: return Prediction(null, 0f, "Model natija bermadi")
                val confidence = (exps[best] / sum).toFloat()
                val name = labels.getOrNull(best) ?: return Prediction(null, confidence, "Noma’lum sinf")
                if (name == "EMPTY_OR_UNKNOWN" || confidence < 0.52f) {
                    return Prediction(null, confidence, "Ishonch past yoki bo‘sh slot")
                }
                return Prediction(name, confidence, "ONNX offline AI")
            }
        }
    }

    fun close() {
        session?.close()
        session = null
    }
}
