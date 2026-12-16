package com.xu.adbpad.ui

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.addTextChangedListener
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util
import com.xu.adbpad.core.userMessage
import com.tananaev.adblib.AdbStream

class LogcatActivity : AppCompatActivity() {

    private val main = Handler(Looper.getMainLooper())
    private val buf = StringBuilder()
    @Volatile private var stream: AdbStream? = null
    @Volatile private var reading = false
    private var levelFilter = 0 // 0=全部 1=V 2=D 3=I 4=W 5=E
    private var keyword = ""
    private lateinit var textLog: TextView
    private lateinit var scrollLog: ScrollView
    private lateinit var btnPause: Button
    private var paused = false

    private val exportDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) doExport(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_logcat)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        textLog = findViewById(R.id.textLog)
        scrollLog = findViewById(R.id.scrollLog)
        btnPause = findViewById(R.id.btnPause)
        if (!Ui.ensureConnected(this)) {
            finish()
            return
        }

        val spinner = findViewById<Spinner>(R.id.spinLevel)
        val levels = listOf("级别:全部", "级别:V+", "级别:D+", "级别:I+", "级别:W+", "级别:E")
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, levels)
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                levelFilter = pos
                render()
            }

            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        findViewById<EditText>(R.id.editKeyword).addTextChangedListener { t ->
            keyword = t?.toString()?.trim() ?: ""
            render()
        }
        btnPause.setOnClickListener {
            paused = !paused
            btnPause.text = if (paused) "继续" else "暂停"
            if (paused) stopStream() else startStream()
        }
        findViewById<Button>(R.id.btnClearDev).setOnClickListener {
            Util.bg {
                try {
                    AdbManager.shell("logcat -c", 10000)
                } catch (e: Exception) {
                }
            }
            main.post { Util.toast(this, "已发送清空指令") }
        }
        findViewById<android.view.View>(R.id.btnExport).setOnClickListener {
            exportDoc.launch("adbpad_logcat_${System.currentTimeMillis() / 1000}.txt")
        }
    }

    override fun onStart() {
        super.onStart()
        if (!paused) startStream()
    }

    override fun onStop() {
        super.onStop()
        stopStream()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    @Synchronized
    private fun startStream() {
        if (reading) return
        if (!AdbManager.isConnected()) {
            textLog.text = "未连接设备"
            return
        }
        reading = true
        Util.bg {
            try {
                val s = AdbManager.openShellStream("logcat -v time -T 200")
                stream = s
                while (reading && !s.isClosed) {
                    val data = try {
                        s.read()
                    } catch (e: Exception) {
                        break
                    }
                    val text = String(data, Charsets.UTF_8)
                    main.post {
                        if (reading && !isFinishing) append(text)
                    }
                }
            } catch (e: Exception) {
                main.post {
                    if (reading && !isFinishing) {
                        append("\n[日志流已断开:${e.userMessage()}]\n")
                    }
                }
            } finally {
                reading = false
            }
        }
    }

    @Synchronized
    private fun stopStream() {
        reading = false
        try {
            stream?.close()
        } catch (_: Exception) {
        }
        stream = null
    }

    private fun append(text: String) {
        buf.append(text)
        if (buf.length > 200000) buf.delete(0, buf.length - 150000)
        render()
    }

    private fun render() {
        val sb = SpannableStringBuilder()
        val levelOrder = intArrayOf(-1, 'V'.code, 'D'.code, 'I'.code, 'W'.code, 'E'.code)
        val minLevel = if (levelFilter == 0) -1 else levelOrder[levelFilter]
        for (line in buf.lines()) {
            if (line.isBlank()) continue
            if (keyword.isNotEmpty() && !line.contains(keyword, true)) continue
            val lv = if (line.length > 19) line[19].code else -1
            val isHeader = line[0].isDigit()
            if (isHeader && minLevel > 0 && lv !in 0..255) continue
            if (isHeader && minLevel > 0 && !levelPass(lv, minLevel)) continue
            val start = sb.length
            sb.append(line).append('\n')
            if (isHeader) {
                val color = when (lv) {
                    'V'.code -> 0xFF9E9E9E.toInt()
                    'D'.code -> 0xFF64B5F6.toInt()
                    'I'.code -> 0xFF81C784.toInt()
                    'W'.code -> 0xFFFFB74D.toInt()
                    'E'.code -> 0xFFE57373.toInt()
                    'F'.code -> 0xFFE57373.toInt()
                    else -> -1
                }
                if (color != -1) sb.setSpan(ForegroundColorSpan(color), start, sb.length, 0)
            }
        }
        textLog.text = sb
        scrollLog.post { scrollLog.fullScroll(View.FOCUS_DOWN) }
    }

    private fun levelPass(lv: Int, min: Int): Boolean {
        val order = intArrayOf('V'.code, 'D'.code, 'I'.code, 'W'.code, 'E'.code, 'F'.code)
        val a = order.indexOf(lv)
        val b = order.indexOf(min)
        if (a < 0 || b < 0) return true
        return a >= b
    }

    private fun doExport(uri: Uri) {
        Util.bg {
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(buf.toString().toByteArray()) }
                    ?: throw java.io.IOException("无法写入所选位置")
                runOnUiThread { Util.toast(this@LogcatActivity, "已导出 ${buf.length} 字符") }
            } catch (e: Exception) {
                runOnUiThread { Ui.err(this@LogcatActivity, e) }
            }
        }
    }
}
