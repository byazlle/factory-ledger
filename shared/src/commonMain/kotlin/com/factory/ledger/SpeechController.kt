package com.factory.ledger

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 语音识别控制器：双引擎可切换
 * - 偏好由设置决定：auto（离线可用就离线，否则系统）/ offline（离线语音包）/ system（系统语音）
 * - 离线：sherpa-onnx + SenseVoice（本地离线、不联网；Android / Windows）
 * - 系统：Android SpeechRecognizer / iOS SFSpeechRecognizer（部分场景需联网）
 */
class SpeechController(private val p: Platform) {

    val modelManager = ModelManager(p)
    private val offline: LocalAsr? = p.createLocalAsr()
    private val scope = CoroutineScope(Dispatchers.Default)

    private var mode: String = "none" // offline | system
    private var running = false

    var onResult: ((String?, String?) -> Unit)? = null   // (text, error)
    var onError: ((String) -> Unit)? = null

    fun modelReady(): Boolean = modelManager.modelReady()
    fun systemAvailable(): Boolean = p.systemAsrAvailable()
    fun isRunning(): Boolean = running
    fun offlineSupported(): Boolean = offline != null

    /**
     * 启动一次识别，enginePref 取自设置。
     * 返回本次使用模式："offline" / "system" / "need_model" / "system_unavailable" / "audio_unavailable"
     */
    fun start(enginePref: String = "auto"): String {
        if (running) return mode
        val wantOffline = enginePref != "system"
        val wantSystem = enginePref != "offline"
        if (wantOffline && offline != null && offline.modelFilesExist()) {
            if (!p.audioStart()) return "audio_unavailable"
            mode = "offline"
            running = true
            scope.launch { try { offline.warmUp() } catch (e: Throwable) {} }
            return "offline"
        }
        if (wantSystem && p.systemAsrAvailable()) {
            mode = "system"
            running = true
            p.postMain {
                p.systemAsrStart { text, error ->
                    if (!running) return@systemAsrStart
                    running = false
                    deliver(text, error)
                }
            }
            return "system"
        }
        if (enginePref == "system" && !p.systemAsrAvailable()) return "system_unavailable"
        return "need_model"
    }

    fun stop() {
        if (!running) return
        when (mode) {
            "offline" -> {
                val samples = p.audioStop()
                running = false
                scope.launch {
                    val text = try {
                        offline?.recognize(samples) ?: ""
                    } catch (e: Throwable) {
                        ""
                    }
                    p.postMain { deliver(text, null) }
                }
            }
            "system" -> {
                running = false
                try { p.systemAsrStop() } catch (e: Throwable) {}
            }
        }
    }

    fun cancel() {
        if (!running) return
        if (mode == "offline") {
            try { p.audioStop() } catch (e: Throwable) {}
        } else {
            try { p.systemAsrCancel() } catch (e: Throwable) {}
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
}
