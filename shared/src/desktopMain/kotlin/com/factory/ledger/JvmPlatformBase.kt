package com.factory.ledger

import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

/** 局域网对账用：AppRoot 启动时把当前账本导出函数挂上，供主机服务端读取 */
object LanBridge {
    @Volatile var stateJson: (() -> String)? = null
}

/** Android 与 Windows(JVM) 共用的平台能力实现（文件、网络、局域网主机、端侧引擎） */
abstract class JvmPlatformBase : Platform {

    private val lan = LanHostServer()

    abstract fun runOnMain(block: () -> Unit)

    override fun postMain(block: () -> Unit) = runOnMain(block)

    override fun nowMillis(): Long = System.currentTimeMillis()

    // ---------- 文件 ----------
    override fun exists(path: String): Boolean = try { File(path).exists() } catch (e: Throwable) { false }
    override fun mkdirs(path: String) { try { File(path).mkdirs() } catch (e: Throwable) {} }
    override fun delete(path: String) { try { File(path).delete() } catch (e: Throwable) {} }
    override fun deleteTree(path: String) { try { File(path).deleteRecursively() } catch (e: Throwable) {} }
    override fun fileSize(path: String): Long = try { val f = File(path); if (f.exists()) f.length() else 0L } catch (e: Throwable) { 0L }
    override fun readText(path: String): String? = try {
        val f = File(path); if (f.exists()) f.readText(Charsets.UTF_8) else null
    } catch (e: Throwable) { null }

    override fun writeText(path: String, text: String): Boolean = try {
        val f = File(path); f.parentFile?.mkdirs(); f.writeText(text, Charsets.UTF_8); true
    } catch (e: Throwable) { false }

    override fun readBase64(path: String): String? = try {
        val f = File(path); if (f.exists()) f.readBytes().toByteString().base64() else null
    } catch (e: Throwable) { null }

    override fun writeBase64(path: String, base64: String): Boolean = try {
        val bytes = base64.decodeBase64()?.toByteArray() ?: return false
        val f = File(path); f.parentFile?.mkdirs(); f.writeBytes(bytes); true
    } catch (e: Throwable) { false }

    override fun sha256File(path: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { input ->
            val buf = ByteArray(1024 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    override fun unzipSelective(zipPath: String, destDir: String, names: List<String>): Boolean {
        return try {
            ZipInputStream(File(zipPath).inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val name = entry.name.substringAfterLast('/')
                    if (name !in names) continue
                    FileOutputStream(File(destDir, name)).use { fos -> zis.copyTo(fos) }
                }
            }
            names.all { File(destDir, it).exists() }
        } catch (e: Throwable) {
            false
        }
    }

    // ---------- 网络 ----------
    override fun probeUrl(url: String, rangeHeader: String): Int {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("Range", rangeHeader)
            }
            val code = conn.responseCode
            conn.disconnect()
            code
        } catch (e: Throwable) {
            -1
        }
    }

    override fun downloadToFile(url: String, destPath: String, startOffset: Long, timeoutMs: Int, onProgress: (Long) -> Unit, cancelled: () -> Boolean): Long {
        return try {
            val out = File(destPath)
            out.parentFile?.mkdirs()
            val existing = if (out.exists()) out.length() else 0L
            val useOffset = if (existing > 0) existing else startOffset
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = timeoutMs
                requestMethod = "GET"
                instanceFollowRedirects = true
                if (useOffset > 0) setRequestProperty("Range", "bytes=$useOffset-")
            }
            val code = conn.responseCode
            if (code != 200 && code != 206) {
                conn.disconnect()
                return -1
            }
            val append = useOffset > 0 && code == 206
            var total = if (append) useOffset else 0L
            conn.inputStream.use { input ->
                FileOutputStream(out, append).use { fos ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled()) break
                        val n = input.read(buf)
                        if (n < 0) break
                        fos.write(buf, 0, n)
                        total += n
                        onProgress(total)
                    }
                }
            }
            conn.disconnect()
            total
        } catch (e: Throwable) {
            -1
        }
    }

    override fun http(method: String, url: String, headers: Map<String, String>, body: String?, connectTimeoutMs: Int, readTimeoutMs: Int): HttpResult {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = true
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val hs = mutableMapOf<String, String>()
            conn.headerFields?.forEach { (k, v) -> if (k != null) hs[k] = v.joinToString(",") }
            conn.disconnect()
            HttpResult(code, text, hs)
        } catch (e: Throwable) {
            HttpResult(-1, e.message ?: "network error")
        }
    }

    // ---------- 局域网主机 ----------
    override fun startLanServer(password: String, onInbox: () -> Unit): Int {
        lan.stateProvider = { LanBridge.stateJson?.invoke() ?: "{}" }
        return lan.start(password) { runOnMain(onInbox) }
    }

    override fun stopLanServer() = lan.stop()

    override fun takeLanInbox(): String? = lan.takeInbox()

    override fun localIps(): List<String> {
        val out = mutableListOf<String>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return out
            for (ni in ifaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { out.add(it) }
                    }
                }
            }
        } catch (e: Throwable) {
        }
        return out
    }

    // ---------- 端侧引擎 ----------
    override fun createLocalAsr(): LocalAsr? = SherpaLocalAsr(filesDir() + "/" + AsrFiles.DIR)

    override fun createEmbedder(): TextEmbedder? = OnnxEmbedder(filesDir() + "/" + EmbedFiles.DIR)
}

