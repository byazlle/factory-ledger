package com.factory.ledger

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import java.io.File

/** 离线语音识别：sherpa-onnx + SenseVoice int8（Windows 桌面端，JVM Builder API） */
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
            val senseVoice = OfflineSenseVoiceModelConfig.builder()
                .setModel("$d/${AsrFiles.MODEL_FILE}")
                .setInverseTextNormalization(true)
                .build()
            val modelConfig = OfflineModelConfig.builder()
                .setSenseVoice(senseVoice)
                .setTokens("$d/${AsrFiles.TOKENS_FILE}")
                .setNumThreads(4)
                .build()
            val featureConfig = FeatureConfig.builder()
                .setSampleRate(SAMPLE_RATE)
                .setFeatureDim(80)
                .build()
            val config = OfflineRecognizerConfig.builder()
                .setFeatureConfig(featureConfig)
                .setOfflineModelConfig(modelConfig)
                .build()
            recognizer = OfflineRecognizer(config)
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
        stream.acceptWaveform(samples, SAMPLE_RATE)
        rec.decode(stream)
        val result = rec.getResult(stream)
        stream.release()
        return result.text
    }

    companion object {
        const val SAMPLE_RATE = 16000
    }
}
