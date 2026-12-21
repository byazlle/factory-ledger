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

@Composable
fun ModulesScreen(store: LedgerStore, onBack: () -> Unit) {
    var editing by remember { mutableStateOf<ModuleDef?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ModuleDef?>(null) }

    Column(Modifier.fillMaxSize().background(AppColors.Bg).padding(horizontal = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回", fontSize = 14.sp, color = AppColors.Primary) }
            Text("模块与分类", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { editing = null; showForm = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)
            ) { Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp)); Text(" 新增模块", fontSize = 13.sp) }
        }

        Text(
            "模块用于区分钱的用途：名称、方向（收入/支出/转账）都可自定义。语音记账时说到的模块名或分类名会自动匹配到这里。",
            fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.padding(bottom = 8.dp)
        )

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(store.state.modules, key = { it.id }) { m ->
                val cats = store.moduleCategories(m.id)
                val used = store.state.txns.count { it.moduleId == m.id && !it.isDeleted }
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                        Spacer(Modifier.width(8.dp))
                        when (m.direction) {
                            "IN" -> Pill("收入", AppColors.InBg, AppColors.Success)
                            "OUT" -> Pill("支出", AppColors.OutBg, AppColors.Destructive)
                            else -> Pill("转账", AppColors.TransferBg, AppColors.Muted)
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { editing = m; showForm = true }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Edit, "编辑", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { deleting = m }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Delete, "删除", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("已有流水 $used 笔", fontSize = 12.sp, color = AppColors.Muted)
                    if (cats.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (c in cats) {
                                Box(
                                    Modifier.clip(RoundedCornerShape(6.dp)).background(AppColors.Secondary)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(c.name, fontSize = 12.sp, color = AppColors.Text)
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.height(4.dp))
                        Text("暂无分类，点编辑可添加分类", fontSize = 12.sp, color = AppColors.Muted)
                    }
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }

    if (showForm) {
        ModuleEditDialog(store, editing, onDismiss = { showForm = false })
    }
    val del = deleting
    if (del != null) {
        AlertDialog(
            shape = RoundedCornerShape(16.dp),
            onDismissRequest = { deleting = null },
            containerColor = AppColors.Card,
            title = { Text("删除模块「${del.name}」？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                val used = store.state.txns.count { it.moduleId == del.id }
                Text(
                    if (used > 0) "该模块下已有 $used 笔流水（含已删除），不能删除，避免历史账目丢失依据。可以改名，或新建模块替代。"
                    else "该模块及其分类将被删除，不影响任何流水。",
                    fontSize = 13.sp, color = AppColors.Text
                )
            },
            confirmButton = {
                if (store.state.txns.none { it.moduleId == del.id }) {
                    Button(
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Destructive),
                        onClick = {
                            val ok = store.deleteModule(del.id)
                            toast(if (ok) "模块已删除" else "该模块已有流水，不能删除")
                            deleting = null
                        }
                    ) { Text("删除", color = Color.White) }
                } else {
                    TextButton(onClick = { deleting = null }) { Text("知道了") }
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun ModuleEditDialog(store: LedgerStore, editing: ModuleDef?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var direction by remember { mutableStateOf(editing?.direction ?: "OUT") }
    val cats = remember {
        mutableStateListOf<Pair<String, String>>().also { list ->
            if (editing != null) store.moduleCategories(editing.id).forEach { list.add(it.id to it.name) }
        }
    }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        shape = RoundedCornerShape(16.dp),
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text(if (editing == null) "新增模块" else "编辑模块", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppField("模块名称", name, { name = it }, placeholder = "如：包装材料、水电费、客户回款")
                Label("所属方向")
                Segment(
                    listOf("IN" to "收入", "OUT" to "支出", "TRANSFER" to "转账"),
                    direction,
                    { direction = it }
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("分类", fontSize = 12.sp, color = AppColors.Muted, modifier = Modifier.weight(1f))
                    TextButton(onClick = { cats.add("" to "") }) {
                        Text("+ 添加分类", fontSize = 12.sp, color = AppColors.Primary)
                    }
                }
                if (cats.isEmpty()) {
                    Text("暂无分类（可不填）。加了分类后，语音里说到分类名会自动归到本模块。", fontSize = 12.sp, color = AppColors.Muted)
                }
                for (i in cats.indices) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = cats[i].second,
                            onValueChange = { cats[i] = cats[i].first to it },
                            placeholder = { Text("分类名称", fontSize = 13.sp, color = AppColors.Muted) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = AppColors.Text)
                        )
                        IconButton(onClick = { cats.removeAt(i) }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Delete, "删除分类", tint = AppColors.Muted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                if (editing != null) {
                    Text("把模块改到别的方向后，其下分类方向会随之更新；已有流水的方向不会自动改变。", fontSize = 12.sp, color = AppColors.Muted)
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
                    val n = name.trim()
                    if (n.isEmpty()) { error = "请填写模块名称"; return@Button }
                    val cleaned = cats.map { it.first to it.second.trim() }.filter { it.second.isNotEmpty() }
                    if (cleaned.map { it.second }.distinct().size != cleaned.size) { error = "分类名称不能重复"; return@Button }
                    store.saveModule(editing?.id, n, direction, cleaned)
                    onDismiss()
                }
            ) { Text("保存", color = Color.White) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
