package com.factory.ledger

/**
 * 同音字容错匹配：语音识别常把专有名称写成同音字（如「智慧汇总」→「智汇汇总」、「张三」→「张叁」）。
 * 这里用内置的常用汉字多读音拼音表做逐字同音比较：
 * - 精确包含优先，不在文本里时再按同音匹配
 * - 名称至少 2 个字才做同音匹配，避免单字误命中
 * - 多音字取全部常见读音做交集（如「行」xing/hang 都认）
 */
object Pinyin {

    private val table: Map<Char, List<String>> by lazy {
        val cs = PinyinData.CHARS
        val rs = PinyinData.READINGS.split(' ')
        val m = HashMap<Char, List<String>>(cs.length * 2)
        for (i in cs.indices) {
            if (i < rs.size) m[cs[i]] = rs[i].split('/')
        }
        m
    }

    private fun readingsOf(c: Char): List<String>? = table[c]

    private fun charMatch(a: Char, b: Char): Boolean {
        if (a == b) return true
        val ra = readingsOf(a) ?: return false
        val rb = readingsOf(b) ?: return false
        for (x in ra) if (x in rb) return true
        return false
    }

    private fun letters(s: String): String {
        val sb = StringBuilder()
        for (c in s) if (c.isLetterOrDigit()) sb.append(c.lowercaseChar())
        return sb.toString()
    }

    /** 两个名称是否同音（等长且逐字同音；允许完全相同） */
    fun sameName(a: String, b: String): Boolean {
        if (a == b) return true
        val x = letters(a.trim())
        val y = letters(b.trim())
        if (x.isEmpty() || x.length != y.length) return false
        for (i in x.indices) if (!charMatch(x[i], y[i])) return false
        return true
    }

    /** 名称是否出现在文本里：精确包含或同音连续命中（2 字以上） */
    fun inText(name: String, text: String): Boolean {
        if (name.isBlank()) return false
        if (text.contains(name)) return true
        val n = letters(name.trim())
        val t = letters(text)
        if (n.length < 2 || t.length < n.length) return false
        outer@ for (start in 0..(t.length - n.length)) {
            for (i in n.indices) {
                if (!charMatch(n[i], t[start + i])) continue@outer
            }
            return true
        }
        return false
    }
}
