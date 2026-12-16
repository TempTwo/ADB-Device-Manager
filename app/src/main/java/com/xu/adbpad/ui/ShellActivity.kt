package com.xu.adbpad.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util
import com.xu.adbpad.core.userMessage

/** 高级终端:手动执行指令(供进阶用户使用)。 */
class ShellActivity : AppCompatActivity() {

    private val main = Handler(Looper.getMainLooper())
    private val buf = StringBuilder()
    private lateinit var textOut: TextView
    private lateinit var scroll: ScrollView
    private lateinit var editCmd: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_shell)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        textOut = findViewById(R.id.textOut)
        scroll = findViewById(R.id.scroll)
        editCmd = findViewById(R.id.editCmd)

        findViewById<ImageButton>(R.id.btnSend).setOnClickListener {
            run(editCmd.text.toString().trim())
        }
        editCmd.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                run(editCmd.text.toString().trim())
                true
            } else {
                false
            }
        }

        val chips = listOf(
            "getprop", "ps -A", "top -n 1", "df -h", "dumpsys battery", "dumpsys meminfo",
            "ip addr", "logcat -d -t 200", "ls /sdcard", "pm list packages -3", "wm size", "id",
        )
        val row = findViewById<LinearLayout>(R.id.chipRow)
        for (c in chips) {
            val b = com.google.android.material.button.MaterialButton(this)
            b.text = c
            b.isAllCaps = false
            b.textSize = 12f
            b.minWidth = 0
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            lp.setMargins(6, 4, 6, 4)
            b.layoutParams = lp
            b.setOnClickListener {
                editCmd.setText(c)
                run(c)
            }
            row.addView(b)
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun run(cmd: String) {
        if (cmd.isEmpty()) return
        if (!AdbManager.isConnected()) {
            append("\n[未连接设备,请先到“设备”页连接]\n")
            return
        }
        append("\n\$ $cmd\n")
        editCmd.setText("")
        Util.bg {
            try {
                val out = AdbManager.shell(cmd, 120000)
                main.post { if (!isFinishing) append(if (out.isBlank()) "(无输出)\n" else out + "\n") }
            } catch (e: Exception) {
                main.post { if (!isFinishing) append("[错误] ${e.userMessage()}\n") }
            }
        }
    }

    private fun append(s: String) {
        buf.append(s)
        if (buf.length > 300000) buf.delete(0, buf.length - 200000)
        textOut.text = buf
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
}
