package com.factory.ledger

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** 设计令牌：米白底 + 单一墨绿强调色 + 中性语义色（仅用于收支/错误等语义） */
object AppColors {
    val Bg = Color(0xFFF6F5F1)
    val Card = Color(0xFFFFFFFF)
    val Primary = Color(0xFF31594E)
    val PrimarySoft = Color(0xFFE8EFEC)
    val Border = Color(0xFFE4E2DB)
    val Muted = Color(0xFF64716C)
    val Secondary = Color(0xFFF0EFEA)
    val Destructive = Color(0xFFB8443C)
    val Success = Color(0xFF2F7A55)
    val Text = Color(0xFF1C2622)
    val Warning = Color(0xFF9A6412)
    val WarningBg = Color(0xFFFBF2E2)
    val InBg = Color(0xFFE7F3EC)
    val OutBg = Color(0xFFFBEAE8)
    val TransferBg = Color(0xFFEDEDE9)
}

/** 间距刻度：只用 4 / 8 / 12 / 16 / 24 / 32 */
object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

@Composable
fun LedgerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = AppColors.Primary,
            onPrimary = Color.White,
            background = AppColors.Bg,
            onBackground = AppColors.Text,
            surface = AppColors.Card,
            onSurface = AppColors.Text,
            secondary = AppColors.Secondary,
            onSecondary = AppColors.Text,
            surfaceVariant = AppColors.Secondary,
            onSurfaceVariant = AppColors.Muted,
            outline = AppColors.Border,
            error = AppColors.Destructive
        ),
        content = content
    )
}
