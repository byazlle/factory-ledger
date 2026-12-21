package com.factory.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ROUTES = listOf(
    "/ledger" to "台账",
    "/reports" to "报表",
    "/parties" to "往来",
    "/accounts" to "账户",
    "/settings" to "设置",
    "/modules" to "模块与分类",
    "/guide" to "使用说明",
    "/logs" to "操作日志",
    "/voice" to "语音记账"
)

private fun navLabelOf(to: String): String = ActionExecutor.navLabel(to)

/** 给聊天详情/卡片用的一行或两行摘要 */
fun describeAction(a: PendingAction, store: LedgerStore): String {
    val p = a.params
    fun txnLine(): String {
        val t = store.state.txns.firstOrNull { it.id == p["txnId"].orEmpty() }
            ?: store.state.txns.firstOrNull { it.voucherNo.equals(p["voucher"].orEmpty(), true) }
        return if (t == null) "凭证号：${p["voucher"].orEmpty().ifEmpty { "未指定" }}" + (if (p["txnId"].orEmpty().isNotEmpty()) "（流水可能已变化）" else "")
        else "凭证号：${t.voucherNo}\n内容：${t.txnDate} ${dirLabel(t.direction)} ¥${money(t.amount)} · ${store.moduleName(t.moduleId)}" +
                (if (t.counterparty.isNotBlank()) " · 往来：${t.counterparty}" else "") +
                (if (t.isDeleted) " · 已删除" else "") +
                (if (t.archived) " · 已归档" else "")
    }
    return when (a.type) {
        ActionTypes.NAVIGATE -> "目标页面：${p["label"].orEmpty().ifEmpty { navLabelOf(p["to"].orEmpty()) }}（${p["to"].orEmpty()}）"
        ActionTypes.QUERY_PARTY -> "往来对象：${p["partyName"].orEmpty().ifEmpty { p["name"].orEmpty() }}"
        ActionTypes.ADD_PARTY -> "对象名称：${p["name"].orEmpty()}\n类型：${p["partyType"].orEmpty()}\n期初金额：¥${p["initial"].orEmpty().ifEmpty { "0" }}\n备注：${p["remark"].orEmpty().ifBlank { "无" }}"
        ActionTypes.ADD_ACCOUNT -> "账户名称：${p["name"].orEmpty()}\n账户类型：${p["accountType"].orEmpty()}\n期初余额：¥${p["initial"].orEmpty().ifEmpty { "0" }}\n备注：${p["remark"].orEmpty().ifBlank { "无" }}"
        ActionTypes.ADD_MODULE -> "模块名称：${p["name"].orEmpty()}\n所属方向：${dirLabel(p["direction"].orEmpty().ifEmpty { "OUT" })}\n分类：${p["categories"].orEmpty().ifBlank { "无" }}"
        ActionTypes.ADD_CATEGORY -> "所属模块：${store.moduleName(p["moduleId"].orEmpty()).ifEmpty { p["moduleName"].orEmpty() }}\n分类名称：${p["categoryName"].orEmpty()}"
        ActionTypes.DELETE_PARTY, ActionTypes.DELETE_ACCOUNT, ActionTypes.DELETE_MODULE -> "删除目标：${p["name"].orEmpty().ifEmpty { "请选择" }}"
        ActionTypes.RECONCILE_TXN -> txnLine() + "\n对账状态：${p["status"].orEmpty()}\n对账说明：${p["note"].orEmpty().ifBlank { "无" }}"
        ActionTypes.DELETE_TXN -> txnLine() + "\n执行后可在台账「已删除」中恢复"
        ActionTypes.RESTORE_TXN -> txnLine()
        ActionTypes.SET_ARCHIVE -> txnLine() + "\n目标状态：${if (p["archived"].orEmpty() != "false") "归档" else "取消归档"}"
        ActionTypes.SET_ENGINE -> "语音引擎：${when (p["engine"].orEmpty()) { "offline" -> "离线语音（SenseVoice）"; "system" -> "系统语音"; else -> "自动" }}"
        ActionTypes.EXPORT_BACKUP -> "确认后将打开系统文件保存界面，保存 JSON 备份包（含附件）"
        else -> a.params.entries.joinToString("\n") { "${it.key}：${it.value}" }
    }
}

/** Picker 的 onSelect 不是最后一个参数，这里包一层让尾随 lambda 正常工作 */
@Composable
private fun Pick(label: String, value: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    Picker(label, value, options, onPick)
}

