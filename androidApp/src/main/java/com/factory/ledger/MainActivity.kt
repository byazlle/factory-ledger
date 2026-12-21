package com.factory.ledger

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts

/** 在 Activity 创建阶段注册系统文件选择 / 保存 / 权限请求，供 AndroidPlatform 回调 */
class AndroidLaunchers(private val activity: ComponentActivity) {
    var onPick: ((Uri?) -> Unit)? = null
    var onSave: ((Uri?) -> Unit)? = null
    var onPerm: ((Boolean) -> Unit)? = null

    lateinit var openDoc: ActivityResultLauncher<Array<String>>
    lateinit var createDoc: ActivityResultLauncher<String>
    lateinit var requestPerm: ActivityResultLauncher<String>

    fun register() {
        openDoc = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            onPick?.invoke(uri)
            onPick = null
        }
        createDoc = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            onSave?.invoke(uri)
            onSave = null
        }
        requestPerm = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            onPerm?.invoke(granted)
            onPerm = null
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launchers = AndroidLaunchers(this).apply { register() }
        val platform = AndroidPlatform(applicationContext, this, launchers)
        AppEnv.p = platform
        setContent {
            LedgerTheme {
                AppRoot(platform)
            }
        }
    }
}
