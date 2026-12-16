package com.xu.adbpad.ui

import android.os.Bundle
import android.view.MenuItem
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util

class InputActivity : AppCompatActivity() {

    private lateinit var editText: EditText
    private lateinit var editX: EditText
    private lateinit var editY: EditText
    private lateinit var editX1: EditText
    private lateinit var editY1: EditText
    private lateinit var editX2: EditText
    private lateinit var editY2: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_input)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (!Ui.ensureConnected(this)) {
            finish()
            return
        }
        editText = findViewById(R.id.editText)
        editX = findViewById(R.id.editX)
        editY = findViewById(R.id.editY)
        editX1 = findViewById(R.id.editX1)
        editY1 = findViewById(R.id.editY1)
        editX2 = findViewById(R.id.editX2)
        editY2 = findViewById(R.id.editY2)

        findViewById<Button>(R.id.btnSendText).setOnClickListener {
            sendText(editText.text.toString())
        }
        findViewById<Button>(R.id.btnEnter).setOnClickListener { key(66) }
        findViewById<Button>(R.id.btnTap).setOnClickListener { tap() }
        findViewById<Button>(R.id.btnSwipe).setOnClickListener { swipe() }

        val keys = listOf(
            "HOME" to 3, "返回" to 4, "菜单" to 82,
            "最近任务" to 187, "音量+" to 24, "音量-" to 25,
            "电源" to 26, "唤醒" to 224, "静音" to 164,
            "▲" to 19, "▼" to 20, "OK" to 23,
            "◀" to 21, "▶" to 22, "删除" to 67,
        )
        val grid = findViewById<GridLayout>(R.id.keyGrid)
        for ((label, code) in keys) {
            val b = Button(this)
            b.text = label
            b.isAllCaps = false
            val lp = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
            )
            val m = (4 * resources.displayMetrics.density).toInt()
            lp.setMargins(m, m, m, m)
            b.layoutParams = lp
            b.setOnClickListener { key(code) }
            grid.addView(b)
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun runCmd(cmd: String) {
        Util.bg {
            try {
                AdbManager.shell(cmd, 15000)
            } catch (e: Exception) {
                runOnUiThread { Ui.err(this@InputActivity, e) }
            }
        }
    }

    private fun key(code: Int) = runCmd("input keyevent $code")

    private fun sendText(text: String) {
        var t = text.replace("\n", " ").trim()
        if (t.isEmpty()) return
        t = t.replace("'", "'\\''").replace(" ", "%s")
        runCmd("input text ${AdbManager.quote(t)}")
    }

    private fun tap() {
        val x = editX.text.toString().toIntOrNull()
        val y = editY.text.toString().toIntOrNull()
        if (x == null || y == null) {
            Util.toast(this, "请输入有效坐标")
            return
        }
        runCmd("input tap $x $y")
    }

    private fun swipe() {
        val x1 = editX1.text.toString().toIntOrNull()
        val y1 = editY1.text.toString().toIntOrNull()
        val x2 = editX2.text.toString().toIntOrNull()
        val y2 = editY2.text.toString().toIntOrNull()
        if (x1 == null || y1 == null || x2 == null || y2 == null) {
            Util.toast(this, "请输入完整的滑动坐标")
            return
        }
        runCmd("input swipe $x1 $y1 $x2 $y2 300")
    }
}
