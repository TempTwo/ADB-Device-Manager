package com.xu.adbpad.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.xu.adbpad.MainActivity
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Collectors
import com.xu.adbpad.core.DeviceInfo
import com.xu.adbpad.core.Util
import android.os.Build
import com.xu.adbpad.core.userMessage

/** 主页:设备信息 + 全部设备操作入口。 */
class MainFragment : Fragment(R.layout.fragment_main) {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var dotStatus: View
    private lateinit var textBanner: TextView
    private lateinit var boxInfo: LinearLayout

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        dotStatus = view.findViewById(R.id.dotStatus)
        textBanner = view.findViewById(R.id.textBanner)
        boxInfo = view.findViewById(R.id.boxInfo)

        view.findViewById<View>(R.id.cardBanner).setOnClickListener {
            (activity as? MainActivity)?.openSettings()
        }
        view.findViewById<View>(R.id.btnRefresh).setOnClickListener { loadInfo() }
        view.findViewById<View>(R.id.btnProps).setOnClickListener {
            if (!Ui.ensureConnected(requireActivity())) return@setOnClickListener
            startActivity(
                Intent(requireContext(), GenericTextActivity::class.java)
                    .putExtra("title", "系统属性")
                    .putExtra("cmd", "getprop"),
            )
        }

        buildTools(view.findViewById(R.id.toolGrid))
        refreshBanner()
        if (AdbManager.isConnected() && boxInfo.childCount == 0) loadInfo()
    }

    override fun onResume() {
        super.onResume()
        refreshBanner()
    }

    private fun refreshBanner() {
        val connected = AdbManager.isConnected()
        dotStatus.setBackgroundColor(if (connected) 0xFF2E7D32.toInt() else 0xFFBDBDBD.toInt())
        textBanner.text = if (connected) "已连接:${AdbManager.currentHost}" else "未连接设备,点此前往设置连接"
    }

    private data class Tool(
        val title: String,
        val sub: String,
        val activity: Class<*>? = null,
        val cmd: String? = null,
    )

    private fun buildTools(grid: android.widget.LinearLayout) {
        val tools = listOf(
            Tool("应用管理", "安装 / 卸载 / 更新 / 停用", AppsActivity::class.java),
            Tool("文件管理", "浏览 / 上传 / 下载 / 删除", FilesActivity::class.java),
            Tool("截屏预览", "查看并保存设备屏幕", ScreenshotActivity::class.java),
            Tool("按键与输入", "遥控设备按键与文字", InputActivity::class.java),
            Tool("电源控制", "重启 / 关机 / 常亮", PowerActivity::class.java),
            Tool("显示与亮度", "分辨率 / 亮度 / 旋转", DisplayActivity::class.java),
            Tool("实时日志", "查看设备运行日志", LogcatActivity::class.java),
            Tool("进程列表", "正在运行的程序", SystemInfoActivity::class.java, "process"),
            Tool("性能监控", "CPU 与内存负载", SystemInfoActivity::class.java, "top"),
            Tool("磁盘空间", "各分区存储占用", SystemInfoActivity::class.java, "disk"),
            Tool("电池详情", "电量与充电状态", SystemInfoActivity::class.java, "battery"),
            Tool("内存详情", "各应用内存占用", SystemInfoActivity::class.java, "meminfo"),
            Tool("网络状态", "IP 与路由信息", SystemInfoActivity::class.java, "network"),
        )
        for (t in tools) {
            val card = layoutInflater.inflate(R.layout.item_tool, grid, false)
            card.findViewById<TextView>(R.id.textToolTitle).text = t.title
            card.findViewById<TextView>(R.id.textToolSub).text = t.sub
            grid.addView(card)
            card.setOnClickListener {
                if (!Ui.ensureConnected(requireActivity())) return@setOnClickListener
                if (t.activity != null) {
                    val intent = Intent(requireContext(), t.activity)
                    if (t.cmd != null) {
                        intent.putExtra("title", t.title)
                        intent.putExtra("cmd", t.cmd)
                        intent.putExtra("type", t.cmd)
                    }
                    startActivity(intent)
                } else {
                    startActivity(
                        Intent(requireContext(), GenericTextActivity::class.java)
                            .putExtra("title", t.title)
                            .putExtra("cmd", t.cmd),
                    )
                }
            }
        }
    }

    private fun loadInfo() {
        if (!AdbManager.isConnected()) {
            boxInfo.removeAllViews()
            val tv = TextView(requireContext())
            tv.text = "连接设备后自动显示信息"
            tv.textSize = 13f
            boxInfo.addView(tv)
            return
        }
        Util.bg {
            try {
                val info = Collectors.fetchDeviceInfo()
                main.post { if (isAdded) renderInfo(info) }
            } catch (e: Exception) {
                main.post { if (isAdded) Util.toast(context, "读取设备信息失败:${e.userMessage()}") }
            }
        }
    }

    private fun addRow(box: LinearLayout, title: String, value: String) {
        if (value.isBlank()) return
        val ctx = requireContext()
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, 8, 0, 8)
        val tv1 = TextView(ctx)
        tv1.text = title
        tv1.textSize = 13f
        tv1.setTextColor(ContextCompat.getColor(ctx, android.R.color.darker_gray))
        tv1.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.38f)
        val tv2 = TextView(ctx)
        tv2.text = value
        tv2.textSize = 13.5f
        tv2.typeface = android.graphics.Typeface.MONOSPACE
        tv2.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.62f)
        row.addView(tv1)
        row.addView(tv2)
        box.addView(row)
    }

    private fun renderInfo(info: DeviceInfo) {
        refreshBanner()
        boxInfo.removeAllViews()
        addRow(boxInfo, "型号", "${info.brand} ${info.model}")
        addRow(boxInfo, "设备代号", info.device)
        addRow(boxInfo, "系统", "Android ${info.androidVersion} (API ${info.sdk})")
        addRow(boxInfo, "安全补丁", info.patch)
        addRow(boxInfo, "序列号", info.serial)
        addRow(boxInfo, "主板平台", info.board)
        addRow(
            boxInfo, "CPU", buildString {
                append(info.abi)
                if (info.cpuCores > 0) append(" × ${info.cpuCores} 核")
            },
        )
        if (info.memTotalKb > 0) {
            val used = info.memTotalKb - info.memAvailKb
            addRow(
                boxInfo, "内存", "${Util.humanSize(used * 1024)} / ${Util.humanSize(info.memTotalKb * 1024)}" +
                    "  (可用 ${Util.humanSize(info.memAvailKb * 1024)})",
            )
        }
        for (s in info.storage.take(6)) {
            val pct = if (s.pct.isNotEmpty()) ", ${s.pct}" else ""
            addRow(boxInfo, "存储 ${s.mount}", "${s.used} / ${s.size}  (剩 ${s.free}$pct)")
        }
        addRow(boxInfo, "屏幕", "${info.screenSize}  @${info.density}dpi")
        val b = info.battery
        val level = b["level"]?.trim() ?: ""
        val temp = (b["temperature"]?.toIntOrNull() ?: 0) / 10.0
        val tech = (b["technology"] ?: "").trim()
        if (b.isNotEmpty() && !(level == "0" && temp == 0.0 && tech.isEmpty())) {
            addRow(
                boxInfo, "电池", "$level%  ${Collectors.batteryStatusText(b["status"])}" +
                    "  ${temp}℃  $tech",
            )
        }
        addRow(boxInfo, "IP 地址", info.ip)
        addRow(boxInfo, "运行时间", info.uptime)
        addRow(boxInfo, "内核", info.kernel)
        addRow(boxInfo, "指纹", info.fingerprint.take(90))
    }
}
