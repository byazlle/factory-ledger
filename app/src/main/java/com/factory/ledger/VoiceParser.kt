package com.factory.ledger

import java.util.Locale
import java.util.UUID

sealed class ParseResult {
    data class Entries(val entries: List<DraftItem>) : ParseResult()
    data class Action(val action: PendingAction) : ParseResult()
    object Empty : ParseResult()
}

/**
 * 语音语义解析：常见规则全覆盖 + 可选语义模型兜底。
 * 所有非记账操作都返回 PendingAction（待确认、可修改），不会直接执行。
 */
object VoiceParser {

    private val digitMap = mapOf(
        '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
    )
    private val unitMap = mapOf('十' to 10, '百' to 100, '千' to 1000, '万' to 10000, '亿' to 100000000)

    private val RE_DIR = Regex("(转账|提现|转出|收入|回款|收到|进账|还我|还款|还钱|收回|收|支|支出|付款|付|买|进货|采购|借款|欠款|贷)")
    private val RE_CLAUSE = Regex("[^,，、。;；]+")
    private val RE_AMOUNT_AR = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:元|块|块钱|元整)?")
    private val RE_AMOUNT_CN = Regex("([零一二两三四五六七八九十百千万亿]+)\\s*(?:元|块|块钱)")
    private val AMT = "(\\d+(?:\\.\\d+)?|[零一二两三四五六七八九十百千万亿]+)\\s*(?:元|块|块钱|元整)?"
    private val NAME = "([\\u4e00-\\u9fa5A-Za-z0-9·]{1,10}?)"

    // 赊账/欠款语句规则
    private val RE_OWE_THEM = Regex("^(?:应付|挂应付|挂账|赊购|赊账|进货赊账)?\\s*(?:我|我方|咱|公司)?\\s*(?:还|尚)?欠\\s*$NAME\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未付|没付|未结|未结清|先欠着|挂账|赊账)?[。.]*$")
    private val RE_AP_PREFIX = Regex("^(?:应付|挂应付|挂账)\\s*$NAME\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未付|没付|未结)?[。.]*$")
    private val RE_OWE_ME = Regex("^(?:应收|应收款|挂账|赊账|赊销|赊给|赊|销售给|卖给)?\\s*(?:客户|店铺)?\\s*$NAME\\s*(?:还欠我|欠我|欠我方|还欠|尚欠|欠着|欠款|欠)\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未收|没收|未收款|未结|未结清|没结|没给|未付|先欠着|挂账|赊账)?[。.]*$")
    private val RE_AR_PREFIX = Regex("^(?:应收|应收款|挂应收|挂账|赊销)\\s*$NAME\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未收|没收|未结)?[。.]*$")
    private val RE_CREDIT_SALE = Regex("^(?:卖货给|卖给|销售给|发货给)\\s*(?:客户)?\\s*$NAME\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未收|没收|未收款|未结|未结清|没给|未付|先欠着|挂账|赊账)[。.]*$")
    private val RE_CREDIT_PURCHASE = Regex("^(?:从|向)?\\s*$NAME\\s*(?:处|那里|那)?\\s*(?:进货|采购|拿货|赊购)\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未付|没付|未结|未结清|先欠着|挂账|赊账|赊购)[。.]*$")
    private val RE_CREDIT_SHE = Regex("^(?:赊给|赊销给|赊销|赊)\\s*(?:客户)?\\s*$NAME\\s*(?:货款|款|钱)?\\s*$AMT\\s*(?:未收|没收|未收?款|未结|未结清|没给|未付|先欠着|挂账|赊账)?[。.]*$")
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

    private fun parseAmount(s: String): Double? =
        if (Regex("^\\d+(\\.\\d+)?$").matches(s)) s.toDoubleOrNull() else chineseNumber(s)

    private fun formatAmount(v: Double): String =
        if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()

    private fun act(type: String, title: String, params: Map<String, String>): ParseResult.Action =
        ParseResult.Action(PendingAction(UUID.randomUUID().toString(), type, title, params, System.currentTimeMillis()))

    fun navigateAction(to: String): PendingAction =
        PendingAction(
            UUID.randomUUID().toString(), ActionTypes.NAVIGATE,
            "前往「${ActionExecutor.navLabel(to)}」",
            mapOf("to" to to, "label" to ActionExecutor.navLabel(to)),
            System.currentTimeMillis()
        )

    private fun directionOf(s: String): String = when {
        Regex("转账|提现|转出").containsMatchIn(s) -> "TRANSFER"
        Regex("还我|还款|还钱|收回").containsMatchIn(s) -> "IN"
        Regex("卖货|卖给|销售给|卖").containsMatchIn(s) -> "IN"
        Regex("借款|欠款|贷").containsMatchIn(s) || Regex("收|收入|回款|收到|进账").containsMatchIn(s) -> "IN"
        else -> "OUT"
    }

    private fun cleanName(raw: String): String {
        var s = raw.replace(Regex("^(一个|个|客户|店铺|供应商|供货商|借款方|欠款方|收款方|账户|银行卡|微信|支付宝|现金|的)"), "")
        s = s.replace(Regex("[^\\u4e00-\\u9fa5A-Za-z0-9·]"), "")
        return s.take(10)
    }

    fun accountTypeOf(name: String): String = when {
        name.contains("微信") -> "微信"
        name.contains("支付宝") -> "支付宝"
        Regex("现金|零钱|备用金").containsMatchIn(name) -> "现金"
        else -> "银行卡"
    }

    // ==================== 导航 / 指令 ====================

    private val PREFIX_VERB = Regex("^(请|帮我|帮忙|给我|我要|我想看看|我想|打开|去|进入|切换到|切换|看看|看一下|查看|查一下|查|我要看|看|来)\\s*")

    private fun navWordRoute(cand: String): String? {
        val wordRe = Regex("^(台账|流水|流水账|账本|记一笔|记账|报表|统计|汇总|收支汇总|报表汇总|往来|往来对象|往来账|客户|店铺|账户|账户列表|资金账户|银行卡账户|系统设置|设置|模块管理|模块与分类|管理模块|分类管理|模块|使用说明|帮助|怎么用|操作日志|日志|语音记账|聊天记录|历史记录)$")
        if (!wordRe.matches(cand)) return null
        return when {
            Regex("台账|流水|账本|记一笔|记账").matches(cand) -> "/ledger"
            Regex("报表|统计|汇总").matches(cand) -> "/reports"
            Regex("往来|客户|店铺").matches(cand) -> "/parties"
            Regex("账户|资金").matches(cand) -> "/accounts"
            Regex("设置").matches(cand) -> "/settings"
            Regex("模块|分类管理").matches(cand) -> "/modules"
            Regex("使用说明|帮助|怎么用").matches(cand) -> "/guide"
            Regex("日志").matches(cand) -> "/logs"
            Regex("语音|聊天记录|历史记录").matches(cand) -> "/voice"
            else -> null
        }
    }

    private fun navFromText(raw: String): String? {
        val t = raw.trim().trim('。', '.', '!', '！', '?', '？')
        if (Regex("(本周|这周|这个?星期|本月|这个?月|本季度|这个?季度|今年|全部).*(报表|收支|收入支出|赚了|盈亏|汇总|账单)").containsMatchIn(t)) return "/reports"
        if (Regex("(赚了多少|赚了多少钱|收支怎么样|收入支出情况|盈亏怎么样|最近收入怎么样)").containsMatchIn(t)) return "/reports"
        if (Regex("^(谁欠我|谁欠我钱|应收多少|应收合计|应付多少|应付合计|往来合计|往来汇总|欠款汇总|应收应付)").matches(t)) return "/parties"
        var cand = t
        repeat(2) { cand = cand.replace(PREFIX_VERB, "").trim() }
        cand = cand.replace(Regex("(页面|页|界面|吧|一下|呗|好吗|谢谢)+$"), "").trim()
        return navWordRoute(cand)
    }

    // ==================== 流水操作 ====================

    private fun extractVoucher(text: String): String? {
        val m = Regex("[Pp][Zz]\\s*[-－—]?\\s*(\\d{8})\\s*[-－—]?\\s*(\\d{1,4})").find(text) ?: return null
        val n = m.groupValues[2].toIntOrNull() ?: return null
        return "PZ-" + m.groupValues[1] + "-" + String.format(Locale.US, "%03d", n)
    }

    private fun parseTxnAction(r: String, txns: List<Txn>): ParseResult.Action? {
        val voucher = extractVoucher(r)
        val lastRef = Regex("最后一笔|最近一笔|上一笔|最后一单|最近一单|最后一条").containsMatchIn(r)
        if (voucher == null && !lastRef) return null
        if (!Regex("对账|核对|标记|删除|删掉|作废|归档|恢复|撤销").containsMatchIn(r)) return null

        fun latest(includeDeleted: Boolean): Txn? = txns
            .filter { if (includeDeleted) it.isDeleted else !it.isDeleted }
            .sortedWith(compareByDescending<Txn> { it.txnDate }.thenByDescending { it.createdAt })
            .firstOrNull()

        val status = when {
            Regex("已对账|对账完成|核对完成|已核对|对好了").containsMatchIn(r) -> "已对账"
            Regex("有差异|对账差异|差异").containsMatchIn(r) -> "有差异"
            Regex("未对账|没对账").containsMatchIn(r) -> "未对账"
            else -> null
        }
        if (status != null) {
            val t = if (voucher == null) latest(false) else null
            if (voucher != null || t != null) {
                val note = Regex("(?:说明|备注|原因)[:：]\\s*(.+)$").find(r)?.groupValues?.get(1)?.trim()
                    ?: Regex("(?:说明|备注|原因)\\s+(.+)$").find(r)?.groupValues?.get(1)?.trim().orEmpty()
                val v = voucher ?: t?.voucherNo ?: ""
                return act(
                    ActionTypes.RECONCILE_TXN, "对账：$v → $status",
                    mapOf("txnId" to (t?.id ?: ""), "voucher" to v, "status" to status, "note" to note)
                )
            }
        }
        if (Regex("恢复|撤销删除|取消删除").containsMatchIn(r)) {
            val t = if (voucher == null) latest(true) else null
            if (voucher != null || t != null) {
                val v = voucher ?: t?.voucherNo ?: ""
                return act(ActionTypes.RESTORE_TXN, "恢复流水 $v", mapOf("txnId" to (t?.id ?: ""), "voucher" to v))
            }
        }
        if (Regex("取消归档|解除归档").containsMatchIn(r)) {
            val t = if (voucher == null) latest(false) else null
            if (voucher != null || t != null) {
                val v = voucher ?: t?.voucherNo ?: ""
                return act(ActionTypes.SET_ARCHIVE, "取消归档 $v", mapOf("txnId" to (t?.id ?: ""), "voucher" to v, "archived" to "false"))
            }
        }
        if (Regex("归档").containsMatchIn(r)) {
            val t = if (voucher == null) latest(false) else null
            if (voucher != null || t != null) {
                val v = voucher ?: t?.voucherNo ?: ""
                return act(ActionTypes.SET_ARCHIVE, "归档 $v", mapOf("txnId" to (t?.id ?: ""), "voucher" to v, "archived" to "true"))
            }
        }
        if (Regex("删除|删掉|作废|撤销").containsMatchIn(r)) {
            val t = if (voucher == null) latest(false) else null
            if (voucher != null || t != null) {
                val v = voucher ?: t?.voucherNo ?: ""
                return act(ActionTypes.DELETE_TXN, "删除流水 $v", mapOf("txnId" to (t?.id ?: ""), "voucher" to v))
            }
        }
        return null
    }

    // ==================== 新增 / 删除 对象、账户、模块、分类 ====================

    private fun parseAddCategory(r: String, modules: List<ModuleDef>): ParseResult.Action? {
        var modName = ""
        var catName = ""
        Regex("^(?:给|为)?\\s*模块\\s*([^\\s，,。]+)\\s*(?:新增|添加|加)\\s*分类\\s*([^\\s，,。]+)[。.]*$").find(r)?.let {
            modName = it.groupValues[1]; catName = it.groupValues[2]
        }
        if (modName.isEmpty()) {
            Regex("^(?:新增|添加|加)\\s*分类\\s*([^\\s，,。]+?)\\s*(?:到|归属|放到|属于|在)?\\s*模块\\s*([^\\s，,。]+)[。.]*$").find(r)?.let {
                catName = it.groupValues[1]; modName = it.groupValues[2]
            }
        }
        if (modName.isEmpty() || catName.isEmpty()) return null
        modName = modName.replace(Regex("[^\\u4e00-\\u9fa5A-Za-z0-9]"), "")
        catName = catName.replace(Regex("[^\\u4e00-\\u9fa5A-Za-z0-9]"), "")
        val m = modules.firstOrNull { it.name == modName } ?: modules.firstOrNull { it.name.contains(modName) || modName.contains(it.name) }
        return act(
            ActionTypes.ADD_CATEGORY, "新增分类：$catName → 模块「${m?.name ?: modName}」",
            mapOf("moduleId" to (m?.id ?: ""), "moduleName" to modName, "categoryName" to catName)
        )
    }

    private fun parseAddModule(r: String): ParseResult.Action? {
        val m = Regex("^(?:新增|添加|新建|创建|建立|加一个|加个)\\s*(?:一个|个)?\\s*模块\\s*(.+?)[。.]*$").find(r) ?: return null
        var rest = m.groupValues[1].trim()
        var catsPart = ""
        Regex("(?:分类|子类)[:：]?\\s*(.+)$").find(rest)?.let {
            catsPart = it.groupValues[1].trim()
            rest = rest.removeRange(it.range).trim()
        }
        var dir = ""
        when {
            rest.endsWith("收入") -> { dir = "IN"; rest = rest.removeSuffix("收入").trim() }
            rest.endsWith("支出") -> { dir = "OUT"; rest = rest.removeSuffix("支出").trim() }
            rest.endsWith("转账") -> { dir = "TRANSFER"; rest = rest.removeSuffix("转账").trim() }
        }
        if (dir.isEmpty()) {
            Regex("(收入|支出|转账)").find(rest)?.let {
                dir = when (it.groupValues[1]) { "收入" -> "IN"; "支出" -> "OUT"; else -> "TRANSFER" }
                rest = rest.removeRange(it.range).trim()
            }
        }
        if (dir.isEmpty()) dir = "OUT"
        val name = rest.replace(Regex("[，,、\\s]+"), "").replace(Regex("[^\\u4e00-\\u9fa5A-Za-z0-9]"), "").take(12)
        if (name.isEmpty()) return null
        val cats = catsPart.split(Regex("[,，、;；\\s]+"))
            .map { it.replace(Regex("[^\\u4e00-\\u9fa5A-Za-z0-9]"), "") }
            .filter { it.isNotEmpty() }
        return act(
            ActionTypes.ADD_MODULE, "新增模块：$name（${dirLabel(dir)}）",
            mapOf("name" to name, "direction" to dir, "categories" to cats.joinToString(","))
        )
    }

    private fun parseAddAccount(r: String): ParseResult.Action? {
        val m = Regex("^(?:新增|添加|新建|创建|建立|加一个|加个|登记|录入)\\s*(?:一个|个)?\\s*(?:资金)?账户\\s*(.+?)[。.]*$").find(r) ?: return null
        var rest = m.groupValues[1].trim()
        var initial = "0"
        val num = "(\\d+(?:\\.\\d+)?|[零一二两三四五六七八九十百千万]+)"
        val am = Regex("(?:期初|初始|余额|存了|有)\\s*(?:余额)?\\s*$num\\s*(?:元|块)?").find(rest)
            ?: Regex("(\\d+(?:\\.\\d+)?)\\s*(?:元|块)?").find(rest)
            ?: Regex("($num)\\s*(?:元|块)").find(rest)
        if (am != null) {
            val v = parseAmount(am.groupValues[1])
            if (v != null) {
                initial = formatAmount(v)
                rest = rest.removeRange(am.range).trim()
            }
        }
        val type = when {
            rest.contains("微信") -> "微信"
            rest.contains("支付宝") -> "支付宝"
            Regex("现金|零钱|备用金").containsMatchIn(rest) -> "现金"
            else -> "银行卡"
        }
        val name = rest.replace(Regex("期初|初始|余额|账户|[，,。.：:\\s]+"), "").take(12).ifEmpty { type }
        return act(
            ActionTypes.ADD_ACCOUNT, "新增账户：$name（$type）",
            mapOf("name" to name, "accountType" to type, "initial" to initial, "remark" to "")
        )
    }

    private fun parseAddParty(r: String): ParseResult.Action? {
        val m = Regex("^(?:新增|添加|新建|创建|建立|加一个|加个|登记|录入)\\s*(?:一个|个)?\\s*(客户|店铺|供应商|供货商|往来对象|对象)?\\s*(.+?)[。.]*$").find(r) ?: return null
        val typeWord = m.groupValues[1]
        var rest = m.groupValues[2].trim()
        if (typeWord.isEmpty() && Regex("^(模块|账户|分类)").containsMatchIn(rest)) return null
        var initial = "0"
        val num = "(\\d+(?:\\.\\d+)?|[零一二两三四五六七八九十百千万]+)"
        val am = Regex("(?:期初|初始|应收|应付|欠款额|欠款|余额|欠)\\s*(?:为|是)?\\s*$num\\s*(?:元|块)?").find(rest)
            ?: Regex("(\\d+(?:\\.\\d+)?)\\s*(?:元|块)").find(rest)
            ?: Regex("($num)\\s*(?:元|块)").find(rest)
            ?: Regex("(\\d+(?:\\.\\d+)?)\\s*$").find(rest)
        if (am != null) {
            val v = parseAmount(am.groupValues[1])
            if (v != null) {
                initial = formatAmount(v)
                rest = rest.removeRange(am.range).trim()
            }
        }
        val type = when {
            typeWord == "店铺" || typeWord == "供应商" || typeWord == "供货商" -> "店铺"
            typeWord == "客户" -> "客户"
            else -> if (Regex("店铺|供应商|供货商").containsMatchIn(rest) || Regex("我方欠|欠店铺").containsMatchIn(r)) "店铺" else "客户"
        }
        val name = rest.replace(Regex("期初|初始|应收|应付|欠款额|欠款|余额|欠|我|的|[，,。.：:\\s]+"), "").take(12)
        if (name.isEmpty()) return null
        return act(
            ActionTypes.ADD_PARTY, "新增${type}：$name" + (if (initial != "0") "（期初 ¥$initial）" else ""),
            mapOf("name" to name, "partyType" to type, "initial" to initial, "remark" to "")
        )
    }

    private fun parseDeleteCommand(
        r: String, parties: List<Party>, accounts: List<Account>, modules: List<ModuleDef>
    ): ParseResult.Action? {
        val m = Regex("^(?:删除|删掉|移除|去掉|取消)\\s*(?:掉)?\\s*(客户|店铺|供应商|供货商|往来对象|对象|账户|资金账户|模块)\\s*(.+?)[。.]*$").find(r) ?: return null
        val kind = m.groupValues[1]
        val raw = m.groupValues[2].trim().replace(Regex("[，,。.\\s]+"), "")
        if (raw.isEmpty()) return null
        return when {
            kind == "账户" || kind == "资金账户" -> {
                val a = accounts.firstOrNull { it.name == raw } ?: accounts.firstOrNull { it.name.contains(raw) || raw.contains(it.name) }
                act(ActionTypes.DELETE_ACCOUNT, "删除账户：${a?.name ?: raw}", mapOf("accountId" to (a?.id ?: ""), "name" to raw))
            }
            kind == "模块" -> {
                val md = modules.firstOrNull { it.name == raw } ?: modules.firstOrNull { it.name.contains(raw) || raw.contains(it.name) }
                act(ActionTypes.DELETE_MODULE, "删除模块：${md?.name ?: raw}", mapOf("moduleId" to (md?.id ?: ""), "name" to raw))
            }
            else -> {
                val name = cleanName(raw)
                val p = parties.firstOrNull { it.name == name } ?: parties.firstOrNull { it.name.contains(name) || name.contains(it.name) }
                act(ActionTypes.DELETE_PARTY, "删除往来对象：${p?.name ?: name}", mapOf("partyId" to (p?.id ?: ""), "name" to name))
            }
        }
    }

    // ==================== 引擎 / 备份 / 口令 ====================

    private fun parseEngineCommand(r: String): ParseResult.Action? {
        val t = r.trim().trim('。', '.', '!', '！')
        val action = Regex("切换|换|改用|使用|用|选|打开|启用")
        val eng: String = when {
            Regex("(离线|本地)(语音|识别|语音包|模型)").containsMatchIn(t) && action.containsMatchIn(t) -> "offline"
            Regex("(系统|手机)(语音|识别)").containsMatchIn(t) && action.containsMatchIn(t) -> "system"
            Regex("自动").containsMatchIn(t) && Regex("(语音|引擎|识别)").containsMatchIn(t) && (action.containsMatchIn(t) || t == "自动") -> "auto"
            t == "离线语音" || t == "用离线" -> "offline"
            t == "系统语音" -> "system"
            else -> null
        } ?: return null
        val label = when (eng) { "offline" -> "离线语音"; "system" -> "系统语音"; else -> "自动" }
        return act(ActionTypes.SET_ENGINE, "切换语音引擎：$label", mapOf("engine" to eng))
    }

    private fun parseBackupCommand(r: String): ParseResult.Action? {
        val t = r.trim().trim('。', '.', '!', '！')
        if (Regex("^(?:恢复备份|从备份恢复|恢复数据|导入备份|恢复)$").matches(t)) {
            val a = navigateAction("/settings")
            return ParseResult.Action(a.copy(title = "前往设置：从备份恢复"))
        }
        if (Regex("^(?:导出|生成|保存|做)?(?:一下)?(?:数据|台账)?备份(?:包)?$|^备份(?:一下|数据)?$|^导出备份包?$").matches(t)) {
            return act(ActionTypes.EXPORT_BACKUP, "导出数据备份包", emptyMap())
        }
        return null
    }

    private fun parsePasswordCommand(r: String): ParseResult.Action? {
        val t = r.trim().trim('。', '.', '!', '！')
        if (Regex("^(?:设置口令|修改口令|改口令|关闭口令|设置密码|修改密码|改密码|关闭密码)$").matches(t)) {
            val a = navigateAction("/settings")
            return ParseResult.Action(a.copy(title = "前往设置：管理访问口令"))
        }
        return null
    }

    // ==================== 赊账 / 欠款解析 ====================

    private fun moduleOfEx(
        text: String, dir: String,
        modules: List<ModuleDef>, categories: List<CategoryDef>
    ): Pair<String, Boolean> {
        val dirModules = modules.filter { it.direction == dir }.ifEmpty { modules.filter { it.direction != "TRANSFER" && dir != "TRANSFER" } }
        if (dirModules.isEmpty()) return (modules.firstOrNull()?.id ?: "m-payment") to false
        categories.filter { c -> c.name.length >= 2 && text.contains(c.name) && dirModules.any { it.id == c.moduleId } }
            .maxByOrNull { it.name.length }?.let { return it.moduleId to true }
        dirModules.firstOrNull { it.name.length >= 2 && text.contains(it.name) }?.let { return it.id to true }
        val generic = listOf("资金", "模块", "日常", "支付", "费用", "款项", "收入", "支出", "转账", "提现", "专用", "的")
        for (m in dirModules) {
            val key = generic.fold(m.name) { acc, g -> acc.replace(g, "") }
            if (key.length >= 2 && text.contains(key)) return m.id to true
        }
        if (dir == "TRANSFER") return dirModules.first().id to true
        if (dir == "IN") {
            val r = dirModules.firstOrNull { it.id == "m-receive" }
            return if (r != null) r.id to true else dirModules.first().id to false
        }
        if (Regex("进货|店铺|采购货|货品|供货商|供应商|采购").containsMatchIn(text)) {
            val r = dirModules.firstOrNull { it.id == "m-purchase" }
            if (r != null) return r.id to true
            return dirModules.first().id to false
        }
        val p = dirModules.firstOrNull { it.id == "m-payment" }
        return if (p != null) p.id to false else dirModules.first().id to false
    }

    private fun categoryOf(text: String, moduleId: String, categories: List<CategoryDef>): String {
        val list = categories.filter { it.moduleId == moduleId }
        list.filter { it.name.isNotEmpty() && text.contains(it.name) }
            .maxByOrNull { it.name.length }?.let { return it.id }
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
            "供货商", "供应商", "收款", "收账", "还我", "还款", "还钱", "挂账", "赊账",
            "那边", "先欠着", "欠着", "未收", "没收", "未付", "没付", "未结", "没结", "还欠", "欠"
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
                val moduleId = moduleOfEx(seg, "IN", modules, categories).first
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
                val moduleId = moduleOfEx(seg, "OUT", modules, categories).first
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

    private fun parseQuery(r: String): ParseResult.Action? {
        val t = r.trim().trim('。', '.', '!', '！', '?', '？')
        Regex("^(?:查|查看|查一下|看看|找)\\s*(?:一下)?\\s*([^\\s的，,。]{1,10}?)(?:的往来|的账|的流水|的欠款|的余额)?$").find(t)?.let { m ->
            val n = cleanName(m.groupValues[1])
            if (n.isNotEmpty() && navWordRoute(n) == null) {
                return act(ActionTypes.QUERY_PARTY, "查看往来对象：$n", mapOf("partyName" to n, "name" to n))
            }
        }
        Regex("^([^\\s的，,。]{1,10}?)(?:还?欠我?多少(?:钱)?|欠多少(?:钱)?|欠款(?:多少|余额)|还欠多少|的往来|的账|往来明细|欠款)$").find(t)?.let { m ->
            val n = cleanName(m.groupValues[1])
            if (n.isNotEmpty()) return act(ActionTypes.QUERY_PARTY, "查看往来对象：$n", mapOf("partyName" to n, "name" to n))
        }
        return null
    }

    // ==================== 主入口 ====================

    fun parse(
        raw: String,
        accounts: List<Account>,
        parties: List<Party>,
        today: String,
        modules: List<ModuleDef> = Defs.MODULES,
        categories: List<CategoryDef> = Defs.CATEGORIES,
        txns: List<Txn> = emptyList(),
        advisor: SemanticAdvisor? = null
    ): ParseResult {
        val r = raw.trim()
        if (r.isEmpty()) return ParseResult.Empty

        // 1) 导航指令
        navFromText(r)?.let { return ParseResult.Action(navigateAction(it)) }

        // 2) 各类待确认操作（不直接执行）
        parseTxnAction(r, txns)?.let { return it }
        parseAddCategory(r, modules)?.let { return it }
        parseAddModule(r)?.let { return it }
        parseAddAccount(r)?.let { return it }
        parseAddParty(r)?.let { return it }
        parseDeleteCommand(r, parties, accounts, modules)?.let { return it }
        parseEngineCommand(r)?.let { return it }
        parseBackupCommand(r)?.let { return it }
        parsePasswordCommand(r)?.let { return it }

        // 3) 赊账/欠款语句：不动账户，只挂往来
        parseCredit(r, accounts, parties, today, modules, categories)?.let { return ParseResult.Entries(it) }

        // 4) 常规金额记账
        val amounts = extractAmounts(r)
        if (amounts.isEmpty()) {
            parseQuery(r)?.let { return it }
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
            val hasDirToken = before.lastOrNull() != null || dirs.isNotEmpty()
            var dir = (before.lastOrNull() ?: dirs.firstOrNull())?.second ?: "OUT"
            var settle = "CASH"

            // 规则没识别到方向词时，交给语义模型判断方向/是否赊账
            if (!hasDirToken && advisor != null) {
                when (advisor.adviseDirection(text)) {
                    "IN" -> dir = "IN"
                    "CREDIT_AR" -> { dir = "IN"; settle = "CREDIT" }
                    "CREDIT_AP" -> { dir = "OUT"; settle = "CREDIT" }
                }
            }

            val (ruleModule, ruleHit) = moduleOfEx(text, dir, modules, categories)
            var moduleId = ruleModule
            var categoryId = categoryOf(text, moduleId, categories)
            // 规则没命中模块时，用语义模型匹配（支持自定义模块/分类）
            if (!ruleHit && advisor != null) {
                advisor.adviseModule(text, modules, categories)?.let { pair ->
                    moduleId = pair.first
                    val advCat = pair.second
                    if (!advCat.isNullOrEmpty()) categoryId = advCat
                }
            }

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
                    accountId = if (settle == "CREDIT") "" else (account?.id ?: accounts.firstOrNull()?.id ?: ""),
                    partyName = party.name,
                    partyType = party.type,
                    settleType = settle
                )
            )
        }
        return if (out.isNotEmpty()) ParseResult.Entries(out) else ParseResult.Empty
    }
}
