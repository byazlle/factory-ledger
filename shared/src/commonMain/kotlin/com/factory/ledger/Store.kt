package com.factory.ledger

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import okio.ByteString.Companion.encodeUtf8

@Serializable
data class BackupEnvelope(val state: AppState = AppState(), val files: Map<String, String> = emptyMap())

class LedgerStore(private val p: Platform = AppEnv.p) {
    private val attachmentDir = p.filesDir() + "/attachments"

    var state by mutableStateOf(load())
        private set

    init {
        p.mkdirs(attachmentDir)
    }

    private fun statePath(): String = p.filesDir() + "/ledger_state.json"

    private fun normalize(s: AppState): AppState {
        var st = s
        if (st.modules.isEmpty()) st = st.copy(modules = Defs.MODULES)
        if (st.categories.isEmpty()) st = st.copy(categories = Defs.CATEGORIES)
        if (st.accounts.isEmpty() && st.txns.isEmpty()) st = st.copy(accounts = Defs.defaultAccounts())
        return st
    }

    private fun load(): AppState {
        val loaded = try {
            val text = p.readText(statePath())
            if (text.isNullOrBlank()) null else AppJson.decodeFromString<AppState>(text)
        } catch (e: Throwable) {
            null
        }
        if (loaded == null) return AppState(accounts = Defs.defaultAccounts())
        return normalize(loaded)
    }

    private fun save() {
        try {
            p.writeText(statePath(), AppJson.encodeToString(state))
        } catch (e: Throwable) {
        }
    }

    private fun update(block: (AppState) -> AppState) {
        state = block(state)
        save()
    }

    fun today(): String = todayStr()
    fun now(): String = nowStamp()

    // ---------- 账户 ----------
    fun addAccount(a: Account) {
        update { it.copy(accounts = it.accounts + a.copy(id = newId(), createdAt = now())) }
    }

    fun updateAccount(a: Account) {
        update { s -> s.copy(accounts = s.accounts.map { if (it.id == a.id) a else it }) }
    }

