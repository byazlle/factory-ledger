package com.factory.ledger

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object AppColors {
    val Bg = Color(0xFFF7F6F3)
    val Card = Color(0xFFFFFFFF)
    val Primary = Color(0xFF31594E)
    val Border = Color(0xFFE2E0D9)
    val Muted = Color(0xFF64736E)
    val Secondary = Color(0xFFF0EFEA)
    val Destructive = Color(0xFFC44D45)
    val Success = Color(0xFF347957)
    val Text = Color(0xFF1F2A26)
    val Warning = Color(0xFFB7791F)
    val InBg = Color(0xFFE6F4EC)
    val OutBg = Color(0xFFFBEAE8)
    val TransferBg = Color(0xFFEDEDE9)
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
