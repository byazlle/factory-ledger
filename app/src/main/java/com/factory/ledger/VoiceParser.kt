package com.factory.ledger

import java.util.UUID

sealed class ParseResult {
    data class Entries(val entries: List<DraftItem>) : ParseResult()
    data class Navigate(val to: String) : ParseResult()
    data class AddParty(val name: String, val type: String) : ParseResult()
    data class AddAccount(val name: String) : ParseResult()
    data class AddModule(val name: String, val direction: String) : ParseResult()
    data class QueryParty(val name: String) : ParseResult()
    object Empty : ParseResult()
}

/** 语音语义解析：移植原版 voiceCommands 规则，并支持用户自定义的模块 / 分类 */
object VoiceParser {

    private val digitMap = mapOf(
        '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
    )
    private val unitMap = mapOf('十' to 10, '百' to 100, '千' to 1000, '万' to 10000, '亿' to 100000000)

    private val NAV = listOf(
        Regex("^(台账|流水|记账|看台账|流水账|报表记账)$") to "/ledger",
        Regex("^(往来|客户|店铺|对象|往来对象|看往来)$") to "/parties",
        Regex("^(账户|资金|银行卡账户|账户列表)$") to "/accounts",
        Regex("^(报表|汇总|统计|收支汇总|报表汇总)$") to "/reports",
        Regex("^(设置|备份|日志|设置备份)$") to "/settings"
    )

