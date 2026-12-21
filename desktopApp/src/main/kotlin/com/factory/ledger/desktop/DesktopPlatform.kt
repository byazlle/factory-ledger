package com.factory.ledger

import androidx.compose.ui.graphics.toComposeImageBitmap
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

/** Windows 桌面端平台实现（Compose Desktop / JVM 17） */
class DesktopPlatform : JvmPlatformBase() {

    override val name: String = "Windows"

    private val dataDir: String by lazy {
        val appData = System.getenv("APPDATA")
        val dir = if (!appData.isNullOrBlank()) File(appData, "FactoryLedger") else File(System.getProperty("user.home"), ".factory-ledger")
        dir.mkdirs()
        dir.absolutePath
    }

    override fun filesDir(): String = dataDir

    override fun runOnMain(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater(block)
    }

    override fun toast(msg: String) {
        println("[台账] $msg")
    }

    override fun assetText(name: String): String? = try {
        javaClass.classLoader?.getResourceAsStream(name)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
    } catch (e: Throwable) {
        null
    }

    override fun decodeImage(path: String): androidx.compose.ui.graphics.ImageBitmap? = try {
        org.jetbrains.skia.Image.makeFromEncoded(java.io.File(path).readBytes()).toComposeImageBitmap()
    } catch (e: Throwable) {
        null
    }

    // ---------- 麦克风（Windows 无系统语音识别，仅离线模型；权限恒为可用） ----------
    override fun hasMicPermission(): Boolean = true

    override fun requestMicPermission(onResult: (Boolean) -> Unit) = onResult(true)

    private var line: TargetDataLine? = null
    private var readThread: Thread? = null
    @Volatile private var reading = false
    private val buffered = ArrayList<Float>()

    override fun audioStart(): Boolean {
        if (reading) return true
        return try {
            val fmt = AudioFormat(16000f, 16, 1, true, false)
            val info = DataLine.Info(TargetDataLine::class.java, fmt)
            val l = AudioSystem.getLine(info) as TargetDataLine
            l.open(fmt)
            l.start()
            line = l
            synchronized(buffered) { buffered.clear() }
            reading = true
            val buf = ByteArray(3200)
            readThread = Thread {
                while (reading) {
                    val n = try { l.read(buf, 0, buf.size) } catch (e: Throwable) { -1 }
                    if (n > 0) {
                        synchronized(buffered) {
                            var i = 0
                            while (i + 1 < n) {
                                val lo = buf[i].toInt() and 0xFF
                                val hi = buf[i + 1].toInt()
                                val s = ((hi shl 8) or lo).toShort().toInt()
                                buffered.add(s / 32768.0f)
                                i += 2
                            }
                        }
                    } else if (n < 0) break
                }
            }.apply { isDaemon = true; name = "desktop-mic"; start() }
            true
        } catch (e: Throwable) {
            false
        }
    }

    override fun audioStop(): FloatArray {
        reading = false
        try { line?.stop() } catch (e: Throwable) {}
        try { line?.close() } catch (e: Throwable) {}
        line = null
        try { readThread?.join(300) } catch (e: Throwable) {}
        val out = synchronized(buffered) { buffered.toFloatArray() }
        synchronized(buffered) { buffered.clear() }
        return out
    }

    // ---------- 系统语音识别：Windows 端不提供，使用离线语音包 ----------
    override fun systemAsrAvailable(): Boolean = false
    override fun systemAsrStart(onResult: (String?, String?) -> Unit) {
        onResult(null, "Windows 端请使用离线语音包")
    }
    override fun systemAsrStop() {}
    override fun systemAsrCancel() {}

    // ---------- 文件选择 / 保存 ----------
    override fun pickFile(onPicked: (PickedFile?) -> Unit) {
        runOnMain {
            val chooser = JFileChooser()
            chooser.dialogTitle = "选择文件"
            val res = chooser.showOpenDialog(null)
            if (res == JFileChooser.APPROVE_OPTION && chooser.selectedFile != null) {
                val f = chooser.selectedFile
                Thread {
                    try {
                        val bytes = f.readBytes()
                        val mime = java.net.URLConnection.guessContentTypeFromName(f.name) ?: "application/octet-stream"
                        val pf = PickedFile(f.name, mime, bytes.toByteString().base64())
                        postMain { onPicked(pf) }
                    } catch (e: Throwable) {
                        postMain { onPicked(null) }
                    }
                }.start()
            } else {
                onPicked(null)
            }
        }
    }

    override fun saveFile(fileName: String, mime: String, base64: String, onDone: (Boolean) -> Unit) {
        runOnMain {
            val chooser = JFileChooser()
            chooser.dialogTitle = "保存文件"
            chooser.selectedFile = File(fileName)
            val res = chooser.showSaveDialog(null)
            if (res == JFileChooser.APPROVE_OPTION && chooser.selectedFile != null) {
                val target = chooser.selectedFile
                Thread {
                    try {
                        val bytes = base64.decodeBase64()?.toByteArray() ?: ByteArray(0)
                        target.writeBytes(bytes)
                        postMain { onDone(true) }
                    } catch (e: Throwable) {
                        postMain { onDone(false) }
                    }
                }.start()
            } else {
                onDone(false)
            }
        }
    }
}
