package com.factory.ledger

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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

    var downloading by remember { mutableStateOf(false) }
    var dlPercent by remember { mutableStateOf(0) }
    var dlMsg by remember { mutableStateOf("") }
    var showDlDialog by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun startDownload() {
        if (downloading) {
            showDlDialog = true
            return
        }
        val manifest = speech.modelManager.readManifest()
        if (manifest == null) {
            toast(ctx, "缺少模型清单，无法下载")
            return
        }
        downloading = true
        dlPercent = 0
        dlMsg = "正在测速选择下载通道…"
        showDlDialog = true
        Thread {
            val ok = speech.modelManager.downloadAndInstall(manifest) { p, msg ->
                mainHandler.post {
                    dlPercent = p
                    dlMsg = msg
                }
            }
            mainHandler.post {
                downloading = false
                modelReady = speech.modelManager.modelReady()
                showDlDialog = false
                toast(ctx, if (ok) "离线语音包已就绪，可断网使用语音记账" else "下载失败，请检查网络后重试")
            }
        }.start()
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
                        onNavigate = { navigate(it) },
                        onNeedModel = { startDownload() },
                        modelReady = modelReady
                    )
                    "ledger" -> LedgerScreen(store, ledgerTab)
                    "parties" -> PartiesScreen(store)
                    "accounts" -> AccountsScreen(store)
                    "settings" -> SettingsScreen(
                        store = store,
                        speech = speech,
                        onOpenLogs = { showLogs = true },
                        onDownloadModel = { startDownload() },
                        modelReady = modelReady
                    )
                }
            }
            BottomNav(page) { p ->
                if (p == "ledger") ledgerTab = 0
                page = p
            }
        }
    }

    if (showDlDialog) {
        AlertDialog(
            onDismissRequest = { if (!downloading) showDlDialog = false },
            containerColor = AppColors.Card,
            title = { Text(if (downloading) "正在下载离线语音包" else "下载离线语音包", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text("sherpa-onnx + SenseVoice 中文离线模型（约 229MB）", fontSize = 13.sp, color = AppColors.Text)
                    Spacer(Modifier.height(8.dp))
                    Text(dlMsg, fontSize = 12.sp, color = AppColors.Muted)
                    if (downloading) {
                        Spacer(Modifier.height(8.dp))
                        Text("$dlPercent%", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AppColors.Primary)
                    }
                }
            },
            confirmButton = {
                if (downloading) TextButton(onClick = {}) { Text("后台下载中…") }
                else TextButton(onClick = { showDlDialog = false }) { Text("关闭") }
            }
        )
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
                        Modifier.clip(RoundedCornerShape(50)).background(AppColors.Primary).padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("$icon $label", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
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
