package com.factory.ledger

data class Account(
    val id: String = "",
    val name: String = "",
    val accountType: String = "银行卡",
    val initialBalance: Double = 0.0,
    val remark: String = "",
    val createdAt: String = ""
)

data class Party(
    val id: String = "",
    val name: String = "",
    val partyType: String = "客户",
    val initialReceivable: Double = 0.0,
    val initialPayable: Double = 0.0,
    val remark: String = "",
    val status: String = "启用",
    val createdAt: String = ""
)

data class Txn(
    val id: String = "",
    val txnDate: String = "",
    val direction: String = "OUT",
    val amount: Double = 0.0,
    val moduleId: String = "m-payment",
    val categoryId: String = "",
    val accountId: String = "",
    val partyId: String? = null,
    val counterparty: String = "",
    val voucherNo: String = "",
    val remark: String = "",
    val source: String = "手动",
    val transferId: String? = null,
    val reconcileStatus: String = "未对账",
    val reconcileNote: String = "",
    val archived: Boolean = false,
    val isDeleted: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = ""
)

data class Attachment(
    val id: String = "",
    val transactionId: String = "",
    val fileName: String = "",
    val fileType: String = "",
    val fileSize: Long = 0L,
    val localPath: String = "",
    val uploadedAt: String = ""
)

data class LogEntry(
    val id: String = "",
    val txnId: String = "",
    val action: String = "",
    val before: String? = null,
    val after: String? = null,
    val operator: String = "本人",
    val operatedAt: String = ""
)

data class ChatMsg(val id: String = "", val role: String = "user", val text: String = "", val at: Long = 0L)

data class AppSettings(val passwordHash: String? = null)

data class DraftItem(
    val id: String = "",
    val date: String = "",
    val direction: String = "OUT",
    val amount: String = "",
    val moduleId: String = "m-payment",
    val categoryId: String = "",
    val accountId: String = "",
    val partyName: String = "",
    val partyType: String = "客户",
    val remark: String = ""
)

data class AppState(
    val accounts: List<Account> = emptyList(),
    val parties: List<Party> = emptyList(),
    val txns: List<Txn> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val logs: List<LogEntry> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val chat: List<ChatMsg> = emptyList()
)

data class ModuleDef(val id: String, val name: String, val direction: String, val desc: String)
data class CategoryDef(val id: String, val name: String, val moduleId: String, val direction: String)

object Defs {
    val ACCOUNT_TYPES = listOf("银行卡", "微信", "支付宝", "现金")
    val MODULES = listOf(
        ModuleDef("m-payment", "日常厂区支付", "OUT", "厂区日常开销、零星采购、杂项支付"),
        ModuleDef("m-receive", "客户转入货款", "IN", "客户支付的货款、回款"),
        ModuleDef("m-purchase", "店铺进货款", "OUT", "店铺采购货品的进货款"),
        ModuleDef("m-transfer", "银行卡转账提现", "TRANSFER", "账户间划转、提现")
    )
    val CATEGORIES = listOf(
        CategoryDef("c-water", "水费", "m-payment", "OUT"),
        CategoryDef("c-electric", "电费", "m-payment", "OUT"),
        CategoryDef("c-util", "水电杂费", "m-payment", "OUT"),
        CategoryDef("c-misc", "零星采购", "m-payment", "OUT"),
        CategoryDef("c-wage", "人工费用", "m-payment", "OUT"),
        CategoryDef("c-goods", "货品采购", "m-purchase", "OUT"),
        CategoryDef("c-pack", "包装耗材", "m-purchase", "OUT")
    )
    fun moduleName(id: String) = MODULES.firstOrNull { it.id == id }?.name ?: id
    fun categoryName(id: String) = CATEGORIES.firstOrNull { it.id == id }?.name ?: ""
    fun defaultAccounts(): List<Account> = ACCOUNT_TYPES.mapIndexed { i, t ->
        Account(id = "acc-${i + 1}", name = t, accountType = t, initialBalance = 0.0)
    }
}
