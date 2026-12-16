package com.xu.adbpad.ui

import android.os.Bundle
import android.view.MenuItem
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util

class DisplayActivity : AppCompatActivity() {

    private lateinit var textWm: TextView
    private lateinit var textBright: TextView
    private lateinit var seekBright: SeekBar
    private lateinit var swAutoBright: Switch
    private lateinit var swAutoRotate: Switch
    private var updating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_display)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (!Ui.ensureConnected(this)) {
            finish()
            return
        }
        textWm = findViewById(R.id.textWm)
        textBright = findViewById(R.id.textBright)
        seekBright = findViewById(R.id.seekBright)
        swAutoBright = findViewById(R.id.swAutoBright)
        swAutoRotate = findViewById(R.id.swAutoRotate)

        val editW = findViewById<EditText>(R.id.editW)
        val editH = findViewById<EditText>(R.id.editH)
        val editDensity = findViewById<EditText>(R.id.editDensity)
        val editTimeout = findViewById<EditText>(R.id.editTimeout)

        findViewById<Button>(R.id.btnWmSet).setOnClickListener {
            val w = editW.text.toString().toIntOrNull()
            val h = editH.text.toString().toIntOrNull()
            if (w == null || h == null || w < 100 || h < 100) {
                Util.toast(this, "请输入有效的宽高")
                return@setOnClickListener
            }
            runCmd("wm size ${w}x${h}")
        }
        findViewById<Button>(R.id.btnWmReset).setOnClickListener { runCmd("wm size reset") }
        findViewById<Button>(R.id.btnDenSet).setOnClickListener {
            val d = editDensity.text.toString().toIntOrNull()
            if (d == null || d < 60) {
                Util.toast(this, "请输入有效的 DPI")
                return@setOnClickListener
            }
            runCmd("wm density $d")
        }
        findViewById<Button>(R.id.btnDenReset).setOnClickListener { runCmd("wm density reset") }
        findViewById<Button>(R.id.btnPortrait).setOnClickListener {
            runCmd("settings put system accelerometer_rotation 0")
            runCmd("settings put system user_rotation 0")
        }
        findViewById<Button>(R.id.btnLandscape).setOnClickListener {
            runCmd("settings put system accelerometer_rotation 0")
            runCmd("settings put system user_rotation 1")
        }
        findViewById<Button>(R.id.btnTimeout).setOnClickListener {
            val m = editTimeout.text.toString().toIntOrNull()
            if (m == null || m < 1) {
                Util.toast(this, "请输入有效分钟数")
                return@setOnClickListener
            }
            runCmd("settings put system screen_off_timeout ${m * 60000}")
        }
        findViewById<Button>(R.id.btnWifiOn).setOnClickListener { runCmd("svc wifi enable") }
        findViewById<Button>(R.id.btnWifiOff).setOnClickListener { runCmd("svc wifi disable") }
        findViewById<Button>(R.id.btnDataOn).setOnClickListener { runCmd("svc data enable") }
        findViewById<Button>(R.id.btnDataOff).setOnClickListener { runCmd("svc data disable") }

        seekBright.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                textBright.text = "亮度预览:$progress"
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}

            override fun onStopTrackingTouch(sb: SeekBar?) {
                runCmd("settings put system screen_brightness ${seekBright.progress}")
            }
        })
        swAutoBright.setOnCheckedChangeListener { _, checked ->
            if (!updating) runCmd("settings put system screen_brightness_mode ${if (checked) 1 else 0}")
        }
        swAutoRotate.setOnCheckedChangeListener { _, checked ->
            if (!updating) runCmd("settings put system accelerometer_rotation ${if (checked) 1 else 0}")
        }

        load()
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
                runOnUiThread { load() }
            } catch (e: Exception) {
                runOnUiThread { Ui.err(this@DisplayActivity, e) }
            }
        }
    }

    private fun load() {
        Util.bg {
            try {
                val out = AdbManager.shell(
                    "wm size; wm density; " +
                        "echo __B__; settings get system screen_brightness; " +
                        "echo __AM__; settings get system screen_brightness_mode; " +
                        "echo __AR__; settings get system accelerometer_rotation; " +
                        "echo __TO__; settings get system screen_off_timeout",
                    20000,
                )
                val brightness = out.substringAfter("__B__", "").substringBefore("__AM__").trim()
                val autoMode = out.substringAfter("__AM__", "").substringBefore("__AR__").trim()
                val autoRotate = out.substringAfter("__AR__", "").substringBefore("__TO__").trim()
                val timeout = out.substringAfter("__TO__", "").trim()
                runOnUiThread {
                    updating = true
                    textWm.text = out.substringBefore("__B__").trim()
                    val b = brightness.toIntOrNull() ?: -1
                    if (b in 0..255) {
                        seekBright.progress = b
                        textBright.text = "当前亮度:$b"
                    } else if (b > 0) {
                        textBright.text = "当前亮度:$b(超出范围,不做映射)"
                    }
                    swAutoBright.isChecked = autoMode == "1"
                    swAutoRotate.isChecked = autoRotate == "1"
                    if (timeout.isNotEmpty() && timeout != "null") {
                        textBright.text = textBright.text.toString() + "  ·  熄屏:${timeout.toIntOrNull()?.div(60000)} 分钟"
                    }
                    updating = false
                }
            } catch (e: Exception) {
                runOnUiThread { Ui.err(this@DisplayActivity, e) }
            }
        }
    }
}
