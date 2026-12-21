package com.factory.ledger

import java.util.UUID

sealed class ParseResult {
    data class Entries(val entries: List<DraftItem>) : ParseResult()
    data class Navigate(val to: String) : ParseResult()
    data class AddParty(val name: String, val type: String) : ParseResult()
    data class AddAccount(val name: String) : ParseResult()
    data class QueryParty(val name: String) : ParseResult()
    object Empty : ParseResult()
}

/** 语音语义解析：移植原版 voiceCommands 规则 */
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

    private val RE_ADD_ACCOUNT = Regex("(?:新增|添加|加一个|加个|建立)\\s*账户\\s*([^\\s，,。.]+)")
    private val RE_ADD_PARTY = Regex("(?:新增|添加|加一个|加个|建立|登记|录入)\\s*(?:一个|个)?\\s*(客户|店铺|供应商|供货商|借款方|欠款方|收款方)?\\s*([^\\s，,。.]+)")
    private val RE_QUERY = Regex("(?:查|查看|看|找|对账)\\s*([^\\s的，,。.]+?)(?:的账|的流水|的往来|的欠款|的借款)?[。.]*$")
    private val RE_DIR = Regex("(转账|提现|转出|收入|回款|收到|进账|收|支|支出|付款|付|买|进货|采购|借款|欠款|贷)")
    private val RE_CLAUSE = Regex("[^,，、。;；]+")
    private val RE_AMOUNT_AR = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:元|块|块钱|元整)?")
    private val RE_AMOUNT_CN = Regex("([零一二两三四五六七八九十百千万亿]+)\\s*(?:元|块|块钱)")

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
        Regex("借款|欠款|贷").containsMatchIn(s) || Regex("收|收入|回款|收到|进账").containsMatchIn(s) -> "IN"
        else -> "OUT"
    }

    private fun moduleOf(text: String, dir: String): String = when {
        dir == "TRANSFER" -> "m-transfer"
        dir == "IN" -> "m-receive"
        Regex("进货|店铺|采购货|货品|供货商|供应商").containsMatchIn(text) -> "m-purchase"
        else -> "m-payment"
    }

    private fun categoryOf(text: String, moduleId: String): String {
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
            val def = Defs.CATEGORIES.firstOrNull { it.id == id } ?: continue
            if (def.moduleId != moduleId) continue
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
            "供货商", "供应商", "收款", "收账"
        )
        noise.forEach { r = r.replace(it, "") }
        r = r.replace(Regex("\\d+(\\.\\d+)?"), "")
        r = r.replace(Regex("[^\\u4e00-\\u9fa5]"), "")
        r = r.replace(Regex("^[项款钱货费]+"), "").replace(Regex("[项款钱货费]+$"), "")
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

    fun parse(raw: String, accounts: List<Account>, parties: List<Party>, today: String): ParseResult {
        val r = raw.trim()
        if (r.isEmpty()) return ParseResult.Empty

        NAV.firstOrNull { it.first.matches(r) }?.let { return ParseResult.Navigate(it.second) }

        RE_ADD_ACCOUNT.find(r)?.let { m ->
            val n = cleanName(m.groupValues[1])
            if (n.isNotEmpty()) return ParseResult.AddAccount(n)
        }
        RE_ADD_PARTY.find(r)?.let { m ->
            val arg = m.groupValues[2].ifEmpty { m.groupValues[1] }
            val n = cleanName(arg)
            if (n.isNotEmpty()) return ParseResult.AddParty(n, partyTypeOf(m.groupValues[1]))
        }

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

            val moduleId = moduleOf(text, dir)
            val categoryId = categoryOf(text, moduleId)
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
