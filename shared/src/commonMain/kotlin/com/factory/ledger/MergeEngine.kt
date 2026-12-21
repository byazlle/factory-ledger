package com.factory.ledger

import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.math.round

enum class MergeChoice { LOCAL, REMOTE, BOTH }

data class FieldDiff(val name: String, val local: String, val remote: String)

data class MergeCandidate(
    val id: String,
    val kind: String,        // TXN / ACCOUNT / PARTY / MODULE / CATEGORY
    val reason: String,      // SAME_ID_DIFF / SIMILAR / MASTER_DIFF
    val title: String,
    val localLabel: String,
    val remoteLabel: String,
    val fields: List<FieldDiff>,
    val localId: String = "",
    val remoteId: String = ""
)

data class MergePlan(
    val local: AppState,
    val remote: AppState,
    val remoteFiles: Map<String, String>,
    val autoMerged: List<String>,
    val remoteOnly: List<String>,
    val candidates: List<MergeCandidate>
)

data class MergeResult(
    val state: AppState,
    val addedFiles: Map<String, String>,
    val summary: String
)

/**
 * 局域网账本合并引擎（确定性、幂等）：
 * 1. 同一 id 且内容相同 → 同一条
 * 2. 同一 id 但内容不同 → 冲突（SAME_ID_DIFF / MASTER_DIFF），由用户逐条选择
 * 3. 不同 id 但规范化指纹相同 → 自动去重
 * 4. 不同 id 但同方向同金额、日期相差 ≤2 天且对象或模块相同 → 疑似重复（SIMILAR），由用户选择
 * 5. 其余对方独有记录直接并入
 * 赊账（CREDIT）与实收实付（CASH）永不算同一笔。
 */
object MergeEngine {

    fun defaultChoice(c: MergeCandidate): MergeChoice =
        if (c.reason == "SIMILAR") MergeChoice.BOTH else MergeChoice.LOCAL

    fun plan(local: AppState, remote: AppState, remoteFiles: Map<String, String> = emptyMap()): MergePlan {
        val r = run(local, remote, remoteFiles, emptyMap(), "")
        return MergePlan(local, remote, remoteFiles, r.autoMerged, r.remoteOnly, r.candidates)
    }

    fun apply(plan: MergePlan, decisions: Map<String, MergeChoice>, attachmentsDir: String): MergeResult {
        val r = run(plan.local, plan.remote, plan.remoteFiles, decisions, attachmentsDir)
        return MergeResult(r.state, r.addedFiles, r.summary)
    }

    // ------------------------------------------------------------------

    private class Resolution(
        val state: AppState,
        val addedFiles: Map<String, String>,
        val autoMerged: List<String>,
        val remoteOnly: List<String>,
        val candidates: List<MergeCandidate>,
        val summary: String
    )

    private fun norm(s: String): String = s.trim().lowercase().replace(Regex("\\s+"), "")

    private fun cents(a: Double): Long = round(a * 100).toLong()

    private class Names(
        val modules: List<ModuleDef>,
        val categories: List<CategoryDef>,
        val accounts: List<Account>,
        val parties: List<Party>
    ) {
        fun module(id: String): String = modules.firstOrNull { it.id == id }?.name ?: id
        fun moduleDir(id: String): String = modules.firstOrNull { it.id == id }?.direction ?: "OUT"
        fun category(id: String): String = categories.firstOrNull { it.id == id }?.name ?: ""
        fun account(id: String): String = accounts.firstOrNull { it.id == id }?.name ?: ""
        fun party(id: String?): String = parties.firstOrNull { it.id == id }?.name ?: ""
    }

    private fun txnFp(t: Txn, n: Names): String {
        val pname = if (t.counterparty.isNotBlank()) t.counterparty.trim() else n.party(t.partyId)
        return listOf(
            t.txnDate, t.direction, cents(t.amount).toString(),
            n.module(t.moduleId), n.category(t.categoryId), n.account(t.accountId),
            pname, t.settle(), t.remark.trim()
        ).joinToString("|")
    }

    private fun txnContentEq(a: Txn, b: Txn): Boolean =
        a.copy(createdAt = "", updatedAt = "") == b.copy(createdAt = "", updatedAt = "")

