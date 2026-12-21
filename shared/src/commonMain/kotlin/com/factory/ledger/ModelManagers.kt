package com.factory.ledger

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

object AsrFiles {
    const val DIR = "sensevoice"
    const val MODEL_FILE = "model.int8.onnx"
    const val TOKENS_FILE = "tokens.txt"
}

object EmbedFiles {
    const val DIR = "embedding"
    const val MODEL_FILE = "model.onnx"
    const val VOCAB_FILE = "vocab.txt"
    const val DIM = 768
}

@Serializable
data class ModelManifest(val url: String, val size: Long, val sha256: String)

/** 全局下载状态（Compose 可观察） */
class DownloadState {
    val downloading = mutableStateOf(false)
    val percent = mutableStateOf(0)
    val status = mutableStateOf("")
    val readyTick = mutableStateOf(0)

    @Volatile var cancelFlag: Boolean = false
}

/**
 * 端侧模型包下载器（三端共用逻辑）：
 * - 地址指向 GitHub Release 资源，不内置进安装包
 * - 内置多个 GitHub 加速镜像 + 直连兜底：先并发探测（Range 0-1023）按延迟排序，再按最快者下载
 * - 单通道断线自动重连续传（最多 4 次）；换通道保留已下临时文件继续 Range 续传
 * - 下载完成 SHA-256 校验；失败换通道；成功后解压到应用私有目录
 */
abstract class BaseModelManager(
    protected val p: Platform,
    protected val state: DownloadState,
    protected val mirrors: List<String>,
    private val manifestAsset: String,
    private val dirName: String,
    private val keepFiles: List<String>,
    private val minModelSize: Long,
    private val label: String,
    private val tmpName: String
) {
    private val scope = CoroutineScope(Dispatchers.Default)

    fun modelDir(): String = p.filesDir() + "/" + dirName

    fun modelReady(): Boolean {
        val d = modelDir()
        return p.fileSize("$d/${keepFiles[0]}") > minModelSize && p.exists("$d/${keepFiles[1]}")
    }

    fun readManifest(): ModelManifest? {
        return try {
            val text = p.assetText(manifestAsset) ?: return null
            AppJson.decodeFromString<ModelManifest>(text)
        } catch (e: Throwable) {
            null
        }
    }

    private suspend fun pickMirrors(manifest: ModelManifest): List<String> = coroutineScope {
        val threads = mirrors.map { prefix ->
            async {
                val u = prefix + manifest.url
                val t0 = p.nowMillis()
                val code = try { p.probeUrl(u, "bytes=0-1023") } catch (e: Throwable) { -1 }
                if (code == 200 || code == 206) (u to (p.nowMillis() - t0)) else null
            }
        }
        threads.awaitAll().filterNotNull().sortedBy { it.second }.map { it.first }
    }

    fun startDownload(manifest: ModelManifest, fresh: Boolean = false) {
        if (state.downloading.value) return
        state.cancelFlag = false
        state.downloading.value = true
        state.percent.value = 0
        state.status.value = "正在测速选择下载通道…"
        val tmp = p.filesDir() + "/" + tmpName
        if (fresh && p.exists(tmp)) p.delete(tmp)
        scope.launch {
            var ok = false
            try {
                val candidates = pickMirrors(manifest)
                if (candidates.isEmpty()) {
                    state.status.value = "所有下载通道都不可用，请检查网络后重试（已下部分会保留，可稍后续传）"
                } else {
                    var mi = 0
                    while (mi < candidates.size && !state.cancelFlag) {
                        val url = candidates[mi]
                        state.status.value = "正在通过通道 ${mi + 1}/${candidates.size} 下载…"
                        ok = downloadOneResumable(url, manifest, tmp)
                        if (state.cancelFlag) break
                        if (ok) {
                            state.status.value = "正在校验文件完整性…"
                            state.percent.value = 99
                            val sha = p.sha256File(tmp)
                            if (sha.equals(manifest.sha256, ignoreCase = true)) {
                                state.status.value = "正在解压安装…"
                                val dir = modelDir()
                                if (p.exists(dir)) p.deleteTree(dir)
                                p.mkdirs(dir)
                                if (p.unzipSelective(tmp, dir, keepFiles)) {
                                    p.delete(tmp)
                                    ok = true
                                    state.percent.value = 100
                                    state.status.value = "$label 已就绪"
                                    break
                                }
                            } else {
                                state.status.value = "文件校验失败，正在换通道重新下载…"
                                p.delete(tmp)
                            }
                            ok = false
                        }
                        mi++
                    }
                }
            } catch (e: Throwable) {
                state.status.value = "下载出错，已下载部分会保留，可点击继续下载"
            }
            state.downloading.value = false
            if (ok) {
                state.readyTick.value = state.readyTick.value + 1
            } else if (state.cancelFlag) {
                state.status.value = "已暂停，下次点击「继续下载」将从 ${state.percent.value}% 处续传"
            } else if (!state.status.value.contains("不可用") && !state.status.value.contains("出错")) {
                state.status.value = "下载失败，请检查网络后重试"
            }
        }
    }

    fun cancelDownload() {
        state.cancelFlag = true
        if (state.downloading.value) state.status.value = "正在暂停…"
    }

    fun deleteModel() {
        if (state.downloading.value) return
        try {
            val d = modelDir()
            if (p.exists(d)) p.deleteTree(d)
            val tmp = p.filesDir() + "/" + tmpName
            if (p.exists(tmp)) p.delete(tmp)
            state.status.value = "$label 已删除"
            state.readyTick.value = state.readyTick.value + 1
        } catch (e: Throwable) {
        }
    }

    private suspend fun downloadOneResumable(url: String, manifest: ModelManifest, tmp: String): Boolean {
        var attempts = 0
        while (attempts < 4 && !state.cancelFlag) {
            val existing = if (p.exists(tmp)) p.fileSize(tmp) else 0L
            if (manifest.size > 0 && existing >= manifest.size) return true
            var lastReport = 0L
            val t0 = p.nowMillis()
            var resultLen = -1L
            try {
                resultLen = p.downloadToFile(url, tmp, existing, 30000, { total ->
                    val now = p.nowMillis()
                    if (now - lastReport > 400) {
                        lastReport = now
                        val pct = if (manifest.size > 0) ((total * 100) / manifest.size).toInt().coerceIn(0, 99) else 0
                        val speed = ((total - existing) * 1000 / (now - t0 + 1)) / 1024
                        state.percent.value = pct
                        state.status.value = "已下载 ${total / 1048576}MB / ${manifest.size / 1048576}MB（${speed} KB/s）"
                    }
                }, { state.cancelFlag })
            } catch (e: Throwable) {
                resultLen = -1L
            }
            if (state.cancelFlag) return false
            val nowLen = if (p.exists(tmp)) p.fileSize(tmp) else 0L
            if (resultLen > 0 && (manifest.size <= 0 || nowLen >= manifest.size)) return true
            attempts++
            if (attempts < 4) {
                state.status.value = "连接中断，正在自动续传…"
                delay(1000)
            }
        }
        return manifest.size > 0 && p.exists(tmp) && p.fileSize(tmp) >= manifest.size
    }
}

