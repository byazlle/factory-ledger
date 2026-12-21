package com.factory.ledger

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.File
import java.nio.LongBuffer
import java.text.Normalizer
import kotlin.math.sqrt

/**
 * 端侧中文语义向量模型：BAAI/bge-base-zh-v1.5（INT8 ONNX，768 维，约 98MB）
 * - CLS pooling + L2 归一化
 * - 纯 Kotlin WordPiece 分词（中文按字切分，英文/数字按词切分）
 * - 模型与词表由 EmbeddingManager 后台下载到 filesDir/embedding/
 */
class Embedder(private val context: Context) {

    companion object {
        const val DIR = "embedding"
        const val MODEL_FILE = "model.onnx"
        const val VOCAB_FILE = "vocab.txt"
        const val DIM = 768
    }

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var vocab: Map<String, Int> = emptyMap()
    private val cache = LinkedHashMap<String, FloatArray>()

    fun modelDir(): File = File(context.filesDir, DIR)

    fun modelFilesExist(): Boolean {
        val d = modelDir()
        return File(d, MODEL_FILE).length() > 50L * 1024 * 1024 && File(d, VOCAB_FILE).exists()
    }

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (session != null) return true
        if (!modelFilesExist()) return false
        return try {
            val map = HashMap<String, Int>()
            File(modelDir(), VOCAB_FILE).forEachLineIndexed { line, idx -> map[line] = idx }
            vocab = map
            val e = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            session = e.createSession(File(modelDir(), MODEL_FILE).absolutePath, options)
            env = e
            true
        } catch (t: Throwable) {
            session = null
            env = null
            false
        }
    }

    private fun File.forEachLineIndexed(block: (String, Int) -> Unit) {
        var idx = 0
        forEachLine { block(it, idx); idx++ }
    }

    /** 文本 → 归一化向量；模型未安装或失败返回 null */
    fun encode(text: String): FloatArray? {
        val key = text.trim()
        if (key.isEmpty()) return null
        synchronized(cache) { cache[key]?.let { return it } }
        if (!ensureLoaded()) return null
        val sess = session ?: return null
        val e = env ?: return null
        return try {
            val ids = tokenize(key)
            if (ids.isEmpty()) return null
            val shape = longArrayOf(1, ids.size.toLong())
            val inputIds = OnnxTensor.createTensor(e, LongBuffer.wrap(ids), shape)
            val mask = OnnxTensor.createTensor(e, LongBuffer.wrap(LongArray(ids.size) { 1L }), shape)
            val names = sess.inputNames
            val inputs = HashMap<String, OnnxTensor>()
            inputs["input_ids"] = inputIds
            if (names.contains("attention_mask")) inputs["attention_mask"] = mask
            val typeIds = if (names.contains("token_type_ids"))
                OnnxTensor.createTensor(e, LongBuffer.wrap(LongArray(ids.size) { 0L }), shape) else null
            if (typeIds != null) inputs["token_type_ids"] = typeIds
            try {
                sess.run(inputs).use { result ->
                    val value = result.get(0).value
                    val batch = (value as Array<*>)[0] as Array<*>
                    val raw = batch[0] as FloatArray // CLS 向量
                    var norm = 0f
                    for (v in raw) norm += v * v
                    norm = sqrt(norm)
                    val out = FloatArray(raw.size) { if (norm > 1e-9f) raw[it] / norm else raw[it] }
                    synchronized(cache) {
                        if (cache.size > 400) {
                            val it = cache.keys.iterator()
                            while (it.hasNext()) { it.next(); it.remove(); if (cache.size <= 200) break }
                        }
                        cache[key] = out
                    }
                    out
                }
            } finally {
                inputIds.close()
                mask.close()
                typeIds?.close()
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun tokenize(text: String): LongArray {
        val v = vocab
        if (v.isEmpty()) return LongArray(0)
        val cls = v["[CLS]"] ?: 101
        val sep = v["[SEP]"] ?: 102
        val unk = v["[UNK]"] ?: 100
        val clean = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKC)
            .replace(Regex("\\s+"), " ").trim()
        val ids = ArrayList<Int>(32)
        ids.add(cls)
        outer@ for (token in basicTokens(clean)) {
            if (ids.size >= 510) break
            val direct = v[token]
            if (direct != null) {
                ids.add(direct)
            } else {
                for (p in wordpiece(token, v, unk)) {
                    if (ids.size >= 510) break@outer
                    ids.add(p)
                }
            }
        }
        ids.add(sep)
        return LongArray(ids.size) { ids[it].toLong() }
    }

    private fun basicTokens(text: String): List<String> {
        val out = ArrayList<String>()
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) { out.add(buf.toString()); buf.setLength(0) }
        }
        for (c in text) {
            when {
                c.isWhitespace() -> flush()
                isCjk(c) || !c.isLetterOrDigit() -> {
                    flush()
                    out.add(c.toString())
                }
                else -> buf.append(c)
            }
        }
        flush()
        return out
    }

    private fun isCjk(c: Char): Boolean {
        val code = c.code
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF
    }

    private fun wordpiece(token: String, v: Map<String, Int>, unk: Int): List<Int> {
        if (token.length > 100) return listOf(unk)
        val out = ArrayList<Int>()
        var start = 0
        while (start < token.length) {
            var end = token.length
            var cur: String? = null
            while (start < end) {
                var sub = token.substring(start, end)
                if (start > 0) sub = "##$sub"
                if (v.containsKey(sub)) { cur = sub; break }
                end--
            }
            if (cur == null) return listOf(unk)
            out.add(v[cur] ?: unk)
            start = end
        }
        return out
    }
}

fun cosine(a: FloatArray, b: FloatArray): Float {
    if (a.size != b.size) return 0f
    var dot = 0f
    for (i in a.indices) dot += a[i] * b[i]
    return dot
}
