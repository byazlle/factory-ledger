package com.factory.ledger

import androidx.activity.compose.rememberLauncherForActivityResult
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
    var filter by remember { mutableStateOf("ALL") }

    val all = store.state.parties
    val parties = all.filter { filter == "ALL" || it.partyType == filter }
    val totalRecv = all.sumOf { store.partyReceivable(it) }
    val totalPay = all.sumOf { store.partyPayable(it) }

    Column(Modifier.fillMaxSize().background(AppColors.Bg).padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("往来", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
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
                Text("应收合计", fontSize = 11.sp, color = AppColors.Muted)
                Text("客户欠我方", fontSize = 10.sp, color = AppColors.Muted)
                Spacer(Modifier.height(2.dp))
                Text("¥ ${moneyC(totalRecv)}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Success)
            }
            AppCard(Modifier.weight(1f), padding = 12.dp) {
                Text("应付合计", fontSize = 11.sp, color = AppColors.Muted)
                Text("我方欠店铺", fontSize = 10.sp, color = AppColors.Muted)
                Spacer(Modifier.height(2.dp))
                Text("¥ ${moneyC(totalPay)}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Destructive)
            }
        }
        Spacer(Modifier.height(8.dp))
        AppCard(padding = 10.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("净往来（应收 − 应付）", fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.weight(1f))
                val net = totalRecv - totalPay
                Text(
                    (if (net >= 0) "应收 ¥ " else "应付 ¥ ") + moneyC(kotlin.math.abs(net)),
                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    color = if (net >= 0) AppColors.Success else AppColors.Destructive
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceChip("全部", filter == "ALL") { filter = "ALL" }
            ChoiceChip("客户（应收）", filter == "客户") { filter = "客户" }
            ChoiceChip("店铺（应付）", filter == "店铺") { filter = "店铺" }
        }
        Spacer(Modifier.height(8.dp))

        if (parties.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("暂无往来对象，点右上角「添加对象」", fontSize = 13.sp, color = AppColors.Muted)
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(parties, key = { it.id }) { p ->
                    val bal = store.partyBalance(p)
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
                            IconButton(onClick = {
                                if (store.state.txns.any { it.partyId == p.id && !it.isDeleted }) {
                                    toast(ctx, "该对象有往来流水，不能删除，可编辑改为「停用」")
                                } else {
                                    store.deleteParty(p.id); toast(ctx, "对象已删除")
                                }
                            }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.Delete, "删除", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            if (p.partyType == "客户") {
                                Column {
                                    Text("应收余额（客户欠我方）", fontSize = 11.sp, color = AppColors.Muted)
                                    Text("¥ ${money(bal.receivable)}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Success)
                                }
                                if (bal.payable > 0.005) Column {
                                    Text("预收（我方欠客户）", fontSize = 11.sp, color = AppColors.Muted)
                                    Text("¥ ${money(bal.payable)}", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Destructive)
                                }
                            } else {
                                Column {
                                    Text("应付余额（我方欠店铺）", fontSize = 11.sp, color = AppColors.Muted)
                                    Text("¥ ${money(bal.payable)}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Destructive)
                                }
                                if (bal.receivable > 0.005) Column {
                                    Text("预付/应收（店铺欠我方）", fontSize = 11.sp, color = AppColors.Muted)
                                    Text("¥ ${money(bal.receivable)}", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Success)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        val creditTxt = (if (bal.creditIn > 0.005) " · 赊销挂应收 ¥${money(bal.creditIn)}" else "") +
                                (if (bal.creditOut > 0.005) " · 赊购挂应付 ¥${money(bal.creditOut)}" else "")
                        Text(
                            "期初 ¥${money(bal.initial)} · 已收 ¥${money(bal.inSum)} · 已付 ¥${money(bal.outSum)}$creditTxt",
                            fontSize = 11.sp, color = AppColors.Muted
                        )
                        if (p.remark.isNotBlank()) Text(p.remark, fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.padding(top = 4.dp))
                        val related = store.state.txns.count { !it.isDeleted && it.partyId == p.id }
                        OutlinedButton(
                            onClick = { viewParty = p }, shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) { Text("查看往来明细（$related）", fontSize = 12.sp) }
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
        val bal = store.partyBalance(vp)
        val related = store.state.txns.filter { !it.isDeleted && it.partyId == vp.id }.sortedByDescending { it.txnDate }
        AlertDialog(
            onDismissRequest = { viewParty = null },
            containerColor = AppColors.Card,
            title = { Text("${vp.name} · 往来明细", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        if (vp.partyType == "店铺")
                            "我方欠店铺：应付 ¥${money(bal.payable)}" + (if (bal.receivable > 0.005) "；店铺欠我方 ¥${money(bal.receivable)}" else "")
                        else
                            "客户欠我方：应收 ¥${money(bal.receivable)}" + (if (bal.payable > 0.005) "；我方欠客户（预收）¥${money(bal.payable)}" else ""),
                        fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AppColors.Text
                    )
                    Spacer(Modifier.height(4.dp))
                    val creditTxt2 = (if (bal.creditIn > 0.005) " · 赊销挂应收 ¥${money(bal.creditIn)}" else "") +
                            (if (bal.creditOut > 0.005) " · 赊购挂应付 ¥${money(bal.creditOut)}" else "")
                    Text(
                        "期初 ¥${money(bal.initial)} · 收到对方 ¥${money(bal.inSum)} · 付给对方 ¥${money(bal.outSum)}$creditTxt2",
                        fontSize = 11.sp, color = AppColors.Muted
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("关联流水（${related.size}）", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    if (related.isEmpty()) Text("暂无关联流水。在记一笔或语音草稿里选择「往来对象」即可挂到该对象名下。", fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.padding(top = 4.dp))
                    for (t in related) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            DirectionBadge(t.direction, t.settle())
                            Spacer(Modifier.width(6.dp))
                            Text("${t.txnDate}  ${t.remark.ifBlank { store.moduleName(t.moduleId) }}", fontSize = 12.sp, modifier = Modifier.weight(1f), color = AppColors.Text)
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
                if (type == "客户") {
                    AppField("期初应收（客户已欠我方的钱）", initRecv, { initRecv = it })
                    Text("客户后续回款（记收入并挂该客户）会冲减应收余额；语音说「张三欠我1000未收」直接增加应收。", fontSize = 11.sp, color = AppColors.Muted)
                } else {
                    AppField("期初应付（我方已欠店铺的钱）", initPay, { initPay = it })
                    Text("我方后续付款（记支出并挂该店铺）会冲减应付余额；语音说「我欠老王1500」直接增加应付。", fontSize = 11.sp, color = AppColors.Muted)
                }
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
                        IconButton(onClick = {
                            if (store.state.txns.any { !it.isDeleted && it.accountId == a.id }) toast(ctx, "该账户已有流水，不能删除")
                            else { store.deleteAccount(a.id); toast(ctx, "账户已删除") }
                        }, modifier = Modifier.size(30.dp)) {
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
    embedManager: EmbeddingManager,
    onOpenLogs: () -> Unit,
    onOpenModules: () -> Unit,
    onOpenGuide: () -> Unit,
    onDownloadModel: () -> Unit,
    modelReady: Boolean,
    embedReady: Boolean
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
    val engine = store.speechEngine()
    val downloading = ModelManager.downloading.value
    val percent = ModelManager.percent.value
    val dlStatus = ModelManager.status.value
    val embDownloading = EmbeddingManager.downloading.value
    val embPercent = EmbeddingManager.percent.value
    val embStatus = EmbeddingManager.status.value

    Column(Modifier.fillMaxSize().background(AppColors.Bg).padding(horizontal = 12.dp).verticalScroll(rememberScrollState())) {
        Text("设置", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text, modifier = Modifier.padding(vertical = 10.dp))

        // 语音识别
        AppCard {
            Text("语音识别", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text("选择使用哪个语音引擎记账", fontSize = 12.sp, color = AppColors.Muted)
            Spacer(Modifier.height(8.dp))
            Segment(
                listOf("auto" to "自动", "offline" to "离线语音", "system" to "系统语音"),
                engine,
                {
                    store.setSpeechEngine(it)
                    if (it == "offline" && !modelReady) {
                        toast(ctx, "离线语音包未下载，已开始后台下载")
                        onDownloadModel()
                    }
                }
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when (engine) {
                    "offline" -> "当前：离线语音包（SenseVoice，本地离线，不联网）"
                    "system" -> "当前：系统语音（手机自带识别，部分机型需联网）"
                    else -> "当前：自动（离线语音包已安装就用离线，否则用系统语音）"
                },
                fontSize = 12.sp, color = AppColors.Text
            )
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.Border))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (modelReady) "离线语音包：已安装（约 229MB）" else "离线语音包：未安装（约 229MB）", fontSize = 13.sp, color = AppColors.Text, fontWeight = FontWeight.Medium)
                    Text(
                        if (downloading) dlStatus else "后台下载、不弹窗；断网/退出后再次下载会从已下进度续传。",
                        fontSize = 11.sp, color = AppColors.Muted
                    )
                }
            }
            if (downloading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = percent / 100f,
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                    color = AppColors.Primary,
                    trackColor = AppColors.Secondary
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$percent%", fontSize = 12.sp, color = AppColors.Primary, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { speech.modelManager.cancelDownload() }, shape = RoundedCornerShape(10.dp)) {
                        Text("暂停下载", fontSize = 12.sp)
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onDownloadModel() },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)
                    ) { Text(if (modelReady) "重新下载语音包" else "后台下载 / 继续下载", fontSize = 13.sp) }
                    if (modelReady) {
                        OutlinedButton(
                            onClick = {
                                speech.modelManager.deleteModel()
                                toast(ctx, "离线语音包已删除")
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("删除语音包", fontSize = 13.sp) }
                    }
                }
                if (dlStatus.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(dlStatus, fontSize = 11.sp, color = AppColors.Muted)
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // 语义理解模型（Embedding）
        AppCard {
            Text("语义理解模型（Embedding）", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(
                "bge-base-zh-v1.5（INT8，约 98MB，768 维）：规则没听懂时辅助判断意图/方向，并按语义匹配你自定义的模块和分类。未安装时仅用规则解析。",
                fontSize = 12.sp, color = AppColors.Muted
            )
            Spacer(Modifier.height(6.dp))
            Text(if (embedReady) "语义模型：已安装" else "语义模型：未安装（约 98MB）", fontSize = 13.sp, color = AppColors.Text, fontWeight = FontWeight.Medium)
            if (embDownloading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = embPercent / 100f,
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                    color = AppColors.Primary,
                    trackColor = AppColors.Secondary
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$embPercent%", fontSize = 12.sp, color = AppColors.Primary, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { embedManager.cancelDownload() }, shape = RoundedCornerShape(10.dp)) {
                        Text("暂停下载", fontSize = 12.sp)
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (EmbeddingManager.downloading.value) {
                                toast(ctx, "语义模型正在后台下载，当前 ${EmbeddingManager.percent.value}%")
                            } else {
                                val manifest = embedManager.readManifest()
                                if (manifest == null) toast(ctx, "缺少语义模型清单，无法下载")
                                else {
                                    embedManager.startDownload(manifest)
                                    toast(ctx, "已开始后台下载语义模型，可继续使用其他功能")
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)
                    ) { Text(if (embedReady) "重新下载语义模型" else "后台下载 / 继续下载", fontSize = 13.sp) }
                    if (embedReady) {
                        OutlinedButton(
                            onClick = { embedManager.deleteModel(); toast(ctx, "语义模型已删除") },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("删除模型", fontSize = 13.sp) }
                    }
                }
                if (embStatus.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(embStatus, fontSize = 11.sp, color = AppColors.Muted)
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // 模块与分类
        AppCard(modifier = Modifier.clickable { onOpenModules() }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("模块与分类管理", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Text("自定义模块名称、所属方向（收入/支出/转账）和分类；语音识别会自动匹配", fontSize = 12.sp, color = AppColors.Muted)
                }
                Text("进入 →", fontSize = 13.sp, color = AppColors.Primary)
            }
        }
        Spacer(Modifier.height(10.dp))

        // 访问口令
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

        // 备份
        AppCard {
            Text("数据备份与恢复", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text("当前：账户 ${store.state.accounts.size} · 流水 ${store.state.txns.size} · 往来 ${store.state.parties.size} · 模块 ${store.state.modules.size} · 附件 ${store.state.attachments.size}", fontSize = 12.sp, color = AppColors.Muted)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { backupText = store.exportBackupJson(); exportLauncher.launch("台账备份-${store.today()}.json") }, shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)) { Text("导出备份包", fontSize = 13.sp) }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }, shape = RoundedCornerShape(10.dp)) { Text("从备份恢复", fontSize = 13.sp) }
            }
        }
        Spacer(Modifier.height(10.dp))

        // 使用说明
        AppCard(modifier = Modifier.clickable { onOpenGuide() }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("使用说明 · 往来是什么", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Text("应收/应付怎么算、各页面功能、语音指令示例", fontSize = 12.sp, color = AppColors.Muted)
                }
                Text("查看 →", fontSize = 13.sp, color = AppColors.Primary)
            }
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
        Text("厂区收支台账 · 手机端 v2.2.0", fontSize = 11.sp, color = AppColors.Muted, modifier = Modifier.padding(bottom = 80.dp))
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
