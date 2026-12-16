package com.xu.adbpad.ui

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util

/** 系统信息格式化展示（替代 GenericTextActivity 的原始文本输出）。 */
class SystemInfoActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_system_info)
        val title = intent.getStringExtra("title") ?: "信息"
        val type = intent.getStringExtra("type") ?: "raw"
        val cmdMap = mapOf(
            "process" to "ps -A", "top" to "top -n 1", "disk" to "df",
            "battery" to "dumpsys battery", "meminfo" to "dumpsys meminfo",
            "network" to "ip addr; ip route",
        )
        val cmd = cmdMap[type] ?: intent.getStringExtra("cmd") ?: ""

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = title

        if (!AdbManager.isConnected()) {
            Util.toast(this, "请先连接设备")
            finish()
            return
        }
        val container = findViewById<LinearLayout>(R.id.infoContainer)
        val loading = findViewById<TextView>(R.id.textLoading)
        // 超时兜底：20 秒后如果还在加载，显示提示
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (loading.visibility == View.VISIBLE) {
                loading.text = "加载超时，请检查设备连接后重试"
            }
        }, 20000)
        val isConnected = AdbManager.isConnected()
        Util.bg {
            if (!isConnected) {
                runOnUiThread {
                    loading.visibility = View.GONE
                    val tv = TextView(this@SystemInfoActivity)
                    tv.text = "连接已断开，请到设置页重新连接"
                    tv.setPadding(16, 16, 16, 16)
                    container.addView(tv)
                }
            } else {
              var raw: String? = null
              var errMsg: String? = null
              val future = java.util.concurrent.CompletableFuture.supplyAsync {
                  AdbManager.shell(cmd, 15000)
              }
              try {
                  raw = future.get(20, java.util.concurrent.TimeUnit.SECONDS)
              } catch (e: java.util.concurrent.TimeoutException) {
                  future.cancel(true)
                  errMsg = "加载超时"
              } catch (e: Exception) {
                  errMsg = "加载失败:${e.message}"
              }
              runOnUiThread {
                  loading.visibility = View.GONE
                  if (raw != null) {
                      container.removeAllViews()
                      when (type) {
                          "process" -> renderProcess(container, raw)
                          "disk" -> renderDisk(container, raw)
                          "battery" -> renderBattery(container, raw)
                          "meminfo" -> renderMemInfo(container, raw)
                          "top" -> renderTop(container, raw)
                          "network" -> renderNetwork(container, raw)
                          else -> renderRaw(container, raw)
                      }
                  } else {
                      val tv = TextView(this@SystemInfoActivity)
                      tv.text = errMsg ?: "未知错误"
                      tv.setPadding(16, 16, 16, 16)
                      tv.textSize = 14f
                      container.addView(tv)
                  }
              }
            }
        }
    }

    private fun dip(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun addCard(container: LinearLayout, title: String): LinearLayout {
        val card = android.view.View.inflate(this, R.layout.item_info_card, null) as com.google.android.material.card.MaterialCardView
        card.findViewById<TextView>(R.id.infoCardTitle).text = title
        container.addView(card)
        return card.findViewById(R.id.infoCardBody)
    }

    private fun addRow(parent: LinearLayout, label: String, value: String) {
        if (value.isBlank()) return
        val ctx = this
        val row = android.widget.LinearLayout(ctx)
        row.orientation = android.widget.LinearLayout.HORIZONTAL
        row.setPadding(0, dip(3), 0, dip(3))
        val tv1 = TextView(ctx)
        tv1.text = label
        tv1.textSize = 13f
        tv1.setTextColor(ContextCompat.getColor(ctx, android.R.color.darker_gray))
        tv1.layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 0.4f)
        val tv2 = TextView(ctx)
        tv2.text = value
        tv2.textSize = 13f
        tv2.setTextColor(ContextCompat.getColor(ctx, android.R.color.primary_text_light))
        tv2.layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 0.6f)
        row.addView(tv1)
        row.addView(tv2)
        parent.addView(row)
    }

    private fun renderProcess(container: LinearLayout, raw: String) {
        val lines = raw.lines().filter { it.isNotBlank() }
        val body = addCard(container, "运行中的进程 (${lines.size - 1} 个)")
        for (line in lines.drop(1)) {
            val tokens = line.trim().split(Regex("\\s+"))
            if (tokens.size < 9) continue
            addRow(body, "${tokens[0]} · ${tokens[1]}", tokens.drop(8).joinToString(" "))
        }
    }

    private fun renderTop(container: LinearLayout, raw: String) {
        val cpuLine = raw.lines().firstOrNull { it.contains("cpu") && !it.contains("Idle") }
        val memLine = raw.lines().firstOrNull { it.contains("Mem:") }
        val body = addCard(container, "系统负载")
        if (cpuLine != null) addRow(body, "CPU", cpuLine.trim())
        if (memLine != null) addRow(body, "内存", memLine.trim())
        val procLines = raw.lines().filter { it.trim().matches(Regex("\\d+\\s+.*")) }
        if (procLines.isNotEmpty()) {
            val body2 = addCard(container, "资源占用 TOP ${minOf(procLines.size, 10)}")
            for (line in procLines.take(10)) {
                val tokens = line.trim().split(Regex("\\s+"))
                if (tokens.size >= 12) {
                    addRow(body2, "PID ${tokens[0]}", "${tokens.last()}  CPU:${tokens[9]}%")
                }
            }
        }
    }

    private fun humanSize(kb: Long): String = when {
        kb >= 1024L * 1024 * 1024 -> String.format("%.1f GB", kb / 1024.0 / 1024 / 1024)
        kb >= 1024L * 1024 -> String.format("%.1f GB", kb / 1024.0 / 1024)
        kb >= 1024L -> String.format("%.1f MB", kb / 1024.0)
        else -> "$kb KB"
    }

    private fun renderDisk(container: LinearLayout, raw: String) {
        val body = addCard(container, "磁盘空间")
        var found = false
        for (line in raw.lines()) {
            val t = line.trim()
            if (!t.startsWith("/")) continue
            val tokens = t.split(Regex("\\s+"))
            if (tokens.size < 4) continue
            found = true
            // 兼容两种输出:带 -h(单位跟在数字后)与纯 df(1K 块)
            val fs = tokens[0]
            val sizeTok = tokens[1]
            val usedTok = tokens[2]
            val freeTok = tokens[3]
            val mount = if (tokens.size >= 6) tokens.drop(5).joinToString(" ") else fs
            val card = addCard(container, mount)
            addRow(card, "文件系统", fs)
            if (sizeTok.endsWith("G") || sizeTok.endsWith("M") || sizeTok.endsWith("K")) {
                addRow(card, "总容量", sizeTok)
                addRow(card, "已使用", usedTok)
                addRow(card, "剩余", freeTok)
            } else {
                val size = sizeTok.toLongOrNull()
                val used = usedTok.toLongOrNull()
                val free = freeTok.toLongOrNull()
                if (size != null && used != null && free != null) {
                    addRow(card, "总容量", humanSize(size))
                    addRow(card, "已使用", humanSize(used))
                    addRow(card, "剩余", humanSize(free))
                }
            }
        }
        if (!found) addRow(body, "", "未获取到磁盘信息")
    }

    private fun renderBattery(container: LinearLayout, raw: String) {
        val body = addCard(container, "电池状态")
        val labels = mapOf(
            "AC powered" to "交流电源", "USB powered" to "USB 供电",
            "Wireless powered" to "无线充电", "status" to "状态",
            "health" to "健康度", "present" to "电池存在", "level" to "电量",
            "scale" to "满刻度", "voltage" to "电压", "temperature" to "温度",
            "technology" to "电池类型", "Charge counter" to "充电计数",
            "Max charging current" to "最大充电电流", "Max charging voltage" to "最大充电电压",
        )
        val statusMap = mapOf(1 to "未知", 2 to "充电中", 3 to "放电中", 4 to "未充电", 5 to "已充满")
        val healthMap = mapOf(1 to "未知", 2 to "良好", 3 to "过热", 4 to "已损坏", 5 to "过压", 6 to "未知", 7 to "过冷")
        for (line in raw.lines()) {
            val t = line.trim()
            val idx = t.indexOf(": ")
            if (idx !in 1..40) continue
            val key = t.substring(0, idx).trim()
            var value = t.substring(idx + 2).trim()
            if (key == "status") value = statusMap[value.toIntOrNull()] ?: value
            if (key == "health") value = healthMap[value.toIntOrNull()] ?: value
            if (key == "temperature") value = value.toIntOrNull()?.let { "%.1f°C".format(it / 10.0) } ?: value
            if (key == "voltage") value = "$value mV"
            addRow(body, labels[key] ?: key, value)
        }
    }

    private fun renderMemInfo(container: LinearLayout, raw: String) {
        val body = addCard(container, "内存概览")
        var appSection = false
        var appBody: LinearLayout? = null
        for (line in raw.lines()) {
            val t = line.trim()
            when {
                t.startsWith("Total PSS by process") -> { appSection = true; appBody = addCard(container, "按进程内存占用"); continue }
                t.startsWith("Total PSS by OOM") || t.startsWith("Total PSS by category") -> { appSection = false; continue }
                t.startsWith("Total PSS:") -> { addRow(body, "总 PSS", t.substringAfter(":").trim()); continue }
            }
            if (appSection && t.isNotBlank() && !t.startsWith("**")) {
                addRow(appBody ?: continue, "", t)
            } else if (!appSection && t.isNotBlank() && t.contains(": ")) {
                val idx = t.indexOf(": ")
                if (idx > 0 && idx < 40) addRow(body, t.substring(0, idx).trim(), t.substring(idx + 2).trim())
            }
        }
    }

    private fun renderNetwork(container: LinearLayout, raw: String) {
        val body = addCard(container, "网络接口")
        for (line in raw.lines()) {
            val t = line.trim()
            if (t.startsWith("inet ")) addRow(body, "IP", t)
            else if (t.startsWith("link/") || t.contains("state")) addRow(body, "接口", t)
            else if (t.startsWith("default") || t.contains("via")) addRow(body, "路由", t)
        }
    }

    private fun renderRaw(container: LinearLayout, raw: String) {
        val body = addCard(container, "输出")
        val tv = TextView(this)
        tv.text = raw
        tv.textSize = 13f
        tv.typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.NORMAL)
        tv.setTextIsSelectable(true)
        tv.setPadding(0, 4, 0, 4)
        body.addView(tv)
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
