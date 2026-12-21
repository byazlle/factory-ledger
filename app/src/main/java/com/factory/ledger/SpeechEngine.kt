package com.factory.ledger

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.getFeatureConfig
import java.io.File
import java.io.FileOutputStream

/**
 * 离线语音识别引擎 —— sherpa-onnx + SenseVoice int8（中文/粤语/英语/日语/韩语）
 * 模型文件由 GitHub Actions 构建时下载并放入 assets/sensevoice/
 * 首次启动复制到内部存储（assets 中大文件无法直接用 AssetManager 读取）
 */
class SpeechEngine(private val context: Context) {

    private var recognizer: OfflineRecognizer? = null
    val isReady: Boolean get() = recognizer != null

    companion object {
        private const val TAG = "SpeechEngine"
        private const val MODEL_DIR = "sensevoice"
        private const val SAMPLE_RATE = 16000
    }

    fun init(onProgress: (String) -> Unit, onDone: (Boolean, String) -> Unit) {
        Thread {
            try {
                onProgress("正在准备语音模型…")
                val dir = copyModelIfNeeded()
                onProgress("正在加载识别引擎…")
                val modelConfig = OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = "$dir/model.int8.onnx",
                        useInverseTextNormalization = true,
                    ),
                    tokens = "$dir/tokens.txt",
                    numThreads = 4,
                )
                val config = OfflineRecognizerConfig(
                    featConfig = getFeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = modelConfig,
                )
                recognizer = OfflineRecognizer(config = config)
                onDone(true, "就绪")
            } catch (e: Exception) {
                Log.e(TAG, "init failed", e)
                onDone(false, e.message ?: "模型加载失败")
            }
        }.start()
    }

    private fun copyModelIfNeeded(): String {
        val dest = File(context.filesDir, MODEL_DIR)
        val marker = File(dest, ".ready")
        if (marker.exists() && File(dest, "model.int8.onnx").exists()) return dest.absolutePath
        if (dest.exists()) dest.deleteRecursively()
        dest.mkdirs()
        for (name in listOf("model.int8.onnx", "tokens.txt")) {
            val out = File(dest, name)
            context.assets.open("$MODEL_DIR/$name").use { input ->
                FileOutputStream(out).use { output -> input.copyTo(output) }
            }
        }
        marker.createNewFile()
        return dest.absolutePath
    }

    /** 识别 16kHz 单声道 PCM float 音频 */
    fun recognize(samples: FloatArray): String {
        val rec = recognizer ?: return "识别引擎未就绪"
        val stream = rec.createStream()
        stream.acceptWaveform(samples, sampleRate = SAMPLE_RATE)
        rec.decode(stream)
        val result = rec.getResult(stream)
        stream.release()
        return result.text
    }
}
