package com.factory.ledger

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.datetime.Clock
import okio.ByteString.Companion.decodeBase64
import okio.FileSystem
import okio.Path.Companion.toPath

/**
 * iOS 平台实现：共享界面与全部业务逻辑；文件用 okio，录音/系统听写/文件选择交给 Swift（IosNative）。
 * iOS 端语音走系统听写（优先端侧），不内置 sherpa 离线包；局域网仅作为加入端。
 */
private var iosMicCb: ((Boolean) -> Unit)? = null
private var iosAsrCb: ((String?, String?) -> Unit)? = null
private var iosPickCb: ((PickedFile?) -> Unit)? = null
private var iosSaveCb: ((Boolean) -> Unit)? = null

/** Swift → Kotlin 回调入口 */
fun iosMicResult(granted: Boolean) { val cb = iosMicCb; iosMicCb = null; cb?.invoke(granted) }
fun iosAsrResult(text: String?, error: String?) { val cb = iosAsrCb; iosAsrCb = null; cb?.invoke(text, error) }
fun iosPicked(name: String, mime: String, base64: String) { val cb = iosPickCb; iosPickCb = null; cb?.invoke(PickedFile(name, mime, base64)) }
fun iosPickedCancel() { val cb = iosPickCb; iosPickCb = null; cb?.invoke(null) }
fun iosSaveResult(ok: Boolean) { val cb = iosSaveCb; iosSaveCb = null; cb?.invoke(ok) }

class IosPlatform(private val native: IosNative) : Platform {

    override val name: String = "iOS"

    private val fs = FileSystem.SYSTEM

    override fun toast(msg: String) = native.toast(msg)
    override fun postMain(block: () -> Unit) = native.postToMain(block)
    override fun filesDir(): String = native.filesDir()

    override fun exists(path: String): Boolean = try { fs.exists(path.toPath()) } catch (e: Throwable) { false }
    override fun mkdirs(path: String) { try { fs.createDirectories(path.toPath()) } catch (e: Throwable) {} }
    override fun delete(path: String) { try { fs.delete(path.toPath(), mustExist = false) } catch (e: Throwable) {} }
    override fun deleteTree(path: String) { try { fs.deleteRecursively(path.toPath()) } catch (e: Throwable) {} }
    override fun fileSize(path: String): Long = try {
        if (fs.exists(path.toPath())) (fs.metadata(path.toPath()).size ?: 0L) else 0L
    } catch (e: Throwable) { 0L }

    override fun readText(path: String): String? = try {
        val p = path.toPath()
        if (fs.exists(p)) fs.read(p) { readUtf8() } else null
    } catch (e: Throwable) { null }

    override fun writeText(path: String, text: String): Boolean = try {
        val p = path.toPath()
        p.parent?.let { fs.createDirectories(it) }
        fs.write(p) { writeUtf8(text) }
        true
    } catch (e: Throwable) { false }

    override fun readBase64(path: String): String? = try {
        val p = path.toPath()
        if (fs.exists(p)) fs.read(p) { readByteString() }.base64() else null
    } catch (e: Throwable) { null }

    override fun writeBase64(path: String, base64: String): Boolean = try {
        val bytes = base64.decodeBase64() ?: return false
        val p = path.toPath()
        p.parent?.let { fs.createDirectories(it) }
        fs.write(p) { write(bytes) }
        true
    } catch (e: Throwable) { false }

    override fun sha256File(path: String): String = try {
        fs.read(path.toPath()) { readByteString() }.sha256().hex()
    } catch (e: Throwable) { "" }

    override fun decodeImage(path: String): androidx.compose.ui.graphics.ImageBitmap? = null
    override fun unzipSelective(zipPath: String, destDir: String, names: List<String>): Boolean = false
    override fun assetText(name: String): String? = null

    override fun probeUrl(url: String, rangeHeader: String): Int = -1

    override fun downloadToFile(url: String, destPath: String, startOffset: Long, timeoutMs: Int, onProgress: (Long) -> Unit, cancelled: () -> Boolean): Long = -1

    override fun http(method: String, url: String, headers: Map<String, String>, body: String?, connectTimeoutMs: Int, readTimeoutMs: Int): HttpResult =
        native.http(method, url, headers, body, connectTimeoutMs, readTimeoutMs)

    override fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

    override fun hasMicPermission(): Boolean = native.hasMicPermission()
    override fun requestMicPermission(onResult: (Boolean) -> Unit) { iosMicCb = onResult; native.requestMicPermission() }
    override fun audioStart(): Boolean = native.audioStart()
    override fun audioStop(): FloatArray = native.audioStop()
    override fun systemAsrAvailable(): Boolean = native.systemAsrAvailable()
    override fun systemAsrStart(onResult: (String?, String?) -> Unit) { iosAsrCb = onResult; native.systemAsrStart() }
    override fun systemAsrStop() = native.systemAsrStop()
    override fun systemAsrCancel() = native.systemAsrCancel()

    override fun pickFile(onPicked: (PickedFile?) -> Unit) { iosPickCb = onPicked; native.pickFile() }
    override fun saveFile(fileName: String, mime: String, base64: String, onDone: (Boolean) -> Unit) {
        iosSaveCb = onDone
        native.saveFile(fileName, mime, base64)
    }

    override fun createLocalAsr(): LocalAsr? = null
    override fun createEmbedder(): TextEmbedder? = null

    override fun startLanServer(password: String, onInbox: () -> Unit): Int = -1
    override fun stopLanServer() {}
    override fun takeLanInbox(): String? = null
    override fun localIps(): List<String> = native.localIps()
}

/** Compose Multiplatform iOS 入口：Swift 侧传入 IosNative 实现 */
fun MainViewController(native: IosNative): platform.UIKit.UIViewController {
    val platform = IosPlatform(native)
    AppEnv.p = platform
    return ComposeUIViewController {
        LedgerTheme {
            AppRoot(platform)
        }
    }
}
