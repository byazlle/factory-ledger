# 厂区收支台账（factory-ledger）

一套面向厂区记账的跨平台原生应用：**Android / Windows / iOS 三端共用一套代码与数据格式**，语音记账、台账、报表、账户、模块自定义、局域网对账合并，全部本地可用。完整使用说明见 [docs/使用说明书.md](docs/使用说明书.md)。

- 架构：Kotlin Multiplatform + Compose Multiplatform 单代码库
- 公共核心（`shared/src/commonMain`）：数据模型、账本仓库、语音规则解析、语义路由、合并引擎、局域网协议、全部页面 UI
- 平台实现（`Platform` 接口）：Android / Windows / iOS 各自只实现文件、录音、语音识别、文件选择、局域网主机等少量平台能力
- 数据格式：JSON（`ledger_state.json`）+ 附件文件；三端完全一致，可直接互相备份恢复与局域网合并

## 目录结构

```
factory-ledger/
├─ shared/                 Kotlin Multiplatform 公共模块
│  └─ src/
│     ├─ commonMain/       三端共享：模型、Store、VoiceParser、SemanticEngine、MergeEngine、LanProtocol、全部 Compose 页面
│     ├─ androidMain/      Android 侧 JVM 共用实现（sherpa-onnx、ONNX Runtime、HttpURLConnection、局域网主机）
│     ├─ desktopMain/      Windows 侧 JVM 共用实现（同上，桌面依赖）
│     ├─ iosMain/          Compose Multiplatform iOS 入口 + IosPlatform（文件走 okio，其余交给 Swift）
│     └─ commonTest/       合并引擎单元测试
├─ androidApp/             Android 应用壳（Activity、AudioRecord、系统语音识别、文件选择器）
├─ desktopApp/             Windows 桌面应用（Compose Desktop，JVM 17）
├─ iosApp/                 iOS 应用（SwiftUI/UIKit 壳 + IosNative Swift 实现，xcodegen 生成工程）
├─ scripts/prepare_models.sh  生成/校验模型清单（Release 模型包的真实大小与 SHA-256）
└─ .github/workflows/      android.yml / windows.yml / ios.yml 云端构建
```

## 功能

- 语音/文字记账：一句话拆多笔、中文数字、方向、模块/分类/账户自动匹配；模块/分类/账户名称支持同音字容错（如「智慧汇总」识别成「智汇汇总」也能命中）；只记实收实付，欠款/赊账不记账并给出提示；所有非记账指令生成待确认卡片，确认前可改参数
- 语音引擎：离线语音包（sherpa-onnx + SenseVoice，Android / Windows）与系统语音（Android SpeechRecognizer / iOS 系统听写）可切换；语音包后台下载、不弹窗、可暂停、断线续传、SHA-256 校验
- 语义模型（bge-base-zh-v1.5 INT8，约 98MB）：仅在规则拿不准时兜底判断方向、匹配自定义模块/分类、页面意图；Android / Windows 可用
- 台账：流水/报表、筛选搜索、编辑、归档、软删除恢复、对账状态、凭证附件、CSV 导出
- 模块与分类、账户、访问口令、备份导出/恢复、操作日志
- **局域网对账同步**（设置 → 备份与恢复）：一台设备开启共享（设密码，显示 IP:端口），另一台连接并拉取账本；相同流水自动合并去重，同 id 冲突 / 疑似重复进入「合并审核」页逐条选择（保留本地 / 采用对方 / 两条都保留）；对方名称与模块相同也算疑似重复；应用前自动保存快照可撤销；可回写主机，由主机审核后生效
- 界面：米白底 + 单一墨绿强调色，4/8/12/16/24/32 间距刻度，6/10/16 圆角，44dp 最小点击区，等宽数字；桌面端宽窗口自动切换左侧导航栏；评审与优化记录见 [docs/UI设计评审与优化.md](docs/UI设计评审与优化.md)

## 平台差异（如实说明）

| 能力 | Android | Windows | iOS |
|---|---|---|---|
| 离线语音包（SenseVoice 229MB） | 支持 | 支持 | —（用系统听写） |
| 系统语音 | 支持 | —（用离线包） | 支持系统听写（SFSpeechRecognizer，优先端侧） |
| 语义模型（98MB） | 支持 | 支持 | —（规则解析完整可用） |
| 局域网作为主机 | 支持 | 支持 | —（仅作为加入端） |
| 局域网作为加入端 | 支持 | 支持 | 支持 |
| 局域网传输加密 | 明文 HTTP + HMAC 签名，仅建议在自有 WiFi / 热点使用 | 同左 | 同左 |

## 构建

全部在 GitHub Actions 云端构建，本地无需 JDK / SDK：

- Android：`Build Android APK` 工作流 → 签名 APK（`androidApp/build/outputs/apk/release/factory-ledger.apk`，Release v3.0.0）
- Windows：`Build Windows Desktop` 工作流 → 便携目录 zip（`factory-ledger-windows-x64.zip`）+ 可选 MSI
- iOS：`Build iOS (unsigned IPA)` 工作流 → 未签名 IPA（`factory-ledger-ios-unsigned.ipa`）

本地构建（有 JDK 17 + Android SDK 时）：

```bash
# 先把 sherpa-onnx 依赖放入 shared/libs 与 desktopApp/libs（见工作流脚本）
./gradlew :androidApp:assembleRelease
./gradlew :desktopApp:createDistributable
./gradlew :shared:desktopTest
```

## 模型包（GitHub Release，按需下载）

- 离线语音包：Release `model-v1` → `sensevoice-int8.zip`
- 语义模型：Release `embed-v1` → `bge-base-zh-int8.zip`
- 应用内清单 `model_manifest.json` / `embed_manifest.json` 记录真实大小与 SHA-256；下载后逐字节校验

## iOS 安装说明

产物是**未签名 IPA**，不能直接双击安装：

1. 用 Apple ID 通过 Sideloadly / AltStore 侧载（免费签名 7 天后需重签），或用开发者证书自行签名
2. 首次打开后，在系统弹窗中允许「语音识别」与「麦克风」
3. 语音走系统听写（中文）；账本、报表、账户、备份恢复、局域网加入对账、合并审核均可使用

## 数据与隐私

账本、附件、聊天记录、草稿全部保存在本机应用私有目录；局域网同步只在你主动开启共享并让对端输入正确密码后才会发生；口令只保存 SHA-256 摘要，局域网请求不传输明文密码。
