package com.factory.ledger.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.factory.ledger.AppEnv
import com.factory.ledger.AppRoot
import com.factory.ledger.desktop.DesktopPlatform
import com.factory.ledger.LedgerTheme
import java.awt.Dimension

fun main() {
    val platform = DesktopPlatform()
    AppEnv.p = platform
    application {
        val state = rememberWindowState(width = 1180.dp, height = 820.dp)
        Window(
            onCloseRequest = ::exitApplication,
            title = "厂区收支台账",
            state = state
        ) {
            window.minimumSize = Dimension(420, 640)
            LedgerTheme {
                AppRoot(platform)
            }
        }
    }
}