class ModelManager(p: Platform) : BaseModelManager(
    p = p,
    state = state,
    mirrors = MIRRORS,
    manifestAsset = "model_manifest.json",
    dirName = AsrFiles.DIR,
    keepFiles = listOf(AsrFiles.MODEL_FILE, AsrFiles.TOKENS_FILE),
    minModelSize = 100L * 1024 * 1024,
    label = "离线语音包",
    tmpName = "sensevoice.zip.tmp"
) {
    companion object {
        val state = DownloadState()
        val downloading get() = state.downloading
        val percent get() = state.percent
        val status get() = state.status
        val readyTick get() = state.readyTick
        val MIRRORS = listOf(
            "https://gh-proxy.com/",
            "https://github.cnxiaobai.com/",
            "https://ghproxy.053000.xyz/",
            "https://github.crdz.eu.org/",
            "https://gh.con.sh/",
            "https://ghpxy.hwinzniej.top/",
            "https://30006000.xyz/",
            "https://git.40609891.xyz/",
            ""
        )
    }
}

class EmbeddingManager(p: Platform) : BaseModelManager(
    p = p,
    state = state,
    mirrors = ModelManager.MIRRORS,
    manifestAsset = "embed_manifest.json",
    dirName = EmbedFiles.DIR,
    keepFiles = listOf(EmbedFiles.MODEL_FILE, EmbedFiles.VOCAB_FILE),
    minModelSize = 50L * 1024 * 1024,
    label = "语义模型",
    tmpName = "bge-base-zh.zip.tmp"
) {
    companion object {
        val state = DownloadState()
        val downloading get() = state.downloading
        val percent get() = state.percent
        val status get() = state.status
        val readyTick get() = state.readyTick
    }
}