    private fun txnLabel(t: Txn, n: Names): String {
        val pname = if (t.counterparty.isNotBlank()) t.counterparty else n.party(t.partyId)
        val dir = if (t.settle() == "CREDIT") (if (t.direction == "OUT") "挂应付" else "挂应收") else dirLabel(t.direction)
        return "${t.txnDate} $dir ¥${money(t.amount)} ${n.module(t.moduleId)}" + (if (pname.isNotBlank()) " · $pname" else "")
    }

    private fun txnDiff(a: Txn, b: Txn, n: Names): List<FieldDiff> {
        val out = mutableListOf<FieldDiff>()
        fun add(name: String, x: String, y: String) { if (x != y) out.add(FieldDiff(name, x, y)) }
        add("日期", a.txnDate, b.txnDate)
        add("方向", dirLabel(a.direction), dirLabel(b.direction))
        add("结算方式", if (a.settle() == "CREDIT") "赊账挂往来" else "实收实付", if (b.settle() == "CREDIT") "赊账挂往来" else "实收实付")
        add("金额", money(a.amount), money(b.amount))
        add("模块", n.module(a.moduleId), n.module(b.moduleId))
        add("分类", n.category(a.categoryId), n.category(b.categoryId))
        add("账户", n.account(a.accountId), n.account(b.accountId))
        add("往来对象", a.counterparty.ifBlank { n.party(a.partyId) }, b.counterparty.ifBlank { n.party(b.partyId) })
        add("备注", a.remark, b.remark)
        add("凭证号", a.voucherNo, b.voucherNo)
        return out
    }

    private fun isSimilar(a: Txn, b: Txn, n: Names): Boolean {
        if (a.id == b.id) return false
        if (a.isDeleted || b.isDeleted) return false
        if (a.direction != b.direction || a.settle() != b.settle()) return false
        if (cents(a.amount) != cents(b.amount)) return false
        if (n.moduleDir(a.moduleId) != n.moduleDir(b.moduleId)) return false
        val dayDiff = try {
            abs(LocalDate.parse(a.txnDate).toEpochDays() - LocalDate.parse(b.txnDate).toEpochDays())
        } catch (e: Throwable) { 99 }
        val pa = norm(a.counterparty.ifBlank { n.party(a.partyId) })
        val pb = norm(b.counterparty.ifBlank { n.party(b.partyId) })
        val sameParty = pa.isNotEmpty() && pa == pb
        val sameModule = a.moduleId == b.moduleId
        if (dayDiff > 2) return false
        return sameParty || (sameModule && a.categoryId == b.categoryId)
    }

