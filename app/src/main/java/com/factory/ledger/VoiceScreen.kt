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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.util.UUID

private val SUGGESTIONS = listOf("收到客户货款 2000", "店铺进货 1500", "王某借款 3000", "现金付电费 480")

private fun navName(to: String): String = when (to) {
    "/ledger" -> "台账"; "/parties" -> "往来"; "/accounts" -> "账户"
    "/reports" -> "报表"; "/settings" -> "设置"; else -> to
}

@Composable
fun VoiceScreen(
    store: LedgerStore,
    speech: SpeechController,
    onNavigate: (String) -> Unit,
    onNeedModel: () -> Unit,
    modelReady: Boolean
) {
    val ctx = LocalContext.current
    val drafts = remember { mutableStateListOf<DraftItem>() }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf(0) }
    var manual by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<String?>(null) }

    val chat = store.state.chat

    fun appendChat(role: String, text: String) {
        store.setChat(store.state.chat + ChatMsg(UUID.randomUUID().toString(), role, text, System.currentTimeMillis()))
    }

    fun handleText(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        appendChat("user", text)
        when (val res = VoiceParser.parse(text, store.state.accounts, store.state.parties, store.today())) {
            is ParseResult.Entries -> {
                drafts.addAll(res.entries)
                appendChat("assistant", "识别到 ${res.entries.size} 笔，请在下方核对，确认后入账。")
            }
            is ParseResult.Navigate -> {
                onNavigate(res.to)
                appendChat("assistant", "已进入「${navName(res.to)}」。")
            }
            is ParseResult.AddParty -> {
                if (store.state.parties.any { it.name == res.name }) {
                    appendChat("assistant", "人物「${res.name}」已经存在，可直接挂到流水里。")
                } else {
                    store.addParty(Party(name = res.name, partyType = res.type))
                    appendChat("assistant", "已新增人物：${res.name}（${res.type}）。")
                }
            }
            is ParseResult.AddAccount -> {
                store.addAccount(Account(name = res.name, accountType = VoiceParser.accountTypeOf(res.name)))
                appendChat("assistant", "已新增账户：${res.name}。")
            }
            is ParseResult.QueryParty -> {
                onNavigate("/parties")
                appendChat("assistant", "已在往来里查看「${res.name}」，下面可核对其账目。")
            }
            ParseResult.Empty -> appendChat("assistant", "没识别到金额或指令，可换个说法，或点键盘手动输入。")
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
        val mode = speech.start()
        when (mode) {
            "need_model" -> onNeedModel()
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
            if (d.date.isBlank() || d.date > today || amt == null || amt <= 0 || d.accountId.isBlank()) bad += 1
            else valid.add(d)
        }
        if (valid.isEmpty()) {
            appendChat("assistant", "草稿都不完整：需填日期、金额大于 0、选择账户。")
            return
        }
        var inc = 0.0
        var exp = 0.0
        for (d in valid) {
            val amt = d.amount.trim().toDouble()
            val partyName = d.partyName.trim()
            var partyId: String? = null
            if (partyName.isNotEmpty()) {
                val ex = store.state.parties.firstOrNull { it.name == partyName }
                partyId = ex?.id ?: store.addParty(Party(name = partyName, partyType = d.partyType))
            }
            store.addTxn(
                Txn(
                    txnDate = d.date, direction = d.direction, amount = amt,
                    moduleId = d.moduleId, categoryId = d.categoryId, accountId = d.accountId,
                    partyId = partyId, counterparty = partyName, remark = d.remark, source = "语音"
                )
            )
            if (d.direction == "IN") inc += amt
            if (d.direction == "OUT") exp += amt
        }
        appendChat("assistant", "已入账 ${valid.size} 笔：收入 ¥${moneyC(inc)}，支出 ¥${moneyC(exp)}" + (if (bad > 0) "，$bad 笔未入账" else "") + "。")
        drafts.clear()
    }

    Column(Modifier.fillMaxSize().background(AppColors.Bg)) {
        if (!modelReady) {
            Row(
                Modifier.fillMaxWidth().background(AppColors.Secondary).clickable { onNeedModel() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "离线语音包未下载 · 点击下载（约 229MB）。当前将使用系统语音识别。",
                    fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.weight(1f)
                )
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
            if (chat.isEmpty() && drafts.isEmpty()) {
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
                            Icon(Icons.Default.PlayArrow, null, tint = AppColors.Primary, modifier = Modifier.size(32.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("有什么我能帮你的吗？", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                        Spacer(Modifier.height(6.dp))
                        Text("说一句就能记账，也能新增人物、新增账户、查账目。", fontSize = 13.sp, color = AppColors.Muted)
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

            items(chat, key = { it.id }) { msg ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = if (msg.role == "user") Arrangement.End else Arrangement.Start
                ) {
                    if (msg.role == "user") {
                        Text(
                            msg.text, fontSize = 14.sp, color = Color.White,
                            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(AppColors.Primary)
                                .padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 280.dp)
                        )
                    } else {
                        Text(
                            msg.text, fontSize = 14.sp, color = AppColors.Text,
                            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(AppColors.Card)
                                .border(1.dp, AppColors.Border, RoundedCornerShape(16.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 300.dp)
                        )
                    }
                }
            }

            if (drafts.isNotEmpty()) {
                item {
                    Text(
                        "待入账草稿（${drafts.size}）", fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        color = AppColors.Text, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp)
                    )
                }
                itemsIndexed(drafts, key = { _, d -> d.id }) { idx, d ->
                    val expanded = expandedId == d.id
                    AppCard(padding = 0.dp, modifier = Modifier.padding(bottom = 8.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { expandedId = if (expanded) null else d.id }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DirPill(d.direction)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    d.partyName.ifBlank { Defs.moduleName(d.moduleId) },
                                    fontSize = 14.sp, color = AppColors.Text, maxLines = 1
                                )
                                Text(
                                    "${Defs.moduleName(d.moduleId)} · ${store.accountName(d.accountId)}",
                                    fontSize = 11.sp, color = AppColors.Muted, maxLines = 1
                                )
                            }
                            Text("¥${d.amount}", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                            Spacer(Modifier.width(6.dp))
                            IconButton(onClick = { drafts.removeAt(idx); if (expanded) expandedId = null }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Delete, "删除草稿", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                            }
                        }
                        if (expanded) {
                            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                                Segment(
                                    listOf("IN" to "收入", "OUT" to "支出", "TRANSFER" to "转账"),
                                    d.direction,
                                    { drafts[idx] = d.copy(direction = it, categoryId = "") }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppField("日期", d.date, { drafts[idx] = d.copy(date = it) })
                                Spacer(Modifier.height(8.dp))
                                AppField("金额（元）", d.amount, { drafts[idx] = d.copy(amount = it) })
                                Spacer(Modifier.height(8.dp))
                                Picker(
                                    "资金模块", Defs.moduleName(d.moduleId),
                                    Defs.MODULES.map { it.id to it.name },
                                    { drafts[idx] = d.copy(moduleId = it, categoryId = "") }
                                )
                                Spacer(Modifier.height(8.dp))
                                Picker(
                                    "分类",
                                    Defs.categoryName(d.categoryId).ifEmpty { "无分类" },
                                    listOf("" to "无分类") + Defs.CATEGORIES.filter { it.moduleId == d.moduleId }.map { it.id to it.name },
                                    { drafts[idx] = d.copy(categoryId = it) }
                                )
                                Spacer(Modifier.height(8.dp))
                                Picker(
                                    "账户",
                                    store.state.accounts.firstOrNull { it.id == d.accountId }?.name ?: "请选择",
                                    store.state.accounts.map { it.id to it.name },
                                    { drafts[idx] = d.copy(accountId = it) }
                                )
                                Spacer(Modifier.height(8.dp))
                                AppField("往来对象", d.partyName, { drafts[idx] = d.copy(partyName = it) }, placeholder = "可选")
                                Spacer(Modifier.height(8.dp))
                                AppField("备注 / 说明", d.remark, { drafts[idx] = d.copy(remark = it) }, placeholder = "这笔款项的用途、单号等说明")
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.padding(top = 4.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { confirmAll() }, shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)) {
                            Text("全部确认入账（${drafts.size}）", fontSize = 14.sp)
                        }
                        OutlinedButton(onClick = { drafts.clear() }, shape = RoundedCornerShape(10.dp)) {
                            Text("清空草稿", fontSize = 14.sp)
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(AppColors.Card).padding(horizontal = 10.dp, vertical = 10.dp)) {
            if (recording) {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(AppColors.Destructive))
                    Spacer(Modifier.width(6.dp))
                    Text("正在录音", fontSize = 13.sp, color = AppColors.Destructive, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(8.dp))
                    Text(String.format("%d:%02d", seconds / 60, seconds % 60), fontSize = 13.sp, color = AppColors.Destructive)
                }
            }
            if (manual) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = { manual = false }) {
                        Icon(Icons.Default.PlayArrow, "切回语音", tint = AppColors.Primary)
                    }
                    OutlinedTextField(
                        value = inputText, onValueChange = { inputText = it },
                        placeholder = { Text("输入这笔收支或指令，回车发送", fontSize = 13.sp, color = AppColors.Muted) },
                        singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)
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
                    IconButton(onClick = {
                        store.setChat(emptyList()); drafts.clear()
                    }) {
                        Icon(Icons.Default.Delete, "清空对话", tint = AppColors.Muted)
                    }
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(50))
                            .background(if (recording) AppColors.Destructive else AppColors.Primary)
                            .clickable { toggleRecord() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (recording) "停止  " + String.format("%d:%02d", seconds / 60, seconds % 60) else "点击说话",
                            color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium
                        )
                    }
                    IconButton(onClick = { manual = true }) {
                        Icon(Icons.Default.Add, "手动输入", tint = AppColors.Primary)
                    }
                }
            }
        }
    }
}
