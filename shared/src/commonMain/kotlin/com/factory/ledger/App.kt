package com.factory.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val NAV_ITEMS: List<Triple<String, String, ImageVector>> = listOf(
    Triple("ledger", "台账", Icons.Default.List),
    Triple("parties", "往来", Icons.Default.Person),
    Triple("voice", "语音记账", Icons.Default.AddCircle),
    Triple("accounts", "账户", Icons.Default.AccountBox),
    Triple("settings", "设置", Icons.Default.Settings)
)

@Composable
fun AppRoot(platform: Platform) {
    val store = remember(platform) { LedgerStore(platform) }
    val speech = remember(platform) { SpeechController(platform) }
    val embedManager = remember(platform) { EmbeddingManager(platform) }
    val semantic = remember(platform) { SemanticEngine(platform.createEmbedder()) }

    var page by remember { mutableStateOf("voice") }
    var ledgerTab by remember { mutableStateOf(0) }
    var showLogs by remember { mutableStateOf(false) }
    var mergeSession by remember { mutableStateOf<MergeSession?>(null) }

    var unlocked by remember { mutableStateOf(store.state.settings.passwordHash == null) }
    var modelReady by remember { mutableStateOf(speech.modelManager.modelReady()) }
    val readyTick = ModelManager.readyTick.value
    LaunchedEffect(readyTick) { modelReady = speech.modelManager.modelReady() }
    var embedReady by remember { mutableStateOf(embedManager.modelReady()) }
    val embedTick = EmbeddingManager.readyTick.value
    LaunchedEffect(embedTick) { embedReady = embedManager.modelReady() }

    DisposableEffect(platform) {
        LanBridge.stateJson = { store.exportBackupJson() }
        onDispose {
            LanBridge.stateJson = null
            platform.stopLanServer()
        }
    }

    fun startSpeechDownload() {
        if (ModelManager.downloading.value) {
            toast("离线语音包正在后台下载，当前 ${ModelManager.percent.value}%")
            return
        }
        val manifest = speech.modelManager.readManifest()
        if (manifest == null) {
            toast("缺少模型清单，无法下载（本端未内置离线语音包）")
            return
        }
        speech.modelManager.startDownload(manifest)
        toast("已开始后台下载离线语音包，可继续使用其他功能，断网会自动续传")
    }

    fun startEmbedDownload() {
        if (EmbeddingManager.downloading.value) {
            toast("语义模型正在后台下载，当前 ${EmbeddingManager.percent.value}%")
            return
        }
        val manifest = embedManager.readManifest()
        if (manifest == null) {
            toast("缺少语义模型清单，无法下载（本端未内置语义模型）")
            return
        }
        embedManager.startDownload(manifest)
        toast("已开始后台下载语义模型，可继续使用其他功能")
    }

    if (store.state.settings.passwordHash != null && !unlocked) {
        LockScreen(store) { unlocked = true }
        return
    }
    val currentHash = store.state.settings.passwordHash
    LaunchedEffect(currentHash) {
        if (currentHash == null) unlocked = true
    }

    fun navigate(to: String) {
        when (to) {
            "/ledger" -> { ledgerTab = 0; page = "ledger" }
            "/reports" -> { ledgerTab = 1; page = "ledger" }
            "/parties" -> page = "parties"
            "/accounts" -> page = "accounts"
            "/settings" -> page = "settings"
            "/modules" -> page = "modules"
            "/guide" -> page = "guide"
            "/logs" -> { page = "settings"; showLogs = true }
            "/lan" -> page = "lan"
            else -> page = "voice"
        }
    }

    val content: @Composable () -> Unit = {
        when {
            showLogs -> LogsScreen(store) { showLogs = false }
            page == "merge" && mergeSession != null -> MergeReviewScreen(
                session = mergeSession!!,
                store = store,
                onBack = { page = "lan" },
                onApplied = { msg ->
                    toast(msg)
                    mergeSession = null
                    ledgerTab = 0
                    page = "ledger"
                }
            )
            page == "lan" -> LanSyncScreen(
                store = store,
                onBack = { page = "settings" },
                onStartReview = { s -> mergeSession = s; page = "merge" }
            )
            page == "voice" -> VoiceScreen(
                store = store,
                speech = speech,
                semantic = semantic,
                embedReady = embedReady,
                onNavigate = { navigate(it) },
                onDownload = { startSpeechDownload() },
                modelReady = modelReady
            )
            page == "ledger" -> LedgerScreen(store, ledgerTab)
            page == "parties" -> PartiesScreen(store)
            page == "accounts" -> AccountsScreen(store)
            page == "settings" -> SettingsScreen(
                store = store,
                speech = speech,
                embedManager = embedManager,
                onOpenLogs = { showLogs = true },
                onOpenModules = { page = "modules" },
                onOpenLan = { page = "lan" },
                onOpenGuide = { page = "guide" },
                onDownloadModel = { startSpeechDownload() },
                modelReady = modelReady,
                embedReady = embedReady
            )
            page == "modules" -> ModulesScreen(store, onBack = { page = "settings" })
            page == "guide" -> GuideScreen(onBack = { page = "settings" })
            else -> VoiceScreen(
                store = store, speech = speech, semantic = semantic, embedReady = embedReady,
                onNavigate = { navigate(it) }, onDownload = { startSpeechDownload() }, modelReady = modelReady
            )
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(AppColors.Bg)) {
        val wide = maxWidth >= 840.dp
        val fullScreen = page == "merge" || showLogs
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                NavRail(page, muted = fullScreen) { p ->
                    if (p == "ledger") ledgerTab = 0
                    showLogs = false
                    page = p
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 860.dp).fillMaxSize()) { content() }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                if (page !in listOf("modules", "guide", "lan", "merge") && !showLogs) {
                    BottomNav(page) { p ->
                        if (p == "ledger") ledgerTab = 0
                        page = p
                    }
                }
            }
        }
    }
}

