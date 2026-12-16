package com.xu.adbpad.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.AppCollector
import com.xu.adbpad.core.AppInfo
import com.xu.adbpad.core.Util
import java.io.IOException

class AppDetailActivity : AppCompatActivity() {

    private lateinit var pkg: String
    private var app: AppInfo? = null
    private var apkPaths: List<String> = emptyList()

    private val pickApk = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Ui.installApk(this, uri)
    }
    private val exportApk =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")) { uri ->
            if (uri != null) doExport(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)
        pkg = intent.getStringExtra("pkg") ?: ""
        if (pkg.isEmpty()) {
            finish()
            return
        }
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = pkg
        if (!Ui.ensureConnected(this)) {
            finish()
            return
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

    private fun load() {
        Util.bg {
            try {
                val info = AppCollector.fetchOne(pkg)
                val paths = AdbManager.shell("pm path $pkg", 15000)
                    .lines()
                    .filter { it.startsWith("package:") }
                    .map { it.removePrefix("package:").trim() }
                val sizes = HashMap<String, Long>()
                if (paths.isNotEmpty()) {
                    val statOut = AdbManager.shell(
                        "stat -c '%s %n' " + paths.joinToString(" ") { AdbManager.quote(it) },
                        15000,
                    )
                    statOut.lines().forEach { line ->
                        val t = line.trim()
                        val sp = t.indexOf(' ')
                        if (sp > 0) {
                            val sz = t.substring(0, sp).toLongOrNull()
                            val name = t.substring(sp + 1).trim()
                            if (sz != null) sizes[name] = sz
                        }
                    }
                }
                runOnUiThread {
                    app = info
                    apkPaths = paths
                    render(info, paths, sizes)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Ui.err(this@AppDetailActivity, e)
                    finish()
                }
            }
        }
    }

    private fun addRow(box: LinearLayout, title: String, value: String) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, 6, 0, 6)
        val tv1 = TextView(this)
        tv1.text = title
        tv1.textSize = 13f
        tv1.setTextColor(ContextCompat.getColor(this, android.R.color.darker_gray))
        tv1.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.36f)
        val tv2 = TextView(this)
        tv2.text = value
        tv2.textSize = 13.5f
        tv2.typeface = android.graphics.Typeface.MONOSPACE
        tv2.setTextIsSelectable(true)
        tv2.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.64f)
        row.addView(tv1)
        row.addView(tv2)
        box.addView(row)
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button {
        val btn = Button(this)
        btn.text = label
        btn.isAllCaps = false
        val lp = GridLayout.LayoutParams(
            GridLayout.spec(GridLayout.UNDEFINED, 1f),
            GridLayout.spec(GridLayout.UNDEFINED, 1f),
        )
        val m = (4 * resources.displayMetrics.density).toInt()
        lp.setMargins(m, m, m, m)
        btn.layoutParams = lp
        btn.setOnClickListener { onClick() }
        return btn
    }

    private fun render(info: AppInfo?, paths: List<String>, sizes: Map<String, Long>) {
        val box = findViewById<LinearLayout>(R.id.detailBox)
        box.removeAllViews()
        val a = info
        if (a != null) {
            addRow(box, "包名", a.pkg)
            addRow(box, "版本", a.versionName.ifEmpty { "(无版本名)" } + "  code " + a.versionCode)
            addRow(box, "类型", buildString {
                append(if (a.isSystem) "系统应用" else "用户应用")
                if (!a.enabled) append(" · 已停用")
                if (a.suspended) append(" · 已暂停")
            })
            addRow(box, "首次安装", a.firstInstall)
            addRow(box, "最近更新", a.lastUpdate)
        }
        addRow(box, "APK 数量", "${paths.size} 个")
        var totalSize = 0L
        for (p in paths) {
            val sz = sizes[p] ?: 0L
            totalSize += sz
            addRow(box, "APK", "${Util.humanSize(sz)}  $p")
        }
        if (paths.isNotEmpty()) addRow(box, "APK 总大小", Util.humanSize(totalSize))

        val grid = findViewById<GridLayout>(R.id.actionGrid)
        grid.removeAllViews()
        grid.addView(actionButton("打开应用") { runCmd("monkey -p $pkg -c android.intent.category.LAUNCHER 1") })
        grid.addView(actionButton("强制停止") { runCmd("am force-stop $pkg") })
        grid.addView(actionButton("清除数据") {
            Ui.confirm(this, "清除数据", "清除 $pkg 的全部数据?") { runCmd("pm clear $pkg") }
        })
        grid.addView(
            actionButton(if (a?.enabled != false) "停用" else "启用") {
                if (a?.enabled != false) runCmd("pm disable-user --user 0 $pkg")
                else runCmd("pm enable $pkg")
            },
        )
        grid.addView(
            actionButton(if (a?.suspended == true) "取消暂停" else "暂停应用") {
                if (a?.suspended == true) runCmd("pm unsuspend $pkg") else runCmd("pm suspend $pkg")
            },
        )
        grid.addView(actionButton("安装更新") {
            pickApk.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
        })
        grid.addView(actionButton("导出 APK") { exportApk.launch("${pkg}.apk") })
        grid.addView(actionButton(if (a?.isSystem == true) "卸载(用户0)" else "卸载") {
            Ui.confirm(this, "卸载应用", "确定卸载 $pkg?") {
                runCmd(if (a?.isSystem == true) "pm uninstall --user 0 $pkg" else "pm uninstall $pkg", true)
            }
        })
        grid.addView(actionButton("卸载(保留数据)") {
            Ui.confirm(this, "卸载(保留数据)", "卸载 $pkg 但保留其数据?") {
                runCmd("pm uninstall -k --user 0 $pkg", true)
            }
        })

        val permBox = findViewById<LinearLayout>(R.id.permBox)
        permBox.removeAllViews()
        val perms = a?.perms ?: emptyList()
        if (perms.isEmpty()) {
            val tv = TextView(this)
            tv.text = "(未解析到权限信息)"
            tv.textSize = 12f
            permBox.addView(tv)
        } else {
            val granted = perms.filter { it.granted }
            val denied = perms.filter { !it.granted }
            val header = TextView(this)
            header.text = "已授予 ${granted.size} 个 · 未授予 ${denied.size} 个"
            header.textSize = 12f
            permBox.addView(header)
            for (p in granted) addPerm(permBox, "✓ ${p.name}", 0xFF2E7D32.toInt())
            for (p in denied) addPerm(permBox, "✗ ${p.name}", 0xFF9E9E9E.toInt())
        }
    }

    private fun addPerm(box: LinearLayout, text: String, color: Int) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 12f
        tv.setTextColor(color)
        tv.typeface = android.graphics.Typeface.MONOSPACE
        tv.setPadding(0, 4, 0, 4)
        box.addView(tv)
    }

    private fun runCmd(cmd: String, reload: Boolean = false) {
        Util.bg {
            try {
                val out = AdbManager.shell(cmd, 90000)
                runOnUiThread {
                    val failed = out.contains("Failure", true) || out.contains("Error", true)
                    if (failed) {
                        AlertDialog.Builder(this@AppDetailActivity)
                            .setTitle("操作失败")
                            .setMessage(out.trim().take(500))
                            .setPositiveButton("好的", null)
                            .show()
                    } else {
                        Util.toast(this@AppDetailActivity, "操作完成")
                    }
                    if (reload) load() else if (!failed && cmd.startsWith("pm ") || cmd.startsWith("am ")) load()
                }
            } catch (e: Exception) {
                runOnUiThread { Ui.err(this@AppDetailActivity, e) }
            }
        }
    }

    private fun doExport(uri: Uri) {
        val dlg = AlertDialog.Builder(this).setTitle("正在导出").setMessage(pkg).setCancelable(false).create()
        dlg.show()
        Util.bg {
            try {
                val paths = if (apkPaths.isNotEmpty()) apkPaths else AdbManager.shell("pm path $pkg", 15000)
                    .lines()
                    .filter { it.startsWith("package:") }
                    .map { it.removePrefix("package:").trim() }
                if (paths.isEmpty()) throw IOException("未找到 APK 路径")
                val os = contentResolver.openOutputStream(uri) ?: throw IOException("无法写入所选位置")
                val done = AdbManager.pullToStreamSize(paths[0], os)
                os.close()
                runOnUiThread {
                    runCatching { dlg.dismiss() }
                    Util.toast(this@AppDetailActivity, "导出完成:${Util.humanSize(done)}")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    runCatching { dlg.dismiss() }
                    Ui.err(this@AppDetailActivity, e)
                }
            }
        }
    }
}
