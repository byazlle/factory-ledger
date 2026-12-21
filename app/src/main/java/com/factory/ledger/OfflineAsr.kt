package com.factory.ledger

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.getFeatureConfig
import java.io.File

/** 离线语音识别：sherpa-onnx + SenseVoice int8（模型从文件加载，不再内置进 APK） */
class OfflineAsr(private val context: Context) {

    private var recognizer: OfflineRecognizer? = null
    val isReady: Boolean get() = recognizer != null

    companion object {
        private const val TAG = "OfflineAsr"
        private const val SAMPLE_RATE = 16000
        const val MODEL_DIR = "sensevoice"
        const val MODEL_FILE = "model.int8.onnx"
        const val TOKENS_FILE = "tokens.txt"
    }

    fun modelDir(): File = File(context.filesDir, MODEL_DIR)

    fun modelFilesExist(): Boolean {
        val d = modelDir()
        val m = File(d, MODEL_FILE)
        val t = File(d, TOKENS_FILE)
        return m.exists() && m.length() > 100L * 1024 * 1024 && t.exists()
    }

    @Synchronized
    fun tryInit(): Boolean {
        if (recognizer != null) return true
        if (!modelFilesExist()) return false
        return try {
            val d = modelDir().absolutePath
            val modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = "$d/$MODEL_FILE",
                    useInverseTextNormalization = true,
                ),
                tokens = "$d/$TOKENS_FILE",
                numThreads = 4,
            )
            val config = OfflineRecognizerConfig(
                featConfig = getFeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
            )
            recognizer = OfflineRecognizer(config = config)
            true
        } catch (e: Throwable) {
            Log.e(TAG, "init failed", e)
            recognizer = null
            false
        }
    }

    fun recognize(samples: FloatArray): String {
        if (!tryInit()) return ""
        val rec = recognizer ?: return ""
        val stream = rec.createStream()
        stream.acceptWaveform(samples, sampleRate = SAMPLE_RATE)
        rec.decode(stream)
        val result = rec.getResult(stream)
        stream.release()
        return result.text
    }
}
