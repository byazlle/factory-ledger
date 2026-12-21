package com.factory.ledger

/**
 * 语义顾问：基于 bge-base-zh-v1.5 向量的意图/方向/模块/分类判断。
 * 只在规则解析拿不准时兜底，金额/日期等关键字段仍由规则决定并经草稿确认。
 */
interface SemanticAdvisor {
    /** 规则没识别到方向词时的方向判断：IN / OUT / CREDIT_AR / CREDIT_AP，拿不准则 null */
    fun adviseDirection(text: String): String?

    /** 规则没命中模块时的语义匹配：返回 (moduleId, categoryId?)，拿不准则 null */
    fun adviseModule(text: String, modules: List<ModuleDef>, categories: List<CategoryDef>): Pair<String, String?>?

    /** 规则完全没解析出内容时的页面意图判断，返回路由（如 /reports），拿不准则 null */
    fun adviseNavigate(text: String): String?
}

class SemanticEngine(private val embedder: TextEmbedder?) : SemanticAdvisor {

    fun modelReady(): Boolean = embedder != null

    private fun cosTo(text: String, prototypes: List<String>): Float {
        val e = embedder ?: return -1f
        val a = e.encode(text) ?: return -1f
        var best = -1f
        for (proto in prototypes) {
            val b = e.encode(proto) ?: continue
            val c = cosine(a, b)
            if (c > best) best = c
        }
        return best
    }

    override fun adviseDirection(text: String): String? {
        if (embedder == null) return null
        val scores = linkedMapOf(
            "IN" to cosTo(text, IN_PROTOS),
            "OUT" to cosTo(text, OUT_PROTOS),
            "CREDIT_AR" to cosTo(text, CREDIT_AR_PROTOS),
            "CREDIT_AP" to cosTo(text, CREDIT_AP_PROTOS)
        )
        if (scores.values.all { it < 0f }) return null
        val sorted = scores.entries.sortedByDescending { it.value }
        val top = sorted[0]
        val second = sorted[1].value
        val threshold = if (top.key.startsWith("CREDIT")) 0.62f else 0.58f
        val margin = if (top.key.startsWith("CREDIT")) 0.06f else 0.05f
        if (top.value < threshold) return null
        if (top.value - second < margin) return null
        return top.key
    }

    override fun adviseModule(
        text: String,
        modules: List<ModuleDef>,
        categories: List<CategoryDef>
    ): Pair<String, String?>? {
        val e = embedder ?: return null
        if (modules.isEmpty()) return null
        val textVec = e.encode(text) ?: return null
        val moduleScores = modules.map { m ->
            val catNames = categories.filter { it.moduleId == m.id }.joinToString(" ") { it.name }
            val proto = (m.name + " " + catNames).trim()
            val pv = e.encode(proto) ?: return null
            m.id to cosine(textVec, pv)
        }.sortedByDescending { it.second }
        val top = moduleScores[0]
        val second = moduleScores.getOrNull(1)?.second ?: -1f
        if (top.second < 0.50f) return null
        if (moduleScores.size > 1 && top.second - second < 0.04f) return null
        var catId: String? = null
        val inMod = categories.filter { it.moduleId == top.first && it.name.isNotBlank() }
        if (inMod.isNotEmpty()) {
            val cs = inMod.map { c ->
                val cv = e.encode(c.name)
                c.id to (if (cv == null) -1f else cosine(textVec, cv))
            }.sortedByDescending { it.second }
            val ct = cs[0]
            val csecond = cs.getOrNull(1)?.second ?: -1f
            if (ct.second >= 0.52f && (cs.size == 1 || ct.second - csecond >= 0.05f)) catId = ct.first
        }
        return top.first to catId
    }

    override fun adviseNavigate(text: String): String? {
        if (embedder == null) return null
        if (NAV_PROTOS.values.all { cosTo(text, it) < 0f }) return null
        val scores = NAV_PROTOS.map { (route, protos) -> route to cosTo(text, protos) }
            .sortedByDescending { it.second }
        val top = scores[0]
        val second = scores.getOrNull(1)?.second ?: -1f
        if (top.second < 0.55f) return null
        if (scores.size > 1 && top.second - second < 0.04f) return null
        return top.first
    }

    companion object {
        private val IN_PROTOS = listOf(
            "收到客户货款", "客户回款进账", "收到货款现金", "卖货收款", "对方还我钱", "收到欠款", "收入一笔钱"
        )
        private val OUT_PROTOS = listOf(
            "支付电费", "买材料花了一笔钱", "给工人发工资", "付房租", "进货付款", "支付货款",
            "日常开销支出", "交水电费", "零星采购花钱"
        )
        private val CREDIT_AR_PROTOS = listOf(
            "张三欠我钱未收", "客户赊账未收款", "客户欠我货款", "卖货给客户钱还没收", "挂应收账款"
        )
        private val CREDIT_AP_PROTOS = listOf(
            "我欠供应商钱没付", "欠老王货款未付", "进货挂应付账款", "赊购货物还没付款"
        )
        private val NAV_PROTOS = linkedMapOf(
            "/reports" to listOf("查看报表统计", "这个月赚了多少钱", "看看本月收支汇总", "查一下本季度收入支出", "查看经营盈亏"),
            "/parties" to listOf("看看别人欠我多少钱", "查看往来欠款", "谁还欠我钱", "客户和店铺的往来账"),
            "/ledger" to listOf("看看流水账", "查看所有收支记录", "查一下最近的账目明细"),
            "/accounts" to listOf("看看银行卡和现金余额", "各个账户还有多少钱"),
            "/settings" to listOf("打开系统设置", "备份数据", "设置访问口令"),
            "/modules" to listOf("管理模块和分类", "添加一个资金模块", "修改分类"),
            "/guide" to listOf("看看使用说明和帮助", "这个软件怎么用")
        )
    }
}

fun cosine(a: FloatArray, b: FloatArray): Float {
    if (a.size != b.size) return 0f
    var dot = 0f
    for (i in a.indices) dot += a[i] * b[i]
    return dot
}
