package com.xu.adbpad.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.AppCollector
import com.xu.adbpad.core.AppInfo
import com.xu.adbpad.core.Util
import com.xu.adbpad.core.userMessage
import java.io.IOException

/** 应用管理:列表 / 搜索 / 安装 / 卸载 / 更新 / 停用启用等。 */
class AppsActivity : AppCompatActivity() {

    private val main = Handler(Looper.getMainLooper())
    private var all: List<AppInfo> = emptyList()
    private var showSystem = false
    private var statusFilter = "全部"
    private var query = ""
    private lateinit var adapter: AppAdapter
    private lateinit var textCount: TextView
    private lateinit var textEmpty: TextView
    private lateinit var progress: View
    private var pendingExport: AppInfo? = null

    private val pickApk = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Ui.installApk(this, uri)
    }

    private val exportApk =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")) { uri ->
            val app = pendingExport
            if (uri != null && app != null) doExport(app, uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_apps)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        textCount = findViewById(R.id.textCount)
        textEmpty = findViewById(R.id.textEmpty)
        progress = findViewById(R.id.progress)

        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = AppAdapter()
        recycler.adapter = adapter

        findViewById<EditText>(R.id.editSearch).addTextChangedListener { t ->
            query = t?.toString()?.trim() ?: ""
            applyFilter()
        }
        findViewById<CheckBox>(R.id.checkSystem).setOnCheckedChangeListener { _, c ->
            showSystem = c
            applyFilter()
        }
        findViewById<View>(R.id.btnReload).setOnClickListener { load() }
        findViewById<View>(R.id.fabInstall).setOnClickListener {
            if (!Ui.ensureConnected(this)) return@setOnClickListener
            pickApk.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
        }

        if (!Ui.ensureConnected(this)) {
            finish()
            return
        }
        initFilterRow()

        load()
    }

    private fun initFilterRow() {
        val row = findViewById<LinearLayout>(R.id.filterRow)
        val filters = listOf("全部", "已启用", "已停用", "已暂停", "系统", "用户")
        for (f in filters) {
            val b = com.google.android.material.button.MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle)
            b.text = f
            b.isAllCaps = false
            b.textSize = 12f
            b.minWidth = 0
            b.setPadding(16, 4, 16, 4)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(4, 2, 4, 2)
            b.layoutParams = lp
            b.setOnClickListener {
                statusFilter = f
                // 高亮当前筛选
                for (i in 0 until row.childCount) {
                    val child = row.getChildAt(i)
                    if (child is com.google.android.material.button.MaterialButton) {
                        val active = child.text.toString() == f
                        child.strokeWidth = if (active) 3 else 1
                    }
                }
                applyFilter()
            }
            if (f == "全部") b.strokeWidth = 3
            row.addView(b)
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun load() {
        if (!AdbManager.isConnected()) {
            textEmpty.text = "未连接设备"
            textEmpty.visibility = View.VISIBLE
            return
        }
        progress.visibility = View.VISIBLE
        textEmpty.visibility = View.GONE
        Util.bg {
            try {
                val list = AppCollector.fetchAll()
                main.post {
                    if (!isFinishing) {
                        all = list
                        progress.visibility = View.GONE
                        applyFilter()
                    }
                }
            } catch (e: Exception) {
                main.post {
                    if (!isFinishing) {
                        progress.visibility = View.GONE
                        textEmpty.text = "加载失败:${e.userMessage()}"
                        textEmpty.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun applyFilter() {
        val list = all.filter { app ->
            val sysOk = showSystem || !app.isSystem
            val qOk = query.isEmpty() || app.pkg.contains(query, true)
            val sOk = when (statusFilter) {
                "已启用" -> app.enabled
                "已停用" -> !app.enabled
                "已暂停" -> app.suspended
                "系统" -> app.isSystem
                "用户" -> !app.isSystem
                else -> true
            }
            sysOk && qOk && sOk
        }
        adapter.submit(list)
        textCount.text = "共 ${list.size} 个应用" + if (showSystem) "(含系统)" else ""
        textEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun runPkg(cmd: String, okMsg: String) {
        if (!AdbManager.isConnected()) {
            Util.toast(this, "未连接设备")
            return
        }
        Util.bg {
            try {
                val out = AdbManager.shell(cmd, 90000)
                main.post {
                    if (!isFinishing) {
                        val failed = out.contains("Failure", true) || out.contains("Error", true)
                        Util.toast(this@AppsActivity, if (failed) out.trim().take(180) else okMsg)
                        load()
                    }
                }
            } catch (e: Exception) {
                main.post { if (!isFinishing) Ui.err(this@AppsActivity, e) }
            }
        }
    }

    private fun onAction(action: String, app: AppInfo) {
        when (action) {
            "detail" -> startActivity(Intent(this, AppDetailActivity::class.java).putExtra("pkg", app.pkg))
            "open" -> runPkg("monkey -p ${app.pkg} -c android.intent.category.LAUNCHER 1", "已发送启动指令")
            "stop" -> runPkg("am force-stop ${app.pkg}", "已强制停止")
            "clear" -> Ui.confirm(this, "清除数据", "清除 ${app.pkg} 的全部数据(等同恢复出厂状态)?") {
                runPkg("pm clear ${app.pkg}", "已清除数据")
            }
            "disable" -> runPkg("pm disable-user --user 0 ${app.pkg}", "已停用(可随时启用)")
            "enable" -> runPkg("pm enable ${app.pkg}", "已启用")
            "suspend" -> runPkg(
                if (app.suspended) "pm unsuspend ${app.pkg}" else "pm suspend ${app.pkg}",
                "操作完成",
            )
            "uninstall" -> Ui.confirm(this, "卸载应用", "确定卸载 ${app.pkg}?应用数据将被删除。") {
                runPkg("pm uninstall ${app.pkg}", "卸载完成")
            }
            "uninstall-sys" -> Ui.confirm(
                this, "卸载系统应用(用户0)",
                "将从用户 0 移除系统应用 ${app.pkg}(设备恢复出厂或重装可还原)。继续?",
            ) {
                runPkg("pm uninstall --user 0 ${app.pkg}", "已从用户 0 移除")
            }
            "uninstall-keep" -> Ui.confirm(this, "卸载(保留数据)", "卸载 ${app.pkg} 但保留其数据与缓存?") {
                runPkg("pm uninstall -k --user 0 ${app.pkg}", "已卸载(保留数据)")
            }
            "export" -> {
                pendingExport = app
                exportApk.launch("${app.pkg}_${app.versionName.ifEmpty { "apk" }}.apk")
            }
        }
    }

    private fun doExport(app: AppInfo, uri: Uri) {
        val dlg = AlertDialog.Builder(this).setTitle("正在导出").setMessage(app.pkg).setCancelable(false).create()
        dlg.show()
        Util.bg {
            try {
                val paths = AdbManager.shell("pm path ${app.pkg}", 15000)
                    .lines()
                    .filter { it.startsWith("package:") }
                    .map { it.removePrefix("package:").trim() }
                if (paths.isEmpty()) throw IOException("未找到 APK 路径")
                val os = contentResolver.openOutputStream(uri) ?: throw IOException("无法写入所选位置")
                val done = AdbManager.pullToStreamSize(paths[0], os)
                os.close()
                main.post {
                    if (!isFinishing) {
                        runCatching { dlg.dismiss() }
                        Util.toast(
                            this@AppsActivity,
                            "导出完成:${Util.humanSize(done)}" +
                                if (paths.size > 1) "(该应用有 ${paths.size} 个分包,已导出基础包)" else "",
                        )
                    }
                }
            } catch (e: Exception) {
                main.post {
                    if (!isFinishing) {
                        runCatching { dlg.dismiss() }
                        Ui.err(this@AppsActivity, e)
                    }
                }
            }
        }
    }

    private fun showMenu(anchor: View, app: AppInfo) {
        val pm = PopupMenu(this, anchor)
        val m = pm.menu
        m.add("详情 / 权限")
        m.add("打开应用")
        m.add("强制停止")
        m.add("清除数据")
        m.add(if (app.isSystem) "卸载(用户0)" else "卸载")
        m.add("卸载(保留数据)")
        m.add(if (app.enabled) "停用" else "启用")
        m.add(if (app.suspended) "取消暂停" else "暂停")
        m.add("导出 APK")
        pm.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "详情 / 权限" -> onAction("detail", app)
                "打开应用" -> onAction("open", app)
                "强制停止" -> onAction("stop", app)
                "清除数据" -> onAction("clear", app)
                "卸载(用户0)" -> onAction("uninstall-sys", app)
                "卸载" -> onAction("uninstall", app)
                "卸载(保留数据)" -> onAction("uninstall-keep", app)
                "停用" -> onAction("disable", app)
                "启用" -> onAction("enable", app)
                "暂停", "取消暂停" -> onAction("suspend", app)
                "导出 APK" -> onAction("export", app)
            }
            true
        }
        pm.show()
    }

    inner class AppAdapter : RecyclerView.Adapter<AppAdapter.VH>() {

        private val shown = ArrayList<AppInfo>()

        fun submit(list: List<AppInfo>) {
            shown.clear()
            shown.addAll(list)
            notifyDataSetChanged()
        }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val badge: TextView = v.findViewById(R.id.textBadge)
            val title: TextView = v.findViewById(R.id.textTitle)
            val sub: TextView = v.findViewById(R.id.textSubtitle)
            val flag: TextView = v.findViewById(R.id.textFlag)
            val more: View = v.findViewById(R.id.btnMore)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false))

        override fun getItemCount(): Int = shown.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val app = shown[pos]
            h.badge.text = app.pkg.substringAfterLast('.').take(1).uppercase()
            h.title.text = app.pkg
            h.sub.text = buildString {
                append(if (app.versionName.isEmpty()) "无版本号" else "v${app.versionName}")
                if (app.versionCode.isNotEmpty()) append(" (${app.versionCode})")
                if (app.firstInstall.isNotEmpty()) append(" · 安装于 ${app.firstInstall.take(10)}")
            }
            val flagText = when {
                !app.enabled -> "已停用"
                app.suspended -> "已暂停"
                app.isSystem -> "系统"
                else -> ""
            }
            h.flag.visibility = if (flagText.isEmpty()) View.GONE else View.VISIBLE
            h.flag.text = flagText
            h.itemView.setOnClickListener { showMenu(h.itemView, app) }
            h.more.setOnClickListener { showMenu(h.more, app) }
        }
    }
}
