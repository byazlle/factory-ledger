package com.factory.ledger

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class BackupEnvelope(val state: AppState = AppState(), val files: Map<String, String> = emptyMap())

class LedgerStore(private val context: Context) {
    private val gson = Gson()
    private val file = File(context.filesDir, "ledger_state.json")
    private val attachmentDir = File(context.filesDir, "attachments").apply { mkdirs() }

    var state by mutableStateOf(load())
        private set

    private fun normalize(s: AppState): AppState {
        var st = s
        if (st.accounts == null) st = st.copy(accounts = emptyList())
        if (st.parties == null) st = st.copy(parties = emptyList())
        if (st.txns == null) st = st.copy(txns = emptyList())
        st = st.copy(
            txns = st.txns.map { if (it.settleType == null) it.copy(settleType = "CASH") else it },
            drafts = if (st.drafts == null) emptyList() else st.drafts.map { if (it.settleType == null) it.copy(settleType = "CASH") else it }
        )
        if (st.attachments == null) st = st.copy(attachments = emptyList())
        if (st.logs == null) st = st.copy(logs = emptyList())
        if (st.chat == null) st = st.copy(chat = emptyList())
        if (st.drafts == null) st = st.copy(drafts = emptyList())
        if (st.pending == null) st = st.copy(pending = emptyList())
        if (st.modules.isNullOrEmpty()) st = st.copy(modules = Defs.MODULES)
        if (st.categories.isNullOrEmpty()) st = st.copy(categories = Defs.CATEGORIES)
        if (st.settings == null) st = st.copy(settings = AppSettings())
        if (st.accounts.isEmpty() && st.txns.isEmpty()) st = st.copy(accounts = Defs.defaultAccounts())
        return st
    }

    private fun load(): AppState {
        val loaded = try {
            if (file.exists()) gson.fromJson(file.readText(), AppState::class.java) else null
        } catch (e: Exception) {
            null
        }
        if (loaded == null) return AppState(accounts = Defs.defaultAccounts())
        return normalize(loaded)
    }

    private fun save() {
        try {
            file.writeText(gson.toJson(state))
        } catch (e: Exception) {
        }
    }

    private fun update(block: (AppState) -> AppState) {
        state = block(state)
        save()
    }

    fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    fun now(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).format(Date())
    private fun uid(): String = UUID.randomUUID().toString()

    // ---------- 账户 ----------
    fun addAccount(a: Account) {
        update { it.copy(accounts = it.accounts + a.copy(id = uid(), createdAt = now())) }
    }

    fun updateAccount(a: Account) {
        update { s -> s.copy(accounts = s.accounts.map { if (it.id == a.id) a else it }) }
    }

    fun deleteAccount(id: String) {
        update { s -> s.copy(accounts = s.accounts.filterNot { it.id == id }) }
    }

    // ---------- 往来对象 ----------
    fun addParty(p: Party): String {
        val id = uid()
        update { it.copy(parties = it.parties + p.copy(id = id, createdAt = now())) }
        return id
    }

    fun updateParty(p: Party) {
        update { s -> s.copy(parties = s.parties.map { if (it.id == p.id) p else it }) }
    }

    fun deleteParty(id: String) {
        update { s -> s.copy(parties = s.parties.filterNot { it.id == id }) }
    }

    // ---------- 模块 / 分类（可自定义） ----------
    fun moduleName(id: String): String =
        state.modules.firstOrNull { it.id == id }?.name
            ?: Defs.MODULES.firstOrNull { it.id == id }?.name
            ?: id.ifEmpty { "未分类" }

    fun moduleDirection(id: String): String =
        state.modules.firstOrNull { it.id == id }?.direction
            ?: Defs.MODULES.firstOrNull { it.id == id }?.direction
            ?: "OUT"

    fun categoryName(id: String): String =
        state.categories.firstOrNull { it.id == id }?.name
            ?: Defs.CATEGORIES.firstOrNull { it.id == id }?.name
            ?: ""

