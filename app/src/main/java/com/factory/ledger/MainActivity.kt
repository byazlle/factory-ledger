package com.factory.ledger

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var speech: SpeechEngine
    private val recorder = Recorder()
    private lateinit var db: LedgerDb
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var statusText: TextView
    private lateinit var transcriptText: TextView
    private lateinit var draftContainer: LinearLayout
    private lateinit var draftList: MutableList<Draft>
    private lateinit var recordBtn: Button
    private lateinit var textInput: EditText
    private lateinit var ledgerView: LinearLayout
    private var recording = false
    private var modelReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = LedgerDb(this)
        draftList = mutableListOf()
        buildUI()
        requestAudioPermission()
        speech = SpeechEngine(this)
        speech.init(
            onProgress = { msg -> runOnUiThread { statusText.text = msg } },
            onDone = { ok, msg ->
                runOnUiThread {
                    modelReady = ok
                    statusText.text = if (ok) "离线识别就绪 · 可点击说话" else "模型加载失败：$msg"
                    recordBtn.isEnabled = ok
                }
            }
        )
        refreshLedger()
    }

    private fun requestAudioPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.RECORD_AUDIO), 1001
            )
        }
    }

    private fun buildUI() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F5F6F8"))
        }
        val pad = 40

        // 标题
        root.addView(TextView(this).apply {
            text = "厂区收支台账"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1B5E20"))
            gravity = Gravity.CENTER
            setPadding(0, 50, 0, 8)
        })
        statusText = TextView(this).apply {
            text = "正在初始化…"
            textSize = 13f
            setTextColor(Color.parseColor("#888888"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        }
        root.addView(statusText)

        // 录音识别区
        recordBtn = Button(this).apply {
            text = "点击说话"
            textSize = 18f
            isEnabled = false
            setBackgroundColor(Color.parseColor("#2E7D32"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 140
            ).apply { setMargins(pad, 10, pad, 10) }
            setOnClickListener { toggleRecord() }
        }
        root.addView(recordBtn)

        transcriptText = TextView(this).apply {
            text = "识别结果会显示在这里"
            textSize = 14f
            setTextColor(Color.parseColor("#444444"))
            setPadding(pad, 12, pad, 12)
            minHeight = 60
        }
        root.addView(transcriptText)

        // 手动输入
        textInput = EditText(this).apply {
            hint = "也可直接输入，如：收客户货款2000，电费480"
            textSize = 14f
            setBackgroundColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(pad, 4, pad, 4) }
        }
        root.addView(textInput)
        root.addView(Button(this).apply {
            text = "解析文字"
            setBackgroundColor(Color.parseColor("#66BB6A"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(pad, 8, pad, 8) }
            setOnClickListener { parseText(textInput.text.toString()) }
        })

        // 草稿标题
        root.addView(TextView(this).apply {
            text = "待入账草稿"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(pad, 20, pad, 8)
        })
        draftContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ledgerView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scrollContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(draftContainer)
            addView(TextView(this@MainActivity).apply {
                text = "—— 已入账流水 ——"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setPadding(pad, 30, pad, 8)
            })
            addView(ledgerView)
        }
        root.addView(ScrollView(this).apply {
            addView(scrollContent)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        })

        root.addView(Button(this).apply {
            text = "全部确认入账"
            textSize = 16f
            setBackgroundColor(Color.parseColor("#1B5E20"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 120
            ).apply { setMargins(pad, 10, pad, 30) }
            setOnClickListener { commitAll() }
        })

        setContentView(root)
    }

    private fun toggleRecord() {
        if (!modelReady) return
        if (!recording) {
            recorder.start()
            recording = true
            recordBtn.text = "停止并识别"
            recordBtn.setBackgroundColor(Color.parseColor("#C62828"))
            statusText.text = "正在录音…"
        } else {
            val samples = recorder.stop()
            recording = false
            recordBtn.text = "点击说话"
            recordBtn.setBackgroundColor(Color.parseColor("#2E7D32"))
            statusText.text = "正在离线识别…"
            Thread {
                val text = speech.recognize(samples)
                runOnUiThread {
                    transcriptText.text = "识别结果：$text"
                    statusText.text = "识别完成"
                    parseText(text)
                }
            }.start()
        }
    }

    private fun parseText(text: String) {
        if (text.isBlank()) return
        val drafts = VoiceParser.parse(text)
        draftList.addAll(drafts)
        renderDrafts()
        statusText.text = "解析出 ${drafts.size} 笔草稿"
    }

    private fun renderDrafts() {
        draftContainer.removeAllViews()
        draftList.forEachIndexed { index, d ->
            val row = TextView(this).apply {
                val dir = when (d.direction) {
                    "IN" -> "收入"; "OUT" -> "支出"; else -> "转账"
                }
                text = "$dir  ¥${String.format("%.2f", d.amount)}  " +
                        "${Constants.moduleName(d.moduleId)}  " +
                        "${Constants.categoryName(d.categoryId)}  " +
                        "${d.accountId}  ${d.partyName}"
                textSize = 13f
                setTextColor(Color.parseColor("#222222"))
                setBackgroundColor(Color.WHITE)
                setPadding(24, 20, 24, 20)
                setOnClickListener {
                    draftList.removeAt(index)
                    renderDrafts()
                }
            }
            draftContainer.addView(row)
            draftContainer.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(1, 2) })
        }
    }

    private fun commitAll() {
        val count = draftList.size
        for (d in draftList) db.addTxn(d)
        draftList.clear()
        renderDrafts()
        textInput.setText("")
        transcriptText.text = "识别结果会显示在这里"
        statusText.text = "已入账 $count 笔"
        refreshLedger()
    }

    private fun refreshLedger() {
        val (income, expense, count) = db.summary()
        ledgerView.removeAllViews()
        ledgerView.addView(TextView(this).apply {
            text = "收入 ¥${String.format("%.2f", income)}   支出 ¥${String.format("%.2f", expense)}   共 $count 笔"
            textSize = 14f
            setTextColor(Color.parseColor("#1B5E20"))
            setPadding(40, 8, 40, 16)
        })
        for (t in db.allTxns().take(30)) {
            val dir = when (t.direction) { "IN" -> "+"; "OUT" -> "-"; else -> "⇄" }
            ledgerView.addView(TextView(this).apply {
                text = "${t.date}  $dir${String.format("%.2f", t.amount)}  ${t.moduleId}  ${t.partyName}"
                textSize = 12f
                setTextColor(Color.parseColor("#555555"))
                setPadding(40, 8, 40, 8)
            })
        }
    }
}
