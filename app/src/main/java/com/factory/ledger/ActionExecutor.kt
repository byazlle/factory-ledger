package com.factory.ledger

/** 执行已确认的语音操作，返回给用户的结果说明 */
object ActionExecutor {

    fun execute(store: LedgerStore, a: PendingAction): String {
        val p = a.params
        return when (a.type) {
            ActionTypes.ADD_PARTY -> {
                val name = p["name"].orEmpty().trim()
                if (name.isEmpty()) return "对象名称为空，未执行"
                if (store.state.parties.any { it.name == name }) return "已存在同名往来对象「$name」，未重复添加"
                val type = p["partyType"].orEmpty().ifEmpty { "客户" }
                val initial = p["initial"].orEmpty().toDoubleOrNull() ?: 0.0
                store.addParty(
                    Party(
                        name = name, partyType = type,
                        initialReceivable = if (type == "客户") initial else 0.0,
                        initialPayable = if (type == "店铺") initial else 0.0,
                        remark = p["remark"].orEmpty()
                    )
                )
                "已新增往来对象：$name（$type" + (if (initial > 0) "，期初 ¥${money(initial)}" else "") + "）"
            }
            ActionTypes.ADD_ACCOUNT -> {
                val name = p["name"].orEmpty().trim()
                if (name.isEmpty()) return "账户名称为空，未执行"
                if (store.state.accounts.any { it.name == name }) return "已存在同名账户「$name」，未重复添加"
                val initial = p["initial"].orEmpty().toDoubleOrNull() ?: 0.0
                store.addAccount(
                    Account(
                        name = name, accountType = p["accountType"].orEmpty().ifEmpty { "银行卡" },
                        initialBalance = initial, remark = p["remark"].orEmpty()
                    )
                )
                "已新增账户：$name（${p["accountType"].orEmpty().ifEmpty { "银行卡" }}" +
                        (if (initial != 0.0) "，期初余额 ¥${money(initial)}" else "") + "）"
            }
            ActionTypes.ADD_MODULE -> {
                val name = p["name"].orEmpty().trim()
                if (name.isEmpty()) return "模块名称为空，未执行"
                if (store.state.modules.any { it.name == name }) return "已存在同名模块「$name」，未重复添加"
                val dir = p["direction"].orEmpty().ifEmpty { "OUT" }
                val cats = p["categories"].orEmpty().split(Regex("[,，、;；\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }
                store.saveModule(null, name, dir, cats.map { "" to it })
                "已新增模块：$name（${dirLabel(dir)}" + (if (cats.isNotEmpty()) "，分类：${cats.joinToString("、")}" else "") + "）"
            }
            ActionTypes.ADD_CATEGORY -> {
                val moduleId = p["moduleId"].orEmpty()
                val catName = p["categoryName"].orEmpty().trim()
                val m = store.state.modules.firstOrNull { it.id == moduleId }
                if (m == null) return "未找到目标模块，未执行"
                if (catName.isEmpty()) return "分类名称为空，未执行"
                val existing = store.moduleCategories(m.id)
                if (existing.any { it.name == catName }) return "模块「${m.name}」下已有分类「$catName」"
                store.saveModule(m.id, m.name, m.direction, existing.map { it.id to it.name } + ("" to catName))
                "已为模块「${m.name}」新增分类：$catName"
            }
            ActionTypes.DELETE_PARTY -> {
                val party = resolveParty(store, p)
                if (party == null) return "未找到要删除的往来对象"
                val used = store.state.txns.count { !it.isDeleted && it.partyId == party.id }
                if (used > 0) return "「${party.name}」还有 $used 笔关联流水，不能删除；可到往来页编辑改为「停用」"
                store.deleteParty(party.id)
                "已删除往来对象：${party.name}"
            }
            ActionTypes.DELETE_ACCOUNT -> {
                val acc = resolveAccount(store, p)
                if (acc == null) return "未找到要删除的账户"
                val used = store.state.txns.count { !it.isDeleted && it.accountId == acc.id }
                if (used > 0) return "账户「${acc.name}」还有 $used 笔流水，不能删除"
                store.deleteAccount(acc.id)
                "已删除账户：${acc.name}"
            }
            ActionTypes.DELETE_MODULE -> {
                val m = resolveModule(store, p)
                if (m == null) return "未找到要删除的模块"
                return if (store.deleteModule(m.id)) "已删除模块：${m.name}"
                else "模块「${m.name}」下已有流水，不能删除；可改名后继续使用"
            }
            ActionTypes.RECONCILE_TXN -> {
                val t = resolveTxn(store, p)
                if (t == null) return "未找到对应流水，请核对凭证号"
                val status = p["status"].orEmpty().ifEmpty { "已对账" }
                val note = p["note"].orEmpty()
                store.saveReconcile(t.id, status, note)
                "已将 ${t.voucherNo} 的对账状态设为「$status」" + (if (note.isNotBlank()) "（说明：$note）" else "")
            }
            ActionTypes.DELETE_TXN -> {
                val t = resolveTxn(store, p)
                if (t == null) return "未找到对应流水，请核对凭证号"
                if (t.isDeleted) return "流水 ${t.voucherNo} 已经是删除状态"
                store.deleteTxn(t.id)
                "已删除流水 ${t.voucherNo}（可在台账「已删除」中恢复）"
            }
            ActionTypes.RESTORE_TXN -> {
                val t = resolveTxn(store, p)
                if (t == null) return "未找到对应流水，请核对凭证号"
                if (!t.isDeleted) return "流水 ${t.voucherNo} 当前不是删除状态"
                store.restoreTxn(t.id)
                "已恢复流水 ${t.voucherNo}"
            }
            ActionTypes.SET_ARCHIVE -> {
                val t = resolveTxn(store, p)
                if (t == null) return "未找到对应流水，请核对凭证号"
                val want = p["archived"].orEmpty() != "false"
                if (t.archived != want) store.toggleArchive(t.id)
                "已${if (want) "归档" else "取消归档"}流水 ${t.voucherNo}"
            }
            ActionTypes.SET_ENGINE -> {
                val eng = p["engine"].orEmpty().ifEmpty { "auto" }
                store.setSpeechEngine(eng)
                val label = when (eng) { "offline" -> "离线语音"; "system" -> "系统语音"; else -> "自动" }
                "语音引擎已切换为：$label"
            }
            ActionTypes.NAVIGATE -> "已进入「${p["label"].orEmpty().ifEmpty { navLabel(p["to"].orEmpty()) }}」"
            ActionTypes.QUERY_PARTY -> {
                val name = p["partyName"].orEmpty().ifEmpty { p["name"].orEmpty() }
                val p0 = store.state.parties.firstOrNull { it.name == name }
                if (p0 == null) "已打开往来页；未找到对象「$name」，可点「添加对象」新建"
                else {
                    val b = store.partyBalance(p0)
                    "已打开往来页：${p0.name} 应收 ¥${money(b.receivable)}，应付 ¥${money(b.payable)}"
                }
            }
            ActionTypes.EXPORT_BACKUP -> "已准备备份数据"
            else -> "未识别的操作类型：${a.type}"
        }
    }

    private fun resolveParty(store: LedgerStore, p: Map<String, String>): Party? {
        val id = p["partyId"].orEmpty()
        if (id.isNotEmpty()) store.state.parties.firstOrNull { it.id == id }?.let { return it }
        val name = p["name"].orEmpty().trim()
        if (name.isEmpty()) return null
        return store.state.parties.firstOrNull { it.name == name } ?: store.state.parties.firstOrNull { it.name.contains(name) || name.contains(it.name) }
    }

    private fun resolveAccount(store: LedgerStore, p: Map<String, String>): Account? {
        val id = p["accountId"].orEmpty()
        if (id.isNotEmpty()) store.state.accounts.firstOrNull { it.id == id }?.let { return it }
        val name = p["name"].orEmpty().trim()
        if (name.isEmpty()) return null
        return store.state.accounts.firstOrNull { it.name == name } ?: store.state.accounts.firstOrNull { it.name.contains(name) || name.contains(it.name) }
    }

    private fun resolveModule(store: LedgerStore, p: Map<String, String>): ModuleDef? {
        val id = p["moduleId"].orEmpty()
        if (id.isNotEmpty()) store.state.modules.firstOrNull { it.id == id }?.let { return it }
        val name = p["name"].orEmpty().trim()
        if (name.isEmpty()) return null
        return store.state.modules.firstOrNull { it.name == name } ?: store.state.modules.firstOrNull { it.name.contains(name) || name.contains(it.name) }
    }

    private fun resolveTxn(store: LedgerStore, p: Map<String, String>): Txn? {
        val id = p["txnId"].orEmpty()
        if (id.isNotEmpty()) store.state.txns.firstOrNull { it.id == id }?.let { return it }
        val v = p["voucher"].orEmpty().trim()
        if (v.isNotEmpty()) return store.state.txns.firstOrNull { it.voucherNo.equals(v, ignoreCase = true) }
        return null
    }

    fun navLabel(to: String): String = when (to) {
        "/ledger" -> "台账"; "/reports" -> "报表"; "/parties" -> "往来"; "/accounts" -> "账户"
        "/settings" -> "设置"; "/modules" -> "模块管理"; "/guide" -> "使用说明"
        "/logs" -> "操作日志"; "/voice" -> "语音记账"; else -> to
    }
}