    private val RE_ADD_MODULE = Regex("(?:新增|添加|加一个|加个|建立|创建)\\s*(?:一个|个)?\\s*模块\\s*(.+)$")
    private val RE_ADD_ACCOUNT = Regex("(?:新增|添加|加一个|加个|建立)\\s*账户\\s*([^\\s，,。.]+)")
    private val RE_ADD_PARTY = Regex("(?:新增|添加|加一个|加个|建立|登记|录入)\\s*(?:一个|个)?\\s*(客户|店铺|供应商|供货商|借款方|欠款方|收款方)?\\s*([^\\s，,。.]+)")
    private val RE_QUERY = Regex("(?:查|查看|看|找|对账)\\s*([^\\s的，,。.]+?)(?:的账|的流水|的往来|的欠款|的借款)?[。.]*$")
    private val RE_DIR = Regex("(转账|提现|转出|收入|回款|收到|进账|还我|还款|还钱|收回|收|支|支出|付款|付|买|进货|采购|借款|欠款|贷)")
    private val RE_CLAUSE = Regex("[^,，、。;；]+")
    private val RE_AMOUNT_AR = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:元|块|块钱|元整)?")
    private val RE_AMOUNT_CN = Regex("([零一二两三四五六七八九十百千万亿]+)\\s*(?:元|块|块钱)")

    // ---------- 赊账/挂账（欠款）语句规则 ----------
    private val AMT = "(\\d+(?:\\.\\d+)?|[零一二两三四五六七八九十百千万亿]+)\\s*(?:元|块|块钱|元整)?"
    // 我欠对方 → 应付增加：如「我欠老王1500」「欠老王1500未付」「应付老王1500」
    private val RE_OWE_THEM = Regex("^(?:应付|挂应付|挂账|赊购|赊账|进货赊账)?\\s*(?:我|我方|咱|公司)?\\s*(?:还|尚)?欠\\s*([\\u4e00-\\u9fa5A-Za-z0-9·]{1,10}?)\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未付|没付|未结|未结清|先欠着|挂账|赊账)?[。.]*$")
    private val RE_AP_PREFIX = Regex("^(?:应付|挂应付|挂账)\\s*([\\u4e00-\\u9fa5A-Za-z0-9·]{1,10}?)\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未付|没付|未结)?[。.]*$")
    // 对方欠我 → 应收增加：如「张三欠我1000」「张三欠我1000块未收」「客户张三欠款1000」「应收张三1000」
    private val RE_OWE_ME = Regex("^(?:应收|应收款|挂账|赊账|赊销|赊给|赊|销售给|卖给)?\\s*(?:客户|店铺)?\\s*([\\u4e00-\\u9fa5A-Za-z0-9·]{1,10}?)\\s*(?:还欠我|欠我|欠我方|还欠|尚欠|欠着|欠款|欠)\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未收|没收|未收款|未结|未结清|没结|没给|未付|先欠着|挂账|赊账)?[。.]*$")
    private val RE_AR_PREFIX = Regex("^(?:应收|应收款|挂应收|挂账|赊销)\\s*([\\u4e00-\\u9fa5A-Za-z0-9·]{1,10}?)\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未收|没收|未结)?[。.]*$")
    // 赊销 / 赊购：如「卖货给张三1000未收」「从老王进货1500未付」
    private val RE_CREDIT_SALE = Regex("^(?:卖货给|卖给|销售给|发货给)\\s*(?:客户)?\\s*([\\u4e00-\\u9fa5A-Za-z0-9·]{1,10}?)\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未收|没收|未收款|未结|未结清|没给|未付|先欠着|挂账|赊账)[。.]*$")
    private val RE_CREDIT_PURCHASE = Regex("^(?:从|向)?\\s*([\\u4e00-\\u9fa5A-Za-z0-9·]{1,10}?)\\s*(?:处|那里|那)?\\s*(?:进货|采购|拿货|赊购)\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未付|没付|未结|未结清|先欠着|挂账|赊账|赊购)[。.]*$")
    private val RE_CREDIT_SHE = Regex("^(?:赊给|赊销给|赊销|赊)\\s*(?:客户)?\\s*([\\u4e00-\\u9fa5A-Za-z0-9·]{1,10}?)\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未收|没收|未收?款|未结|未结清|没给|未付|先欠着|挂账|赊账)?[。.]*$")
    // 以这些词开头的是收付款（现金往来），不按赊账处理
    private val RE_PAY_VERB = Regex("^(收到|收|已收|回款|付给|付|已付|归还|已还)")

    fun chineseNumber(s: String): Double? {
        if (Regex("^\\d+(\\.\\d+)?$").matches(s)) return s.toDoubleOrNull()
        var t = 0.0
        var n = 0.0
        var r = 0.0
        for (ch in s) {
            val d = digitMap[ch]
            if (d != null) {
                n = d.toDouble()
            } else {
                val u = unitMap[ch]
                if (u != null) {
                    if (u >= 10000) {
                        r += (t + n) * u
                        t = 0.0
                        n = 0.0
                    } else {
                        t += (if (n == 0.0) 1.0 else n) * u
                        n = 0.0
                    }
                }
            }
        }
        val v = r + t + n
        return if (v > 0) v else null
    }

    private fun directionOf(s: String): String = when {
        Regex("转账|提现|转出").containsMatchIn(s) -> "TRANSFER"
        Regex("还我|还款|还钱|收回").containsMatchIn(s) -> "IN"
        Regex("卖货|卖给|销售给|卖").containsMatchIn(s) -> "IN"
        Regex("借款|欠款|贷").containsMatchIn(s) || Regex("收|收入|回款|收到|进账").containsMatchIn(s) -> "IN"
        else -> "OUT"
    }

    private fun parseAmount(s: String): Double? =
        if (Regex("^\\d+(\\.\\d+)?$").matches(s)) s.toDoubleOrNull() else chineseNumber(s)

    /**
     * 赊账/欠款语句解析（不涉及账户资金，只影响往来应收/应付）：
     * - 应收增加（客户欠我）：direction=IN, settleType=CREDIT → 客户应收 +
     * - 应付增加（我欠店铺）：direction=OUT, settleType=CREDIT → 店铺应付 +
     * 支持一句话多笔（逗号/顿号/分号分隔）。任一语段不符合则整体返回 null，走普通解析。
     */
    private fun parseCredit(
        raw: String,
        accounts: List<Account>,
        parties: List<Party>,
        today: String,
        modules: List<ModuleDef>,
        categories: List<CategoryDef>
    ): List<DraftItem>? {
        val r = raw.trim()
        if (r.isEmpty()) return null
        if (RE_PAY_VERB.containsMatchIn(r)) return null
        val segs = r.split(Regex("[,，、;；]")).map { it.trim() }.filter { it.isNotEmpty() }
        if (segs.isEmpty()) return null
        val out = mutableListOf<DraftItem>()
        for (seg in segs) {
            val oweMe = RE_OWE_ME.matchEntire(seg) ?: RE_AR_PREFIX.matchEntire(seg) ?: RE_CREDIT_SALE.matchEntire(seg) ?: RE_CREDIT_SHE.matchEntire(seg)
            if (oweMe != null) {
                val name = cleanName(oweMe.groupValues[1])
                val amt = parseAmount(oweMe.groupValues[2]) ?: return null
                if (name.isEmpty()) return null
                val exist = parties.firstOrNull { it.name == name || it.name.contains(name) }
                val moduleId = moduleOf(seg, "IN", modules, categories)
                out.add(
                    DraftItem(
                        id = UUID.randomUUID().toString(), date = today, direction = "IN",
                        amount = formatAmount(amt), moduleId = moduleId,
                        categoryId = categoryOf(seg, moduleId, categories),
                        accountId = "", partyName = exist?.name ?: name,
                        partyType = exist?.partyType ?: "客户", settleType = "CREDIT"
                    )
                )
                continue
            }
            val oweThem = RE_OWE_THEM.matchEntire(seg) ?: RE_AP_PREFIX.matchEntire(seg) ?: RE_CREDIT_PURCHASE.matchEntire(seg)
            if (oweThem != null) {
                val name = cleanName(oweThem.groupValues[1])
                if (name in listOf("店铺", "进货", "采购", "拿货", "赊购")) return null
                val amt = parseAmount(oweThem.groupValues[2]) ?: return null
                if (name.isEmpty()) return null
                val exist = parties.firstOrNull { it.name == name || it.name.contains(name) }
                val moduleId = moduleOf(seg, "OUT", modules, categories)
                out.add(
                    DraftItem(
                        id = UUID.randomUUID().toString(), date = today, direction = "OUT",
                        amount = formatAmount(amt), moduleId = moduleId,
                        categoryId = categoryOf(seg, moduleId, categories),
                        accountId = "", partyName = exist?.name ?: name,
                        partyType = exist?.partyType ?: "店铺", settleType = "CREDIT"
                    )
                )
                continue
            }
            return null
        }
        return out.ifEmpty { null }
    }

    /** 模块匹配：分类名命中 → 模块名命中 → 内置关键词 → 该方向第一个模块 */
    private fun moduleOf(
        text: String, dir: String,
        modules: List<ModuleDef>, categories: List<CategoryDef>
    ): String {
        val dirModules = modules.filter { it.direction == dir }.ifEmpty { modules.filter { it.direction != "TRANSFER" && dir != "TRANSFER" } }
        if (dirModules.isEmpty()) return modules.firstOrNull()?.id ?: "m-payment"
        // 1. 分类名直接命中（分类属于该方向的模块）
        categories.filter { c -> c.name.length >= 2 && text.contains(c.name) && dirModules.any { it.id == c.moduleId } }
            .maxByOrNull { it.name.length }?.let { return it.moduleId }
        // 2. 模块名称完整命中
        dirModules.firstOrNull { it.name.length >= 2 && text.contains(it.name) }?.let { return it.id }
        // 3. 模块名称去掉通用词后的关键词命中
        val generic = listOf("资金", "模块", "日常", "支付", "费用", "款项", "收入", "支出", "转账", "提现", "专用", "的")
        for (m in dirModules) {
            val key = generic.fold(m.name) { acc, g -> acc.replace(g, "") }
            if (key.length >= 2 && text.contains(key)) return m.id
        }
        // 4. 内置语义兜底
        if (dir == "TRANSFER") return dirModules.first().id
        if (dir == "IN") return dirModules.firstOrNull { it.id == "m-receive" }?.id ?: dirModules.first().id
        if (Regex("进货|店铺|采购货|货品|供货商|供应商|采购").containsMatchIn(text)) {
            return dirModules.firstOrNull { it.id == "m-purchase" }?.id ?: dirModules.first().id
        }
        return dirModules.firstOrNull { it.id == "m-payment" }?.id ?: dirModules.first().id
    }

    private fun categoryOf(text: String, moduleId: String, categories: List<CategoryDef>): String {
        val list = categories.filter { it.moduleId == moduleId }
        // 分类名称直接命中（取最长匹配，避免"水电费"被"水费"抢走）
        list.filter { it.name.isNotEmpty() && text.contains(it.name) }
            .maxByOrNull { it.name.length }?.let { return it.id }
        // 内置关键词兜底
        val rules = listOf(
            "c-water" to listOf("水费", "自来水"),
            "c-electric" to listOf("电费", "充电"),
            "c-wage" to listOf("工资", "人工", "劳务", "工人", "工钱", "报酬"),
            "c-pack" to listOf("包装", "袋子", "纸箱", "胶带", "耗材"),
            "c-goods" to listOf("货品", "货物", "商品", "进货"),
            "c-misc" to listOf("材料", "零件", "工具", "办公", "用品", "维修", "杂项", "五金"),
            "c-util" to listOf("水电", "燃气", "煤气", "物业", "杂费", "租金", "房租")
        )
        for ((id, keys) in rules) {
            if (list.none { it.id == id }) continue
            if (keys.any { text.contains(it) }) return id
        }
        return ""
    }

    private fun partyTypeOf(s: String): String =
        if (Regex("店铺|供货商|供应商|供货|卖方|采购方|进货方").containsMatchIn(s)) "店铺" else "客户"

    private fun cleanName(raw: String): String {
        var s = raw.replace(Regex("^(一个|个|客户|店铺|供应商|供货商|借款方|欠款方|收款方|账户|银行卡|微信|支付宝|现金|的)"), "")
        s = s.replace(Regex("[^\\u4e00-\\u9fa5A-Za-z0-9·]"), "")
        return s.take(8)
    }

    fun accountTypeOf(name: String): String = when {
        name.contains("微信") -> "微信"
        name.contains("支付宝") -> "支付宝"
        Regex("现金|零钱|备用金").containsMatchIn(name) -> "现金"
        else -> "银行卡"
    }

    private data class PartyHit(val id: String?, val name: String, val type: String, val matched: Boolean)

    private fun extractParty(text: String, accounts: List<Account>, parties: List<Party>): PartyHit {
        for (p in parties) {
            if (text.contains(p.name)) return PartyHit(p.id, p.name, partyTypeOf(text), true)
            val parts = p.name.split(Regex("[·\\s/、,，]+")).filter { it.length >= 2 }
            if (parts.any { text.contains(it) }) return PartyHit(p.id, p.name, partyTypeOf(text), true)
        }
        var r = text
        accounts.forEach { r = r.replace(it.name, "") }
        val noise = listOf(
            "转账", "提现", "转出", "收入", "回款", "收到", "进账", "支出", "付款", "付", "买",
            "进货", "采购", "款项", "货款", "货品", "电费", "水费", "杂费", "工资", "费用",
            "房租", "车间", "店铺", "客户", "工厂", "仓库", "材料", "现金", "银行卡", "微信",
            "支付宝", "钱款", "现款", "货", "元", "块", "借款", "欠款", "欠款方", "借款方",
            "供货商", "供应商", "收款", "收账", "还我", "还款", "还钱", "挂账", "赊账"
        )
        noise.forEach { r = r.replace(it, "") }
        r = r.replace(Regex("\\d+(\\.\\d+)?"), "")
        r = r.replace(Regex("[^\\u4e00-\\u9fa5]"), "")
        r = r.replace(Regex("^[收付还欠借给从向项款钱货费]+"), "").replace(Regex("[项款钱货费]+$"), "")
        val name = r.take(6)
        return PartyHit(null, if (name.length >= 2) name else "", partyTypeOf(text), false)
    }

    private fun extractAmounts(text: String): List<Pair<Double, Int>> {
        val list = mutableListOf<Pair<Double, Int>>()
        RE_AMOUNT_AR.findAll(text).forEach {
            val v = it.groupValues[1].toDoubleOrNull()
            if (v != null) list.add(v to it.range.first)
        }
        RE_AMOUNT_CN.findAll(text).forEach {
            val v = chineseNumber(it.groupValues[1])
            if (v != null) list.add(v to it.range.first)
        }
        return list.sortedBy { it.second }
    }

    private fun formatAmount(v: Double): String =
        if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()

    fun parse(
        raw: String,
        accounts: List<Account>,
        parties: List<Party>,
        today: String,
        modules: List<ModuleDef> = Defs.MODULES,
        categories: List<CategoryDef> = Defs.CATEGORIES
    ): ParseResult {
        val r = raw.trim()
        if (r.isEmpty()) return ParseResult.Empty

        NAV.firstOrNull { it.first.matches(r) }?.let { return ParseResult.Navigate(it.second) }

        // 新增模块：如「新增模块 包装材料 支出」「新增模块 水电费收入 收入」
        RE_ADD_MODULE.find(r)?.let { m ->
            var rest = m.groupValues[1].trim()
            var dir = ""
            for ((k, v) in listOf("收入" to "IN", "支出" to "OUT", "转账" to "TRANSFER")) {
                if (rest.endsWith(k)) {
                    dir = v
                    rest = rest.removeSuffix(k).trim()
                    break
                }
            }
            if (dir.isEmpty()) dir = directionOf(rest).let { if (it == "IN") "IN" else if (Regex("转账|提现").containsMatchIn(rest)) "TRANSFER" else "OUT" }
            val n = rest.replace(Regex("[^\\u4e00-\\u9fa5A-Za-z0-9]"), "").take(10)
            if (n.isNotEmpty()) return ParseResult.AddModule(n, dir)
        }

        RE_ADD_ACCOUNT.find(r)?.let { m ->
            val n = cleanName(m.groupValues[1])
            if (n.isNotEmpty()) return ParseResult.AddAccount(n)
        }
        RE_ADD_PARTY.find(r)?.let { m ->
            val arg = m.groupValues[2].ifEmpty { m.groupValues[1] }
            val n = cleanName(arg)
            if (n.isNotEmpty()) return ParseResult.AddParty(n, partyTypeOf(m.groupValues[1]))
        }

        // 赊账/欠款语句：优先识别（不动账户，只挂往来）
        parseCredit(r, accounts, parties, today, modules, categories)?.let { return ParseResult.Entries(it) }

        val amounts = extractAmounts(r)
        if (amounts.isEmpty()) {
            RE_QUERY.find(r)?.let { m ->
                val n = cleanName(m.groupValues[1])
                if (n.isNotEmpty()) return ParseResult.QueryParty(n)
            }
            return ParseResult.Empty
        }

        val clauses = RE_CLAUSE.findAll(r).map { Triple(it.range.first, it.range.last, it.value) }.toList()
        val dirTokens = RE_DIR.findAll(r).map { it.range.first to directionOf(it.value) }.toList()

        val out = mutableListOf<DraftItem>()
        for ((value, idx) in amounts) {
            val clause = clauses.firstOrNull { idx >= it.first && idx <= it.second }
            val text = clause?.third ?: r
            val dirs = if (clause != null) dirTokens.filter { it.first in clause.first..clause.second } else dirTokens
            val before = dirs.filter { it.first < idx }
            val dir = (before.lastOrNull() ?: dirs.firstOrNull())?.second ?: "OUT"

            val moduleId = moduleOf(text, dir, modules, categories)
            val categoryId = categoryOf(text, moduleId, categories)
            val account = accounts.firstOrNull { text.contains(it.name) }
            val party = extractParty(text, accounts, parties)

            out.add(
                DraftItem(
                    id = UUID.randomUUID().toString(),
                    date = today,
                    direction = dir,
                    amount = formatAmount(value),
                    moduleId = moduleId,
                    categoryId = categoryId,
                    accountId = account?.id ?: accounts.firstOrNull()?.id ?: "",
                    partyName = party.name,
                    partyType = party.type,
                    remark = ""
                )
            )
        }
        return if (out.isNotEmpty()) ParseResult.Entries(out) else ParseResult.Empty
    }
}