/** 局域网对账主机（仅 Android / Windows）：明文 HTTP + HMAC 签名，推送只落待审核区，不直接改账本 */
internal class LanHostServer {
    private var serverSocket: ServerSocket? = null

    @Volatile private var running = false
    @Volatile private var password = ""
    @Volatile private var salt = ""
    @Volatile private var inbox: String? = null
    private var onInbox: (() -> Unit)? = null
    private val nonceCache = java.util.Collections.synchronizedMap(HashMap<String, Long>())
    @Volatile var stateProvider: (() -> String)? = null

    @Synchronized
    fun start(password: String, onInbox: () -> Unit): Int {
        stop()
        return try {
            this.password = password
            this.salt = UUID.randomUUID().toString()
            this.onInbox = onInbox
            val ss = try {
                ServerSocket(LanAuth.DEFAULT_PORT)
            } catch (e: Exception) {
                ServerSocket(0)
            }
            serverSocket = ss
            running = true
            Thread({
                while (running) {
                    val sock = try { ss.accept() } catch (e: Exception) { break }
                    try { handle(sock) } catch (e: Exception) {
                        try { respond(sock, 500, "{\"ok\":false}") } catch (e2: Exception) {}
                    } finally {
                        try { sock.close() } catch (e: Exception) {}
                    }
                }
            }, "lan-host").apply { isDaemon = true; start() }
            ss.localPort
        } catch (e: Exception) {
            stop()
            -1
        }
    }

    @Synchronized
    fun stop() {
        running = false
        try { serverSocket?.close() } catch (e: Exception) {}
        serverSocket = null
        inbox = null
    }

    fun takeInbox(): String? {
        val v = inbox
        inbox = null
        return v
    }

    private fun handle(sock: Socket) {
        sock.soTimeout = 15000
        val input = BufferedInputStream(sock.getInputStream())
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) {
            respond(sock, 400, "{\"ok\":false}")
            return
        }
        val method = parts[0].uppercase()
        val path = parts[1].substringBefore('?')
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        val bodyBytes = ByteArray(minOf(len, 64 * 1024 * 1024))
        var read = 0
        while (read < bodyBytes.size) {
            val n = input.read(bodyBytes, read, bodyBytes.size - read)
            if (n < 0) break
            read += n
        }
        val body = String(bodyBytes, 0, read, Charsets.UTF_8)

        when {
            method == "GET" && path == "/api/info" -> {
                val info = LanInfo(salt = salt, device = "厂区收支台账主机")
                respond(sock, 200, AppJson.encodeToString(LanInfo.serializer(), info))
            }
            method == "POST" && (path == "/api/pull" || path == "/api/push") -> {
                if (!verify(method, path, headers, body)) {
                    respond(sock, 401, "{\"ok\":false,\"message\":\"密码不正确\"}")
                    return
                }
                if (path == "/api/pull") {
                    val json = stateProvider?.invoke() ?: "{}"
                    respond(sock, 200, json)
                } else {
                    try {
                        AppJson.decodeFromString<BackupEnvelope>(body)
                    } catch (e: Throwable) {
                        respond(sock, 400, "{\"ok\":false,\"message\":\"账本格式不正确\"}")
                        return
                    }
                    inbox = body
                    onInbox?.invoke()
                    respond(sock, 200, AppJson.encodeToString(LanAck.serializer(), LanAck(true, "已发送到对方待审核")))
                }
            }
            else -> respond(sock, 404, "{\"ok\":false}")
        }
    }

    private fun verify(method: String, path: String, headers: Map<String, String>, body: String): Boolean {
        val ts = headers[LanAuth.HEADER_TS.lowercase()] ?: return false
        val nonce = headers[LanAuth.HEADER_NONCE.lowercase()] ?: return false
        val sig = headers[LanAuth.HEADER_SIG.lowercase()] ?: return false
        val tsNum = ts.toLongOrNull() ?: return false
        if (kotlin.math.abs(System.currentTimeMillis() - tsNum) > 300_000L) return false
        synchronized(nonceCache) {
            val old = nonceCache[nonce]
            if (old != null && System.currentTimeMillis() - old < 600_000L) return false
            nonceCache[nonce] = System.currentTimeMillis()
            if (nonceCache.size > 2000) nonceCache.clear()
        }
        val key = LanAuth.deriveKey(password, salt)
        val expect = LanAuth.sign(key, method, path, ts, nonce, body)
        return expect.equals(sig, ignoreCase = true)
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
        }
    }

    private fun respond(sock: Socket, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 404 -> "Not Found"; else -> "Error" }
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val out = sock.getOutputStream()
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }
}
