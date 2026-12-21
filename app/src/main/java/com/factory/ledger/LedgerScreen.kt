package com.factory.ledger

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun LedgerScreen(store: LedgerStore, initialTab: Int = 0) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(initialTab) }
    var showForm by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Txn?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialTab) { tab = initialTab }

    Column(Modifier.fillMaxSize().background(AppColors.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("台账", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Spacer(Modifier.width(12.dp))
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).background(AppColors.Secondary).padding(3.dp)
            ) {
                TabPill("流水", tab == 0) { tab = 0 }
                TabPill("报表", tab == 1) { tab = 1 }
            }
            Spacer(Modifier.weight(1f))
            if (tab == 0) {
                Button(
                    onClick = { editing = null; showForm = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("记一笔", fontSize = 13.sp)
                }
            }
        }
        if (tab == 0) LedgerList(store) { id -> detailId = id }
        else ReportTab(store)
    }

    if (showForm) {
        TxnFormDialog(store, editing, onDismiss = { showForm = false })
    }
    val detailTxn = detailId?.let { id -> store.state.txns.firstOrNull { it.id == id } }
    if (detailTxn != null) {
        TxnDetailDialog(store, detailTxn, onDismiss = { detailId = null }, onEdit = { editing = it; showForm = true; detailId = null })
    }
}

@Composable
private fun TabPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (selected) AppColors.Card else Color.Transparent)
            .clickable { onClick() }.padding(horizontal = 14.dp, vertical = 5.dp)
    ) {
        Text(text, fontSize = 13.sp, color = if (selected) AppColors.Text else AppColors.Muted, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
    }
}

@Composable
private fun LedgerList(store: LedgerStore, onOpen: (String) -> Unit) {
    var dirFilter by remember { mutableStateOf("ALL") }
    var status by remember { mutableStateOf("active") }
    var moduleFilter by remember { mutableStateOf("ALL") }
    var keyword by remember { mutableStateOf("") }

    val list = store.state.txns.filter { t ->
        (if (status == "deleted") t.isDeleted else !t.isDeleted) &&
                (dirFilter == "ALL" || t.direction == dirFilter) &&
                (moduleFilter == "ALL" || t.moduleId == moduleFilter) &&
                (keyword.isBlank() || t.counterparty.contains(keyword) || t.remark.contains(keyword) || t.voucherNo.contains(keyword, true))
    }.sortedWith(compareByDescending<Txn> { it.txnDate }.thenByDescending { it.createdAt })

    var income = 0.0
    var expense = 0.0
    list.forEach {
        if (store.moduleDirection(it.moduleId) != "TRANSFER" && it.settle() != "CREDIT") {
            if (it.direction == "IN") income += it.amount
            if (it.direction == "OUT") expense += it.amount
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppCard(Modifier.weight(1f), padding = 12.dp) {
                Text("收入合计", fontSize = 12.sp, color = AppColors.Muted)
                Text("¥ ${moneyC(income)}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Success)
            }
            AppCard(Modifier.weight(1f), padding = 12.dp) {
                Text("支出合计", fontSize = 12.sp, color = AppColors.Muted)
                Text("¥ ${moneyC(expense)}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Destructive)
            }
        }
        Spacer(Modifier.height(8.dp))

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ChoiceChip("全部方向", dirFilter == "ALL") { dirFilter = "ALL" }
            ChoiceChip("收入", dirFilter == "IN") { dirFilter = "IN" }
            ChoiceChip("支出", dirFilter == "OUT") { dirFilter = "OUT" }
            ChoiceChip("转账", dirFilter == "TRANSFER") { dirFilter = "TRANSFER" }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ChoiceChip("全部模块", moduleFilter == "ALL") { moduleFilter = "ALL" }
            for (m in store.state.modules) ChoiceChip(m.name, moduleFilter == m.id) { moduleFilter = m.id }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChoiceChip("有效流水", status == "active") { status = "active" }
            ChoiceChip("已删除", status == "deleted") { status = "deleted" }
            Spacer(Modifier.width(4.dp))
            OutlinedTextField(
                value = keyword, onValueChange = { keyword = it },
                placeholder = { Text("搜索 对象/备注/凭证号", fontSize = 12.sp, color = AppColors.Muted) },
                singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)
            )
        }
        Spacer(Modifier.height(8.dp))

        if (list.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(
                    if (status == "deleted") "已删除的流水会在这里显示，可恢复。" else "点击右上角「记一笔」开始登记收支。",
                    fontSize = 13.sp, color = AppColors.Muted
                )
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.id }) { t ->
                    TxnCard(store, t) { onOpen(t.id) }
                }
                item { Spacer(Modifier.height(70.dp)) }
            }
        }
    }
}

