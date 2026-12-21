package com.factory.ledger

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------- 往来 ----------------

@Composable
fun PartiesScreen(store: LedgerStore) {
    val ctx = LocalContext.current
    var showForm by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Party?>(null) }
    var viewParty by remember { mutableStateOf<Party?>(null) }

    val parties = store.state.parties
    val totalRecv = parties.sumOf { store.partyReceivable(it) }
    val totalPay = parties.sumOf { store.partyPayable(it) }

    Column(Modifier.fillMaxSize().background(AppColors.Bg).padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("往来台账", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { editing = null; showForm = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)
            ) { Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp)); Text(" 添加对象", fontSize = 13.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppCard(Modifier.weight(1f), padding = 12.dp) {
                Text("应收合计（客户欠我方）", fontSize = 11.sp, color = AppColors.Muted)
                Text("¥ ${moneyC(totalRecv)}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Success)
            }
            AppCard(Modifier.weight(1f), padding = 12.dp) {
                Text("应付合计（我方欠店铺）", fontSize = 11.sp, color = AppColors.Muted)
                Text("¥ ${moneyC(totalPay)}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Destructive)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (parties.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("暂无往来对象，点右上角「添加对象」", fontSize = 13.sp, color = AppColors.Muted)
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(parties, key = { it.id }) { p ->
                    AppCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                            Spacer(Modifier.width(6.dp))
                            Pill(p.partyType, if (p.partyType == "客户") AppColors.InBg else AppColors.OutBg, if (p.partyType == "客户") AppColors.Success else AppColors.Destructive)
                            if (p.status == "停用") Pill("停用", AppColors.Secondary, AppColors.Muted)
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { editing = p; showForm = true }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.Edit, "编辑", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                            }
                            IconButton(onClick = { store.deleteParty(p.id); toast(ctx, "对象已删除") }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.Delete, "删除", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Column {
                                Text("应收余额", fontSize = 11.sp, color = AppColors.Muted)
                                Text("¥ ${money(store.partyReceivable(p))}", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Success)
                            }
                            Column {
                                Text("应付余额", fontSize = 11.sp, color = AppColors.Muted)
                                Text("¥ ${money(store.partyPayable(p))}", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Destructive)
                            }
                        }
                        if (p.remark.isNotBlank()) Text(p.remark, fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.padding(top = 6.dp))
                        val related = store.state.txns.count { !it.isDeleted && it.partyId == p.id }
                        OutlinedButton(
                            onClick = { viewParty = p }, shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) { Text("查看往来流水（$related）", fontSize = 12.sp) }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }

    if (showForm) {
        PartyFormDialog(store, editing, onDismiss = { showForm = false })
    }
    val vp = viewParty
    if (vp != null) {
        val related = store.state.txns.filter { !it.isDeleted && it.partyId == vp.id }.sortedByDescending { it.txnDate }
        AlertDialog(
            onDismissRequest = { viewParty = null },
            containerColor = AppColors.Card,
            title = { Text("${vp.name} 的往来流水", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (related.isEmpty()) Text("暂无关联流水。", fontSize = 13.sp, color = AppColors.Muted)
                    for (t in related) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            DirPill(t.direction)
                            Spacer(Modifier.width(6.dp))
                            Text("${t.txnDate}  ${t.remark.ifBlank { Defs.moduleName(t.moduleId) }}", fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Text)
                            Text("¥${money(t.amount)}", fontSize = 12.sp, color = AppColors.Text)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { viewParty = null }) { Text("关闭") } }
        )
    }
}

@Composable
private fun PartyFormDialog(store: LedgerStore, editing: Party?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var type by remember { mutableStateOf(editing?.partyType ?: "客户") }
    var initRecv by remember { mutableStateOf(editing?.initialReceivable?.let { money(it) } ?: "0") }
    var initPay by remember { mutableStateOf(editing?.initialPayable?.let { money(it) } ?: "0") }
    var remark by remember { mutableStateOf(editing?.remark ?: "") }
    var status by remember { mutableStateOf(editing?.status ?: "启用") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text(if (editing == null) "添加往来对象" else "编辑往来对象", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppField("对象名称", name, { name = it })
                Segment(listOf("客户" to "客户（应收）", "店铺" to "店铺（应付）"), type, { type = it })
                if (type == "客户") AppField("期初应收", initRecv, { initRecv = it })
                else AppField("期初应付", initPay, { initPay = it })
                AppField("备注", remark, { remark = it })
                Segment(listOf("启用" to "启用", "停用" to "停用"), status, { status = it })
                if (error.isNotEmpty()) Text(error, color = AppColors.Destructive, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary),
                onClick = {
                    error = ""
                    if (name.trim().isEmpty()) { error = "请填写对象名称"; return@Button }
                    val r = initRecv.trim().toDoubleOrNull()
                    val p = initPay.trim().toDoubleOrNull()
                    if (r == null || p == null) { error = "期初金额需为数字"; return@Button }
                    val np = Party(
                        id = editing?.id ?: "",
                        name = name.trim(), partyType = type,
                        initialReceivable = if (type == "客户") r else 0.0,
                        initialPayable = if (type == "店铺") p else 0.0,
                        remark = remark.trim(), status = status,
                        createdAt = editing?.createdAt ?: ""
                    )
                    if (editing == null) store.addParty(np) else store.updateParty(np)
                    onDismiss()
                }
            ) { Text("保存", color = Color.White) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ---------------- 账户 ----------------

@Composable
fun AccountsScreen(store: LedgerStore) {
    val ctx = LocalContext.current
    var showForm by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Account?>(null) }

    Column(Modifier.fillMaxSize().background(AppColors.Bg).padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("资金账户", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { editing = null; showForm = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)
            ) { Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp)); Text(" 新增账户", fontSize = 13.sp) }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(store.state.accounts, key = { it.id }) { a ->
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                        Spacer(Modifier.width(6.dp))
                        Pill(a.accountType, AppColors.Secondary, AppColors.Muted)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { editing = a; showForm = true }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.Edit, "编辑", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { store.deleteAccount(a.id); toast(ctx, "账户已删除") }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.Delete, "删除", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Column {
                            Text("期初余额", fontSize = 11.sp, color = AppColors.Muted)
                            Text("¥ ${money(a.initialBalance)}", fontSize = 14.sp, color = AppColors.Text)
                        }
                        Column {
                            Text("当前结余", fontSize = 11.sp, color = AppColors.Muted)
                            Text("¥ ${money(store.accountBalance(a))}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Primary)
                        }
                    }
                    if (a.remark.isNotBlank()) Text(a.remark, fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }

    if (showForm) {
        AccountFormDialog(store, editing, onDismiss = { showForm = false })
    }
}

@Composable
private fun AccountFormDialog(store: LedgerStore, editing: Account?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var type by remember { mutableStateOf(editing?.accountType ?: "银行卡") }
    var initBal by remember { mutableStateOf(editing?.initialBalance?.let { money(it) } ?: "0") }
    var remark by remember { mutableStateOf(editing?.remark ?: "") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text(if (editing == null) "新增账户" else "编辑账户", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppField("账户名称", name, { name = it })
                Picker("账户类型", type, Defs.ACCOUNT_TYPES.map { it to it }, { type = it })
                AppField("期初余额（元）", initBal, { initBal = it })
                AppField("备注", remark, { remark = it })
                Text("已有流水记录，期初余额仅用于调整起算点。", fontSize = 11.sp, color = AppColors.Muted)
                if (error.isNotEmpty()) Text(error, color = AppColors.Destructive, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary),
                onClick = {
                    error = ""
                    if (name.trim().isEmpty()) { error = "请填写账户名称"; return@Button }
                    val b = initBal.trim().toDoubleOrNull()
                    if (b == null) { error = "期初余额需为数字"; return@Button }
                    val na = Account(
                        id = editing?.id ?: "", name = name.trim(), accountType = type,
                        initialBalance = b, remark = remark.trim(), createdAt = editing?.createdAt ?: ""
                    )
                    if (editing == null) store.addAccount(na) else store.updateAccount(na)
                    onDismiss()
                }
            ) { Text("保存", color = Color.White) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ---------------- 设置 ----------------

@Composable
fun SettingsScreen(
    store: LedgerStore,
    speech: SpeechController,
    onOpenLogs: () -> Unit,
    onDownloadModel: () -> Unit,
    modelReady: Boolean
) {
    val ctx = LocalContext.current
    var showPwdDialog by remember { mutableStateOf<String?>(null) } // set / change / close

    var backupText by remember { mutableStateOf("") }
    val exportLauncher = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(backupText.toByteArray(Charsets.UTF_8)) }
                toast(ctx, "备份包已导出")
            } catch (e: Exception) { toast(ctx, "导出失败") }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val ok = store.restoreBackupJson(text)
                toast(ctx, if (ok) "已从备份恢复" else "备份文件无法解析")
            } catch (e: Exception) { toast(ctx, "备份文件无法解析") }
        }
    }

    val hasPwd = store.state.settings.passwordHash != null

    Column(Modifier.fillMaxSize().background(AppColors.Bg).padding(horizontal = 12.dp).verticalScroll(rememberScrollState())) {
        Text("设置与数据维护", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text, modifier = Modifier.padding(vertical = 10.dp))

        AppCard {
            Text("访问口令", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(if (hasPwd) "已开启访问口令保护" else "未设置访问口令", fontSize = 12.sp, color = AppColors.Muted)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasPwd) {
                    Button(onClick = { showPwdDialog = "set" }, shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)) { Text("设置口令", fontSize = 13.sp) }
                } else {
                    OutlinedButton(onClick = { showPwdDialog = "change" }, shape = RoundedCornerShape(10.dp)) { Text("修改口令", fontSize = 13.sp) }
                    OutlinedButton(onClick = { showPwdDialog = "close" }, shape = RoundedCornerShape(10.dp)) { Text("关闭口令", fontSize = 13.sp) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        AppCard {
            Text("数据备份与恢复", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text("当前：账户 ${store.state.accounts.size} · 流水 ${store.state.txns.size} · 往来 ${store.state.parties.size} · 附件 ${store.state.attachments.size}", fontSize = 12.sp, color = AppColors.Muted)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { backupText = store.exportBackupJson(); exportLauncher.launch("台账备份-${store.today()}.json") }, shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)) { Text("导出备份包", fontSize = 13.sp) }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }, shape = RoundedCornerShape(10.dp)) { Text("从备份恢复", fontSize = 13.sp) }
            }
        }
        Spacer(Modifier.height(10.dp))

        AppCard {
            Text("语音识别（双模式）", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(
                if (modelReady) "离线语音包：已就绪（sherpa-onnx + SenseVoice）"
                else "离线语音包：未下载\n未下载时将使用手机系统语音识别；系统不可用时再提示下载离线语音包。",
                fontSize = 12.sp, color = AppColors.Muted
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onDownloadModel, shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)) {
                Text(if (modelReady) "重新下载离线语音包（约 229MB）" else "下载离线语音包（约 229MB）", fontSize = 13.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text("下载时自动测速选择可用镜像并校验文件完整性。", fontSize = 11.sp, color = AppColors.Muted)
        }
        Spacer(Modifier.height(10.dp))

        AppCard(modifier = Modifier.clickable { onOpenLogs() }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("操作日志", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Text("新增 / 修改 / 删除 / 恢复 / 导入记录", fontSize = 12.sp, color = AppColors.Muted)
                }
                Text("查看 →", fontSize = 13.sp, color = AppColors.Primary)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("厂区收支台账 · 手机端 v2.0.0", fontSize = 11.sp, color = AppColors.Muted, modifier = Modifier.padding(bottom = 80.dp))
    }

    val mode = showPwdDialog
    if (mode != null) {
        PasswordDialog(store, mode, onDismiss = { showPwdDialog = null })
    }
}

@Composable
private fun PasswordDialog(store: LedgerStore, mode: String, onDismiss: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var pwd1 by remember { mutableStateOf("") }
    var pwd2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val existing = store.state.settings.passwordHash

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text(when (mode) { "set" -> "设置口令"; "change" -> "修改口令"; else -> "关闭口令" }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mode != "set") AppField("当前口令", current, { current = it })
                if (mode != "close") {
                    AppField("新口令", pwd1, { pwd1 = it })
                    AppField("确认新口令", pwd2, { pwd2 = it })
                }
                if (error.isNotEmpty()) Text(error, color = AppColors.Destructive, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary),
                onClick = {
                    error = ""
                    if (mode != "set" && LedgerStore.sha256(current) != existing) { error = "当前口令不正确"; return@Button }
                    if (mode != "close") {
                        if (pwd1.trim().length < 4) { error = "新口令至少 4 位"; return@Button }
                        if (pwd1 != pwd2) { error = "两次输入的新口令不一致"; return@Button }
                        store.setPassword(LedgerStore.sha256(pwd1.trim()))
                    } else {
                        store.setPassword(null)
                    }
                    onDismiss()
                }
            ) { Text("确定", color = Color.White) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ---------------- 操作日志 ----------------

@Composable
fun LogsScreen(store: LedgerStore, onBack: () -> Unit) {
    var expanded by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(AppColors.Bg).padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", fontSize = 14.sp, color = AppColors.Primary) }
            Text("操作日志", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
        }
        val logs = store.state.logs
        if (logs.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("暂无日志", fontSize = 13.sp, color = AppColors.Muted)
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(logs, key = { it.id }) { l ->
                    AppCard(onClick = { expanded = if (expanded == l.id) null else l.id }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Pill(l.action, AppColors.Secondary, AppColors.Primary)
                            Spacer(Modifier.width(8.dp))
                            Text("操作人：${l.operator}", fontSize = 12.sp, color = AppColors.Muted)
                            Spacer(Modifier.weight(1f))
                            Text(l.operatedAt.replace("T", " "), fontSize = 11.sp, color = AppColors.Muted)
                        }
                        if (l.txnId.isNotBlank()) Text("关联流水：${l.txnId.take(12)}…", fontSize = 11.sp, color = AppColors.Muted, modifier = Modifier.padding(top = 4.dp))
                        if (expanded == l.id) {
                            Spacer(Modifier.height(6.dp))
                            val before = l.before
                            val after = l.after
                            if (before != null) {
                                Text("改动前", fontSize = 11.sp, color = AppColors.Muted)
                                Text(before, fontSize = 10.sp, color = AppColors.Text, modifier = Modifier.background(AppColors.Secondary).padding(6.dp).fillMaxWidth())
                            }
                            if (after != null) {
                                Spacer(Modifier.height(4.dp))
                                Text("改动后", fontSize = 11.sp, color = AppColors.Muted)
                                Text(after, fontSize = 10.sp, color = AppColors.Text, modifier = Modifier.background(AppColors.Secondary).padding(6.dp).fillMaxWidth())
                            }
                        } else {
                            Text("点击查看前后快照", fontSize = 11.sp, color = AppColors.Primary, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }
}
