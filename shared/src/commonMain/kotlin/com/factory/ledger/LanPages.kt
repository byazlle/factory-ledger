package com.factory.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.serialization.decodeFromString
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一次局域网合并会话：拉取到的对方账本 + 用户的逐条选择 */
class MergeSession(
    val address: String,
    val password: String,
    val sourceLabel: String,
    val plan: MergePlan
) {
    val decisions: SnapshotStateMap<String, MergeChoice> = mutableStateMapOf<String, MergeChoice>().apply {
        plan.candidates.forEach { put(it.id, MergeEngine.defaultChoice(it)) }
    }
}

@Composable
fun LanSyncScreen(
    store: LedgerStore,
    onBack: () -> Unit,
    onStartReview: (MergeSession) -> Unit
) {
    val scope = rememberCoroutineScope()
    var role by remember { mutableStateOf("host") }
    var hostPwd by remember { mutableStateOf("") }
    var hostRunning by remember { mutableStateOf(false) }
    var hostPort by remember { mutableStateOf(-1) }
    var inboxTick by remember { mutableStateOf(0) }
    var ips by remember { mutableStateOf(AppEnv.p.localIps()) }

    var address by remember { mutableStateOf("") }
    var clientPwd by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }

    fun stopHost() {
        AppEnv.p.stopLanServer()
        hostRunning = false
        hostPort = -1
        inboxTick = 0
    }

    DisposableEffect(Unit) {
        onDispose { if (hostRunning) AppEnv.p.stopLanServer() }
    }

    Column(Modifier.fillMaxSize().background(AppColors.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { if (hostRunning) stopHost(); onBack() }) { Text("← 返回", fontSize = 14.sp, color = AppColors.Primary) }
            Text("局域网对账同步", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(
                "同一 WiFi 下，两台设备可以直接对账：一台开启共享并设密码，另一台输入地址和密码拉取账本；相同流水自动合并，冲突和疑似重复进入合并审核页由你逐条确认，不会直接改对方的账。",
                fontSize = 13.sp, color = AppColors.Muted, lineHeight = 20.sp
            )
            Spacer(Modifier.height(12.dp))
            Segment(listOf("host" to "共享本机账本", "client" to "连接局域网账本"), role, { role = it })
            Spacer(Modifier.height(12.dp))

            if (role == "host") {
                AppCard {
                    Text("共享本机账本", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Spacer(Modifier.height(4.dp))
                    Text("开启后本机作为主机，等待对方用密码连接。仅监听局域网，停止共享即关闭。", fontSize = 12.sp, color = AppColors.Muted)
                    Spacer(Modifier.height(12.dp))
                    if (!hostRunning) {
                        AppField("访问密码（至少 4 位，对方连接时要输入）", hostPwd, { hostPwd = it })
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                if (hostPwd.trim().length < 4) { toast("密码至少 4 位"); return@Button }
                                ips = AppEnv.p.localIps()
                                val port = AppEnv.p.startLanServer(hostPwd.trim()) { inboxTick += 1 }
                                if (port < 0) {
                                    toast("当前设备不支持作为主机，请改用「连接局域网账本」")
                                } else {
                                    hostRunning = true
                                    hostPort = port
                                    statusMsg = ""
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        ) { Text("开启共享", fontSize = 14.sp) }
                    } else {
                        Text("共享已开启", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AppColors.Success)
                        Spacer(Modifier.height(8.dp))
                        Text("本机地址（对方在「连接局域网账本」里输入）：", fontSize = 12.sp, color = AppColors.Muted)
                        Spacer(Modifier.height(4.dp))
                        if (ips.isEmpty()) {
                            Text("未获取到局域网地址，请确认已连接 WiFi", fontSize = 13.sp, color = AppColors.Destructive)
                        } else {
                            for (ip in ips) {
                                Box(
                                    Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp))
                                        .background(AppColors.Secondary).padding(horizontal = 12.dp, vertical = 12.dp)
                                ) {
                                    Text("$ip:$hostPort", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text, style = TabularStyle)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("访问密码：${hostPwd.trim()}", fontSize = 13.sp, color = AppColors.Text, style = TabularStyle)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { stopHost(); toast("已停止共享") },
                                shape = RoundedCornerShape(10.dp), modifier = Modifier.heightIn(min = 44.dp)
                            ) { Text("停止共享", fontSize = 13.sp) }
                            Button(
                                onClick = {
                                    val json = AppEnv.p.takeLanInbox()
                                    if (json == null) { toast("暂未收到对方推送的账本"); return@Button }
                                    try {
                                        val env = AppJson.decodeFromString<BackupEnvelope>(json)
                                        val plan = MergeEngine.plan(store.state, env.state, env.files)
                                        onStartReview(MergeSession("本机", "", "收到对方推送的账本", plan))
                                    } catch (e: Throwable) {
                                        toast("收到的账本无法解析")
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary),
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) { Text("审核收到的账本${if (inboxTick > 0) "（$inboxTick）" else ""}", fontSize = 13.sp) }
                        }
                        if (inboxTick > 0) {
                            Spacer(Modifier.height(8.dp))
                            Text("收到对方推送的合并结果，点击「审核收到的账本」查看差异并决定是否应用。", fontSize = 12.sp, color = AppColors.Warning)
                        }
                    }
                }
            } else {
                AppCard {
                    Text("连接局域网账本", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Spacer(Modifier.height(4.dp))
                    Text("输入主机上显示的地址和密码。拉取后只会在本机生成合并预览，确认后才会改动本机账本。", fontSize = 12.sp, color = AppColors.Muted)
                    Spacer(Modifier.height(12.dp))
                    AppField("主机地址（如 192.168.1.23:47821）", address, { address = it }, placeholder = "IP:端口")
                    Spacer(Modifier.height(8.dp))
                    AppField("访问密码", clientPwd, { clientPwd = it })
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            if (busy) return@Button
                            if (address.isBlank()) { toast("请填写主机地址"); return@Button }
                            if (clientPwd.isBlank()) { toast("请填写访问密码"); return@Button }
                            busy = true
                            statusMsg = "正在连接主机…"
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.Default) {
                                        val env = LanClient.pull(AppEnv.p, address, clientPwd.trim())
                                        val plan = MergeEngine.plan(store.state, env.state, env.files)
                                        env to plan
                                    }
                                    busy = false
                                    statusMsg = ""
                                    onStartReview(MergeSession(LanClient.normalizeAddress(address), clientPwd.trim(), "来自 ${LanClient.normalizeAddress(address)} 的账本", result.second))
                                } catch (e: Throwable) {
                                    busy = false
                                    statusMsg = ""
                                    toast(e.message ?: "连接失败")
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    ) { Text(if (busy) "连接中…" else "连接并拉取比对", fontSize = 14.sp) }
                    if (statusMsg.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(statusMsg, fontSize = 12.sp, color = AppColors.Muted)
                    }
                }
            }

            if (hasMergeSnapshot()) {
                Spacer(Modifier.height(12.dp))
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("上次合并的本地快照", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                            Text("误合并时可一键恢复到合并前的账本", fontSize = 12.sp, color = AppColors.Muted)
                        }
                        OutlinedButton(
                            onClick = {
                                val text = AppEnv.p.readText(AppEnv.p.filesDir() + "/last_merge_snapshot.json")
                                if (text != null && store.restoreBackupJson(text)) {
                                    AppEnv.p.delete(AppEnv.p.filesDir() + "/last_merge_snapshot.json")
                                    toast("已恢复到合并前")
                                } else toast("快照无法恢复")
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("撤销上次合并", fontSize = 13.sp) }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            AppCard {
                Text("对账规则", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                Spacer(Modifier.height(8.dp))
                for (line in listOf(
                    "• 同一 id 且内容相同：视为同一笔。",
                    "• 同一 id 但内容不同：进入「冲突」，由你选择保留本地或采用对方。",
                    "• 不同 id 但指纹相同（日期/方向/金额/模块/分类/账户/对方/备注）：自动去重。",
                    "• 同方向同金额、日期相差不超过 2 天且对方名称或模块相同：进入「疑似重复」，由你决定去重还是两条都留。",
                    "• 账户、模块、分类同名会自动合并；同名但期初余额/方向不同进入审核。",
                    "• 访问口令、聊天记录、未入账草稿不同步；附件按内容去重。"
                )) {
                    Text(line, fontSize = 12.sp, color = AppColors.Muted, lineHeight = 19.sp)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

fun hasMergeSnapshot(): Boolean = AppEnv.p.exists(AppEnv.p.filesDir() + "/last_merge_snapshot.json")

private fun pillReason(reason: String): String = when (reason) {
    "SIMILAR" -> "疑似重复"
    "SAME_ID_DIFF" -> "冲突·同 id 不同内容"
    else -> "主数据冲突"
}

private fun kindLabel(kind: String): String = when (kind) {
    "TXN" -> "流水"
    "ACCOUNT" -> "账户"
    "MODULE" -> "模块"
    "CATEGORY" -> "分类"
    else -> kind
}

@Composable
fun MergeReviewScreen(
    session: MergeSession,
    store: LedgerStore,
    onBack: () -> Unit,
    onApplied: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val plan = session.plan
    var expandedId by remember { mutableStateOf<String?>(null) }
    var showAuto by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }

    fun applyMerge(alsoPush: Boolean) {
        if (applying) return
        applying = true
        val attachmentsDir = AppEnv.p.filesDir() + "/attachments"
        val snapshot = store.exportBackupJson()
        val result = MergeEngine.apply(plan, session.decisions.toMap(), attachmentsDir)
        AppEnv.p.writeText(AppEnv.p.filesDir() + "/last_merge_snapshot.json", snapshot)
        store.replaceState(result.state)
        store.writeAttachmentFiles(result.addedFiles)
        if (alsoPush && session.password.isNotEmpty() && session.address != "本机") {
            scope.launch {
                val msg = try {
                    val bundle = store.exportBackupJson()
                    withContext(Dispatchers.Default) {
                        LanClient.push(AppEnv.p, session.address, session.password, bundle)
                    }
                } catch (e: Throwable) {
                    "已应用到本机；回写主机失败：${e.message}"
                }
                applying = false
                onApplied("已应用合并结果（${result.summary}）。$msg")
            }
        } else {
            applying = false
            onApplied("已应用合并结果：${result.summary}")
        }
    }

    Column(Modifier.fillMaxSize().background(AppColors.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回", fontSize = 14.sp, color = AppColors.Primary) }
            Column(Modifier.weight(1f)) {
                Text("合并审核", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                Text(session.sourceLabel, fontSize = 12.sp, color = AppColors.Muted, maxLines = 1)
            }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppCard(Modifier.weight(1f), padding = 12.dp) {
                    Text("自动合并", fontSize = 12.sp, color = AppColors.Muted)
                    Text("${plan.autoMerged.size}", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Success, style = TabularStyle)
                }
                AppCard(Modifier.weight(1f), padding = 12.dp) {
                    Text("对方独有", fontSize = 12.sp, color = AppColors.Muted)
                    Text("${plan.remoteOnly.size}", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Primary, style = TabularStyle)
                }
                AppCard(Modifier.weight(1f), padding = 12.dp) {
                    Text("待确认", fontSize = 12.sp, color = AppColors.Muted)
                    Text("${plan.candidates.size}", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Warning, style = TabularStyle)
                }
            }
            Spacer(Modifier.height(12.dp))

            if (plan.candidates.isEmpty()) {
                AppCard {
                    Text("没有需要你决定的项目", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                    Spacer(Modifier.height(4.dp))
                    Text("相同的流水已自动去重，其余对方独有的记录会直接并入本机账本。点下方「应用合并结果」生效。", fontSize = 12.sp, color = AppColors.Muted, lineHeight = 18.sp)
                }
                Spacer(Modifier.height(12.dp))
            } else {
                Text("待确认（${plan.candidates.size}）", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                Spacer(Modifier.height(8.dp))
                for (c in plan.candidates) {
                    val open = expandedId == c.id
                    val choice = session.decisions[c.id] ?: MergeEngine.defaultChoice(c)
                    AppCard(modifier = Modifier.padding(bottom = 8.dp), padding = 0.dp) {
                        Column(
                            Modifier.fillMaxWidth().clickable { expandedId = if (open) null else c.id }.padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Pill(kindLabel(c.kind), AppColors.Secondary, AppColors.Primary)
                                Spacer(Modifier.width(8.dp))
                                Pill(pillReason(c.reason), if (c.reason == "SIMILAR") AppColors.WarningBg else AppColors.OutBg, if (c.reason == "SIMILAR") AppColors.Warning else AppColors.Destructive)
                                Spacer(Modifier.weight(1f))
                                Text(if (open) "收起 ▴" else "详情 ▾", fontSize = 12.sp, color = AppColors.Primary)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(c.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text, lineHeight = 19.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("本地：${c.localLabel}", fontSize = 12.sp, color = AppColors.Muted, maxLines = 2)
                            Text("对方：${c.remoteLabel}", fontSize = 12.sp, color = AppColors.Muted, maxLines = 2)
                        }
                        if (open) {
                            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                                if (c.fields.isEmpty()) {
                                    Text("两边内容完全一致", fontSize = 12.sp, color = AppColors.Muted)
                                }
                                for (f in c.fields) {
                                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(AppColors.Secondary).padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        Text(f.name, fontSize = 12.sp, color = AppColors.Muted)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Column(Modifier.weight(1f)) {
                                                Text("本地", fontSize = 12.sp, color = AppColors.Muted)
                                                Text(f.local.ifBlank { "（空）" }, fontSize = 13.sp, color = AppColors.Text, style = TabularStyle)
                                            }
                                            Column(Modifier.weight(1f)) {
                                                Text("对方", fontSize = 12.sp, color = AppColors.Muted)
                                                Text(f.remote.ifBlank { "（空）" }, fontSize = 13.sp, color = AppColors.Text, style = TabularStyle)
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                val opts: List<Pair<MergeChoice, String>> = if (c.kind == "TXN") {
                                    if (c.reason == "SIMILAR") listOf(
                                        MergeChoice.LOCAL to "去重·保留本地",
                                        MergeChoice.REMOTE to "去重·采用对方",
                                        MergeChoice.BOTH to "两条都保留"
                                    ) else listOf(
                                        MergeChoice.LOCAL to "保留本地",
                                        MergeChoice.REMOTE to "采用对方",
                                        MergeChoice.BOTH to "两条都保留"
                                    )
                                } else listOf(
                                    MergeChoice.LOCAL to "保留本地",
                                    MergeChoice.REMOTE to "采用对方"
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for ((opt, label) in opts) {
                                        val sel = choice == opt
                                        Box(
                                            Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                                .background(if (sel) AppColors.Primary else AppColors.Card)
                                                .border(1.dp, if (sel) AppColors.Primary else AppColors.Border, RoundedCornerShape(10.dp))
                                                .clickable { session.decisions[c.id] = opt }.padding(horizontal = 8.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(label, fontSize = 12.sp, color = if (sel) Color.White else AppColors.Text, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

            if (plan.autoMerged.isNotEmpty()) {
                AppCard(onClick = { showAuto = !showAuto }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("已自动合并（${plan.autoMerged.size}）", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                            Text("指纹相同的流水视为同一笔，不会重复入账", fontSize = 12.sp, color = AppColors.Muted)
                        }
                        Text(if (showAuto) "收起 ▴" else "展开 ▾", fontSize = 12.sp, color = AppColors.Primary)
                    }
                    if (showAuto) {
                        Spacer(Modifier.height(8.dp))
                        for (l in plan.autoMerged) {
                            Text("• $l", fontSize = 12.sp, color = AppColors.Muted, lineHeight = 18.sp)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (plan.remoteOnly.isNotEmpty()) {
                AppCard(onClick = { showNew = !showNew }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("对方独有、将直接并入（${plan.remoteOnly.size}）", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                            Text("本机没有的记录，会新增到本机账本", fontSize = 12.sp, color = AppColors.Muted)
                        }
                        Text(if (showNew) "收起 ▴" else "展开 ▾", fontSize = 12.sp, color = AppColors.Primary)
                    }
                    if (showNew) {
                        Spacer(Modifier.height(8.dp))
                        for (l in plan.remoteOnly.take(60)) {
                            Text("• $l", fontSize = 12.sp, color = AppColors.Muted, lineHeight = 18.sp)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }

        Column(Modifier.fillMaxWidth().background(AppColors.Card).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { applyMerge(false) },
                    enabled = !applying,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                ) { Text("应用合并结果", fontSize = 14.sp) }
                if (session.password.isNotEmpty() && session.address != "本机") {
                    OutlinedButton(
                        onClick = { applyMerge(true) },
                        enabled = !applying,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                    ) { Text("应用并回写主机", fontSize = 14.sp) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("应用前会自动保存本机快照，可在局域网页「撤销上次合并」。回写后需对方在主机上审核确认才会生效。", fontSize = 12.sp, color = AppColors.Muted, lineHeight = 16.sp)
        }
    }
}
