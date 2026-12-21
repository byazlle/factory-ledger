package com.factory.ledger

import kotlin.concurrent.Volatile

/** HTTP 响应（文本 body，用于局域网 JSON 交互） */
class HttpResult(
    val code: Int,
    val bodyText: String = "",
    val headers: Map<String, String> = emptyMap()
)

/** 文件选择器选中的文件（内容用 Base64 传递，三端统一） */
class PickedFile(
    val name: String,
    val mime: String,
    val base64: String
)

interface LocalAsr {
    fun modelFilesExist(): Boolean
    fun warmUp()
    fun recognize(samples: FloatArray): String
}

interface TextEmbedder {
    /** 文本 → 归一化向量；模型未安装或失败返回 null */
    fun encode(text: String): FloatArray?
}

/**
 * 平台能力接口：Android / Windows(JVM) / iOS 各自实现。
 * 业务逻辑与界面全部在 commonMain，不出现任何平台 API。
 */
interface Platform {
    val name: String
    fun toast(msg: String)

    // ---- 文件系统 ----
    fun filesDir(): String
    fun exists(path: String): Boolean
    fun mkdirs(path: String)
    fun delete(path: String)
    fun deleteTree(path: String)
    fun fileSize(path: String): Long
    fun readText(path: String): String?
    fun writeText(path: String, text: String): Boolean
    fun readBase64(path: String): String?
    fun writeBase64(path: String, base64: String): Boolean
    fun sha256File(path: String): String
    fun unzipSelective(zipPath: String, destDir: String, names: List<String>): Boolean
    fun assetText(name: String): String?
    /** 把一段逻辑投递到主线程执行（更新界面状态 / 回调） */
    fun postMain(block: () -> Unit)

    // ---- 网络（模型下载 / 局域网）----
    fun probeUrl(url: String, rangeHeader: String): Int
    /** 从 startOffset 续传追加到 destPath，返回下载后文件总长度；失败 -1 */
    fun downloadToFile(url: String, destPath: String, startOffset: Long, timeoutMs: Int, onProgress: (Long) -> Unit, cancelled: () -> Boolean): Long
    fun http(method: String, url: String, headers: Map<String, String>, body: String?, connectTimeoutMs: Int, readTimeoutMs: Int): HttpResult

    fun nowMillis(): Long

    // ---- 音频 / 识别 ----
    fun hasMicPermission(): Boolean
    fun requestMicPermission(onResult: (Boolean) -> Unit)
    fun audioStart(): Boolean
    fun audioStop(): FloatArray
    fun systemAsrAvailable(): Boolean
    /** 回调 (text, error)，主线程回调 */
    fun systemAsrStart(onResult: (String?, String?) -> Unit)
    fun systemAsrStop()
    fun systemAsrCancel()

    // ---- 文件选择 / 保存 ----
    fun pickFile(onPicked: (PickedFile?) -> Unit)
    fun saveFile(fileName: String, mime: String, base64: String, onDone: (Boolean) -> Unit)

    // ---- 端侧模型引擎（做不了的平台返回 null）----
    fun createLocalAsr(): LocalAsr?
    fun createEmbedder(): TextEmbedder?

    /** 解码本地图片附件用于预览（做不了的平台返回 null） */
    fun decodeImage(path: String): androidx.compose.ui.graphics.ImageBitmap?

    // ---- 局域网服务端（仅 Android / Windows 能做主机）----
    /** 启动后返回端口，失败或不支持返回 -1 */
    fun startLanServer(password: String, onInbox: () -> Unit): Int
    fun stopLanServer()
    /** 取出主机收到的待审核账本 JSON（取走即清空） */
    fun takeLanInbox(): String?
    fun localIps(): List<String>
}

/** 局域网对账用：AppRoot 启动时把当前账本导出函数挂上，供主机服务端读取 */
object LanBridge {
    @Volatile var stateJson: (() -> String)? = null
}

object AppEnv {
    private var impl: Platform? = null
    var p: Platform
        get() = impl ?: error("Platform 尚未初始化")
        set(value) { impl = value }
    val ready: Boolean get() = impl != null
}

fun toast(msg: String) {
    if (AppEnv.ready) AppEnv.p.toast(msg)
}

/** 全局 JSON 配置：容错未知字段，兼容旧版账本文件 */
val AppJson = kotlinx.serialization.json.Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
}

private val idChars = "0123456789abcdef"

/** 本地生成的随机 ID（32 位十六进制） */
fun newId(): String {
    val rnd = kotlin.random.Random.Default
    val sb = StringBuilder(32)
    for (i in 0 until 32) sb.append(idChars[rnd.nextInt(16)])
    return sb.toString()
}

/** 3 位序号的凭证后缀 */
fun pad3(n: Int): String = if (n < 10) "00$n" else if (n < 100) "0$n" else "$n"
