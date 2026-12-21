package com.factory.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 金额/日期等数字统一用等宽数字，列对齐不跳动 */
val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun Label(text: String, modifier: Modifier = Modifier) {
    Text(text, color = AppColors.Muted, fontSize = 12.sp, modifier = modifier)
}

@Composable
fun Pill(text: String, bg: Color, fg: Color) {
    Box(
        Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val base = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Card)
        .border(1.dp, AppColors.Border, RoundedCornerShape(16.dp))
    Column(
        modifier = if (onClick != null) base.clickable { onClick() } else base,
        content = { Column(Modifier.padding(padding), content = content) }
    )
}

@Composable
fun AppField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true
) {
    Column(modifier) {
        Label(label)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            placeholder = { Text(placeholder, fontSize = 13.sp, color = AppColors.Muted) },
            singleLine = singleLine,
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(fontSize = 14.sp, color = AppColors.Text, fontFeatureSettings = "tnum"),
            shape = RoundedCornerShape(10.dp)
        )
    }
}

@Composable
fun Picker(
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        Label(label)
        Spacer(Modifier.height(4.dp))
        Box {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(AppColors.Card)
                    .border(1.dp, AppColors.Border, RoundedCornerShape(10.dp))
                    .clickable { open = true }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    value.ifEmpty { "请选择" }, fontSize = 14.sp,
                    color = if (value.isEmpty()) AppColors.Muted else AppColors.Text,
                    modifier = Modifier.weight(1f), maxLines = 1
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = AppColors.Muted)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (id, name) ->
                    DropdownMenuItem(
                        text = { Text(name, fontSize = 14.sp) },
                        onClick = { open = false; onSelect(id) }
                    )
                }
            }
        }
    }
}

@Composable
fun Segment(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, name) ->
            val sel = id == selected
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (sel) AppColors.Primary else AppColors.Card)
                    .border(1.dp, if (sel) AppColors.Primary else AppColors.Border, RoundedCornerShape(10.dp))
                    .clickable { onSelect(id) }.padding(horizontal = 6.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(name, fontSize = 13.sp, color = if (sel) Color.White else AppColors.Text, maxLines = 1)
            }
        }
    }
}

@Composable
fun ChoiceChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(6.dp))
            .background(if (selected) AppColors.Primary else AppColors.Card)
            .border(1.dp, if (selected) AppColors.Primary else AppColors.Border, RoundedCornerShape(6.dp))
            .clickable { onClick() }.padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 13.sp, color = if (selected) Color.White else AppColors.Text, maxLines = 1)
    }
}

/** 方向徽标：区分实收实付与赊账挂往来 */
@Composable
fun DirectionBadge(direction: String, settleType: String?) {
    if (settleType == "CREDIT") {
        if (direction == "OUT") Pill("挂账·应付", AppColors.OutBg, AppColors.Destructive)
        else Pill("挂账·应收", AppColors.InBg, AppColors.Success)
    } else DirPill(direction)
}

@Composable
fun DirPill(dir: String) {
    when (dir) {
        "IN" -> Pill("收入", AppColors.InBg, AppColors.Success)
        "OUT" -> Pill("支出", AppColors.OutBg, AppColors.Destructive)
        else -> Pill("转账", AppColors.TransferBg, AppColors.Muted)
    }
}

fun dirLabel(d: String): String = when (d) { "IN" -> "收入"; "OUT" -> "支出"; else -> "转账" }
