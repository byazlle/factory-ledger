package com.factory.ledger

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.getFeatureConfig
import java.io.File

/** 离线语音识别：sherpa-onnx + SenseVoice int8（Android 与 Windows 共用） */
class SherpaLocalAsr(private val dirPath: String) : LocalAsr {

    private var recognizer: OfflineRecognizer? = null

    private fun modelDir(): File = File(dirPath)

    override fun modelFilesExist(): Boolean {
        val d = modelDir()
        return File(d, AsrFiles.MODEL_FILE).length() > 100L * 1024 * 1024 && File(d, AsrFiles.TOKENS_FILE).exists()
    }

    @Synchronized
    fun tryInit(): Boolean {
        if (recognizer != null) return true
        if (!modelFilesExist()) return false
        return try {
            val d = modelDir().absolutePath
            val modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = "$d/${AsrFiles.MODEL_FILE}",
                    useInverseTextNormalization = true,
                ),
                tokens = "$d/${AsrFiles.TOKENS_FILE}",
                numThreads = 4,
            )
            val config = OfflineRecognizerConfig(
                featConfig = getFeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
            )
            recognizer = OfflineRecognizer(config = config)
            true
        } catch (t: Throwable) {
            recognizer = null
            false
        }
    }

    override fun warmUp() {
        try { tryInit() } catch (t: Throwable) {}
    }

    override fun recognize(samples: FloatArray): String {
        if (!tryInit()) return ""
        val rec = recognizer ?: return ""
        val stream = rec.createStream()
        stream.acceptWaveform(samples, sampleRate = SAMPLE_RATE)
        rec.decode(stream)
        val result = rec.getResult(stream)
        stream.release()
        return result.text
    }

    companion object {
        const val SAMPLE_RATE = 16000
    }
}
