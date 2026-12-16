package com.xu.adbpad.ui

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util
import com.xu.adbpad.pairing.NsdHelper
import com.xu.adbpad.pairing.PairingClient

/**
 * 无线调试配对(Android 11+,API < 30 时自动退出):
 * 1. 被控设备:开发者选项 → 无线调试 → 使用配对码配对设备
 * 2. 填入配对地址与配对码(Nsd 发现的配对服务会自动填充)
 * 3. 配对成功后自动发现连接端口并建立 TLS 连接
 */
class PairActivity : AppCompatActivity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var edAddr: EditText
    private lateinit var edCode: EditText
    private lateinit var textStatus: TextView
    private lateinit var boxFound: LinearLayout
    private lateinit var btnPair: Button
    private var nsd: NsdHelper? = null
    private val connectEndpoints = LinkedHashMap<String, Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Util.toast(this, "无线调试配对需要 Android 11 及以上")
            finish()
            return
        }
        setContentView(R.layout.activity_pair)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        edAddr = findViewById(R.id.edPairAddr)
        edCode = findViewById(R.id.edPairCode)
        textStatus = findViewById(R.id.textPairStatus)
        btnPair = findViewById(R.id.btnPairStart)

        btnPair.setOnClickListener { startPair() }
        findViewById<Button>(R.id.btnPairConnect).setOnClickListener { connectDiscovered() }

        textStatus.text = "正在搜索附近的无线调试服务…"
        nsd = NsdHelper(this, onFound = { type, name, host, port ->
            main.post { onServiceFound(type, name, host, port) }
        }, onLost = { _, _ -> })
        nsd?.start(NsdHelper.TYPE_PAIRING, NsdHelper.TYPE_CONNECT)
        if (!AdbManager.isConnected()) {
            Util.toast(this, "提示:也可先在“设置”页连接经典网络 ADB(5555)")
        }
    }

    private fun onServiceFound(type: String, name: String, host: String, port: Int) {
        if (type == NsdHelper.TYPE_PAIRING) {
            if (edAddr.text.isNullOrBlank()) edAddr.setText("$host:$port")
            textStatus.text = "发现配对服务 $host:$port(请填入 6 位配对码)"
        } else {
            connectEndpoints["$host:$port"] = port
            renderConnectList()
        }
    }

    private fun renderConnectList() {
        val label = findViewById<TextView>(R.id.textConnectList)
        if (connectEndpoints.isEmpty()) {
            label.text = "尚未发现连接端口(配对成功后自动出现)"
        } else {
            label.text = "发现的连接端口(点按连接):\n" + connectEndpoints.keys.joinToString("\n") { "• $it" }
        }
    }

    private fun connectDiscovered() {
        val first = connectEndpoints.entries.firstOrNull() ?: run {
            Util.toast(this, "尚未发现连接端口")
            return
        }
        doConnect(first.key, first.value)
    }

    private fun startPair() {
        val addr = edAddr.text.toString().trim()
        val code = edCode.text.toString().trim()
        if (addr.isEmpty() || code.isEmpty()) {
            Util.toast(this, "请填写配对地址与 6 位配对码")
            return
        }
        val host = addr.substringBeforeLast(':')
        val port = addr.substringAfterLast(':').toIntOrNull() ?: run {
            Util.toast(this, "配对地址格式应为 IP:端口")
            return
        }
        btnPair.isEnabled = false
        textStatus.text = "正在配对…"
        Util.bg {
            val result = PairingClient.pair(applicationContext, host, port, code)
            main.post {
                btnPair.isEnabled = true
                textStatus.text = result.message
                if (result.ok) {
                    Util.toast(this, "配对成功")
                }
            }
        }
    }

    private fun doConnect(host: String, port: Int) {
        textStatus.text = "正在连接 $host:$port…"
        Util.bg {
            try {
                val ctx = applicationContext
                AdbManager.connectTlsBlocking(ctx, host, port, 30000)
                main.post {
                    textStatus.text = "已连接 $host:$port"
                    Util.toast(this@PairActivity, "已连接!")
                    runOnUiThread { finish() }
                }
            } catch (e: Exception) {
                main.post {
                    textStatus.text = "连接失败:${e.message}"
                    Util.toast(this@PairActivity, "连接失败:${e.message}")
                }
            }
        }
    }

    override fun onDestroy() {
        nsd?.stop()
        nsd = null
        super.onDestroy()
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