    fun moduleCategories(moduleId: String): List<CategoryDef> =
        state.categories.filter { it.moduleId == moduleId }

    fun transferModuleId(): String =
        state.modules.firstOrNull { it.direction == "TRANSFER" }?.id
            ?: Defs.MODULES.firstOrNull { it.direction == "TRANSFER" }?.id
            ?: "m-transfer"

    fun defaultModuleFor(direction: String): String =
        state.modules.firstOrNull { it.direction == direction }?.id
            ?: transferModuleId()

    /** 保存模块（moduleId 为空表示新增）及其分类；分类 id 为空表示新增分类 */
    fun saveModule(moduleId: String?, name: String, direction: String, cats: List<Pair<String, String>>): String {
        val id = moduleId ?: ("m-" + uid().take(8))
        update { s ->
            val exists = s.modules.any { it.id == id }
            val newMods = if (exists) s.modules.map {
                if (it.id == id) it.copy(name = name.trim(), direction = direction) else it
            } else s.modules + ModuleDef(id, name.trim(), direction, "")
            val keptForMod = mutableListOf<CategoryDef>()
            cats.forEach { (cid, cname) ->
                if (cname.isNotBlank()) {
                    val newId = if (cid.isNotEmpty()) cid else "c-" + uid().take(8)
                    keptForMod.add(CategoryDef(newId, cname.trim(), id, direction))
                }
            }
            val keptIds = keptForMod.map { it.id }.toSet()
            val removedIds = s.categories.filter { it.moduleId == id && it.id !in keptIds }.map { it.id }.toSet()
            val newCats = s.categories.filter { it.moduleId != id } + keptForMod
            val newTxns = if (removedIds.isEmpty()) s.txns
            else s.txns.map { if (it.categoryId in removedIds) it.copy(categoryId = "") else it }
            s.copy(modules = newMods, categories = newCats, txns = newTxns)
        }
        return id
    }

    /** 删除模块；若已有流水引用该模块则不允许删除 */
    fun deleteModule(id: String): Boolean {
        if (state.txns.any { it.moduleId == id }) return false
        update { s ->
            s.copy(
                modules = s.modules.filterNot { it.id == id },
                categories = s.categories.filterNot { it.moduleId == id }
            )
        }
        return true
    }

    // ---------- 流水 ----------
    private fun nextVoucher(txns: List<Txn>, date: String): String {
        val prefix = "PZ-" + date.replace("-", "") + "-"
        var max = 0
        txns.forEach { t ->
            if (t.voucherNo.startsWith(prefix)) {
                val n = t.voucherNo.removePrefix(prefix).toIntOrNull() ?: 0
                if (n > max) max = n
            }
        }
        return prefix + String.format(Locale.US, "%03d", max + 1)
    }

    fun addTxn(t: Txn): String {
        val id = uid()
        update { s ->
            val v = if (t.voucherNo.isEmpty()) nextVoucher(s.txns, t.txnDate) else t.voucherNo
            val nt = t.copy(id = id, voucherNo = v, createdAt = now(), updatedAt = now())
            s.copy(
                txns = s.txns + nt,
                logs = listOf(LogEntry(uid(), id, "CREATE", null, gson.toJson(nt), "本人", now())) + s.logs
            )
        }
        return id
    }

    fun updateTxn(t: Txn) {
        update { s ->
            val old = s.txns.firstOrNull { it.id == t.id }
            val updated = t.copy(updatedAt = now())
            s.copy(
                txns = s.txns.map { if (it.id == t.id) updated else it },
                logs = listOf(LogEntry(uid(), t.id, "UPDATE", old?.let { gson.toJson(it) }, gson.toJson(updated), "本人", now())) + s.logs
            )
        }
    }

    fun deleteTxn(id: String) {
        update { s ->
            val old = s.txns.firstOrNull { it.id == id }
            val after = old?.copy(isDeleted = true)
            s.copy(
                txns = s.txns.map { if (it.id == id) it.copy(isDeleted = true, updatedAt = now()) else it },
                logs = listOf(LogEntry(uid(), id, "DELETE", old?.let { gson.toJson(it) }, after?.let { gson.toJson(it) }, "本人", now())) + s.logs
            )
        }
    }

