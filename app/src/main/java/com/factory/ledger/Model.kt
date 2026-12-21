package com.factory.ledger

// 数据模型：移植自原 Html 交付版的 types 定义
data class Account(
    val id: String,
    val name: String,
    val type: String,
    val initialBalance: Double = 0.0,
)

data class Party(
    val id: String,
    val name: String,
    val type: String, // 客户 / 店铺
)

// 方向：IN 收入 / OUT 支出 / TRANSFER 转账
data class Draft(
    var direction: String = "OUT",
    var amount: Double = 0.0,
    var moduleId: String = "m-payment",
    var categoryId: String = "",
    var accountId: String = "",
    var partyName: String = "",
    var remark: String = "",
    var date: String = "",
    var rawText: String = "",
)

data class Txn(
    val id: String,
    val date: String,
    val direction: String,
    val amount: Double,
    val moduleId: String,
    val categoryId: String,
    val accountId: String,
    val partyName: String,
    val remark: String,
    val voucherNo: String,
    val createdAt: String,
)

object Constants {
    val ACCOUNTS = listOf("银行卡", "微信", "支付宝", "现金")

    val MODULES = listOf(
        Module("m-payment", "日常厂区支付", "OUT"),
        Module("m-receive", "客户转入货款", "IN"),
        Module("m-purchase", "店铺进货款", "OUT"),
        Module("m-transfer", "银行卡转账提现", "TRANSFER"),
    )

    val CATEGORIES = listOf(
        Category("c-water", "水费", "m-payment", listOf("水费", "自来水", "水钱")),
        Category("c-electric", "电费", "m-payment", listOf("电费", "充电", "用电")),
        Category("c-util", "水电杂费", "m-payment", listOf("水电", "燃气", "物业", "房租")),
        Category("c-misc", "零星采购", "m-payment", listOf("材料", "工具", "办公", "维修")),
        Category("c-wage", "人工费用", "m-payment", listOf("工资", "人工", "劳务", "工钱")),
        Category("c-goods", "货品采购", "m-purchase", listOf("货品", "货物", "商品", "进货")),
        Category("c-pack", "包装耗材", "m-purchase", listOf("包装", "袋子", "纸箱", "耗材")),
    )

    fun moduleName(id: String): String = MODULES.find { it.id == id }?.name ?: id
    fun categoryName(id: String): String = CATEGORIES.find { it.id == id }?.name ?: ""
}

data class Module(val id: String, val name: String, val direction: String)
data class Category(val id: String, val name: String, val moduleId: String, val keywords: List<String>)