/** 待确认操作卡片：确认前可展开逐项修改参数 */
@Composable
fun PendingActionCard(
    store: LedgerStore,
    action: PendingAction,
    onUpdate: (PendingAction) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val p = action.params
    fun put(k: String, v: String) = onUpdate(action.copy(params = action.params + (k to v)))
    fun putAll(vararg kv: Pair<String, String>) = onUpdate(action.copy(params = action.params + kv.toMap()))

    val txnOptions = remember(store.state.txns.size, store.state.txns.map { it.updatedAt }.hashCode()) {
        store.state.txns
            .sortedWith(compareByDescending<Txn> { it.isDeleted }.thenByDescending { it.txnDate }.thenByDescending { it.createdAt })
            .take(60)
            .map { t ->
                t.id to ("${t.voucherNo} · ${t.txnDate} · ${dirLabel(t.direction)} ¥${money(t.amount)}" +
                        (if (t.counterparty.isNotBlank()) " · " + t.counterparty else "") +
                        (if (t.isDeleted) " · 已删除" else ""))
            }
    }
    val selectedTxnLabel = store.state.txns.firstOrNull { it.id == p["txnId"].orEmpty() }?.let { t ->
        "${t.voucherNo} · ${t.txnDate} · ${dirLabel(t.direction)} ¥${money(t.amount)}" + (if (t.isDeleted) " · 已删除" else "")
    } ?: p["voucher"].orEmpty().ifEmpty { "请选择流水" }

    AppCard(padding = 0.dp, modifier = Modifier.padding(bottom = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.clip(RoundedCornerShape(6.dp)).background(AppColors.WarningBg).padding(horizontal = 6.dp, vertical = 2.dp)
            ) { Text("待确认", fontSize = 10.sp, color = AppColors.Warning, fontWeight = FontWeight.Medium) }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(action.title, fontSize = 14.sp, color = AppColors.Text, fontWeight = FontWeight.Medium)
                Text(describeAction(action, store).replace("\n", " · "), fontSize = 11.sp, color = AppColors.Muted, maxLines = 2)
            }
            Text(if (expanded) "收起 ▴" else "修改 ▾", fontSize = 12.sp, color = AppColors.Primary)
        }

        if (expanded) {
            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (action.type) {
                    ActionTypes.NAVIGATE -> {
                        val cur = p["to"].orEmpty()
                        Pick("目标页面", p["label"].orEmpty().ifEmpty { navLabelOf(cur) }, ROUTES.map { it.first to it.second }) { to ->
                            putAll("to" to to, "label" to ActionExecutor.navLabel(to))
                        }
                    }
                    ActionTypes.QUERY_PARTY -> {
                        AppField("往来对象名称", p["partyName"].orEmpty().ifEmpty { p["name"].orEmpty() }, {
                            putAll("partyName" to it, "name" to it)
                        })
                    }
                    ActionTypes.ADD_PARTY -> {
                        AppField("对象名称", p["name"].orEmpty(), { put("name", it) })
                        Label("对象类型")
                        Segment(listOf("客户" to "客户（应收）", "店铺" to "店铺（应付）"), p["partyType"].orEmpty().ifEmpty { "客户" }, { put("partyType", it) })
                        AppField("期初金额（元）", p["initial"].orEmpty().ifEmpty { "0" }, { put("initial", it) })
                        AppField("备注", p["remark"].orEmpty(), { put("remark", it) })
                    }
                    ActionTypes.ADD_ACCOUNT -> {
                        AppField("账户名称", p["name"].orEmpty(), { put("name", it) })
                        Pick("账户类型", p["accountType"].orEmpty().ifEmpty { "银行卡" }, Defs.ACCOUNT_TYPES.map { it to it }, { put("accountType", it) })
                        AppField("期初余额（元）", p["initial"].orEmpty().ifEmpty { "0" }, { put("initial", it) })
                        AppField("备注", p["remark"].orEmpty(), { put("remark", it) })
                    }
                    ActionTypes.ADD_MODULE -> {
                        AppField("模块名称", p["name"].orEmpty(), { put("name", it) })
                        Label("所属方向")
                        Segment(Defs.DIRECTIONS, p["direction"].orEmpty().ifEmpty { "OUT" }, { put("direction", it) })
                        AppField("分类（多个用逗号分隔）", p["categories"].orEmpty(), { put("categories", it) }, placeholder = "如：纸箱,胶带")
                    }
                    ActionTypes.ADD_CATEGORY -> {
                        Pick("所属模块", store.state.modules.firstOrNull { it.id == p["moduleId"].orEmpty() }?.name ?: p["moduleName"].orEmpty().ifEmpty { "请选择" },
                            store.state.modules.map { it.id to it.name }) { id ->
                            val m = store.state.modules.firstOrNull { it.id == id }
                            putAll("moduleId" to id, "moduleName" to (m?.name ?: ""))
                        }
                        AppField("分类名称", p["categoryName"].orEmpty(), { put("categoryName", it) })
                    }
                    ActionTypes.DELETE_PARTY -> {
                        Pick("要删除的往来对象", store.state.parties.firstOrNull { it.id == p["partyId"].orEmpty() }?.name ?: p["name"].orEmpty().ifEmpty { "请选择" },
                            store.state.parties.map { it.id to "${it.name}（${it.partyType}）" }) { id ->
                            val x = store.state.parties.firstOrNull { it.id == id }
                            putAll("partyId" to id, "name" to (x?.name ?: ""))
                        }
                    }
                    ActionTypes.DELETE_ACCOUNT -> {
                        Pick("要删除的账户", store.state.accounts.firstOrNull { it.id == p["accountId"].orEmpty() }?.name ?: p["name"].orEmpty().ifEmpty { "请选择" },
                            store.state.accounts.map { it.id to it.name }) { id ->
                            val x = store.state.accounts.firstOrNull { it.id == id }
                            putAll("accountId" to id, "name" to (x?.name ?: ""))
                        }
                    }
                    ActionTypes.DELETE_MODULE -> {
                        Pick("要删除的模块", store.state.modules.firstOrNull { it.id == p["moduleId"].orEmpty() }?.name ?: p["name"].orEmpty().ifEmpty { "请选择" },
                            store.state.modules.map { it.id to "${it.name}（${dirLabel(it.direction)}）" }) { id ->
                            val x = store.state.modules.firstOrNull { it.id == id }
                            putAll("moduleId" to id, "name" to (x?.name ?: ""))
                        }
                    }
                    ActionTypes.DELETE_TXN, ActionTypes.RESTORE_TXN, ActionTypes.SET_ARCHIVE, ActionTypes.RECONCILE_TXN -> {
                        Pick("目标流水", selectedTxnLabel, txnOptions) { id ->
                            val t = store.state.txns.firstOrNull { it.id == id }
                            putAll("txnId" to id, "voucher" to (t?.voucherNo ?: ""))
                        }
                        AppField("凭证号（也可直接改）", p["voucher"].orEmpty(), { putAll("voucher" to it.trim(), "txnId" to "") })
                        if (action.type == ActionTypes.RECONCILE_TXN) {
                            Label("对账状态")
                            Segment(listOf("未对账" to "未对账", "已对账" to "已对账", "有差异" to "有差异"), p["status"].orEmpty().ifEmpty { "已对账" }, { put("status", it) })
                            AppField("对账说明", p["note"].orEmpty(), { put("note", it) }, placeholder = "差异原因（可选）")
                        }
                        if (action.type == ActionTypes.SET_ARCHIVE) {
                            Label("目标状态")
                            Segment(listOf("true" to "归档", "false" to "取消归档"), p["archived"].orEmpty().ifEmpty { "true" }, { put("archived", it) })
                        }
                    }
                    ActionTypes.SET_ENGINE -> {
                        Label("语音引擎")
                        Segment(listOf("auto" to "自动", "offline" to "离线语音", "system" to "系统语音"), p["engine"].orEmpty().ifEmpty { "auto" }, { put("engine", it) })
                    }
                    ActionTypes.EXPORT_BACKUP -> {
                        Text("确认后将打开系统文件保存界面，导出包含全部数据与附件的 JSON 备份包。", fontSize = 12.sp, color = AppColors.Muted)
                    }
                    else -> {
                        for ((k, v) in p) AppField(k, v, { put(k, it) })
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onConfirm, shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) { Text("确认执行", fontSize = 13.sp) }
            OutlinedButton(
                onClick = onCancel, shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) { Text("取消", fontSize = 13.sp) }
            Spacer(Modifier.weight(1f))
            Text("确认前可点「修改」调整", fontSize = 10.sp, color = AppColors.Muted)
        }
    }
}