    fun restoreTxn(id: String) {
        update { s ->
            val old = s.txns.firstOrNull { it.id == id }
            val after = old?.copy(isDeleted = false)
            s.copy(
                txns = s.txns.map { if (it.id == id) it.copy(isDeleted = false, updatedAt = now()) else it },
                logs = listOf(LogEntry(uid(), id, "RESTORE", old?.let { gson.toJson(it) }, after?.let { gson.toJson(it) }, "本人", now())) + s.logs
            )
        }
    }

    fun toggleArchive(id: String) {
        update { s -> s.copy(txns = s.txns.map { if (it.id == id) it.copy(archived = !it.archived, updatedAt = now()) else it }) }
    }

    fun saveReconcile(id: String, status: String, note: String) {
        update { s ->
            val old = s.txns.firstOrNull { it.id == id }
            val updated = old?.copy(reconcileStatus = status, reconcileNote = note, updatedAt = now())
            s.copy(
                txns = s.txns.map { if (it.id == id && updated != null) updated else it },
                logs = if (updated != null) listOf(LogEntry(uid(), id, "UPDATE", old?.let { gson.toJson(it) }, gson.toJson(updated), "本人", now())) + s.logs else s.logs
            )
        }
    }

    // ---------- 附件 ----------
    fun addAttachment(txnId: String, uri: Uri, name: String, mime: String): Boolean {
        return try {
            val id = uid()
            val safe = name.replace(Regex("[^\\w.\\-\\u4e00-\\u9fa5]"), "_")
            val out = File(attachmentDir, id + "_" + safe)
            context.contentResolver.openInputStream(uri)?.use { inp ->
                out.outputStream().use { o -> inp.copyTo(o) }
            } ?: return false
            val att = Attachment(
                id = id, transactionId = txnId, fileName = name,
                fileType = mime.ifEmpty { "application/octet-stream" },
                fileSize = out.length(), localPath = out.absolutePath, uploadedAt = now()
            )
            update { s -> s.copy(attachments = s.attachments + att) }
            true
        } catch (e: Exception) {
            false
        }
    }

    fun removeAttachment(id: String) {
        val att = state.attachments.firstOrNull { it.id == id }
        if (att != null) {
            try {
                File(att.localPath).delete()
            } catch (e: Exception) {
            }
        }
        update { s -> s.copy(attachments = s.attachments.filterNot { it.id == id }) }
    }

    // ---------- 聊天记录 / 草稿 / 设置 ----------
    fun setChat(list: List<ChatMsg>) {
        update { it.copy(chat = list.takeLast(500)) }
    }

    fun appendChat(role: String, text: String, detail: String? = null) {
        update { s ->
            s.copy(chat = (s.chat + ChatMsg(uid(), role, text, System.currentTimeMillis(), detail)).takeLast(500))
        }
    }

    fun setDrafts(list: List<DraftItem>) {
        update { it.copy(drafts = list) }
    }

    // ---------- 待确认操作 ----------
    fun addPending(action: PendingAction) {
        update { it.copy(pending = it.pending + action) }
    }

    fun updatePending(action: PendingAction) {
        update { s -> s.copy(pending = s.pending.map { if (it.id == action.id) action else it }) }
    }

    fun removePending(id: String) {
        update { s -> s.copy(pending = s.pending.filterNot { it.id == id }) }
    }

    fun setPassword(hash: String?) {
        update { it.copy(settings = it.settings.copy(passwordHash = hash)) }
    }

    fun setSpeechEngine(engine: String) {
        update { it.copy(settings = it.settings.copy(speechEngine = engine)) }
    }

    fun speechEngine(): String = state.settings.speechEngine ?: "auto"

    // ---------- 计算 ----------
    fun accountBalance(acc: Account): Double {
        var b = acc.initialBalance
        // 赊账挂往来（CREDIT）不走账户，不影响账户余额
        state.txns.filter { !it.isDeleted && it.accountId == acc.id && it.settle() != "CREDIT" }.forEach {
            if (it.direction == "IN") b += it.amount
            else if (it.direction == "OUT") b -= it.amount
        }
        return b
    }

