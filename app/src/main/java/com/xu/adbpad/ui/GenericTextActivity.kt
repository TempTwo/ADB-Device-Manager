package com.xu.adbpad.ui

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util
import com.xu.adbpad.core.userMessage

class GenericTextActivity : AppCompatActivity() {

    private lateinit var cmd: String
    private lateinit var textOut: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_generic)
        val title = intent.getStringExtra("title") ?: "输出"
        cmd = intent.getStringExtra("cmd") ?: "getprop"
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = title
        textOut = findViewById(R.id.textOut)
        findViewById<Button>(R.id.btnRefresh).setOnClickListener { run() }
        findViewById<Button>(R.id.btnCopy).setOnClickListener { Util.copyText(this, textOut.text.toString()) }
        if (!Ui.ensureConnected(this)) {
            finish()
            return
        }
        run()
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun run() {
        textOut.text = "执行中:$cmd\n…"
        Util.bg {
            try {
                val out = AdbManager.shell(cmd, 120000)
                runOnUiThread { textOut.text = out.ifBlank { "(无输出)" } }
            } catch (e: Exception) {
                runOnUiThread { textOut.text = "失败:${e.userMessage()}" }
            }
        }
    }
}
