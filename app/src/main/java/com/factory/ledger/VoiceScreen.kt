package com.factory.ledger

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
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
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

private val SUGGESTIONS = listOf("收到客户货款 2000", "张三欠我 1000 未收", "我欠老王 1500", "现金付电费 480")

private fun navName(to: String): String = when (to) {
    "/ledger" -> "台账"; "/parties" -> "往来"; "/accounts" -> "账户"
    "/reports" -> "报表"; "/settings" -> "设置"; else -> to
}

private fun dayKey(at: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(at))
private fun timeOfDay(at: Long): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(at))

private fun friendlyDay(key: String): String {
    val today = dayKey(System.currentTimeMillis())
    val cal = Calendar.getInstance(); cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterday = dayKey(cal.timeInMillis)
    val parts = key.split("-")
    val md = if (parts.size == 3) "${parts[1]}月${parts[2]}日" else key
    return when (key) {
        today -> "今天 · $md"
        yesterday -> "昨天 · $md"
        else -> {
            val y = if (parts.size == 3) parts[0] + "年" else ""
            "$y$md"
        }
    }
}

@Composable
private fun DayDivider(label: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(AppColors.Secondary)
                .padding(horizontal = 12.dp, vertical = 3.dp)
        ) {
            Text(label, fontSize = 11.sp, color = AppColors.Muted)
        }
    }
}