@Composable
private fun TxnCard(store: LedgerStore, t: Txn, onClick: () -> Unit) {
    AppCard(modifier = Modifier, padding = 0.dp, onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            DirectionBadge(t.direction, t.settle())
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(t.counterparty.ifBlank { store.moduleName(t.moduleId) }, fontSize = 14.sp, color = AppColors.Text, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(store.moduleName(t.moduleId), fontSize = 11.sp, color = AppColors.Muted)
                    if (t.categoryId.isNotEmpty()) Text("· ${store.categoryName(t.categoryId)}", fontSize = 11.sp, color = AppColors.Muted)
                    if (t.archived) Pill("已归档", AppColors.Secondary, AppColors.Muted)
                    ReconcilePill(t.reconcileStatus)
                }
                Text(
                    "${t.txnDate}  ${t.voucherNo}" + (if (t.remark.isNotBlank()) "  ${t.remark}" else ""),
                    fontSize = 11.sp, color = AppColors.Muted, maxLines = 1
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                val credit = t.settle() == "CREDIT"
                val sign = if (credit) "" else when (t.direction) { "IN" -> "+"; "OUT" -> "-"; else -> "" }
                Text(
                    "$sign¥${money(t.amount)}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = if (credit) AppColors.Warning else when (t.direction) { "IN" -> AppColors.Success; "OUT" -> AppColors.Destructive; else -> AppColors.Muted }
                )
                Text(if (credit) "挂往来·不动账户" else store.accountName(t.accountId), fontSize = 11.sp, color = AppColors.Muted)
            }
        }
    }
}

@Composable
fun ReconcilePill(status: String) {
    when (status) {
        "已对账" -> Pill("已对账", AppColors.InBg, AppColors.Success)
        "有差异" -> Pill("有差异", Color(0xFFFDF3E1), AppColors.Warning)
        else -> Pill("未对账", AppColors.Secondary, AppColors.Muted)
    }
}

