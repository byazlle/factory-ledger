package com.factory.ledger

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

/** Android 平台能力实现：文件、网络、局域网主机继承自 JvmPlatformBase；这里补齐录音、系统语音、文件选择与权限 */
class AndroidPlatform(
    private val appCtx: Context,
    private val activity: android.app.Activity,
    private val launchers: AndroidLaunchers
) : JvmPlatformBase() {

    override val name: String = "Android"

    private val main = Handler(Looper.getMainLooper())
    private val recorder = AndroidAudioRecorder()
    private var sr: SpeechRecognizer? = null

    override fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    override fun toast(msg: String) {
        runOnMain { Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show() }
    }

    override fun filesDir(): String = appCtx.filesDir.absolutePath

    override fun assetText(name: String): String? = try {
        appCtx.assets.open(name).bufferedReader().use { it.readText() }
    } catch (e: Throwable) {
        null
    }

    override fun decodeImage(path: String): androidx.compose.ui.graphics.ImageBitmap? = try {
        android.graphics.BitmapFactory.decodeFile(path)?.asImageBitmap()
    } catch (e: Throwable) { null }

    // ---------- 权限 / 录音 ----------
    override fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appCtx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun requestMicPermission(onResult: (Boolean) -> Unit) {
        runOnMain {
            launchers.onPerm = { granted -> onResult(granted) }
            launchers.requestPerm.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun audioStart(): Boolean = recorder.start()

    override fun audioStop(): FloatArray = recorder.stop()

    // ---------- 系统语音识别 ----------
    override fun systemAsrAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appCtx)

    override fun systemAsrStart(onResult: (String?, String?) -> Unit) {
        try {
            destroySystem()
            val rec = SpeechRecognizer.createSpeechRecognizer(appCtx)
            sr = rec
            rec.setRecognitionListener(object : RecognitionListener {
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
                    destroySystem()
                    onResult(text, null)
                }

                override fun onError(error: Int) {
                    destroySystem()
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没听到内容，可再点一次说话或打字输入"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "系统语音识别需要联网且当前不可用，可切换为离线语音包"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "系统语音识别正忙，请稍后再试"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少麦克风权限"
                        else -> "系统语音识别不可用，可切换为离线语音包"
                    }
                    onResult(null, msg)
                }
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            rec.startListening(intent)
        } catch (e: Exception) {
            destroySystem()
            onResult(null, "系统语音识别启动失败，可切换为离线语音包")
        }
    }

    override fun systemAsrStop() {
        try { sr?.stopListening() } catch (e: Exception) {}
    }

    override fun systemAsrCancel() {
        try { sr?.cancel() } catch (e: Exception) {}
        destroySystem()
    }

    private fun destroySystem() {
        try { sr?.destroy() } catch (e: Exception) {}
        sr = null
    }

    // ---------- 文件选择 / 保存 ----------
    override fun pickFile(onPicked: (PickedFile?) -> Unit) {
        runOnMain {
            launchers.onPick = { uri: Uri? ->
                if (uri == null) {
                    onPicked(null)
                } else {
                    Thread {
                        try {
                            var name = "文件_${System.currentTimeMillis()}"
                            val mime = activity.contentResolver.getType(uri) ?: "application/octet-stream"
                            try {
                                activity.contentResolver.query(uri, null, null, null, null)?.use { c ->
                                    if (c.moveToFirst()) {
                                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                        if (idx >= 0) name = c.getString(idx) ?: name
                                    }
                                }
                            } catch (e: Exception) {}
                            val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                            val pf = PickedFile(name, mime, bytes.toByteString().base64())
                            postMain { onPicked(pf) }
                        } catch (e: Throwable) {
                            postMain { onPicked(null) }
                        }
                    }.start()
                }
            }
            launchers.openDoc.launch(arrayOf("*/*"))
        }
    }

    override fun saveFile(fileName: String, mime: String, base64: String, onDone: (Boolean) -> Unit) {
        runOnMain {
            launchers.onSave = { uri: Uri? ->
                if (uri == null) {
                    onDone(false)
                } else {
                    Thread {
                        try {
                            val bytes = base64.decodeBase64()?.toByteArray() ?: ByteArray(0)
                            activity.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                            postMain { onDone(true) }
                        } catch (e: Throwable) {
                            postMain { onDone(false) }
                        }
                    }.start()
                }
            }
            launchers.createDoc.launch(fileName)
        }
    }
}
