package com.factory.ledger

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 语音识别控制器：双引擎可切换
 * - 语音引擎偏好由设置决定：auto（离线可用就离线，否则系统）/ offline（离线语音包）/ system（系统语音）
 * - 离线：sherpa-onnx + SenseVoice（本地离线、不联网）
 * - 系统：Android SpeechRecognizer（手机自带，部分机型需联网）
 */
class SpeechController(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val offline = OfflineAsr(context)
    val modelManager = ModelManager(context)

    private val recorder = AudioRecorder()
    private var systemSr: SpeechRecognizer? = null

    private var mode: String = "none" // offline | system
    private var running = false

    var onResult: ((String?, String?) -> Unit)? = null   // (text, error)
    var onError: ((String) -> Unit)? = null

    fun modelReady(): Boolean = modelManager.modelReady()
    fun systemAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)
    fun isRunning(): Boolean = running

    /**
     * 启动一次识别，enginePref 取自设置。
     * 返回本次使用模式："offline" / "system" / "need_model" / "system_unavailable"
     */
    fun start(enginePref: String = "auto"): String {
        if (running) return mode
        val wantOffline = enginePref != "system"
        val wantSystem = enginePref != "offline"
        if (wantOffline && offline.modelFilesExist()) {
            mode = "offline"
            running = true
            Thread { offline.tryInit() }.start()
            recorder.start()
            return "offline"
        }
        if (wantSystem && systemAvailable()) {
            mode = "system"
            running = true
            startSystem()
            return "system"
        }
        if (enginePref == "system" && !systemAvailable()) return "system_unavailable"
        return "need_model"
    }

    fun stop() {
        if (!running) return
        when (mode) {
            "offline" -> {
                val samples = recorder.stop()
                running = false
                Thread {
                    val text = try {
                        offline.recognize(samples)
                    } catch (e: Throwable) {
                        ""
                    }
                    main.post { deliver(text, null) }
                }.start()
            }
            "system" -> {
                try {
                    systemSr?.stopListening()
                } catch (e: Exception) {
                }
                running = false
            }
        }
    }

    fun cancel() {
        if (!running) return
        if (mode == "offline") {
            recorder.stop()
        } else {
            try {
                systemSr?.cancel()
            } catch (e: Exception) {
            }
        }
        running = false
    }

    private fun deliver(text: String?, error: String?) {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) {
            if (error != null) onError?.invoke(error) else onError?.invoke("没听到内容，可再点一次说话或打字输入")
            return
        }
        onResult?.invoke(t, null)
    }

    private fun startSystem() {
        try {
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            systemSr = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = list?.firstOrNull() ?: ""
                    running = false
                    destroySystem()
                    deliver(text, null)
                }

                override fun onError(error: Int) {
                    running = false
                    destroySystem()
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没听到内容，可再点一次说话或打字输入"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "系统语音识别需要联网且当前不可用，可切换为离线语音包"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "系统语音识别正忙，请稍后再试"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少麦克风权限"
                        else -> "系统语音识别不可用，可切换为离线语音包"
                    }
                    onError?.invoke(msg)
                }
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            sr.startListening(intent)
        } catch (e: Exception) {
            running = false
            destroySystem()
            onError?.invoke("系统语音识别启动失败，可切换为离线语音包")
        }
    }

    private fun destroySystem() {
        try {
            systemSr?.destroy()
        } catch (e: Exception) {
        }
        systemSr = null
    }
}
