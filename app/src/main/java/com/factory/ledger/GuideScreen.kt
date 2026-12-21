package com.factory.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun GuideSection(title: String, vararg lines: String) {
    AppCard {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
        Spacer(Modifier.height(6.dp))
        for (l in lines) {
            Text(l, fontSize = 13.sp, color = AppColors.Text, lineHeight = 20.sp)
            Spacer(Modifier.height(4.dp))
        }
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
fun GuideScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(AppColors.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回", fontSize = 14.sp, color = AppColors.Primary) }
            Text("使用说明", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
        }
        Column(
            Modifier.weight(1f).padding(horizontal = 12.dp).verticalScroll(rememberScrollState())
        ) {
            GuideSection(
                "一、往来到底是什么？",
                "「往来」就是你和别人之间还没结清的钱。分两种：",
                "• 应收：客户欠我方的钱（比如货已经给客户了，钱还没收回来）。",
                "• 应付：我方欠店铺（供应商）的钱（比如货已经进了，货款还没付）。",
                "记账时把流水挂到某个往来对象上，系统会自动帮你算这个对象现在还欠多少 / 你还欠他多少，不用自己手算。"
            )
            GuideSection(
                "二、应收 / 应付怎么算",
                "① 客户（应收对象）",
                "应收余额 = 期初应收 + 付给客户的钱(支出) − 收到客户的钱(收入回款)。",
                "期初应收：建对象时客户已经欠你、但之前没记账的金额。之后每记一笔「收入」并挂这个客户，就冲减应收。",
                "例：期初应收 5000；客户回款 2000（记收入、挂该客户）→ 应收余额 3000。",
                "② 店铺（应付对象）",
                "应付余额 = 期初应付 − 付给店铺的钱(支出) − 店铺退回我方的钱(收入)。付到 0 后还有富余，说明我方预付了，就变成「店铺欠我方（预付/应收）」。",
                "例：期初应付 3000；付店铺货款 1000（记支出、挂该店铺）→ 应付余额 2000；再付 2500 → 应付 0，预付/应收 500。"
            )
            GuideSection(
                "三、往来页面怎么看",
                "顶部两张卡：应收合计（客户欠我方）与应付合计（我方欠店铺），下面一行是净往来（应收−应付）。",
                "对象卡片：客户显示应收余额；若客户多付/预付，会显示「预收（我方欠客户）」。店铺显示应付余额；若我方预付超过欠款，会显示「预付/应收（店铺欠我方）」。",
                "点「查看往来明细」可看期初、已收、已付和每一笔关联流水。"
            )
            GuideSection(
                "四、怎么把流水挂到往来对象",
                "记一笔：在表单「往来对象」里选客户/店铺。",
                "语音：说「收到客户货款 2000 挂张三」或直接说对象名，草稿里核对往来对象后确认入账。",
                "对象不存在时可在往来页「添加对象」，或说「新增客户 张三」。"
            )
            GuideSection(
                "五、模块与分类（可自定义）",
                "设置 → 模块与分类管理：可新增/改名/删除模块，指定方向（收入/支出/转账），并给模块加分类。",
                "语音识别会按模块名称、分类名称和方向自动归类你自定义的模块；例如新建模块「包装材料」(支出)、分类「纸箱」，说「买纸箱 500」会自动归到该模块。",
                "也可以直接说「新增模块 包装材料 支出」。已有流水的模块不能删除（避免历史账目失去归类），可改名或改用其他模块。"
            )
            GuideSection(
                "六、语音引擎与语音包",
                "语音记账页右上角可切换引擎：自动 / 离线语音 / 系统语音。设置页也可切换。",
                "离线语音包（SenseVoice，约 229MB）放在 GitHub Release，不内置进 APK。点击下载后全程后台进行、不弹窗，可暂停，退出或断网后再次点击会从已下载进度续传。",
                "下载前会自动测速选择最快的加速通道，下完自动校验 SHA-256，校验失败自动换通道重下。",
                "离线语音包安装后完全不需要联网；系统语音由手机自带识别提供，部分机型需要联网。"
            )
            GuideSection(
                "七、聊天记录",
                "每次说话、打字、识别和入账结果都会保存，退出 App 再打开仍在。",
                "消息区按日期分隔（今天 / 昨天 / 具体日期）；点助手消息可展开识别与入账详情。",
                "点右上角「记录」进入聊天记录：按日期收纳成卡片，点某一天展开当天全部对话与详情；可一键清空。",
                "未入账的草稿也会持久保存，退出再进不会丢。"
            )
            GuideSection(
                "八、台账、报表、账户、设置",
                "台账：流水/报表两个 Tab；筛选方向、模块，搜索对象/备注/凭证号；点流水看详情，可编辑、归档、软删除/恢复、对账（未对账/已对账/有差异）、上传凭证附件。",
                "报表：本周/本月/本季度/全部；收入、支出、净额；按模块、账户、往来汇总；可导出 CSV。",
                "账户：银行卡/微信/支付宝/现金等，期初余额 + 当前结余自动计算。",
                "设置：访问口令、备份导出/从备份恢复（含附件）、模块管理、语音包管理、操作日志（改动前后快照）。"
            )
            GuideSection(
                "九、语音指令示例",
                "记账：「收到客户货款 2000」「店铺进货 1500」「现金付电费 480」「王某借款 3000」。",
                "一句话多笔：「收到客户货款 2000，付电费 480」（用逗号或顿号分开）。",
                "中文数字：「收到客户货款 两千」「付电费 四百八」。",
                "建对象/账户：「新增客户 张三」「新增店铺 老王」「新增账户 微信零钱」。",
                "导航：「台账」「往来」「账户」「报表」「设置」。"
            )
            Spacer(Modifier.height(80.dp))
        }
    }
}
