package com.xu.adbpad.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util
import com.xu.adbpad.core.userMessage

class ScreenshotActivity : AppCompatActivity() {

    private var png: ByteArray? = null
    private lateinit var image: ImageView
    private lateinit var hint: TextView
    private lateinit var meta: TextView
    private lateinit var progress: View

    private val saveDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) doSave(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_screenshot)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        image = findViewById(R.id.image)
        hint = findViewById(R.id.textHint)
        meta = findViewById(R.id.textMeta)
        progress = findViewById(R.id.progress)
        findViewById<Button>(R.id.btnCapture).setOnClickListener { capture() }
        findViewById<Button>(R.id.btnSave).setOnClickListener {
            if (png == null) {
                Util.toast(this, "还没有截屏")
            } else {
                saveDoc.launch("adbpad_screenshot_${System.currentTimeMillis() / 1000}.png")
            }
        }
        if (!Ui.ensureConnected(this)) {
            finish()
            return
        }
        capture()
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun capture() {
        progress.visibility = View.VISIBLE
        hint.text = "正在截屏…"
        Util.bg {
            try {
                var data = AdbManager.execBytes("screencap -p", 30000)
                if (data.size < 8 || data[0] != 0x89.toByte()) {
                    // 部分设备输出被污染,改用临时文件方式
                    AdbManager.shell("screencap -p /data/local/tmp/.adbpad_sc.png", 30000)
                    data = AdbManager.pullBytes("/data/local/tmp/.adbpad_sc.png", 30000)
                    AdbManager.shell("rm -f /data/local/tmp/.adbpad_sc.png", 10000)
                }
                val bmp = BitmapFactory.decodeByteArray(data, 0, data.size)
                runOnUiThread {
                    progress.visibility = View.GONE
                    if (bmp == null) {
                        hint.text = "截屏解码失败(输出 ${data.size} 字节)"
                    } else {
                        hint.text = ""
                        image.setImageBitmap(bmp)
                        png = data
                        meta.text = "分辨率 ${bmp.width}×${bmp.height} · 大小 ${Util.humanSize(data.size.toLong())}"
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progress.visibility = View.GONE
                    hint.text = "截屏失败:${e.userMessage()}"
                }
            }
        }
    }

    private fun doSave(uri: Uri) {
        val data = png ?: return
        Util.bg {
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(data) }
                    ?: throw java.io.IOException("无法写入所选位置")
                runOnUiThread { Util.toast(this@ScreenshotActivity, "已保存到平板") }
            } catch (e: Exception) {
                runOnUiThread { Ui.err(this@ScreenshotActivity, e) }
            }
        }
    }
}
