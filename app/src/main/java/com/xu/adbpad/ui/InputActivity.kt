package com.xu.adbpad.ui

import android.os.Bundle
import android.view.MenuItem
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util

/** 遥控器风格按键与输入（去除坐标点击/滑动）。 */
class InputActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_input)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (!Ui.ensureConnected(this)) { finish(); return }

        val editText = findViewById<EditText>(R.id.editText)

        fun key(code: Int) = runCmd("input keyevent $code")

        findViewById<Button>(R.id.btnSendText).setOnClickListener {
            var t = editText.text.toString().replace("\n", " ").trim()
            if (t.isNotEmpty()) {
                t = t.replace("'", "'\\''").replace(" ", "%s")
                runCmd("input text ${AdbManager.quote(t)}")
            }
        }
        findViewById<Button>(R.id.btnEnter).setOnClickListener { key(66) }

        // D-Pad
        findViewById<Button>(R.id.btnUp).setOnClickListener { key(19) }
        findViewById<Button>(R.id.btnDown).setOnClickListener { key(20) }
        findViewById<Button>(R.id.btnLeft).setOnClickListener { key(21) }
        findViewById<Button>(R.id.btnRight).setOnClickListener { key(22) }
        findViewById<Button>(R.id.btnOk).setOnClickListener { key(23) }

        // 常用按键
        findViewById<Button>(R.id.btnHome).setOnClickListener { key(3) }
        findViewById<Button>(R.id.btnBack).setOnClickListener { key(4) }
        findViewById<Button>(R.id.btnMenu).setOnClickListener { key(82) }
        findViewById<Button>(R.id.btnRecent).setOnClickListener { key(187) }
        findViewById<Button>(R.id.btnVolUp).setOnClickListener { key(24) }
        findViewById<Button>(R.id.btnVolDown).setOnClickListener { key(25) }
        findViewById<Button>(R.id.btnPower).setOnClickListener { key(26) }
        findViewById<Button>(R.id.btnMute).setOnClickListener { key(164) }
        findViewById<Button>(R.id.btnDelete).setOnClickListener { key(67) }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    private fun runCmd(cmd: String) {
        Util.bg {
            try { AdbManager.shell(cmd, 15000) } catch (e: Exception) {
                runOnUiThread { Ui.err(this@InputActivity, e) }
            }
        }
    }
}