@Composable
private fun LockScreen(store: LedgerStore, onSuccess: () -> Unit) {
    var pwd by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().background(AppColors.Bg), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 380.dp).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(AppColors.Primary),
                contentAlignment = Alignment.Center
            ) {
                Text("记", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
            Spacer(Modifier.height(16.dp))
            Text("厂区收支台账", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text("已开启访问口令保护", fontSize = 13.sp, color = AppColors.Muted)
            Spacer(Modifier.height(24.dp))
            OutlinedTextField(
                value = pwd, onValueChange = { pwd = it },
                label = { Text("访问口令") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            )
            if (error.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = AppColors.Destructive, fontSize = 12.sp)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    if (pwd.isBlank()) { error = "请输入访问口令"; return@Button }
                    if (LedgerStore.sha256(pwd) == store.state.settings.passwordHash) onSuccess() else error = "口令不正确，请重试"
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)
            ) { Text("进入系统", fontSize = 15.sp) }
        }
    }
}

@Composable
private fun BottomNav(current: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(AppColors.Card)
            .border(0.5.dp, AppColors.Border).padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for ((id, label, icon) in NAV_ITEMS) {
            val active = current == id
            val tint = if (active) AppColors.Primary else AppColors.Muted
            Column(
                Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(10.dp))
                    .clickable { onSelect(id) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (id == "voice") {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (active) AppColors.Primary else AppColors.PrimarySoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = label, tint = if (active) Color.White else AppColors.Primary, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(label, fontSize = 11.sp, color = tint, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal, maxLines = 1)
                } else {
                    Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(label, fontSize = 11.sp, color = tint, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun NavRail(current: String, muted: Boolean, onSelect: (String) -> Unit) {
    Column(
        Modifier.width(220.dp).fillMaxHeight().background(AppColors.Card)
            .border(0.5.dp, AppColors.Border).padding(horizontal = 12.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(AppColors.Primary),
                contentAlignment = Alignment.Center
            ) { Text("记", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("厂区收支台账", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = AppColors.Text)
                Text(AppEnv.p.name, fontSize = 11.sp, color = AppColors.Muted)
            }
        }
        Spacer(Modifier.height(24.dp))
        for ((id, label, icon) in NAV_ITEMS) {
            val active = current == id && !muted
            Row(
                Modifier.fillMaxWidth().padding(bottom = 4.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (active) AppColors.PrimarySoft else Color.Transparent)
                    .clickable { onSelect(id) }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = label, tint = if (active) AppColors.Primary else AppColors.Muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(label, fontSize = 14.sp, color = if (active) AppColors.Primary else AppColors.Text, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal)
            }
        }
        Spacer(Modifier.weight(1f))
        Text("v3.0.0", fontSize = 11.sp, color = AppColors.Muted, modifier = Modifier.padding(horizontal = 4.dp))
    }
}
