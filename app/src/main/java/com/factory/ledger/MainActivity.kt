package com.factory.ledger

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private lateinit var store: LedgerStore
    private lateinit var speech: SpeechController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = LedgerStore(applicationContext)
        speech = SpeechController(applicationContext)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1001)
        }

        setContent {
            LedgerTheme {
                AppRoot(store, speech)
            }
        }
    }
}

@Composable
fun AppRoot(store: LedgerStore, speech: SpeechController) {
    val ctx = LocalContext.current
    var unlocked by remember { mutableStateOf(store.state.settings.passwordHash == null) }
    var page by remember { mutableStateOf("voice") }
    var ledgerTab by remember { mutableStateOf(0) }
    var showLogs by remember { mutableStateOf(false) }

    var modelReady by remember { mutableStateOf(speech.modelManager.modelReady()) }
    val readyTick = ModelManager.readyTick.value
    LaunchedEffect(readyTick) { modelReady = speech.modelManager.modelReady() }

    val embedManager = remember { EmbeddingManager(ctx) }
    val semantic = remember { SemanticEngine(ctx) }
    var embedReady by remember { mutableStateOf(embedManager.modelReady()) }
    val embedTick = EmbeddingManager.readyTick.value
    LaunchedEffect(embedTick) { embedReady = embedManager.modelReady() }

    fun startDownload() {
        if (ModelManager.downloading.value) {
            toast(ctx, "离线语音包正在后台下载，当前 ${ModelManager.percent.value}%")
            return
        }
        val manifest = speech.modelManager.readManifest()
        if (manifest == null) {
            toast(ctx, "缺少模型清单，无法下载")
            return
        }
        speech.modelManager.startDownload(manifest)
        toast(ctx, "已开始后台下载离线语音包，可继续使用其他功能，断网会自动续传")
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
            else -> page = "voice"
        }
    }

    Box(Modifier.fillMaxSize().background(AppColors.Bg)) {
        if (showLogs) {
            LogsScreen(store) { showLogs = false }
            return@Box
        }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                when (page) {
                    "voice" -> VoiceScreen(
                        store = store,
                        speech = speech,
                        semantic = semantic,
                        embedReady = embedReady,
                        onNavigate = { navigate(it) },
                        onDownload = { startDownload() },
                        modelReady = modelReady
                    )
                    "ledger" -> LedgerScreen(store, ledgerTab)
                    "parties" -> PartiesScreen(store)
                    "accounts" -> AccountsScreen(store)
                    "settings" -> SettingsScreen(
                        store = store,
                        speech = speech,
                        embedManager = embedManager,
                        onOpenLogs = { showLogs = true },
                        onOpenModules = { page = "modules" },
                        onOpenGuide = { page = "guide" },
                        onDownloadModel = { startDownload() },
                        modelReady = modelReady,
                        embedReady = embedReady
                    )
                    "modules" -> ModulesScreen(store, onBack = { page = "settings" })
                    "guide" -> GuideScreen(onBack = { page = "settings" })
                }
            }
            if (page != "modules" && page != "guide") {
                BottomNav(page) { p ->
                    if (p == "ledger") ledgerTab = 0
                    page = p
                }
            }
        }
    }
}

@Composable
private fun LockScreen(store: LedgerStore, onSuccess: () -> Unit) {
    var pwd by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().background(AppColors.Bg).padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("厂区收支台账", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
        Spacer(Modifier.height(6.dp))
        Text("本地单机 · 入门口令保护", fontSize = 13.sp, color = AppColors.Muted)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = pwd, onValueChange = { pwd = it },
            label = { Text("访问口令") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(error, color = AppColors.Destructive, fontSize = 12.sp)
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = {
                if (pwd.isBlank()) { error = "请输入访问口令"; return@Button }
                if (LedgerStore.sha256(pwd) == store.state.settings.passwordHash) onSuccess() else error = "口令不正确，请重试"
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary)
        ) { Text("进入系统", fontSize = 15.sp) }
    }
}

@Composable
private fun BottomNav(current: String, onSelect: (String) -> Unit) {
    val items = listOf(
        Triple("ledger", "台账", "▤"),
        Triple("parties", "往来", "◉"),
        Triple("voice", "语音记账", "●"),
        Triple("accounts", "账户", "▦"),
        Triple("settings", "设置", "⚙")
    )
    Row(
        Modifier.fillMaxWidth().background(AppColors.Card)
            .border(0.5.dp, AppColors.Border).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for ((id, label, icon) in items) {
            val active = current == id
            if (id == "voice") {
                Column(
                    Modifier.weight(1.25f).clickable { onSelect(id) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (active) AppColors.Primary else Color(0xFFE8EFEC))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("$icon $label", color = if (active) Color.White else AppColors.Primary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            } else {
                Column(
                    Modifier.weight(1f).clickable { onSelect(id) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(icon, fontSize = 16.sp, color = if (active) AppColors.Primary else AppColors.Muted)
                    Text(label, fontSize = 10.sp, color = if (active) AppColors.Primary else AppColors.Muted)
                }
            }
        }
    }
}