@Composable
fun VoiceScreen(
    store: LedgerStore,
    speech: SpeechController,
    semantic: SemanticEngine,
    embedReady: Boolean,
    onNavigate: (String) -> Unit,
    onDownload: () -> Unit,
    modelReady: Boolean
) {
    val ctx = LocalContext.current
    val drafts = remember { mutableStateListOf<DraftItem>() }
    LaunchedEffect(Unit) {
        drafts.clear()
        drafts.addAll(store.state.drafts)
    }
    fun syncDrafts() { store.setDrafts(drafts.toList()) }

    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf(0) }
    var manual by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var expandedMsg by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var showEngineDialog by remember { mutableStateOf(false) }
    var confirmClearChat by remember { mutableStateOf(false) }
    var backupText by remember { mutableStateOf("") }
    val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(backupText.toByteArray(Charsets.UTF_8)) }
                toast(ctx, "备份包已导出")
            } catch (e: Exception) { toast(ctx, "导出失败") }
        }
    }

    val chat = store.state.chat
    val engine = store.speechEngine()
    val downloading = ModelManager.downloading.value
    val dlPercent = ModelManager.percent.value
    val dlStatus = ModelManager.status.value

    val engineLabel = when (engine) {
        "offline" -> if (modelReady) "离线语音" else "离线(未装)"
        "system" -> "系统语音"
        else -> if (modelReady) "自动·离线" else "自动·系统"
    }
    val engineDesc = when (engine) {
        "offline" -> "使用已下载的离线语音包（SenseVoice，不联网）"
        "system" -> "使用手机系统语音识别（部分机型需联网）"
        else -> "离线语音包已安装时优先用离线，否则用系统语音"
    }

    fun draftDirLabel(d: DraftItem): String =
        if (d.settle() == "CREDIT") (if (d.direction == "OUT") "挂应付" else "挂应收") else dirLabel(d.direction)

    fun entriesDetail(entries: List<DraftItem>): String =
        entries.mapIndexed { i, d ->
            val party = if (d.partyName.isNotBlank()) " · 往来：${d.partyName}" else ""
            val acc = if (d.settle() == "CREDIT") "不涉及账户" else store.accountName(d.accountId)
            "${i + 1}. ${draftDirLabel(d)} ¥${d.amount} · ${store.moduleName(d.moduleId)}" +
                    (if (d.categoryId.isNotBlank()) "/${store.categoryName(d.categoryId)}" else "") +
                    " · $acc$party"
        }.joinToString("\n")

    fun handleText(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        store.appendChat("user", text)
        val advisor: SemanticAdvisor? = if (embedReady) semantic else null
        val res = VoiceParser.parse(
            text, store.state.accounts, store.state.parties, store.today(),
            store.state.modules, store.state.categories, store.state.txns, advisor
        )
        when (res) {
            is ParseResult.Entries -> {
                drafts.addAll(res.entries)
                syncDrafts()
                store.appendChat(
                    "assistant",
                    "识别到 ${res.entries.size} 笔，请在下方逐笔核对，确认后入账。",
                    entriesDetail(res.entries)
                )
            }
            is ParseResult.Action -> {
                store.addPending(res.action)
                store.appendChat(
                    "assistant",
                    "已生成待确认操作「${res.action.title}」，请核对/修改后点「确认执行」。",
                    describeAction(res.action, store)
                )
            }
            ParseResult.Empty -> {
                val navRoute = if (embedReady) semantic.adviseNavigate(text) else null
                if (navRoute != null) {
                    val a = VoiceParser.navigateAction(navRoute)
                    store.addPending(a)
                    store.appendChat(
                        "assistant",
                        "我理解你想去「${ActionExecutor.navLabel(navRoute)}」，已生成待确认操作，请确认。",
                        describeAction(a, store)
                    )
                } else {
                    store.appendChat("assistant", "没识别到金额或可执行的操作，可换个说法，或点＋用键盘输入。")
                }
            }
        }
    }

    val handleRef = rememberUpdatedState<(String) -> Unit> { handleText(it) }

    DisposableEffect(Unit) {
        speech.onResult = { text, _ ->
            recording = false
            if (text != null) handleRef.value(text)
        }
        speech.onError = { msg ->
            recording = false
            toast(ctx, msg)
        }
        onDispose {
            speech.onResult = null
            speech.onError = null
        }
    }

    LaunchedEffect(recording) {
        if (recording) {
            seconds = 0
            while (recording) {
                delay(1000)
                seconds += 1
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) toast(ctx, "需要麦克风权限才能语音记账")
    }

    fun toggleRecord() {
        if (recording) {
            speech.stop()
            recording = false
            return
        }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val mode = speech.start(engine)
        when (mode) {
            "need_model" -> {
                if (engine == "offline") toast(ctx, "离线语音包未下载，已开始后台下载；可先切换为系统语音")
                else toast(ctx, "语音识别不可用，已开始后台下载离线语音包")
                onDownload()
            }
            "system_unavailable" -> toast(ctx, "手机系统语音识别不可用，请切换为离线语音包并后台下载")
            "none" -> toast(ctx, "语音识别不可用")
            else -> recording = true
        }
    }

    fun confirmAll() {
        val today = store.today()
        val valid = mutableListOf<DraftItem>()
        var bad = 0
        for (d in drafts) {
            val amt = d.amount.trim().toDoubleOrNull()
            val credit = d.settle() == "CREDIT"
            val ok = d.date.isNotBlank() && d.date <= today && amt != null && amt > 0 &&
                    (if (credit) d.partyName.isNotBlank() else d.accountId.isNotBlank())
            if (!ok) bad += 1 else valid.add(d)
        }
        if (valid.isEmpty()) {
            store.appendChat("assistant", "草稿都不完整：需填日期、金额大于 0；实收实付要选账户，赊账挂往来要填往来对象。")
            return
        }
        var inc = 0.0
        var exp = 0.0
        var creditRecv = 0.0
        var creditPay = 0.0
        val detailLines = mutableListOf<String>()
        for (d in valid) {
            val amt = d.amount.trim().toDouble()
            val partyName = d.partyName.trim()
            var partyId: String? = null
            if (partyName.isNotEmpty()) {
                val ex = store.state.parties.firstOrNull { it.name == partyName }
                partyId = ex?.id ?: store.addParty(Party(name = partyName, partyType = d.partyType))
            }
            val credit = d.settle() == "CREDIT"
            store.addTxn(
                Txn(
                    txnDate = d.date, direction = d.direction, amount = amt,
                    moduleId = d.moduleId, categoryId = d.categoryId,
                    accountId = if (credit) "" else d.accountId,
                    partyId = partyId, counterparty = partyName, remark = d.remark, source = "语音",
                    settleType = d.settle()
                )
            )
            if (credit) {
                if (d.direction == "OUT") creditPay += amt else creditRecv += amt
            } else {
                if (d.direction == "IN") inc += amt
                if (d.direction == "OUT") exp += amt
            }
            val accTxt = if (credit) "不涉及账户" else store.accountName(d.accountId)
            detailLines.add(
                "${detailLines.size + 1}. ${d.date} ${draftDirLabel(d)} ¥${money(amt)} · ${store.moduleName(d.moduleId)}" +
                        (if (d.categoryId.isNotBlank()) "/${store.categoryName(d.categoryId)}" else "") +
                        " · $accTxt" +
                        (if (partyName.isNotEmpty()) " · 往来：$partyName" else "") +
                        (if (d.remark.isNotBlank()) " · 备注：${d.remark}" else "")
            )
        }
        val summary = mutableListOf("现金收入 ¥${moneyC(inc)}", "现金支出 ¥${moneyC(exp)}")
        if (creditRecv > 0) summary.add("挂应收 ¥${moneyC(creditRecv)}")
        if (creditPay > 0) summary.add("挂应付 ¥${moneyC(creditPay)}")
        store.appendChat(
            "assistant",
            "已入账 ${valid.size} 笔：" + summary.joinToString("，") + (if (bad > 0) "，$bad 笔未入账" else "") + "。",
            detailLines.joinToString("\n")
        )
        drafts.clear()
        syncDrafts()
    }

    fun confirmAction(a: PendingAction) {
        if (a.type == ActionTypes.EXPORT_BACKUP) {
            backupText = store.exportBackupJson()
            store.removePending(a.id)
            exportBackupLauncher.launch("台账备份-${store.today()}.json")
            store.appendChat("assistant", "已打开系统保存界面，请选择备份文件保存位置。")
            return
        }
        val msg = ActionExecutor.execute(store, a)
        store.removePending(a.id)
        store.appendChat("assistant", msg)
        when (a.type) {
            ActionTypes.NAVIGATE -> onNavigate(a.params["to"].orEmpty())
            ActionTypes.QUERY_PARTY -> onNavigate("/parties")
            ActionTypes.SET_ENGINE -> {
                val eng = a.params["engine"].orEmpty()
                if (eng == "offline" && !modelReady) {
                    toast(ctx, "离线语音包未下载，已开始后台下载")
                    onDownload()
                }
            }
        }
    }

    if (showHistory) {
        ChatHistoryView(store, onBack = { showHistory = false })
        return
    }

    Column(Modifier.fillMaxSize().background(AppColors.Bg)) {
        // ---------- 顶部标题栏 ----------
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("语音记账", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                Text("说一句就能记账 · 历史记录自动按日期保存", fontSize = 11.sp, color = AppColors.Muted)
            }
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(AppColors.Card)
                    .border(1.dp, AppColors.Border, RoundedCornerShape(50))
                    .clickable { showEngineDialog = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(engineLabel, fontSize = 12.sp, color = AppColors.Primary, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(AppColors.Card)
                    .border(1.dp, AppColors.Border, RoundedCornerShape(50))
                    .clickable { showHistory = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("记录${if (chat.isNotEmpty()) " ${chat.size}" else ""}", fontSize = 12.sp, color = AppColors.Text)
            }
        }

        // ---------- 语音包下载状态条（不弹窗，后台进行） ----------
        if (downloading) {
            Column(
                Modifier.fillMaxWidth().background(AppColors.Secondary)
                    .clickable { onDownload() }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("离线语音包后台下载中 $dlPercent%", fontSize = 12.sp, color = AppColors.Primary, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("后台运行中", fontSize = 11.sp, color = AppColors.Muted)
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = dlPercent / 100f,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                    color = AppColors.Primary,
                    trackColor = AppColors.Card
                )
            }
        } else if (!modelReady && engine != "system") {
            Row(
                Modifier.fillMaxWidth().background(AppColors.Secondary)
                    .clickable { onDownload() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "离线语音包未下载（约 229MB）· 点击后台下载，可断开/续传",
                    fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.weight(1f)
                )
            }
        }

        // ---------- 聊天区 ----------
        val listState = rememberLazyListState()
        val grouped = chat.groupBy { dayKey(it.at) }
        LaunchedEffect(chat.size, drafts.size, store.state.pending.size) {
            delay(80)
            val cnt = listState.layoutInfo.totalItemsCount
            if (cnt > 0) listState.animateScrollToItem(cnt - 1)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)
        ) {
            if (chat.isEmpty() && drafts.isEmpty() && store.state.pending.isEmpty()) {
                item {
                    Column(
                        Modifier.fillParentMaxSize().padding(bottom = 80.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFFE8EFEC)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("记", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Primary)
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("有什么我能帮你的吗？", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                        Spacer(Modifier.height(6.dp))
                        Text("记账、赊账、建对象、改模块、对账、查报表都能说；所有操作先确认再执行。", fontSize = 13.sp, color = AppColors.Muted)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (s in SUGGESTIONS.take(2)) {
                                ChoiceChip(s, false, onClick = { handleText(s) })
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (s in SUGGESTIONS.drop(2)) {
                                ChoiceChip(s, false, onClick = { handleText(s) })
                            }
                        }
                    }
                }
            }

            for ((day, msgs) in grouped) {
                item(key = "day-$day") { DayDivider(friendlyDay(day)) }
                items(msgs, key = { it.id }) { msg ->
                    val expanded = expandedMsg == msg.id
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalAlignment = if (msg.role == "user") Alignment.End else Alignment.Start
                    ) {
                        if (msg.role == "user") {
                            Box(
                                Modifier.clip(RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp))
                                    .background(AppColors.Primary)
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(msg.text, fontSize = 14.sp, color = Color.White, modifier = Modifier.widthIn(max = 270.dp))
                            }
                        } else {
                            Column(
                                Modifier.clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                                    .background(AppColors.Card)
                                    .border(1.dp, AppColors.Border, RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                                    .clickable(enabled = !msg.detail.isNullOrBlank()) { expandedMsg = if (expanded) null else msg.id }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .widthIn(max = 300.dp)
                            ) {
                                Text(msg.text, fontSize = 14.sp, color = AppColors.Text)
                                if (!msg.detail.isNullOrBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        if (expanded) "收起详情 ▴" else "查看详情 ▾",
                                        fontSize = 11.sp, color = AppColors.Primary, fontWeight = FontWeight.Medium
                                    )
                                    if (expanded) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            msg.detail ?: "",
                                            fontSize = 12.sp, color = AppColors.Text, lineHeight = 18.sp,
                                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                                .background(AppColors.Secondary).padding(8.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(timeOfDay(msg.at), fontSize = 10.sp, color = AppColors.Muted)
                    }
                }
            }

            val pendingList = store.state.pending
            if (pendingList.isNotEmpty()) {
                item(key = "pending-title") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "待确认操作（${pendingList.size}）", fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            color = AppColors.Text, modifier = Modifier.weight(1f)
                        )
                        Text("确认前可修改，不会自动执行", fontSize = 11.sp, color = AppColors.Muted)
                    }
                }
                items(pendingList, key = { it.id }) { a ->
                    PendingActionCard(
                        store = store,
                        action = a,
                        onUpdate = { store.updatePending(it) },
                        onConfirm = { confirmAction(a) },
                        onCancel = {
                            store.removePending(a.id)
                            store.appendChat("assistant", "已取消操作：${a.title}")
                        }
                    )
                }
            }

            if (drafts.isNotEmpty()) {
                item(key = "draft-title") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "待入账草稿（${drafts.size}）", fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            color = AppColors.Text, modifier = Modifier.weight(1f)
                        )
                        Text("点卡片可修改", fontSize = 11.sp, color = AppColors.Muted)
                    }
                }
                itemsIndexed(drafts, key = { _, d -> d.id }) { idx, d ->
                    val expanded = expandedId == d.id
                    AppCard(padding = 0.dp, modifier = Modifier.padding(bottom = 8.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { expandedId = if (expanded) null else d.id }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DirectionBadge(d.direction, d.settle())
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    d.partyName.ifBlank { store.moduleName(d.moduleId) },
                                    fontSize = 14.sp, color = AppColors.Text, maxLines = 1
                                )
                                Text(
                                    "${store.moduleName(d.moduleId)} · " +
                                            (if (d.settle() == "CREDIT") "不涉及账户" else store.accountName(d.accountId)) +
                                            " · ${d.date}",
                                    fontSize = 11.sp, color = AppColors.Muted, maxLines = 1
                                )
                            }
                            Text("¥${d.amount}", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                            Spacer(Modifier.width(6.dp))
                            IconButton(onClick = {
                                drafts.removeAt(idx); syncDrafts(); if (expanded) expandedId = null
                            }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Delete, "删除草稿", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                            }
                        }
                        if (expanded) {
                            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                                Segment(
                                    listOf("IN" to "收入", "OUT" to "支出", "TRANSFER" to "转账"),
                                    d.direction,
                                    {
                                        drafts[idx] = d.copy(
                                            direction = it,
                                            categoryId = "",
                                            moduleId = store.defaultModuleFor(it),
                                            settleType = "CASH",
                                            accountId = if (it == "TRANSFER") d.accountId else d.accountId.ifEmpty { store.state.accounts.firstOrNull()?.id ?: "" }
                                        ); syncDrafts()
                                    }
                                )
                                if (d.direction != "TRANSFER") {
                                    Spacer(Modifier.height(8.dp))
                                    Segment(
                                        listOf("CASH" to "实收实付（走账户）", "CREDIT" to "赊账挂往来（不动账户）"),
                                        d.settle(),
                                        {
                                            drafts[idx] = d.copy(
                                                settleType = it,
                                                accountId = if (it == "CREDIT") "" else d.accountId.ifEmpty { store.state.accounts.firstOrNull()?.id ?: "" }
                                            ); syncDrafts()
                                        }
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                AppField("日期", d.date, { drafts[idx] = d.copy(date = it); syncDrafts() })
                                Spacer(Modifier.height(8.dp))
                                AppField("金额（元）", d.amount, { drafts[idx] = d.copy(amount = it); syncDrafts() })
                                Spacer(Modifier.height(8.dp))
                                val moduleOptions = store.state.modules.filter { it.direction == d.direction }
                                    .ifEmpty { store.state.modules.filter { it.direction != "TRANSFER" } }
                                Picker(
                                    "资金模块", store.moduleName(d.moduleId),
                                    moduleOptions.map { it.id to it.name },
                                    { drafts[idx] = d.copy(moduleId = it, categoryId = ""); syncDrafts() }
                                )
                                Spacer(Modifier.height(8.dp))
                                Picker(
                                    "分类",
                                    store.categoryName(d.categoryId).ifEmpty { "无分类" },
                                    listOf("" to "无分类") + store.state.categories.filter { it.moduleId == d.moduleId }.map { it.id to it.name },
                                    { drafts[idx] = d.copy(categoryId = it); syncDrafts() }
                                )
                                Spacer(Modifier.height(8.dp))
                                if (d.direction == "TRANSFER" || d.settle() != "CREDIT") {
                                    Picker(
                                        "账户",
                                        store.state.accounts.firstOrNull { it.id == d.accountId }?.name ?: "请选择",
                                        store.state.accounts.map { it.id to it.name },
                                        { drafts[idx] = d.copy(accountId = it); syncDrafts() }
                                    )
                                } else {
                                    Text("赊账挂往来：不动账户资金，只增加往来应收/应付。", fontSize = 11.sp, color = AppColors.Muted)
                                }
                                Spacer(Modifier.height(8.dp))
                                AppField("往来对象", d.partyName, { drafts[idx] = d.copy(partyName = it); syncDrafts() }, placeholder = "可选，填客户或店铺名称")
                                Spacer(Modifier.height(8.dp))
                                AppField("备注 / 说明", d.remark, { drafts[idx] = d.copy(remark = it); syncDrafts() }, placeholder = "这笔款项的用途、单号等说明")
                            }
                        }
                    }
                }
                item(key = "draft-actions") {
                    Row(Modifier.padding(top = 4.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { confirmAll() }, shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)) {
                            Text("全部确认入账（${drafts.size}）", fontSize = 14.sp)
                        }
                        OutlinedButton(onClick = { drafts.clear(); syncDrafts() }, shape = RoundedCornerShape(10.dp)) {
                            Text("清空草稿", fontSize = 14.sp)
                        }
                    }
                }
            }
        }

        // ---------- 底部输入区 ----------
        Column(Modifier.fillMaxWidth().background(AppColors.Card).padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (recording) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(AppColors.Destructive))
                    Spacer(Modifier.width(6.dp))
                    Text("正在录音", fontSize = 13.sp, color = AppColors.Destructive, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(8.dp))
                    Text(String.format("%d:%02d", seconds / 60, seconds % 60), fontSize = 13.sp, color = AppColors.Destructive)
                }
            }
            if (manual) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { manual = false }) { Text("语音", fontSize = 13.sp, color = AppColors.Primary) }
                    OutlinedTextField(
                        value = inputText, onValueChange = { inputText = it },
                        placeholder = { Text("输入收支或指令，如：收客户货款2000", fontSize = 13.sp, color = AppColors.Muted) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp)
                    )
                    IconButton(onClick = {
                        if (inputText.isNotBlank()) {
                            handleText(inputText); inputText = ""
                        }
                    }) {
                        Icon(Icons.Default.Edit, "发送", tint = AppColors.Primary)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(AppColors.Secondary)
                            .clickable { confirmClearChat = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Delete, "清空对话", tint = AppColors.Muted, modifier = Modifier.size(18.dp))
                    }
                    Box(
                        Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(50))
                            .background(if (recording) AppColors.Destructive else AppColors.Primary)
                            .clickable { toggleRecord() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (recording) "停止录音  " + String.format("%d:%02d", seconds / 60, seconds % 60) else "点击说话",
                            color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium
                        )
                    }
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(AppColors.Secondary)
                            .clickable { manual = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Add, "键盘输入", tint = AppColors.Primary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }

    if (showEngineDialog) {
        AlertDialog(
            onDismissRequest = { showEngineDialog = false },
            containerColor = AppColors.Card,
            title = { Text("选择语音识别引擎", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((id, title, desc) in listOf(
                        Triple("auto", "自动（推荐）", "离线语音包已安装时优先离线，否则用系统语音"),
                        Triple("offline", "离线语音包（SenseVoice）", "本地识别、不联网；需先下载约 229MB 语音包"),
                        Triple("system", "系统语音", "用手机自带语音识别，部分机型需要联网")
                    )) {
                        val sel = engine == id
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(if (sel) AppColors.InBg else AppColors.Card)
                                .border(1.dp, if (sel) AppColors.Primary else AppColors.Border, RoundedCornerShape(10.dp))
                                .clickable {
                                    store.setSpeechEngine(id)
                                    showEngineDialog = false
                                    if (id == "offline" && !modelReady) {
                                        toast(ctx, "离线语音包还未下载，已开始后台下载")
                                        onDownload()
                                    } else toast(ctx, "语音引擎已切换为：$title")
                                }
                                .padding(10.dp)
                        ) {
                            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (sel) AppColors.Primary else AppColors.Text)
                            Text(desc, fontSize = 11.sp, color = AppColors.Muted)
                        }
                    }
                    Text(
                        if (modelReady) "当前离线语音包：已安装" else "当前离线语音包：未安装（约 229MB）",
                        fontSize = 11.sp, color = AppColors.Muted
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showEngineDialog = false }) { Text("关闭") } }
        )
    }

    if (confirmClearChat) {
        AlertDialog(
            onDismissRequest = { confirmClearChat = false },
            containerColor = AppColors.Card,
            title = { Text("清空聊天记录？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("将清空全部 ${chat.size} 条聊天记录和当前草稿，已入账的流水不受影响。", fontSize = 13.sp, color = AppColors.Text) },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Destructive),
                    onClick = {
                        store.setChat(emptyList()); drafts.clear(); syncDrafts()
                        store.state.pending.forEach { p -> store.removePending(p.id) }
                        confirmClearChat = false
                    }
                ) { Text("清空", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { confirmClearChat = false }) { Text("取消") } }
        )
    }
}

