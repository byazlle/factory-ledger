# 厂区收支台账 · 手机端离线版

单人自用的厂区收支记账 App，Android 原生。**语音识别完全离线**，不联网、不上传录音。

## 特性

- **离线语音识别**：sherpa-onnx + SenseVoice int8 模型（229MB），支持中文/粤语/英语/日语/韩语。首次启动把模型复制到手机内部存储，之后完全离线。
- **语音记账**：说一句话记多笔，自动判断收入/支出/转账、匹配资金模块/分类/账户/往来对象。中文数字也支持（"收客户货款两千"）。
- **手动输入**：不方便说话时直接打字，同样走语义解析。
- **本地存储**：SQLite 保存在手机本地，断网可用。
- **草稿核对**：识别后逐笔列草稿，点击可删除，确认无误再入账（防止识别错误导致账目错误）。
- **凭证号**：自动生成 `PZ-YYYYMMDD-序号`。

## 技术栈

- Kotlin + Android SDK 34（minSdk 24）
- sherpa-onnx AAR 2.0.4（离线 ASR）
- SenseVoice int8 模型（2024-07-17）
- SQLite（Android 内置）

## 构建

构建完全在 GitHub Actions 云端完成，本地不需要 JDK / Android SDK。

 pushes to `main` 自动触发 `.github/workflows/build.yml`：
1. 下载 sherpa-onnx AAR 到 `app/libs/`
2. 下载 SenseVoice 模型并解压到 `app/src/main/assets/sensevoice/`
3. `./gradlew assembleRelease`
4. 上传 APK 到 Actions Artifacts

在 Actions 运行页面下载 `factory-ledger-debug-apk` 即可安装。

## 项目结构

```
app/src/main/java/com/factory/ledger/
├── MainActivity.kt      # UI + 交互
├── SpeechEngine.kt      # sherpa-onnx 离线识别封装
├── Recorder.kt          # 16kHz 录音
├── VoiceParser.kt       # 语义解析（移植自原网页版）
├── LedgerDb.kt          # SQLite 记账存储
└── Model.kt             # 数据模型与常量
```

## 已知限制

- 模型约 229MB，APK 约 280MB，首次启动需复制到内部存储（约几秒）。
- 仅 arm64-v8a 架构（覆盖绝大多数现代安卓机）。
- 识别错字率约 11%，**必须保留入账前核对草稿这一步**。
- 单机版：数据只在本机，暂不跨设备同步（后续可接云端）。