    /**
     * 往来余额（单边净额模型，区分实收实付与赊账挂账）：
     * - 客户（应收 = 对方欠我方）：
     *   net = 期初应收
     *       + 赊账收入(CREDIT IN，赊销/欠我未收)  [欠款增加]
     *       + 实付给客户(CASH OUT，垫付/借出)
     *       − 实收客户款(CASH IN，回款/预收)
     *       − 赊账冲减(CREDIT OUT，销售退回)
     * - 店铺（应付 positive，用 net 负数表示我方欠对方）：
     *   net = 实付店铺(CASH OUT) + 店铺退回(CASH IN) + 赊账冲减(CREDIT IN)
     *       − 赊购挂账(CREDIT OUT，进货未付) − 期初应付
     * net > 0 为应收（对方欠我方），< 0 为应付（我方欠对方）
     */
    fun partyBalance(p: Party): PartyBalance {
        val list = state.txns.filter { !it.isDeleted && it.partyId == p.id }
        val cash = list.filter { it.settle() != "CREDIT" }
        val credit = list.filter { it.settle() == "CREDIT" }
        val inSum = cash.filter { it.direction == "IN" }.sumOf { it.amount }
        val outSum = cash.filter { it.direction == "OUT" }.sumOf { it.amount }
        val creditIn = credit.filter { it.direction == "IN" }.sumOf { it.amount }
        val creditOut = credit.filter { it.direction == "OUT" }.sumOf { it.amount }
        val initial = if (p.partyType == "店铺") p.initialPayable else p.initialReceivable
        val net = if (p.partyType == "店铺") outSum + inSum + creditIn - creditOut - initial
        else initial + outSum - inSum + creditIn - creditOut
        return PartyBalance(
            receivable = if (net > 0) net else 0.0,
            payable = if (net < 0) -net else 0.0,
            net = net, initial = initial, inSum = inSum, outSum = outSum,
            creditIn = creditIn, creditOut = creditOut
        )
    }

    fun partyReceivable(p: Party): Double = partyBalance(p).receivable
    fun partyPayable(p: Party): Double = partyBalance(p).payable

    fun accountName(id: String): String = state.accounts.firstOrNull { it.id == id }?.name ?: ""

    // ---------- 备份 ----------
    fun exportBackupJson(): String {
        val files = mutableMapOf<String, String>()
        state.attachments.forEach { a ->
            try {
                val f = File(a.localPath)
                if (f.exists()) files[a.id] = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
            } catch (e: Exception) {
            }
        }
        return gson.toJson(BackupEnvelope(state, files))
    }

    fun restoreBackupJson(json: String): Boolean {
        return try {
            val env = gson.fromJson(json, BackupEnvelope::class.java) ?: return false
            val st = env.state ?: return false
            if (st.accounts.isEmpty() && st.txns.isEmpty() && st.parties.isEmpty()) return false
            val newAtts = st.attachments.map { a ->
                val safe = a.fileName.replace(Regex("[^\\w.\\-\\u4e00-\\u9fa5]"), "_")
                val out = File(attachmentDir, a.id + "_" + safe)
                val b64 = env.files?.get(a.id)
                if (b64 != null) {
                    try {
                        out.writeBytes(Base64.decode(b64, Base64.NO_WRAP))
                    } catch (e: Exception) {
                    }
                }
                a.copy(localPath = out.absolutePath)
            }
            var finalState = st.copy(
                accounts = if (st.accounts.isEmpty()) Defs.defaultAccounts() else st.accounts,
                attachments = newAtts,
                logs = listOf(LogEntry(uid(), "", "IMPORT", null, "{\"restored\":true}", "本人", now())) + (st.logs ?: emptyList())
            )
            finalState = normalize(finalState)
            state = finalState
            save()
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        fun sha256(text: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            return md.digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }
}