/** 聊天记录：按日期收纳，点开某一天可看当天全部对话与详情 */
@Composable
private fun ChatHistoryView(store: LedgerStore, onBack: () -> Unit) {
    val chat = store.state.chat
    val grouped = chat.groupBy { dayKey(it.at) }.toList().sortedByDescending { it.first }
    var openDay by remember { mutableStateOf<String?>(null) }
    var expandedMsg by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(AppColors.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回", fontSize = 14.sp, color = AppColors.Primary) }
            Text("聊天记录", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Spacer(Modifier.weight(1f))
            if (chat.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) { Text("清空", fontSize = 13.sp, color = AppColors.Destructive) }
            }
        }
        if (grouped.isEmpty()) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("还没有聊天记录", fontSize = 14.sp, color = AppColors.Muted)
                Spacer(Modifier.height(4.dp))
                Text("回到语音记账说一句，记录会按日期自动收纳在这里。", fontSize = 12.sp, color = AppColors.Muted)
            }
        } else {
            LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(grouped, key = { it.first }) { (day, msgs) ->
                    val open = openDay == day
                    AppCard(padding = 0.dp, onClick = { openDay = if (open) null else day }) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(friendlyDay(day), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                                Text(
                                    "${msgs.size} 条 · 最后 ${timeOfDay(msgs.last().at)} · ${msgs.last().text.take(18)}",
                                    fontSize = 11.sp, color = AppColors.Muted, maxLines = 1
                                )
                            }
                            Text(if (open) "收起 ▴" else "展开 ▾", fontSize = 12.sp, color = AppColors.Primary)
                        }
                        if (open) {
                            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                                for (msg in msgs) {
                                    val isUser = msg.role == "user"
                                    val exp = expandedMsg == msg.id
                                    Column(
                                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                                    ) {
                                        if (isUser) {
                                            Box(
                                                Modifier.clip(RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp))
                                                    .background(AppColors.Primary)
                                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                            ) {
                                                Text(msg.text, fontSize = 13.sp, color = Color.White, modifier = Modifier.widthIn(max = 260.dp))
                                            }
                                        } else {
                                            Column(
                                                Modifier.clip(RoundedCornerShape(14.dp, 14.dp, 14.dp, 4.dp))
                                                    .background(AppColors.Card)
                                                    .border(1.dp, AppColors.Border, RoundedCornerShape(14.dp, 14.dp, 14.dp, 4.dp))
                                                    .clickable(enabled = !msg.detail.isNullOrBlank()) {
                                                        expandedMsg = if (exp) null else msg.id
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                                    .widthIn(max = 290.dp)
                                            ) {
                                                Text(msg.text, fontSize = 13.sp, color = AppColors.Text)
                                                if (!msg.detail.isNullOrBlank()) {
                                                    Spacer(Modifier.height(3.dp))
                                                    Text(if (exp) "收起详情 ▴" else "查看详情 ▾", fontSize = 11.sp, color = AppColors.Primary)
                                                    if (exp) {
                                                        Spacer(Modifier.height(4.dp))
                                                        Text(
                                                            msg.detail ?: "", fontSize = 12.sp, color = AppColors.Text, lineHeight = 18.sp,
                                                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                                                .background(AppColors.Secondary).padding(8.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Text(timeOfDay(msg.at), fontSize = 10.sp, color = AppColors.Muted)
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = AppColors.Card,
            title = { Text("清空聊天记录？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("将清空全部 ${chat.size} 条聊天记录，已入账的流水不受影响。", fontSize = 13.sp, color = AppColors.Text) },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Destructive),
                    onClick = { store.setChat(emptyList()); openDay = null; confirmClear = false }
                ) { Text("清空", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } }
        )
    }
}
