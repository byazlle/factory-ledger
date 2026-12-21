package com.factory.ledger

import kotlinx.serialization.Serializable

@Serializable
data class Account(
    val id: String = "",
    val name: String = "",
    val accountType: String = "银行卡",
    val initialBalance: Double = 0.0,
    val remark: String = "",
    val createdAt: String = ""
)

@Serializable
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

@Serializable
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
    /** 结算方式：CASH=实收实付（动账户、计收支）；CREDIT=赊账挂往来（不动账户、只影响往来余额） */
    val settleType: String? = "CASH",
    val transferId: String? = null,
    val reconcileStatus: String = "未对账",
    val reconcileNote: String = "",
    val archived: Boolean = false,
    val isDeleted: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = ""
)

@Serializable
data class Attachment(
    val id: String = "",
    val transactionId: String = "",
    val fileName: String = "",
    val fileType: String = "",
    val fileSize: Long = 0L,
    val localPath: String = "",
    val uploadedAt: String = ""
)

@Serializable
data class LogEntry(
    val id: String = "",
    val txnId: String = "",
    val action: String = "",
    val before: String? = null,
    val after: String? = null,
    val operator: String = "本人",
    val operatedAt: String = ""
)

/** 语音指令生成的待确认操作：必须用户确认后才执行，确认前所有参数可修改 */
@Serializable
data class PendingAction(
    val id: String = "",
    val type: String = "",
    val title: String = "",
    val params: Map<String, String> = emptyMap(),
    val createdAt: Long = 0L
)

object ActionTypes {
    const val NAVIGATE = "NAVIGATE"
    const val QUERY_PARTY = "QUERY_PARTY"
    const val ADD_PARTY = "ADD_PARTY"
    const val ADD_ACCOUNT = "ADD_ACCOUNT"
    const val ADD_MODULE = "ADD_MODULE"
    const val ADD_CATEGORY = "ADD_CATEGORY"
    const val DELETE_PARTY = "DELETE_PARTY"
    const val DELETE_ACCOUNT = "DELETE_ACCOUNT"
    const val DELETE_MODULE = "DELETE_MODULE"
    const val RECONCILE_TXN = "RECONCILE_TXN"
    const val DELETE_TXN = "DELETE_TXN"
    const val RESTORE_TXN = "RESTORE_TXN"
    const val SET_ARCHIVE = "SET_ARCHIVE"
    const val SET_ENGINE = "SET_ENGINE"
    const val EXPORT_BACKUP = "EXPORT_BACKUP"
}

@Serializable
data class ChatMsg(
    val id: String = "",
    val role: String = "user",
    val text: String = "",
    val at: Long = 0L,
    /** 这条消息的详情（识别出的流水明细 / 入账结果），点消息可展开查看 */
    val detail: String? = null
)

@Serializable
data class AppSettings(
    val passwordHash: String? = null,
    /** 语音识别引擎偏好：auto（自动）/ offline（离线语音包）/ system（系统语音） */
    val speechEngine: String? = "auto"
)

@Serializable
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
    val remark: String = "",
    val settleType: String? = "CASH"
)

@Serializable
data class AppState(
    val accounts: List<Account> = emptyList(),
    val parties: List<Party> = emptyList(),
    val txns: List<Txn> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val logs: List<LogEntry> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val chat: List<ChatMsg> = emptyList(),
    /** 未入账草稿，持久化保存，退出再进仍在 */
    val drafts: List<DraftItem> = emptyList(),
    /** 资金模块，可自定义 */
    val modules: List<ModuleDef> = Defs.MODULES,
    /** 模块下的分类，可自定义 */
    val categories: List<CategoryDef> = Defs.CATEGORIES,
    /** 待确认的语音操作：确认后才执行，确认前可修改参数 */
    val pending: List<PendingAction> = emptyList()
)

@Serializable
data class ModuleDef(val id: String, val name: String, val direction: String, val desc: String = "")

@Serializable
data class CategoryDef(val id: String, val name: String, val moduleId: String, val direction: String = "OUT")

/** 某个往来对象的往来余额汇总 */
data class PartyBalance(
    val receivable: Double,   // 应收：对方（客户）欠我方
    val payable: Double,      // 应付：我方欠对方（店铺）
    val net: Double,          // 正数=应收，负数=应付
    val initial: Double,      // 期初（客户取期初应收，店铺取期初应付）
    val inSum: Double,        // 实收（现金）合计
    val outSum: Double,       // 实付（现金）合计
    val creditIn: Double = 0.0,  // 挂账增加应收（客户欠我）
    val creditOut: Double = 0.0  // 挂账增加应付（我欠店铺）
)

/** 统一读取结算方式，兼容旧数据 */
fun Txn.settle(): String = settleType ?: "CASH"
fun DraftItem.settle(): String = settleType ?: "CASH"

object Defs {
    val ACCOUNT_TYPES = listOf("银行卡", "微信", "支付宝", "现金")
    val DIRECTIONS = listOf("IN" to "收入", "OUT" to "支出", "TRANSFER" to "转账")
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
