package com.factory.ledger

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------- 账户 ----------------

@Composable
fun AccountsScreen(store: LedgerStore) {
    var showForm by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Account?>(null) }

    Column(Modifier.fillMaxSize().background(AppColors.Bg).padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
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
                        Text(a.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                        Spacer(Modifier.width(8.dp))
                        Pill(a.accountType, AppColors.Secondary, AppColors.Muted)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { editing = a; showForm = true }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Edit, "编辑", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = {
                            if (store.state.txns.any { !it.isDeleted && it.accountId == a.id }) toast("该账户已有流水，不能删除")
                            else { store.deleteAccount(a.id); toast("账户已删除") }
                        }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Delete, "删除", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column {
                            Text("期初余额", fontSize = 12.sp, color = AppColors.Muted)
                            Text("¥ ${money(a.initialBalance)}", fontSize = 14.sp, color = AppColors.Text)
                        }
                        Column {
                            Text("当前结余", fontSize = 12.sp, color = AppColors.Muted)
                            Text("¥ ${money(store.accountBalance(a))}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Primary)
                        }
                    }
                    if (a.remark.isNotBlank()) Text(a.remark, fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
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
        shape = RoundedCornerShape(16.dp),
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text(if (editing == null) "新增账户" else "编辑账户", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppField("账户名称", name, { name = it })
                Picker("账户类型", type, Defs.ACCOUNT_TYPES.map { it to it }, { type = it })
                AppField("期初余额（元）", initBal, { initBal = it })
                AppField("备注", remark, { remark = it })
                Text("已有流水记录，期初余额仅用于调整起算点。", fontSize = 12.sp, color = AppColors.Muted)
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
    onOpenLan: () -> Unit,
    onOpenGuide: () -> Unit,
    onDownloadModel: () -> Unit,
    modelReady: Boolean,
    embedReady: Boolean
) {
    var showPwdDialog by remember { mutableStateOf<String?>(null) } // set / change / close

    fun exportBackup() {
        val json = store.exportBackupJson()
        AppEnv.p.saveFile("台账备份-${store.today()}.json", "application/json", b64EncodeText(json)) { ok ->
            toast(if (ok) "备份包已导出" else "导出失败")
        }
    }

    fun importBackup() {
        AppEnv.p.pickFile { f ->
            if (f != null) {
                val text = b64DecodeText(f.base64) ?: ""
                val ok = store.restoreBackupJson(text)
                toast(if (ok) "已从备份恢复" else "备份文件无法解析")
            }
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
        Text("设置", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text, modifier = Modifier.padding(vertical = 12.dp))

        // 语音识别
        AppCard {
            Text("语音识别", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text("选择使用哪个语音引擎记账", fontSize = 12.sp, color = AppColors.Muted)
            Spacer(Modifier.height(8.dp))
            Segment(
                listOf("auto" to "自动", "offline" to "离线语音", "system" to "系统语音"),
                engine,
                {
                    store.setSpeechEngine(it)
                    if (it == "offline" && !modelReady) {
                        toast("离线语音包未下载，已开始后台下载")
                        onDownloadModel()
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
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
                        fontSize = 12.sp, color = AppColors.Muted
                    )
                }
            }
            if (downloading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = percent / 100f,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(6.dp)),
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
                                toast("离线语音包已删除")
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("删除语音包", fontSize = 13.sp) }
                    }
                }
                if (dlStatus.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(dlStatus, fontSize = 12.sp, color = AppColors.Muted)
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // 语义理解模型（Embedding）
        AppCard {
            Text("语义理解模型（Embedding）", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(
                "bge-base-zh-v1.5（INT8，约 98MB，768 维）：规则没听懂时辅助判断意图/方向，并按语义匹配你自定义的模块和分类。未安装时仅用规则解析。",
                fontSize = 12.sp, color = AppColors.Muted
            )
            Spacer(Modifier.height(8.dp))
            Text(if (embedReady) "语义模型：已安装" else "语义模型：未安装（约 98MB）", fontSize = 13.sp, color = AppColors.Text, fontWeight = FontWeight.Medium)
            if (embDownloading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = embPercent / 100f,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(6.dp)),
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
                                toast("语义模型正在后台下载，当前 ${EmbeddingManager.percent.value}%")
                            } else {
                                val manifest = embedManager.readManifest()
                                if (manifest == null) toast("缺少语义模型清单，无法下载")
                                else {
                                    embedManager.startDownload(manifest)
                                    toast("已开始后台下载语义模型，可继续使用其他功能")
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)
                    ) { Text(if (embedReady) "重新下载语义模型" else "后台下载 / 继续下载", fontSize = 13.sp) }
                    if (embedReady) {
                        OutlinedButton(
                            onClick = { embedManager.deleteModel(); toast("语义模型已删除") },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("删除模型", fontSize = 13.sp) }
                    }
                }
                if (embStatus.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(embStatus, fontSize = 12.sp, color = AppColors.Muted)
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // 模块与分类
        AppCard(modifier = Modifier.clickable { onOpenModules() }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("模块与分类管理", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Text("自定义模块名称、所属方向（收入/支出/转账）和分类；语音识别会自动匹配", fontSize = 12.sp, color = AppColors.Muted)
                }
                Text("进入 →", fontSize = 13.sp, color = AppColors.Primary)
            }
        }
        Spacer(Modifier.height(12.dp))

        // 访问口令
        AppCard {
            Text("访问口令", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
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
        Spacer(Modifier.height(12.dp))

        // 备份
        AppCard {
            Text("数据备份与恢复", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text("当前：账户 ${store.state.accounts.size} · 流水 ${store.state.txns.size} · 模块 ${store.state.modules.size} · 分类 ${store.state.categories.size} · 附件 ${store.state.attachments.size}", fontSize = 12.sp, color = AppColors.Muted)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { exportBackup() }, shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)) { Text("导出备份包", fontSize = 13.sp) }
                OutlinedButton(onClick = { importBackup() }, shape = RoundedCornerShape(10.dp)) { Text("从备份恢复", fontSize = 13.sp) }
            }
        }
        Spacer(Modifier.height(12.dp))

        // 局域网对账同步
        AppCard(modifier = Modifier.clickable { onOpenLan() }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("局域网对账同步", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Text("同一 WiFi 下与另一台设备互通账本：设密码连接、相同流水自动合并、疑似重复逐条确认", fontSize = 12.sp, color = AppColors.Muted)
                }
                Text("进入 →", fontSize = 13.sp, color = AppColors.Primary)
            }
        }
        Spacer(Modifier.height(12.dp))

        // 使用说明
        AppCard(modifier = Modifier.clickable { onOpenGuide() }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("使用说明（完整手册）", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Text("语音怎么说话、各页面功能、局域网对账、备份与常见问题", fontSize = 12.sp, color = AppColors.Muted)
                }
                Text("查看 →", fontSize = 13.sp, color = AppColors.Primary)
            }
        }
        Spacer(Modifier.height(12.dp))

        AppCard(modifier = Modifier.clickable { onOpenLogs() }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("操作日志", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Text("新增 / 修改 / 删除 / 恢复 / 导入记录", fontSize = 12.sp, color = AppColors.Muted)
                }
                Text("查看 →", fontSize = 13.sp, color = AppColors.Primary)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("厂区收支台账 · 多端 v3.0.0（${AppEnv.p.name}）", fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.padding(bottom = 32.dp))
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
        shape = RoundedCornerShape(16.dp),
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
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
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
                            Text(l.operatedAt.replace("T", " "), fontSize = 12.sp, color = AppColors.Muted)
                        }
                        if (l.txnId.isNotBlank()) Text("关联流水：${l.txnId.take(12)}…", fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.padding(top = 4.dp))
                        if (expanded == l.id) {
                            Spacer(Modifier.height(8.dp))
                            val before = l.before
                            val after = l.after
                            if (before != null) {
                                Text("改动前", fontSize = 12.sp, color = AppColors.Muted)
                                Text(before, fontSize = 12.sp, color = AppColors.Text, modifier = Modifier.background(AppColors.Secondary).padding(8.dp).fillMaxWidth())
                            }
                            if (after != null) {
                                Spacer(Modifier.height(4.dp))
                                Text("改动后", fontSize = 12.sp, color = AppColors.Muted)
                                Text(after, fontSize = 12.sp, color = AppColors.Text, modifier = Modifier.background(AppColors.Secondary).padding(8.dp).fillMaxWidth())
                            }
                        } else {
                            Text("点击查看前后快照", fontSize = 12.sp, color = AppColors.Primary, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                item { Spacer(Modifier.height(32.dp)) }
            }
        }
    }
}