    fun deleteAccount(id: String) {
        update { s -> s.copy(accounts = s.accounts.filterNot { it.id == id }) }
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
        val id = moduleId ?: ("m-" + newId().take(8))
        update { s ->
            val exists = s.modules.any { it.id == id }
            val newMods = if (exists) s.modules.map {
                if (it.id == id) it.copy(name = name.trim(), direction = direction) else it
            } else s.modules + ModuleDef(id, name.trim(), direction, "")
            val keptForMod = mutableListOf<CategoryDef>()
            cats.forEach { (cid, cname) ->
                if (cname.isNotBlank()) {
                    val newCatId = if (cid.isNotEmpty()) cid else "c-" + newId().take(8)
                    keptForMod.add(CategoryDef(newCatId, cname.trim(), id, direction))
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
        return prefix + pad3(max + 1)
    }

    fun addTxn(t: Txn): String {
        val id = newId()
        update { s ->
            val v = if (t.voucherNo.isEmpty()) nextVoucher(s.txns, t.txnDate) else t.voucherNo
            val nt = t.copy(id = id, voucherNo = v, createdAt = now(), updatedAt = now())
            s.copy(
                txns = s.txns + nt,
                logs = listOf(LogEntry(newId(), id, "CREATE", null, AppJson.encodeToString(nt), "本人", now())) + s.logs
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
                logs = listOf(LogEntry(newId(), t.id, "UPDATE", old?.let { AppJson.encodeToString(it) }, AppJson.encodeToString(updated), "本人", now())) + s.logs
            )
        }
    }

    fun deleteTxn(id: String) {
        update { s ->
            val old = s.txns.firstOrNull { it.id == id }
            val after = old?.copy(isDeleted = true)
            s.copy(
                txns = s.txns.map { if (it.id == id) it.copy(isDeleted = true, updatedAt = now()) else it },
                logs = listOf(LogEntry(newId(), id, "DELETE", old?.let { AppJson.encodeToString(it) }, after?.let { AppJson.encodeToString(it) }, "本人", now())) + s.logs
            )
        }
    }

    fun restoreTxn(id: String) {
        update { s ->
            val old = s.txns.firstOrNull { it.id == id }
            val after = old?.copy(isDeleted = false)
            s.copy(
                txns = s.txns.map { if (it.id == id) it.copy(isDeleted = false, updatedAt = now()) else it },
                logs = listOf(LogEntry(newId(), id, "RESTORE", old?.let { AppJson.encodeToString(it) }, after?.let { AppJson.encodeToString(it) }, "本人", now())) + s.logs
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
                logs = if (updated != null) listOf(LogEntry(newId(), id, "UPDATE", old?.let { AppJson.encodeToString(it) }, AppJson.encodeToString(updated), "本人", now())) + s.logs else s.logs
            )
        }
    }

    // ---------- 附件 ----------
    fun addAttachment(txnId: String, name: String, mime: String, base64: String): Boolean {
        return try {
            val id = newId()
            val safe = sanitizeFileName(name)
            val outPath = "$attachmentDir/${id}_$safe"
            if (!p.writeBase64(outPath, base64)) return false
            val att = Attachment(
                id = id, transactionId = txnId, fileName = name,
                fileType = mime.ifEmpty { "application/octet-stream" },
                fileSize = p.fileSize(outPath), localPath = outPath, uploadedAt = now()
            )
            update { s -> s.copy(attachments = s.attachments + att) }
            true
        } catch (e: Throwable) {
            false
        }
    }

    fun removeAttachment(id: String) {
        val att = state.attachments.firstOrNull { it.id == id }
        if (att != null) {
            try { p.delete(att.localPath) } catch (e: Throwable) {}
        }
        update { s -> s.copy(attachments = s.attachments.filterNot { it.id == id }) }
    }

    // ---------- 聊天记录 / 草稿 / 设置 ----------
    fun setChat(list: List<ChatMsg>) {
        update { it.copy(chat = list.takeLast(500)) }
    }

    fun appendChat(role: String, text: String, detail: String? = null) {
        update { s ->
            s.copy(chat = (s.chat + ChatMsg(newId(), role, text, p.nowMillis(), detail)).takeLast(500))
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

    /** 用合并结果整体替换账本（局域网合并审核确认后调用） */
    fun replaceState(newState: AppState) {
        state = normalize(newState)
        save()
    }

    /** 把局域网合并带入的附件内容写入本地附件目录 */
    fun writeAttachmentFiles(files: Map<String, String>) {
        if (files.isEmpty()) return
        state.attachments.forEach { a ->
            val b64 = files[a.id]
            if (b64 != null) {
                try { p.writeBase64(a.localPath, b64) } catch (e: Throwable) {}
            }
        }
    }

    // ---------- 计算 ----------
    fun accountBalance(acc: Account): Double {
        var b = acc.initialBalance
        state.txns.filter { !it.isDeleted && it.accountId == acc.id }.forEach {
            if (it.direction == "IN") b += it.amount
            else if (it.direction == "OUT") b -= it.amount
        }
        return b
    }

    fun accountName(id: String): String = state.accounts.firstOrNull { it.id == id }?.name ?: ""

    // ---------- 备份 ----------
    fun exportBackupJson(): String {
        val files = mutableMapOf<String, String>()
        state.attachments.forEach { a ->
            try {
                if (p.exists(a.localPath)) {
                    val b64 = p.readBase64(a.localPath)
                    if (b64 != null) files[a.id] = b64
                }
            } catch (e: Throwable) {
            }
        }
        return AppJson.encodeToString(BackupEnvelope(state, files))
    }

    fun restoreBackupJson(json: String): Boolean {
        return try {
            val env = AppJson.decodeFromString<BackupEnvelope>(json)
            val st = env.state
            if (st.accounts.isEmpty() && st.txns.isEmpty() && st.attachments.isEmpty()) return false
            val newAtts = st.attachments.map { a ->
                val safe = sanitizeFileName(a.fileName)
                val outPath = "$attachmentDir/${a.id}_$safe"
                val b64 = env.files[a.id]
                if (b64 != null) {
                    try { p.writeBase64(outPath, b64) } catch (e: Throwable) {}
                }
                a.copy(localPath = outPath)
            }
            var finalState = st.copy(
                accounts = if (st.accounts.isEmpty()) Defs.defaultAccounts() else st.accounts,
                attachments = newAtts,
                logs = listOf(LogEntry(newId(), "", "IMPORT", null, "{\"restored\":true}", "本人", now())) + st.logs
            )
            finalState = normalize(finalState)
            state = finalState
            save()
            true
        } catch (e: Throwable) {
            false
        }
    }

    companion object {
        fun sha256(text: String): String = text.encodeUtf8().sha256().hex()

        fun sanitizeFileName(name: String): String {
            val sb = StringBuilder()
            for (c in name) {
                val ok = c.isLetterOrDigit() || c == '.' || c == '-' || c == '_'
                sb.append(if (ok) c else '_')
            }
            return sb.toString().ifEmpty { "file" }
        }
    }
}
