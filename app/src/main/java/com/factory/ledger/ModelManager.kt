package com.factory.ledger

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * 语音包下载器：
 * - 地址指向 GitHub Release 资源（不内置进 APK）
 * - 内置多个 GitHub 加速镜像，先并发探测可用性与延迟，再按最快者下载
 * - 支持断点续传；下载完成校验 SHA-256；解压到 filesDir/sensevoice
 */
class ModelManager(private val context: Context) {

    companion object {
        private const val TAG = "ModelManager"
        private const val ASSET_MANIFEST = "model_manifest.json"
        // 镜像前缀（按 skill 实测支持 Range 的节点优先）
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

    /** 下载并安装语音包；返回是否成功 */
    fun downloadAndInstall(
        manifest: Manifest,
        onProgress: (Int, String) -> Unit
    ): Boolean {
        val candidates = pickMirrors(manifest)
        if (candidates.isEmpty()) {
            onProgress(0, "所有下载通道都不可用，请检查网络后重试")
            return false
        }
        val tmp = File(context.filesDir, "sensevoice.zip.tmp")
        for ((idx, url) in candidates.withIndex()) {
            try {
                onProgress(0, "正在通过通道 ${idx + 1}/${candidates.size} 下载…")
                if (!downloadOne(url, manifest, tmp, onProgress)) continue
                // 校验
                onProgress(99, "正在校验文件…")
                val sha = sha256(tmp)
                if (!sha.equals(manifest.sha256, ignoreCase = true)) {
                    Log.e(TAG, "sha mismatch: $sha")
                    tmp.delete()
                    continue
                }
                onProgress(99, "正在解压安装…")
                val dir = offlineDir()
                if (dir.exists()) dir.deleteRecursively()
                dir.mkdirs()
                if (!unzip(tmp, dir)) continue
                tmp.delete()
                return modelReady()
            } catch (e: Exception) {
                Log.e(TAG, "download fail on $url", e)
            }
        }
        onProgress(0, "下载失败，请重试或检查网络")
        return false
    }

    private fun downloadOne(
        url: String, manifest: Manifest, out: File,
        onProgress: (Int, String) -> Unit
    ): Boolean {
        var existing = if (out.exists()) out.length() else 0L
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000; readTimeout = 30000
            requestMethod = "GET"
            instanceFollowRedirects = true
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        val code = conn.responseCode
        if (code != 200 && code != 206) {
            conn.disconnect(); return false
        }
        if (existing > 0 && code == 200) existing = 0L // 服务器不支持断点，从头来
        conn.inputStream.use { input ->
            FileOutputStream(out, existing > 0 && code == 206).use { fos ->
                val buf = ByteArray(64 * 1024)
                var total = existing
                var lastReport = 0L
                val startTime = System.currentTimeMillis()
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    fos.write(buf, 0, n)
                    total += n
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 500) {
                        lastReport = now
                        val pct = if (manifest.size > 0) ((total * 100) / manifest.size).toInt().coerceIn(0, 99) else 0
                        val speed = total * 1000 / (now - startTime + 1) / 1024
                        onProgress(pct, "已下载 ${total / 1024 / 1024}MB / ${manifest.size / 1024 / 1024}MB（${speed}KB/s）")
                    }
                }
                // 下载不完整留给下次续传
                if (out.length() < manifest.size) return false
            }
        }
        conn.disconnect()
        return out.length() == manifest.size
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