@Composable
private fun TxnFormDialog(store: LedgerStore, editing: Txn?, onDismiss: () -> Unit) {
    var direction by remember { mutableStateOf(editing?.direction ?: "OUT") }
    var settleType by remember { mutableStateOf(editing?.settle() ?: "CASH") }
    var date by remember { mutableStateOf(editing?.txnDate ?: store.today()) }
    var amount by remember { mutableStateOf(editing?.amount?.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() } ?: "") }
    var moduleId by remember { mutableStateOf(editing?.moduleId ?: store.defaultModuleFor("OUT")) }
    var categoryId by remember { mutableStateOf(editing?.categoryId ?: "") }
    var accountId by remember { mutableStateOf(editing?.accountId?.ifBlank { null } ?: store.state.accounts.firstOrNull()?.id ?: "") }
    var toAccountId by remember { mutableStateOf(store.state.accounts.getOrNull(1)?.id ?: "") }
    var partyId by remember { mutableStateOf(editing?.partyId ?: "") }
    var counterparty by remember { mutableStateOf(editing?.counterparty ?: "") }
    var remark by remember { mutableStateOf(editing?.remark ?: "") }
    var error by remember { mutableStateOf("") }

    val isEditing = editing != null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text(if (isEditing) "编辑流水" else "记一笔", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Segment(
                    listOf("IN" to "收入", "OUT" to "支出", "TRANSFER" to "转账"), direction,
                    { newDir ->
                        direction = newDir
                        settleType = "CASH"
                        moduleId = store.defaultModuleFor(newDir)
                        categoryId = ""
                        if (newDir == "TRANSFER" && accountId == toAccountId) {
                            toAccountId = store.state.accounts.firstOrNull { it.id != accountId }?.id ?: ""
                        }
                    }
                )
                if (direction != "TRANSFER") {
                    Label("结算方式")
                    Segment(
                        listOf("CASH" to "实收实付（走账户）", "CREDIT" to "赊账挂往来（不动账户）"),
                        settleType,
                        { settleType = it }
                    )
                }
                AppField("日期（不能晚于今天）", date, { date = it })
                AppField("金额（元）", amount, { amount = it })
                if (direction == "TRANSFER") {
                    Picker("转出账户", store.state.accounts.firstOrNull { it.id == accountId }?.name ?: "请选择",
                        store.state.accounts.map { it.id to it.name }, { accountId = it })
                    Picker("转入账户", store.state.accounts.firstOrNull { it.id == toAccountId }?.name ?: "请选择",
                        store.state.accounts.map { it.id to it.name }, { toAccountId = it })
                } else {
                    Picker("资金模块", store.moduleName(moduleId), store.state.modules.filter { it.direction == direction }.ifEmpty { store.state.modules.filter { it.direction != "TRANSFER" } }.map { it.id to it.name }, { moduleId = it; categoryId = "" })
                    Picker("分类", store.categoryName(categoryId).ifEmpty { "无分类" },
                        listOf("" to "无分类") + store.state.categories.filter { it.moduleId == moduleId }.map { it.id to it.name }, { categoryId = it })
                    if (settleType != "CREDIT") {
                        Picker("资金账户", store.state.accounts.firstOrNull { it.id == accountId }?.name ?: "请选择",
                            store.state.accounts.map { it.id to it.name }, { accountId = it })
                    } else {
                        Text("赊账挂往来：不动账户资金，只增加往来应收/应付。", fontSize = 11.sp, color = AppColors.Muted)
                    }
                    Picker(
                        if (settleType == "CREDIT") "往来对象（必选）" else "往来对象",
                        store.state.parties.firstOrNull { it.id == partyId }?.name ?: if (settleType == "CREDIT") "请选择" else "不挂往来",
                        (if (settleType == "CREDIT") emptyList() else listOf("" to "不挂往来")) + store.state.parties.map { it.id to it.name },
                        { partyId = it }
                    )
                    AppField("对方名称（选填）", counterparty, { counterparty = it })
                }
                AppField("备注 / 说明", remark, { remark = it })
                if (error.isNotEmpty()) Text(error, color = AppColors.Destructive, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary),
                onClick = {
                    val today = store.today()
                    error = ""
                    if (date.isBlank()) { error = "请选择日期"; return@Button }
                    if (date > today) { error = "不允许登记未来日期的单据"; return@Button }
                    val amt = amount.trim().toDoubleOrNull()
                    if (amt == null || amt <= 0) { error = "金额需为大于 0 的数字"; return@Button }
                    if (direction == "TRANSFER") {
                        if (accountId.isBlank() || toAccountId.isBlank()) { error = "请选择转出和转入账户"; return@Button }
                        if (accountId == toAccountId) { error = "转出和转入账户不能相同"; return@Button }
                        if (isEditing) {
                            store.updateTxn(editing!!.copy(txnDate = date, direction = direction, amount = amt, accountId = accountId, remark = remark, settleType = "CASH"))
                        } else {
                            val tid = UUID.randomUUID().toString()
                            store.addTxn(Txn(txnDate = date, direction = "OUT", amount = amt, moduleId = store.transferModuleId(), accountId = accountId, remark = remark, source = "手动", transferId = tid, settleType = "CASH"))
                            store.addTxn(Txn(txnDate = date, direction = "IN", amount = amt, moduleId = store.transferModuleId(), accountId = toAccountId, remark = remark, source = "手动", transferId = tid, settleType = "CASH"))
                        }
                    } else {
                        val credit = settleType == "CREDIT"
                        if (credit && partyId.isBlank() && counterparty.trim().isEmpty()) {
                            error = "赊账挂往来必须选择往来对象（或填写对方名称）"; return@Button
                        }
                        if (!credit && accountId.isBlank()) { error = "请选择账户"; return@Button }
                        if (isEditing) {
                            store.updateTxn(editing!!.copy(
                                txnDate = date, direction = direction, amount = amt, moduleId = moduleId,
                                categoryId = categoryId, accountId = if (credit) "" else accountId,
                                partyId = partyId.ifEmpty { null }, counterparty = counterparty, remark = remark,
                                settleType = settleType
                            ))
                        } else {
                            store.addTxn(Txn(
                                txnDate = date, direction = direction, amount = amt, moduleId = moduleId,
                                categoryId = categoryId, accountId = if (credit) "" else accountId,
                                partyId = partyId.ifEmpty { null }, counterparty = counterparty, remark = remark,
                                source = "手动", settleType = settleType
                            ))
                        }
                    }
                    onDismiss()
                }
            ) { Text(if (isEditing) "保存修改" else "保存流水", color = Color.White) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun TxnDetailDialog(store: LedgerStore, t: Txn, onDismiss: () -> Unit, onEdit: (Txn) -> Unit) {
    val ctx = LocalContext.current
    var reconcile by remember { mutableStateOf(t.reconcileStatus) }
    var note by remember { mutableStateOf(t.reconcileNote) }
    var previewFile by remember { mutableStateOf<Attachment?>(null) }

    val attLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            var name = "附件_${System.currentTimeMillis()}"
            var mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
            try {
                ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) name = c.getString(idx) ?: name
                    }
                }
            } catch (e: Exception) {
            }
            val ok = store.addAttachment(t.id, uri, name, mime)
            toast(ctx, if (ok) "附件已留存" else "附件上传失败")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text("流水详情", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    DirectionBadge(t.direction, t.settle())
                    Text("¥ ${money(t.amount)}", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                    if (t.archived) Pill("已归档", AppColors.Secondary, AppColors.Muted)
                }
                Text("日期：${t.txnDate}", fontSize = 13.sp)
                Text("模块：${store.moduleName(t.moduleId)}", fontSize = 13.sp)
                if (t.categoryId.isNotEmpty()) Text("分类：${store.categoryName(t.categoryId)}", fontSize = 13.sp)
                Text(
                    "结算方式：" + (if (t.settle() == "CREDIT") "赊账挂往来（不动账户，只影响往来余额）" else "实收实付（走账户）"),
                    fontSize = 13.sp
                )
                if (t.settle() != "CREDIT") Text("账户：${store.accountName(t.accountId)}", fontSize = 13.sp)
                if (t.counterparty.isNotBlank()) Text("往来对象：${t.counterparty}", fontSize = 13.sp)
                Text("凭证号：${t.voucherNo}", fontSize = 13.sp)
                if (t.remark.isNotBlank()) Text("备注：${t.remark}", fontSize = 13.sp)
                if (t.reconcileNote.isNotBlank()) Text("对账说明：${t.reconcileNote}", fontSize = 13.sp)

                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!t.isDeleted) {
                        OutlinedButton(onClick = { onEdit(t) }, shape = RoundedCornerShape(10.dp)) { Text("编辑", fontSize = 13.sp) }
                        OutlinedButton(onClick = { store.toggleArchive(t.id); onDismiss() }, shape = RoundedCornerShape(10.dp)) {
                            Text(if (t.archived) "取消归档" else "归档", fontSize = 13.sp)
                        }
                        OutlinedButton(onClick = { store.deleteTxn(t.id); onDismiss() }, shape = RoundedCornerShape(10.dp)) { Text("删除", fontSize = 13.sp, color = AppColors.Destructive) }
                    } else {
                        Button(onClick = { store.restoreTxn(t.id); onDismiss() }, shape = RoundedCornerShape(10.dp)) { Text("恢复", fontSize = 13.sp) }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Label("对账状态")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (s in listOf("未对账", "已对账", "有差异")) {
                        ChoiceChip(s, reconcile == s) { reconcile = s }
                    }
                }
                AppField("差异 / 对账说明", note, { note = it }, placeholder = "差异原因")
                OutlinedButton(
                    onClick = { store.saveReconcile(t.id, reconcile, note); toast(ctx, "对账状态已保存"); onDismiss() },
                    shape = RoundedCornerShape(10.dp)
                ) { Text("保存对账状态", fontSize = 13.sp) }

                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("凭证附件", fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { attLauncher.launch(arrayOf("*/*")) }, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("上传附件", fontSize = 12.sp)
                    }
                }
                val atts = store.state.attachments.filter { it.transactionId == t.id }
                if (atts.isEmpty()) {
                    Text("暂无附件", fontSize = 12.sp, color = AppColors.Muted)
                } else {
                    for (a in atts) {
                        Row(
                            Modifier.fillMaxWidth().border(1.dp, AppColors.Border, RoundedCornerShape(8.dp)).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f).clickable { previewFile = a }) {
                                Text(a.fileName, fontSize = 12.sp, color = AppColors.Text, maxLines = 1)
                                Text("${a.fileSize / 1024} KB · ${a.uploadedAt.take(16).replace("T", " ")}", fontSize = 11.sp, color = AppColors.Muted)
                            }
                            IconButton(onClick = { store.removeAttachment(a.id); toast(ctx, "附件已移除") }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Delete, "删除附件", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )

    val pf = previewFile
    if (pf != null && (pf.fileType.startsWith("image/") || pf.fileName.lowercase().endsWith(".jpg") || pf.fileName.lowercase().endsWith(".png"))) {
        val bmp = remember(pf.id) {
            try { BitmapFactory.decodeFile(pf.localPath) } catch (e: Exception) { null }
        }
        AlertDialog(
            onDismissRequest = { previewFile = null },
            containerColor = AppColors.Card,
            title = { Text(pf.fileName, fontSize = 14.sp) },
            text = {
                if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = pf.fileName, modifier = Modifier.fillMaxWidth())
                else Text("图片无法解码", fontSize = 13.sp)
            },
            confirmButton = { TextButton(onClick = { previewFile = null }) { Text("关闭") } }
        )
    }
}

