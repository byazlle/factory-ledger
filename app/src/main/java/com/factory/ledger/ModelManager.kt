package com.factory.ledger

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * 语音包下载器（后台下载、可暂停、断点续传）：
 * - 地址指向 GitHub Release 资源（不内置进 APK）
 * - 内置多个 GitHub 加速镜像，先并发探测可用性与延迟，再按最快者下载
 * - 单个镜像断线自动重连续传；整个镜像失败则换下一个镜像，已下载部分保留继续续传
 * - 下载完成校验 SHA-256；解压到 filesDir/sensevoice
 * - 状态保存在 companion object，页面切换不丢失；不弹窗
 */
class ModelManager(private val context: Context) {

    companion object {
        private const val TAG = "ModelManager"
        private const val ASSET_MANIFEST = "model_manifest.json"
        private val MIRRORS = listOf(
            "https://gh-proxy.com/",
            "https://github.cnxiaobai.com/",
            "https://ghproxy.053000.xyz/",
            "https://github.crdz.eu.org/",
            "https://gh.con.sh/",
            "https://ghpxy.hwinzniej.top/",
            "https://30006000.xyz/",
            "https://git.40609891.xyz/",
            "" // 直连 GitHub 兜底
        )

        // 全局下载状态（Compose 可观察）
        val downloading = mutableStateOf(false)
        val percent = mutableStateOf(0)
        val status = mutableStateOf("")
        val readyTick = mutableStateOf(0)

        @Volatile private var cancelFlag = false
        @Volatile private var worker: Thread? = null
        @Volatile private var activeManager: ModelManager? = null
    }

    data class Manifest(val url: String, val size: Long, val sha256: String)

    fun offlineDir(): File = File(context.filesDir, OfflineAsr.MODEL_DIR)

    fun modelReady(): Boolean {
        val d = offlineDir()
        return File(d, OfflineAsr.MODEL_FILE).length() > 100L * 1024 * 1024 && File(d, OfflineAsr.TOKENS_FILE).exists()
    }

    fun readManifest(): Manifest? {
        return try {
            val text = context.assets.open(ASSET_MANIFEST).bufferedReader().use { it.readText() }
            val j = JSONObject(text)
            Manifest(j.getString("url"), j.getLong("size"), j.getString("sha256"))
        } catch (e: Exception) {
            Log.e(TAG, "manifest missing", e)
            null
        }
    }