    private fun run(
        local: AppState,
        remote: AppState,
        remoteFiles: Map<String, String>,
        decisions: Map<String, MergeChoice>,
        attachmentsDir: String
    ): Resolution {
        val autoMerged = mutableListOf<String>()
        val remoteOnly = mutableListOf<String>()
        val candidates = mutableListOf<MergeCandidate>()
        fun decide(id: String, reason: String): MergeChoice = decisions[id] ?: if (reason == "SIMILAR") MergeChoice.BOTH else MergeChoice.LOCAL

        // ---------- 主数据：模块 / 分类 / 账户 / 往来对象 ----------
        val modules = local.modules.toMutableList()
        val moduleRemap = mutableMapOf<String, String>()
        for (rm in remote.modules) {
            val lm = local.modules.firstOrNull { it.id == rm.id } ?: local.modules.firstOrNull { norm(it.name) == norm(rm.name) }
            if (lm == null) {
                if (modules.none { it.id == rm.id || norm(it.name) == norm(rm.name) }) {
                    modules.add(rm); remoteOnly.add("模块「${rm.name}」")
                }
                continue
            }
            if (lm.id != rm.id) moduleRemap[rm.id] = lm.id
            if (lm.name != rm.name || lm.direction != rm.direction) {
                val cid = "module:${lm.id}:${rm.id}"
                candidates.add(MergeCandidate(
                    cid, "MODULE", "MASTER_DIFF", "模块「${lm.name}」",
                    "${lm.name}（${dirLabel(lm.direction)}）", "${rm.name}（${dirLabel(rm.direction)}）",
                    listOf(FieldDiff("名称", lm.name, rm.name), FieldDiff("方向", dirLabel(lm.direction), dirLabel(rm.direction))),
                    lm.id, rm.id
                ))
                if (decide(cid, "MASTER_DIFF") == MergeChoice.REMOTE) {
                    modules[modules.indexOfFirst { it.id == lm.id }] = lm.copy(name = rm.name, direction = rm.direction)
                }
            }
        }

        val categories = local.categories.toMutableList()
        val categoryRemap = mutableMapOf<String, String>()
        for (rc in remote.categories) {
            val targetMod = moduleRemap[rc.moduleId] ?: rc.moduleId
            val lc = local.categories.firstOrNull { it.id == rc.id }
                ?: local.categories.firstOrNull { norm(it.name) == norm(rc.name) && it.moduleId == targetMod }
            if (lc == null) {
                if (categories.none { it.id == rc.id || (norm(it.name) == norm(rc.name) && it.moduleId == targetMod) }) {
                    categories.add(rc.copy(moduleId = targetMod)); remoteOnly.add("分类「${rc.name}」")
                }
                continue
            }
            if (lc.id != rc.id) categoryRemap[rc.id] = lc.id
            if (lc.name != rc.name || lc.moduleId != targetMod) {
                val cid = "category:${lc.id}:${rc.id}"
                candidates.add(MergeCandidate(
                    cid, "CATEGORY", "MASTER_DIFF", "分类「${lc.name}」",
                    "${lc.name} → ${modules.firstOrNull { it.id == lc.moduleId }?.name ?: lc.moduleId}",
                    "${rc.name} → ${modules.firstOrNull { it.id == targetMod }?.name ?: targetMod}",
                    listOf(FieldDiff("名称", lc.name, rc.name)), lc.id, rc.id
                ))
                if (decide(cid, "MASTER_DIFF") == MergeChoice.REMOTE) {
                    categories[categories.indexOfFirst { it.id == lc.id }] = lc.copy(name = rc.name, moduleId = targetMod)
                }
            }
        }

        val accounts = local.accounts.toMutableList()
        val accountRemap = mutableMapOf<String, String>()
        for (ra in remote.accounts) {
            val la = local.accounts.firstOrNull { it.id == ra.id } ?: local.accounts.firstOrNull { norm(it.name) == norm(ra.name) }
            if (la == null) {
                if (accounts.none { it.id == ra.id || norm(it.name) == norm(ra.name) }) {
                    accounts.add(ra); remoteOnly.add("账户「${ra.name}」")
                }
                continue
            }
            if (la.id != ra.id) accountRemap[ra.id] = la.id
            if (la.name != ra.name || la.accountType != ra.accountType || cents(la.initialBalance) != cents(ra.initialBalance)) {
                val cid = "account:${la.id}:${ra.id}"
                candidates.add(MergeCandidate(
                    cid, "ACCOUNT", "MASTER_DIFF", "账户「${la.name}」",
                    "${la.name} · ${la.accountType} · 期初 ¥${money(la.initialBalance)}",
                    "${ra.name} · ${ra.accountType} · 期初 ¥${money(ra.initialBalance)}",
                    listOf(
                        FieldDiff("名称", la.name, ra.name),
                        FieldDiff("类型", la.accountType, ra.accountType),
                        FieldDiff("期初余额", money(la.initialBalance), money(ra.initialBalance))
                    ),
                    la.id, ra.id
                ))
                if (decide(cid, "MASTER_DIFF") == MergeChoice.REMOTE) {
                    accounts[accounts.indexOfFirst { it.id == la.id }] = la.copy(name = ra.name, accountType = ra.accountType, initialBalance = ra.initialBalance)
                }
            }
        }

        val parties = local.parties.toMutableList()
        val partyRemap = mutableMapOf<String, String>()
        for (rp in remote.parties) {
            val lp = local.parties.firstOrNull { it.id == rp.id } ?: local.parties.firstOrNull { norm(it.name) == norm(rp.name) }
            if (lp == null) {
                if (parties.none { it.id == rp.id || norm(it.name) == norm(rp.name) }) {
                    parties.add(rp); remoteOnly.add("往来对象「${rp.name}」")
                }
                continue
            }
            if (lp.id != rp.id) partyRemap[rp.id] = lp.id
            if (lp.name != rp.name || lp.partyType != rp.partyType || cents(lp.initialReceivable) != cents(rp.initialReceivable) || cents(lp.initialPayable) != cents(rp.initialPayable) || lp.remark != rp.remark) {
                val cid = "party:${lp.id}:${rp.id}"
                candidates.add(MergeCandidate(
                    cid, "PARTY", "MASTER_DIFF", "往来对象「${lp.name}」",
                    "${lp.name}（${lp.partyType}）期初应收 ¥${money(lp.initialReceivable)} 期初应付 ¥${money(lp.initialPayable)}",
                    "${rp.name}（${rp.partyType}）期初应收 ¥${money(rp.initialReceivable)} 期初应付 ¥${money(rp.initialPayable)}",
                    listOf(
                        FieldDiff("名称", lp.name, rp.name),
                        FieldDiff("类型", lp.partyType, rp.partyType),
                        FieldDiff("期初应收", money(lp.initialReceivable), money(rp.initialReceivable)),
                        FieldDiff("期初应付", money(lp.initialPayable), money(rp.initialPayable)),
                        FieldDiff("备注", lp.remark, rp.remark)
                    ),
                    lp.id, rp.id
                ))
                if (decide(cid, "MASTER_DIFF") == MergeChoice.REMOTE) {
                    parties[parties.indexOfFirst { it.id == lp.id }] = lp.copy(
                        name = rp.name, partyType = rp.partyType,
                        initialReceivable = if (rp.partyType == "客户") rp.initialReceivable else 0.0,
                        initialPayable = if (rp.partyType == "店铺") rp.initialPayable else 0.0,
                        remark = rp.remark, status = rp.status
                    )
                }
            }
        }

        val names = Names(modules, categories, accounts, parties)

        // ---------- 流水 ----------
        val txns = local.txns.toMutableList()
        val remoteTxnRemap = mutableMapOf<String, String>()
        val matchedLocal = mutableSetOf<String>()
        val fpPool = mutableMapOf<String, MutableList<String>>()
        local.txns.forEach { t ->
            fpPool.getOrPut(txnFp(t, names)) { mutableListOf() }.add(t.id)
        }
        fun resolveRemoteTxn(
            rt: Txn, mr: Map<String, String>, cr: Map<String, String>, ar: Map<String, String>, pr: Map<String, String>
        ): Txn = rt.copy(
            moduleId = mr[rt.moduleId] ?: rt.moduleId,
            categoryId = cr[rt.categoryId] ?: rt.categoryId,
            accountId = ar[rt.accountId] ?: rt.accountId,
            partyId = rt.partyId?.let { pr[it] ?: it }
        )

        // 双方同 id 的流水先占位，避免被当作“对方独有”重复配对
        remote.txns.forEach { rt ->
            val r = resolveRemoteTxn(rt, moduleRemap, categoryRemap, accountRemap, partyRemap)
            if (local.txns.any { it.id == r.id }) matchedLocal.add(r.id)
        }

        for (rt0 in remote.txns) {
            val r = resolveRemoteTxn(rt0, moduleRemap, categoryRemap, accountRemap, partyRemap)
            val localSameId = local.txns.firstOrNull { it.id == r.id }
            if (localSameId != null) {
                if (!txnContentEq(localSameId, r)) {
                    val cid = "txn:${r.id}"
                    candidates.add(MergeCandidate(
                        cid, "TXN", "SAME_ID_DIFF", "同一笔流水内容不同：${txnLabel(r, names)}",
                        txnLabel(localSameId, names), txnLabel(r, names),
                        txnDiff(localSameId, r, names), localSameId.id, r.id
                    ))
                    when (decide(cid, "SAME_ID_DIFF")) {
                        MergeChoice.LOCAL -> {}
                        MergeChoice.REMOTE -> {
                            val idx = txns.indexOfFirst { it.id == localSameId.id }
                            txns[idx] = r.copy(createdAt = localSameId.createdAt)
                        }
                        MergeChoice.BOTH -> {
                            txns.add(r.copy(id = newId(), createdAt = nowStamp(), updatedAt = nowStamp()))
                            remoteOnly.add("补充流水 ${txnLabel(r, names)}")
                        }
                    }
                }
                continue
            }

            // 规范化指纹相同 → 自动去重（一对一配对）
            val fp = txnFp(r, names)
            val pool = fpPool[fp]
            val keptId = pool?.firstOrNull { it !in matchedLocal }
            if (keptId != null) {
                matchedLocal.add(keptId)
                remoteTxnRemap[r.id] = keptId
                val kept = local.txns.firstOrNull { it.id == keptId }
                autoMerged.add("${txnLabel(r, names)}（与本地 ${kept?.voucherNo ?: "同名流水"} 相同，已合并）")
                // 更新本地那条的 updatedAt 取较新者
                val ki = txns.indexOfFirst { it.id == keptId }
                if (ki >= 0 && r.updatedAt > txns[ki].updatedAt) txns[ki] = txns[ki].copy(updatedAt = r.updatedAt)
                continue
            }

            // 疑似重复
            val sim = local.txns.firstOrNull { lt ->
                lt.id !in matchedLocal && !lt.isDeleted && isSimilar(lt, r, names)
            }
            if (sim != null) {
                val cid = "sim:${sim.id}:${r.id}"
                candidates.add(MergeCandidate(
                    cid, "TXN", "SIMILAR", "疑似重复：${txnLabel(r, names)}",
                    txnLabel(sim, names), txnLabel(r, names),
                    txnDiff(sim, r, names), sim.id, r.id
                ))
                matchedLocal.add(sim.id)
                when (decide(cid, "SIMILAR")) {
                    MergeChoice.LOCAL -> remoteTxnRemap[r.id] = sim.id
                    MergeChoice.REMOTE -> {
                        val idx = txns.indexOfFirst { it.id == sim.id }
                        if (idx >= 0) txns.removeAt(idx)
                        txns.add(r)
                        remoteTxnRemap[sim.id] = r.id
                        remoteTxnRemap[r.id] = r.id
                    }
                    MergeChoice.BOTH -> txns.add(r)
                }
                continue
            }

            // 对方独有
            txns.add(r)
            remoteOnly.add("流水 ${txnLabel(r, names)}")
        }

        // ---------- 附件 ----------
        val attachments = local.attachments.toMutableList()
        val addedFiles = mutableMapOf<String, String>()
        // 本地流水被对方记录替换时，本地附件改挂到替换后的流水 id
        for (i in attachments.indices) {
            val a = attachments[i]
            val newTxnId = remoteTxnRemap[a.transactionId]
            if (newTxnId != null && newTxnId != a.transactionId) attachments[i] = a.copy(transactionId = newTxnId)
        }
        for (ra0 in remote.attachments) {
            val txnId = remoteTxnRemap[ra0.transactionId] ?: ra0.transactionId
            val exists = local.attachments.any { it.id == ra0.id } ||
                local.attachments.any { it.fileName == ra0.fileName && it.fileSize == ra0.fileSize }
            if (exists) continue
            val safe = LedgerStore.sanitizeFileName(ra0.fileName)
            val path = "$attachmentsDir/${ra0.id}_$safe"
            attachments.add(ra0.copy(transactionId = txnId, localPath = path))
            remoteFiles[ra0.id]?.let { addedFiles[ra0.id] = it }
        }

        // ---------- 日志 ----------
        val mergedLogs = (local.logs + remote.logs.filter { it.id !in local.logs.map { l -> l.id }.toSet() })
            .sortedByDescending { it.operatedAt }
            .take(500)
        val logs = if (candidates.isNotEmpty() || autoMerged.isNotEmpty() || remoteOnly.isNotEmpty()) {
            listOf(LogEntry(newId(), "", "MERGE", null, "{\"auto\":${autoMerged.size},\"new\":${remoteOnly.size},\"review\":${candidates.size}}", "本人", nowStamp())) + mergedLogs
        } else mergedLogs

        val state = local.copy(
            accounts = accounts,
            parties = parties,
            txns = txns,
            attachments = attachments,
            logs = logs,
            modules = modules,
            categories = categories
        )
        val summary = "自动合并 ${autoMerged.size} 条，对方独有新增 ${remoteOnly.size} 项，待确认 ${candidates.size} 条"
        return Resolution(state, addedFiles, autoMerged, remoteOnly, candidates, summary)
    }
}
