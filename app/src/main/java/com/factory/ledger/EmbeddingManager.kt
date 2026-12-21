package com.factory.ledger

import android.content.Context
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
 * 语义模型下载器（后台、可暂停、断点续传）：
 * - 模型包放 GitHub Release（embed-v1，约 98MB），不内置进 APK
 * - 复用与语音包相同的加速镜像，并发测速后选最快
 * - 断线自动续传 / 换镜像保留已下部分继续续传 / 完成后 SHA-256 校验 / 解压 model.onnx 与 vocab.txt
 */
class EmbeddingManager(private val context: Context) {

    companion object {
        private const val TAG = "EmbeddingManager"
        private const val ASSET_MANIFEST = "embed_manifest.json"

        val downloading = mutableStateOf(false)
        val percent = mutableStateOf(0)
        val status = mutableStateOf("")
        val readyTick = mutableStateOf(0)

        @Volatile private var cancelFlag = false
        @Volatile private var worker: Thread? = null
    }

    data class Manifest(val url: String, val size: Long, val sha256: String)

    fun modelDir(): File = File(context.filesDir, Embedder.DIR)

    fun modelReady(): Boolean {
        val d = modelDir()
        return File(d, Embedder.MODEL_FILE).length() > 50L * 1024 * 1024 &&
                File(d, Embedder.VOCAB_FILE).exists()
    }

    fun readManifest(): Manifest? {
        return try {
            val text = context.assets.open(ASSET_MANIFEST).bufferedReader().use { it.readText() }
            val j = JSONObject(text)
            Manifest(j.getString("url"), j.getLong("size"), j.getString("sha256"))
        } catch (e: Exception) {
            Log.e(TAG, "embed manifest missing", e)
            null
        }
    }

    private fun pickMirrors(manifest: Manifest): List<String> {
        val results = java.util.concurrent.ConcurrentHashMap<String, Long>()
        val threads = ModelManager.MIRRORS.map { prefix ->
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
                    if (code == 200 || code == 206) results[u] = System.currentTimeMillis() - t0
                    conn.disconnect()
                } catch (e: Exception) {
                }
            }.also { it.start() }
        }
        threads.forEach { it.join(7000) }
        return results.entries.sortedBy { it.value }.map { it.key }
    }

    fun startDownload(manifest: Manifest, fresh: Boolean = false) {
        synchronized(this) {
            if (downloading.value) return
            cancelFlag = false
            downloading.value = true
            percent.value = 0
            status.value = "正在测速选择下载通道…"
            val ctx = context.applicationContext
            worker = Thread {
                val tmp = File(ctx.filesDir, "bge-base-zh.zip.tmp")
                if (fresh && tmp.exists()) tmp.delete()
                var ok = false
                try {
                    val candidates = pickMirrors(manifest)
                    if (candidates.isEmpty()) {
                        status.value = "所有下载通道都不可用，请检查网络后重试"
                    } else {
                        var mi = 0
                        while (mi < candidates.size && !cancelFlag) {
                            val url = candidates[mi]
                            status.value = "正在通过通道 ${mi + 1}/${candidates.size} 下载语义模型…"
                            ok = downloadOneResumable(url, manifest, tmp)
                            if (cancelFlag) break
                            if (ok) {
                                status.value = "正在校验文件完整性…"
                                percent.value = 99
                                val sha = sha256(tmp)
                                if (sha.equals(manifest.sha256, ignoreCase = true)) {
                                    status.value = "正在解压安装…"
                                    val dir = modelDir()
                                    if (dir.exists()) dir.deleteRecursively()
                                    dir.mkdirs()
                                    if (unzip(tmp, dir)) {
                                        tmp.delete()
                                        ok = true
                                        percent.value = 100
                                        status.value = "语义模型已就绪"
                                        break
                                    }
                                } else {
                                    Log.e(TAG, "embed sha mismatch: $sha")
                                    status.value = "文件校验失败，正在换通道重新下载…"
                                    tmp.delete()
                                }
                                ok = false
                            }
                            mi++
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "embed download failed", e)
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

    fun deleteModel() {
        if (downloading.value) return
        try {
            val d = modelDir()
            if (d.exists()) d.deleteRecursively()
            val tmp = File(context.filesDir, "bge-base-zh.zip.tmp")
            if (tmp.exists()) tmp.delete()
            status.value = "语义模型已删除"
            readyTick.value = readyTick.value + 1
        } catch (e: Exception) {
            Log.e(TAG, "delete embed failed", e)
        }
    }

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
                Log.e(TAG, "embed attempt ${attempts + 1} interrupted: ${e.message}")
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
                    if (name != Embedder.MODEL_FILE && name != Embedder.VOCAB_FILE) continue
                    FileOutputStream(File(destDir, name)).use { fos -> zis.copyTo(fos) }
                }
            }
            File(destDir, Embedder.MODEL_FILE).exists() && File(destDir, Embedder.VOCAB_FILE).exists()
        } catch (e: Exception) {
            Log.e(TAG, "embed unzip failed", e)
            false
        }
    }
}
