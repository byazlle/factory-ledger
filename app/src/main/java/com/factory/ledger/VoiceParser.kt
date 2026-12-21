package com.factory.ledger

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 语音语义解析器 —— 移植自原交付版 HTML 的 voiceCommands 逻辑
 * 支持：中文/阿拉伯金额、方向判断、模块/分类归属、往来对象提取、账户匹配、一句话多笔拆分
 */
object VoiceParser {

    private val digitMap = mapOf(
        '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
    )
    private val unitMap = mapOf('十' to 10, '百' to 100, '千' to 1000, '万' to 10000, '亿' to 100000000)

    // 中文数字转数值
    private fun parseChineseNumber(s: String): Double? {
        if (s.matches(Regex("^\\d+(\\.\\d+)?$"))) return s.toDoubleOrNull()
        var section = 0.0
        var number = 0.0
        var total = 0.0
        for (ch in s) {
            when {
                digitMap.containsKey(ch) -> number = digitMap[ch]!!.toDouble()
                unitMap.containsKey(ch) -> {
                    val u = unitMap[ch]!!.toDouble()
                    if (u >= 10000) {
                        total += (section + number) * u
                        section = 0.0
                        number = 0.0
                    } else {
                        section += (if (number == 0.0) 1.0 else number) * u
                        number = 0.0
                    }
                }
            }
        }
        val result = total + section + number
        return if (result > 0) result else null
    }

    // 提取所有金额（阿拉伯 + 中文）
    private fun extractAmounts(text: String): List<Double> {
        val result = mutableListOf<Double>()
        val arabic = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:元|块|块钱|元整)?")
        arabic.findAll(text).forEach { result.add(it.groupValues[1].toDoubleOrNull() ?: 0.0) }
        val chinese = Regex("([零一二两三四五六七八九十百千万亿]+)\\s*(?:元|块|块钱)")
        chinese.findAll(text).forEach {
            parseChineseNumber(it.groupValues[1])?.let { v -> result.add(v) }
        }
        return result
    }

    // 判断方向
    private fun detectDirection(s: String): String = when {
        Regex("转账|提现|转出|划转").containsMatchIn(s) -> "TRANSFER"
        Regex("借款|欠款|贷").containsMatchIn(s) ||
                Regex("收|收入|回款|收到|进账").containsMatchIn(s) -> "IN"
        else -> "OUT"
    }

    // 判断资金模块
    private fun detectModule(s: String, direction: String): String = when {
        direction == "TRANSFER" -> "m-transfer"
        direction == "IN" -> "m-receive"
        Regex("进货|店铺|采购货|货品|供货商|供应商").containsMatchIn(s) -> "m-purchase"
        else -> "m-payment"
    }

    // 分类匹配（只在所属模块内）
    private fun detectCategory(s: String, moduleId: String): String {
        val rules = listOf(
            "c-water" to listOf("水费", "自来水"),
            "c-electric" to listOf("电费", "充电"),
            "c-wage" to listOf("工资", "人工", "劳务", "工人", "工钱", "报酬"),
            "c-pack" to listOf("包装", "袋子", "纸箱", "胶带", "耗材"),
            "c-goods" to listOf("货品", "货物", "商品", "进货"),
            "c-misc" to listOf("材料", "零件", "工具", "办公", "用品", "维修", "杂项", "五金"),
            "c-util" to listOf("水电", "燃气", "煤气", "物业", "杂费", "租金", "房租"),
        )
        for ((id, keys) in rules) {
            val cat = Constants.CATEGORIES.find { it.id == id } ?: continue
            if (cat.moduleId != moduleId) continue
            if (keys.any { s.contains(it) }) return id
        }
        return ""
    }

    // 往来对象类型
    private fun detectPartyType(s: String): String =
        if (Regex("店铺|供货商|供应商|供货|卖方|采购方|进货方").containsMatchIn(s)) "店铺" else "客户"

    // 账户匹配
    private fun detectAccount(s: String): String = when {
        s.contains("微信") -> "微信"
        s.contains("支付宝") -> "支付宝"
        Regex("现金|零钱|备用金").containsMatchIn(s) -> "现金"
        else -> "银行卡"
    }

    // 提取往来对象名称（剔除业务词）
    private fun extractPartyName(s: String): String {
        var r = s
        val noise = listOf(
            "转账", "提现", "转出", "收入", "回款", "收到", "进账", "支出", "付款", "买",
            "进货", "采购", "款项", "货款", "货品", "电费", "水费", "杂费", "工资", "费用",
            "房租", "车间", "店铺", "客户", "工厂", "仓库", "材料", "现金", "银行卡", "微信",
            "支付宝", "钱款", "现款", "借款", "欠款", "供货商", "供应商", "收款", "收账"
        )
        noise.forEach { r = r.replace(it, "") }
        r = Regex("\\d+(?:\\.\\d+)?").replace(r, "")
        r = Regex("[^\\u4e00-\\u9fa5]").replace(r, "")
        r = r.replace(Regex("^[项款钱货费]+"), "").replace(Regex("[项款钱货费]+$"), "")
        val name = r.take(6)
        return if (name.length >= 2) name else ""
    }

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    /**
     * 解析一句话 → 多笔草稿
     */
    fun parse(text: String): List<Draft> {
        val parts = text.split(Regex("[，,、。；;\\n]")).map { it.trim() }.filter { it.isNotEmpty() }
        val drafts = mutableListOf<Draft>()
        for (part in parts) {
            val amounts = extractAmounts(part)
            if (amounts.isEmpty()) continue
            val direction = detectDirection(part)
            val moduleId = detectModule(part, direction)
            val categoryId = detectCategory(part, moduleId)
            // 一句话多笔：按金额数量拆分
            for (amount in amounts) {
                drafts.add(
                    Draft(
                        direction = direction,
                        amount = amount,
                        moduleId = moduleId,
                        categoryId = categoryId,
                        accountId = detectAccount(part),
                        partyName = extractPartyName(part),
                        date = today(),
                        rawText = part
                    )
                )
            }
        }
        return drafts
    }
}
