package com.mlbbassistant

import android.content.Context
import android.graphics.Bitmap
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.exp

/**
 * Draft-slot classifier. It classifies an already-cropped portrait; it is NOT a
 * full-screen object detector. Keep proposals conservative until validated on live captures.
 */
class OfflineHeroVision(private val context: Context) {
    data class Prediction(val hero: String?, val confidence: Float, val reason: String)

    companion object {
        private const val BASE = "https://huggingface.co/shayyzhf/shayyz-mlbb-draft-classifier/resolve/main/"
        private const val MODEL_URL = BASE + "model.onnx?download=true"
        private const val MANIFEST_URL = BASE + "manifest.json?download=true"
        private const val MODEL_NAME = "draft_classifier.onnx"
        private const val MANIFEST_NAME = "draft_manifest.json"
        private const val EXPECTED_SHA256 = "87f29aa7f9e074ec6817a6041400ab8817271661f5f86d7b278c8c3e6e8b92cd"
        private const val INPUT_NAME = "input"
        private const val OUTPUT_NAME = "logits"
        private val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val std = floatArrayOf(0.229f, 0.224f, 0.225f)
    }

    private val dir = File(context.filesDir, "hero_vision").apply { mkdirs() }
    private val modelFile = File(dir, MODEL_NAME)
    private val manifestFile = File(dir, MANIFEST_NAME)
    @Volatile private var session: OrtSession? = null
    @Volatile private var labels: List<String> = emptyList()
    @Volatile private var labelToHero: Map<String, String> = emptyMap()
    @Volatile var status: String = "Draft AI modeli hali yuklanmagan"
        private set

    suspend fun prepare(onProgress: (String) -> Unit = {}): Boolean = withContext(Dispatchers.IO) {
        try {
            if (!modelFile.exists() || modelFile.length() != 6_634_541L || sha256(modelFile) != EXPECTED_SHA256) {
                modelFile.delete()
                status = "Draft AI modeli yuklanmoqda (6.6 MB)..."
                onProgress(status)
                download(MODEL_URL, modelFile)
                require(modelFile.length() == 6_634_541L && sha256(modelFile) == EXPECTED_SHA256) {
                    "Model fayli SHA-256 tekshiruvidan o‘tmadi"
                }
            }
            if (!manifestFile.exists() || manifestFile.length() < 500L) {
                status = "Qahramon yorliqlari yuklanmoqda..."
                onProgress(status)
                download(MANIFEST_URL, manifestFile)
            }
            val manifest = JSONObject(manifestFile.readText())
            require(manifest.optString("revision") == "87f29aa7f9e0") { "Model versiyasi mos emas" }
            val input = manifest.getJSONObject("input")
            require(input.optInt("width") == 224 && input.optInt("height") == 224) { "Model input o‘lchami mos emas" }
            val array = manifest.getJSONArray("labels")
            labels = (0 until array.length()).map { array.getString(it) }
            require(labels.size == 135 && labels.contains("unknown") && labels.contains("empty")) {
                "Model yorliqlari noto‘g‘ri: ${labels.size}"
            }
            val dbNames = MlbbDatabase.load(context).heroes.map { it.name }
            labelToHero = labels.mapNotNull { slug ->
                val normalized = slug.replace("-", "").replace("'", "").lowercase()
                val match = dbNames.firstOrNull { it.replace(" ", "").replace("-", "").replace("'", "").lowercase() == normalized }
                if (match == null) null else slug to match
            }.toMap()
            val env = OrtEnvironment.getEnvironment()
            session?.close()
            session = env.createSession(modelFile.absolutePath, OrtSession.SessionOptions())
            status = "Draft portret AI tayyor: ${labelToHero.size} qahramon, 6.6 MB"
            onProgress(status)
            true
        } catch (e: Exception) {
            status = "Draft AI tayyorlanmadi: ${e.message ?: e.javaClass.simpleName}"
            onProgress(status)
            false
        }
    }

    private fun download(address: String, target: File) {
        val temp = File(target.parentFile, target.name + ".part")
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 180_000
            setRequestProperty("User-Agent", "MLBB-Assistant-Android/2.0")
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

    fun predict(bitmap: Bitmap): Prediction {
        val active = session ?: return Prediction(null, 0f, "Draft AI modeli hali yuklanmagan")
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
            active.run(mapOf(INPUT_NAME to tensor)).use { result ->
                val logits = (result[OUTPUT_NAME].orElseThrow().value as Array<FloatArray>)[0]
                val max = logits.maxOrNull() ?: return Prediction(null, 0f, "Model natija bermadi")
                val exps = logits.map { exp((it - max).toDouble()) }
                val sum = exps.sum().coerceAtLeast(1e-12)
                val best = logits.indices.maxByOrNull { logits[it] } ?: return Prediction(null, 0f, "Model natija bermadi")
                val confidence = (exps[best] / sum).toFloat()
                val slug = labels.getOrNull(best) ?: return Prediction(null, confidence, "Noma’lum sinf")
                val hero = labelToHero[slug]
                if (slug == "empty" || slug == "unknown" || hero == null || confidence < 0.70f) {
                    return Prediction(null, confidence, "Bo‘sh slot yoki ishonch past")
                }
                return Prediction(hero, confidence, "SHAYYZ draft-slot classifier")
            }
        }
    }

    fun close() {
        session?.close()
        session = null
    }
}