@Composable
private fun ReportTab(store: LedgerStore) {
    val ctx = LocalContext.current
    var period by remember { mutableStateOf("month") }
    var csvText by remember { mutableStateOf("") }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(csvText.toByteArray(Charsets.UTF_8)) }
                toast(ctx, "CSV 已导出")
            } catch (e: Exception) {
                toast(ctx, "导出失败")
            }
        }
    }

    val today = store.today()
    val startDate: String? = remember(period) {
        val cal = Calendar.getInstance()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        when (period) {
            "week" -> {
                cal.firstDayOfWeek = Calendar.MONDAY
                cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                fmt.format(cal.time)
            }
            "month" -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                fmt.format(cal.time)
            }
            "quarter" -> {
                val m = cal.get(Calendar.MONTH)
                cal.set(Calendar.MONTH, (m / 3) * 3)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                fmt.format(cal.time)
            }
            else -> null
        }
    }

    val list = store.state.txns.filter { t ->
        !t.isDeleted && (startDate == null || t.txnDate >= startDate) && store.moduleDirection(t.moduleId) != "TRANSFER" && t.settle() != "CREDIT"
    }
    val income = list.filter { it.direction == "IN" }.sumOf { it.amount }
    val expense = list.filter { it.direction == "OUT" }.sumOf { it.amount }
    val accounts = store.state.accounts
    val parties = store.state.parties

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceChip("本周", period == "week") { period = "week" }
            ChoiceChip("本月", period == "month") { period = "month" }
            ChoiceChip("本季度", period == "quarter") { period = "quarter" }
            ChoiceChip("全部", period == "all") { period = "all" }
            Spacer(Modifier.width(4.dp))
            ChoiceChip("导出 CSV", false) {
                val sb = StringBuilder()
                sb.append("日期,模块,分类,方向,账户,往来对象,凭证号,备注,金额\n")
                for (t in list.sortedBy { it.txnDate }) {
                    sb.append(listOf(
                        t.txnDate, store.moduleName(t.moduleId), store.categoryName(t.categoryId), dirLabel(t.direction),
                        store.accountName(t.accountId), t.counterparty, t.voucherNo, t.remark, money(t.amount)
                    ).joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" })
                    sb.append("\n")
                }
                csvText = sb.toString()
                csvLauncher.launch("台账报表-$today.csv")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppCard(Modifier.weight(1f), padding = 12.dp) {
                Text("收入合计", fontSize = 12.sp, color = AppColors.Muted)
                Text("¥ ${moneyC(income)}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Success)
            }
            AppCard(Modifier.weight(1f), padding = 12.dp) {
                Text("支出合计", fontSize = 12.sp, color = AppColors.Muted)
                Text("¥ ${moneyC(expense)}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Destructive)
            }
        }
        Spacer(Modifier.height(8.dp))
        AppCard {
            Text("本期净额", fontSize = 12.sp, color = AppColors.Muted)
            Text("¥ ${moneyC(income - expense)}", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
        }
        Spacer(Modifier.height(10.dp))

        AppCard {
            Text("按资金模块", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(6.dp))
            for (m in store.state.modules) {
                val rows = list.filter { it.moduleId == m.id }
                val mi = rows.filter { it.direction == "IN" }.sumOf { it.amount }
                val me = rows.filter { it.direction == "OUT" }.sumOf { it.amount }
                if (rows.isEmpty() && m.direction == "TRANSFER") continue
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(m.name, fontSize = 12.sp, modifier = Modifier.weight(1.2f), color = AppColors.Text)
                    Text(money(mi), fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Success)
                    Text(money(me), fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Destructive)
                    Text(money(mi - me), fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Text)
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Text("模块", fontSize = 11.sp, modifier = Modifier.weight(1.2f), color = AppColors.Muted)
                Text("收入/支出/净额", fontSize = 11.sp, modifier = Modifier.weight(3f), color = AppColors.Muted)
            }
        }
        Spacer(Modifier.height(10.dp))

        AppCard {
            Text("按资金账户", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(6.dp))
            for (a in accounts) {
                val rows = list.filter { it.accountId == a.id }
                val ai = rows.filter { it.direction == "IN" }.sumOf { it.amount }
                val ae = rows.filter { it.direction == "OUT" }.sumOf { it.amount }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(a.name, fontSize = 12.sp, modifier = Modifier.weight(1.2f), color = AppColors.Text)
                    Text(money(ai), fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Success)
                    Text(money(ae), fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Destructive)
                    Text(money(store.accountBalance(a)), fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Text)
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        AppCard {
            Text("按往来对象", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(6.dp))
            if (parties.isEmpty()) Text("暂无往来对象", fontSize = 12.sp, color = AppColors.Muted)
            for (p in parties) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(p.name, fontSize = 12.sp, modifier = Modifier.weight(1.4f), color = AppColors.Text)
                    Text("应收 ${money(store.partyReceivable(p))}", fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Success)
                    Text("应付 ${money(store.partyPayable(p))}", fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Destructive)
                }
            }
        }
        Spacer(Modifier.height(80.dp))
    }
}

fun toast(ctx: android.content.Context, msg: String) {
    android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
}
