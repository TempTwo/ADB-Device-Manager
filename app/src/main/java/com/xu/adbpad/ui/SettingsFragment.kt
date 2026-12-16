package com.xu.adbpad.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.xu.adbpad.MainActivity
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.AdbScanner
import com.xu.adbpad.core.Prefs
import com.xu.adbpad.core.Util
import com.xu.adbpad.core.userMessage

/** 设置页:管理设备连接(输入 IP 连接 / 扫描附近设备 / 保存的设备 / 断开)。 */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var editIp: EditText
    private lateinit var editPort: EditText
    private lateinit var textStatus: TextView
    private lateinit var boxSaved: LinearLayout
    private lateinit var btnConnect: Button
    private lateinit var btnScan: Button
    private lateinit var textScanStatus: TextView
    private lateinit var boxScanResults: LinearLayout
    private var scanning = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        editIp = view.findViewById(R.id.editIp)
        editPort = view.findViewById(R.id.editPort)
        textStatus = view.findViewById(R.id.textStatus)
        boxSaved = view.findViewById(R.id.boxSaved)
        btnConnect = view.findViewById(R.id.btnConnect)
        btnScan = view.findViewById(R.id.btnScan)
        textScanStatus = view.findViewById(R.id.textScanStatus)
        boxScanResults = view.findViewById(R.id.boxScanResults)

        val ctx = requireContext().applicationContext
        editIp.setText(Prefs.lastIp(ctx))
        editPort.setText(Prefs.lastPort(ctx).toString())

        btnConnect.setOnClickListener { connect() }
        view.findViewById<Button>(R.id.btnDisconnect).setOnClickListener {
            AdbManager.disconnect()
            refreshState()
            (activity as? MainActivity)?.refreshSubtitle()
        }
        btnScan.setOnClickListener { startScan() }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val pairBtn = com.google.android.material.button.MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            pairBtn.text = "无线调试配对 (Android 11+)"
            pairBtn.isAllCaps = false
            pairBtn.textSize = 14f
            
            val plp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            plp.topMargin = 12
            pairBtn.layoutParams = plp
            pairBtn.setOnClickListener {
                startActivity(android.content.Intent(requireContext(), com.xu.adbpad.ui.PairActivity::class.java))
            }
            val parent = btnScan.parent as LinearLayout
            parent.addView(pairBtn, parent.indexOfChild(btnScan) + 1)
        }

        renderSaved()
        refreshState()
    }

    private fun startScan() {
        if (scanning) return
        scanning = true
        btnScan.isEnabled = false
        boxScanResults.removeAllViews()
        textScanStatus.text = "正在扫描…"
        Util.bg {
            try {
                val prefix = AdbScanner.subnetPrefix()
                if (prefix == null) {
                    main.post {
                        if (isAdded) {
                            scanning = false
                            btnScan.isEnabled = true
                            textScanStatus.text = "未获取到局域网地址,请确认已连接 WiFi"
                        }
                    }
                    return@bg
                }
                val results = AdbScanner.scan(prefix) { d, total ->
                    main.post {
                        if (isAdded && scanning) textScanStatus.text = "正在扫描 $prefix x($d/$total)…"
                    }
                }
                main.post {
                    if (!isAdded) return@post
                    scanning = false
                    btnScan.isEnabled = true
                    if (results.isEmpty()) {
                        textScanStatus.text = "未发现开启了网络调试的设备($prefix x,端口 5555)"
                    } else {
                        textScanStatus.text = "发现 ${results.size} 台设备,点按连接:"
                        for (r in results) addScanRow(r)
                    }
                }
            } catch (e: Exception) {
                main.post {
                    if (isAdded) {
                        scanning = false
                        btnScan.isEnabled = true
                        textScanStatus.text = "扫描失败:${e.userMessage()}"
                    }
                }
            }
        }
    }

    private fun addScanRow(host: String) {
        val row = TextView(requireContext())
        row.text = "▶  $host"
        row.textSize = 14f
        row.setPadding(0, 14, 0, 14)
        boxScanResults.addView(row)
        row.setOnClickListener {
            val ip = host.substringBeforeLast(':')
            val port = host.substringAfterLast(':').toIntOrNull() ?: AdbManager.DEFAULT_PORT
            editIp.setText(ip)
            editPort.setText(port.toString())
            connect()
        }
    }

    private fun refreshState() {
        val host = AdbManager.currentHost
        textStatus.text = if (host != null) "已连接:$host" else "未连接"
    }

    private fun connect() {
        val ip = editIp.text.toString().trim()
        val port = editPort.text.toString().trim().toIntOrNull() ?: AdbManager.DEFAULT_PORT
        if (ip.isEmpty()) {
            Util.toast(context, "请输入目标设备 IP 地址")
            return
        }
        val appCtx = requireContext().applicationContext
        Prefs.saveLast(appCtx, ip, port)
        btnConnect.isEnabled = false
        textStatus.text = "连接中…如设备弹出授权确认,请在设备上点击“允许”"
        Util.bg {
            try {
                AdbManager.connectBlocking(appCtx, ip, port, 45000)
                Prefs.addDevice(appCtx, "$ip:$port")
                main.post {
                    if (isAdded) {
                        refreshState()
                        renderSaved()
                        (activity as? MainActivity)?.refreshSubtitle()
                        Util.toast(context, "连接成功,可回到主页操作设备")
                    }
                }
            } catch (e: Exception) {
                main.post {
                    if (isAdded) {
                        refreshState()
                        textStatus.text = "连接失败:${e.userMessage()}"
                    }
                }
            } finally {
                main.post {
                    if (isAdded) btnConnect.isEnabled = true
                }
            }
        }
    }

    private fun renderSaved() {
        val ctx = context?.applicationContext ?: return
        boxSaved.removeAllViews()
        val devices = Prefs.savedDevices(ctx)
        if (devices.isEmpty()) {
            val tv = TextView(requireContext())
            tv.text = "(暂无,连接成功后自动保存)"
            tv.textSize = 12f
            tv.setPadding(0, 8, 0, 0)
            boxSaved.addView(tv)
            return
        }
        for (host in devices) {
            val row = TextView(requireContext())
            row.text = "▶  $host"
            row.textSize = 14f
            row.setPadding(0, 14, 0, 14)
            boxSaved.addView(row)
            row.setOnClickListener {
                val ip = host.substringBeforeLast(':')
                val port = host.substringAfterLast(':').toIntOrNull() ?: AdbManager.DEFAULT_PORT
                editIp.setText(ip)
                editPort.setText(port.toString())
                connect()
            }
            row.setOnLongClickListener {
                Ui.confirm(requireActivity(), "删除设备", "不再保存 $host ?", {
                    Prefs.removeDevice(ctx, host)
                    renderSaved()
                })
                true
            }
        }
    }
}
