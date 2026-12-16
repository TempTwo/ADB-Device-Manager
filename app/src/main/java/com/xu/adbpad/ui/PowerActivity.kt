package com.xu.adbpad.ui

import android.os.Bundle
import android.view.MenuItem
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util

class PowerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_power)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (!Ui.ensureConnected(this)) {
            finish()
            return
        }
        confirmRun(findViewById(R.id.btnReboot), "重启设备", "目标设备将立即重启,继续?", "reboot")
        confirmRun(findViewById(R.id.btnRecovery), "重启到 Recovery", "设备将进入 Recovery 模式,继续?", "reboot recovery")
        confirmRun(findViewById(R.id.btnBootloader), "重启到 Bootloader", "设备将进入 Bootloader/Fastboot 模式,继续?", "reboot bootloader")
        confirmRun(findViewById(R.id.btnFastboot), "重启到 Fastbootd", "设备将进入用户空间 fastbootd 模式,继续?", "reboot fastboot")
        confirmRun(findViewById(R.id.btnShutdown), "关机", "目标设备将立即关机,继续?", "reboot -p")
        findViewById<Button>(R.id.btnSleep).setOnClickListener { runCmd("input keyevent 26") }

        val row = findViewById<LinearLayout>(R.id.stayonRow)
        val opts = listOf("关闭" to "false", "始终" to "true", "交流电" to "ac", "USB" to "usb", "无线充电" to "wireless")
        for ((label, arg) in opts) {
            val b = Button(this)
            b.text = label
            b.isAllCaps = false
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins(4, 0, 4, 0)
            b.layoutParams = lp
            b.setOnClickListener { runCmd("svc power stayon $arg") }
            row.addView(b)
        }
    }

    private fun confirmRun(btn: Button, title: String, msg: String, cmd: String) {
        btn.setOnClickListener {
            Ui.confirm(this, title, msg) { runCmd(cmd) }
        }
    }

    private fun runCmd(cmd: String) {
        Util.bg {
            try {
                AdbManager.shell(cmd, 15000)
                runOnUiThread { Util.toast(this@PowerActivity, "指令已发送:$cmd") }
            } catch (e: Exception) {
                // reboot 等命令会直接断开连接,属正常现象
                runOnUiThread {
                    if (AdbManager.isConnected()) {
                        Ui.err(this@PowerActivity, e)
                    } else {
                        Util.toast(this@PowerActivity, "指令已发送(连接已断开)")
                    }
                }
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