    /** 并发探测镜像，返回按延迟排序的可用下载地址 */
    fun pickMirrors(manifest: Manifest): List<String> {
        val results = java.util.concurrent.ConcurrentHashMap<String, Long>()
        val threads = MIRRORS.map { prefix ->
            Thread {
                val u = prefix + manifest.url
                val t0 = System.currentTimeMillis()
                try {
                    val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000; readTimeout = 6000
                        requestMethod = "GET"
                        setRequestProperty("Range", "bytes=0-1023")
                        instanceFollowRedirects = true
                    }
                    val code = conn.responseCode
                    if (code == 200 || code == 206) {
                        results[u] = System.currentTimeMillis() - t0
                    }
                    conn.disconnect()
                } catch (e: Exception) {
                    // 不可用
                }
            }.also { it.start() }
        }
        threads.forEach { it.join(7000) }
        val sorted = results.entries.sortedBy { it.value }.map { it.key }
        Log.i(TAG, "mirrors probed: " + sorted.joinToString(" | "))
        return sorted
    }

    /** 开始后台下载（不阻塞、不弹窗）。fresh=true 时丢弃已有临时文件重新下 */
    fun startDownload(manifest: Manifest, fresh: Boolean = false) {
        if (downloading.value) return
        synchronized(this) {
            if (downloading.value) return
            cancelFlag = false
            downloading.value = true
            percent.value = 0
            status.value = "正在测速选择下载通道…"
            activeManager = this
            val ctx = context.applicationContext
            worker = Thread {
                val tmp = File(ctx.filesDir, "sensevoice.zip.tmp")
                if (fresh && tmp.exists()) tmp.delete()
                var ok = false
                try {
                    val candidates = pickMirrors(manifest)
                    if (candidates.isEmpty()) {
                        status.value = "所有下载通道都不可用，请检查网络后重试（已下部分会保留，可稍后续传）"
                    } else {
                        var mi = 0
                        while (mi < candidates.size && !cancelFlag) {
                            val url = candidates[mi]
                            status.value = "正在通过通道 ${mi + 1}/${candidates.size} 下载…"
                            ok = downloadOneResumable(url, manifest, tmp)
                            if (cancelFlag) break
                            if (ok) {
                                status.value = "正在校验文件完整性…"
                                percent.value = 99
                                val sha = sha256(tmp)
                                if (sha.equals(manifest.sha256, ignoreCase = true)) {
                                    status.value = "正在解压安装…"
                                    val dir = offlineDir()
                                    if (dir.exists()) dir.deleteRecursively()
                                    dir.mkdirs()
                                    if (unzip(tmp, dir)) {
                                        tmp.delete()
                                        ok = true
                                        percent.value = 100
                                        status.value = "离线语音包已就绪，可断网使用"
                                        break
                                    }
                                } else {
                                    Log.e(TAG, "sha mismatch: $sha")
                                    status.value = "文件校验失败，正在换通道重新下载…"
                                    tmp.delete()
                                }
                                ok = false
                            }
                            mi++
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "download failed", e)
                    status.value = "下载出错，已下载部分会保留，可点击继续下载"
                }
                downloading.value = false
                if (ok) {
                    readyTick.value = readyTick.value + 1
                } else if (cancelFlag) {
                    status.value = "已暂停，下次点击「继续下载」将从 ${percent.value}% 处续传"
                } else if (!status.value.contains("不可用") && !status.value.contains("出错")) {
                    status.value = "下载失败，请检查网络后重试"
                }
                worker = null
            }.also { it.start() }
        }
    }

    fun cancelDownload() {
        cancelFlag = true
        if (downloading.value) status.value = "正在暂停…"
    }

    /** 删除已安装的离线语音包 */
    fun deleteModel() {
        if (downloading.value) return
        try {
            val d = offlineDir()
            if (d.exists()) d.deleteRecursively()
            val tmp = File(context.filesDir, "sensevoice.zip.tmp")
            if (tmp.exists()) tmp.delete()
            status.value = "离线语音包已删除"
            readyTick.value = readyTick.value + 1
        } catch (e: Exception) {
            Log.e(TAG, "delete model failed", e)
        }
    }

    /**
     * 下载单个地址，支持断线续传：
     * - 从已有临时文件长度处发起 Range 请求
     * - 中途断线自动重连（最多 4 次），每次从新的文件长度续传
     * - 服务器忽略 Range 返回 200 时从头覆盖写
     */
    private fun downloadOneResumable(url: String, manifest: Manifest, out: File): Boolean {
        var attempts = 0
        while (attempts < 4 && !cancelFlag) {
            val existing = if (out.exists()) out.length() else 0L
            if (manifest.size > 0 && existing >= manifest.size) return true
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000; readTimeout = 30000
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
                }
                val code = conn.responseCode
                if (code != 200 && code != 206) {
                    conn.disconnect()
                    return false
                }
                val append = existing > 0 && code == 206
                val start = if (append) existing else 0L
                conn.inputStream.use { input ->
                    FileOutputStream(out, append).use { fos ->
                        val buf = ByteArray(64 * 1024)
                        var total = start
                        var lastReport = 0L
                        val t0 = System.currentTimeMillis()
                        while (true) {
                            if (cancelFlag) break
                            val n = input.read(buf)
                            if (n < 0) break
                            fos.write(buf, 0, n)
                            total += n
                            val now = System.currentTimeMillis()
                            if (now - lastReport > 400) {
                                lastReport = now
                                val pct = if (manifest.size > 0) ((total * 100) / manifest.size).toInt().coerceIn(0, 99) else 0
                                val speed = ((total - start) * 1000 / (now - t0 + 1)) / 1024
                                percent.value = pct
                                status.value = "已下载 ${total / 1048576}MB / ${manifest.size / 1048576}MB（${speed} KB/s）"
                            }
                        }
                    }
                }
                conn.disconnect()
                if (cancelFlag) return false
                if (manifest.size > 0 && out.length() >= manifest.size) return true
            } catch (e: Exception) {
                Log.e(TAG, "download attempt ${attempts + 1} interrupted: ${e.message}")
            }
            if (cancelFlag) return false
            attempts++
            if (attempts < 4) {
                status.value = "连接中断，正在自动续传…"
                try { Thread.sleep(1000) } catch (e: InterruptedException) {}
            }
        }
        return manifest.size > 0 && out.exists() && out.length() >= manifest.size
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1024 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun unzip(zip: File, destDir: File): Boolean {
        return try {
            ZipInputStream(zip.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val name = entry.name.substringAfterLast('/')
                    if (name != OfflineAsr.MODEL_FILE && name != OfflineAsr.TOKENS_FILE) continue
                    val target = File(destDir, name)
                    FileOutputStream(target).use { fos -> zis.copyTo(fos) }
                }
            }
            File(destDir, OfflineAsr.MODEL_FILE).exists() && File(destDir, OfflineAsr.TOKENS_FILE).exists()
        } catch (e: Exception) {
            Log.e(TAG, "unzip failed", e)
            false
        }
    }
}
