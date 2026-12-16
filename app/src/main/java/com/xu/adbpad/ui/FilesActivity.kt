package com.xu.adbpad.ui

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.FileCollector
import com.xu.adbpad.core.FileRow
import com.xu.adbpad.core.Util
import com.xu.adbpad.core.userMessage
import java.io.File
import java.io.IOException

class FilesActivity : AppCompatActivity() {

    private var cwd = "/sdcard"
    private val rows = ArrayList<FileRow>()
    private lateinit var adapter: FileAdapter
    private lateinit var textPath: TextView
    private lateinit var textEmpty: TextView
    private lateinit var progress: View
    private var pendingDownload: FileRow? = null

    private val pickUpload = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) doUpload(uri)
    }
    private val pickDownload =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val row = pendingDownload
            if (uri != null && row != null) doDownload(row, uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_files)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (!Ui.ensureConnected(this)) {
            finish()
            return
        }
        textPath = findViewById(R.id.textPath)
        textEmpty = findViewById(R.id.textEmpty)
        progress = findViewById(R.id.progress)
        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = FileAdapter()
        recycler.adapter = adapter

        findViewById<View>(R.id.btnUp).setOnClickListener {
            if (cwd != "/") {
                cwd = cwd.substringBeforeLast('/', "")
                if (cwd.isEmpty()) cwd = "/"
                list()
            }
        }
        findViewById<View>(R.id.btnUpload).setOnClickListener {
            pickUpload.launch(arrayOf("*/*"))
        }
        findViewById<View>(R.id.btnMkdir).setOnClickListener {
            Ui.input(this, "新建文件夹", "文件夹名称", "") { name ->
                if (name.isNotEmpty()) {
                    runShell("mkdir ${AdbManager.quote("$cwd/$name")}") { list() }
                }
            }
        }
        findViewById<View>(R.id.btnRefresh).setOnClickListener { list() }

        val chips = findViewById<LinearLayout>(R.id.dirChips)
        val quick = listOf("/sdcard", "/storage/emulated/0", "/data/local/tmp", "/system/app", "/system/priv-app", "/data/app", "/vendor", "/")
        for (d in quick) {
            val b = com.google.android.material.button.MaterialButton(this)
            b.text = d
            b.isAllCaps = false
            b.textSize = 12f
            b.minWidth = 0
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            lp.setMargins(6, 4, 6, 4)
            b.layoutParams = lp
            b.setOnClickListener {
                cwd = d
                list()
            }
            chips.addView(b)
        }

        list()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun runShell(cmd: String, after: () -> Unit) {
        Util.bg {
            try {
                val out = AdbManager.shell(cmd, 60000)
                runOnUiThread {
                    if (out.contains("Permission denied", true) || out.contains("Failure", true) || out.contains("Error", true)) {
                        AlertDialog.Builder(this@FilesActivity)
                            .setTitle("操作失败")
                            .setMessage(out.trim().take(400))
                            .setPositiveButton("好的", null)
                            .show()
                    } else {
                        after()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { Ui.err(this@FilesActivity, e) }
            }
        }
    }

    private fun list() {
        textPath.text = cwd
        progress.visibility = View.VISIBLE
        textEmpty.visibility = View.GONE
        Util.bg {
            try {
                val list = FileCollector.list(cwd).sortedWith(
                    compareByDescending<FileRow> { it.isDir }.thenBy { it.name.lowercase() },
                )
                runOnUiThread {
                    rows.clear()
                    rows.addAll(list)
                    adapter.notifyDataSetChanged()
                    progress.visibility = View.GONE
                    textEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progress.visibility = View.GONE
                    textEmpty.text = e.userMessage()
                    textEmpty.visibility = View.VISIBLE
                    rows.clear()
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    private fun pathOf(row: FileRow) = if (cwd.endsWith("/")) cwd + row.name else "$cwd/${row.name}"

    private fun showMenu(anchor: View, row: FileRow) {
        if (row.isDir) {
            cwd = pathOf(row)
            list()
            return
        }
        val pm = PopupMenu(this, anchor)
        pm.menu.add("下载到平板…")
        pm.menu.add("重命名")
        pm.menu.add("删除")
        pm.menu.add("属性")
        pm.setOnMenuItemClickListener { item ->
            val p = pathOf(row)
            when (item.title.toString()) {
                "下载到平板…" -> {
                    pendingDownload = row
                    pickDownload.launch(row.name)
                }
                "重命名" -> Ui.input(this, "重命名", "新名称", row.name) { name ->
                    if (name.isNotEmpty() && name != row.name) {
                        runShell("mv ${AdbManager.quote(p)} ${AdbManager.quote(if (cwd.endsWith("/")) cwd + name else "$cwd/$name")}") { list() }
                    }
                }
                "删除" -> Ui.confirm(this, "删除", "确定删除 $p ?") {
                    runShell("rm -rf ${AdbManager.quote(p)}") { list() }
                }
                "属性" -> runShell("ls -l ${AdbManager.quote(p)}; stat ${AdbManager.quote(p)}") { }
            }
            true
        }
        pm.show()
    }

    private fun doUpload(uri: Uri) {
        val dlg = AlertDialog.Builder(this).setTitle("正在上传").setMessage("准备中…").setCancelable(false).create()
        dlg.show()
        Util.bg {
            try {
                var name = "upload_${System.currentTimeMillis()}"
                contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
                }
                val tmp = File(cacheDir, "upload_tmp")
                contentResolver.openInputStream(uri)?.use { ins ->
                    tmp.outputStream().use { ins.copyTo(it) }
                } ?: throw IOException("无法读取所选文件")
                val remote = if (cwd.endsWith("/")) cwd + name else "$cwd/$name"
                var last = 0L
                AdbManager.push(tmp, remote) { d, t ->
                    if (d - last >= 262144 || d >= t) {
                        last = d
                        runOnUiThread { if (dlg.isShowing) dlg.setMessage("上传中 ${Util.humanSize(d)} / ${Util.humanSize(t)}") }
                    }
                }
                tmp.delete()
                runOnUiThread {
                    runCatching { dlg.dismiss() }
                    Util.toast(this@FilesActivity, "上传完成:$remote")
                    list()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    runCatching { dlg.dismiss() }
                    Ui.err(this@FilesActivity, e)
                }
            }
        }
    }

    private fun doDownload(row: FileRow, uri: Uri) {
        val dlg = AlertDialog.Builder(this).setTitle("正在下载").setMessage(row.name).setCancelable(false).create()
        dlg.show()
        Util.bg {
            try {
                val os = contentResolver.openOutputStream(uri) ?: throw IOException("无法写入所选位置")
                val done = AdbManager.pullToStreamSize(pathOf(row), os)
                os.close()
                runOnUiThread {
                    runCatching { dlg.dismiss() }
                    Util.toast(this@FilesActivity, "下载完成:${Util.humanSize(done)}")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    runCatching { dlg.dismiss() }
                    Ui.err(this@FilesActivity, e)
                }
            }
        }
    }

    inner class FileAdapter : RecyclerView.Adapter<FileAdapter.VH>() {
        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val badge: TextView = v.findViewById(R.id.textBadge)
            val title: TextView = v.findViewById(R.id.textTitle)
            val sub: TextView = v.findViewById(R.id.textSubtitle)
            val flag: TextView = v.findViewById(R.id.textFlag)
            val more: View = v.findViewById(R.id.btnMore)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false))

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val row = rows[pos]
            h.badge.text = if (row.isDir) "📁" else if (row.isLink) "↗" else "📄"
            h.badge.textSize = 18f
            h.title.text = row.name
            h.sub.text = "${row.sizeText}  ·  ${row.mtime}  ·  ${row.perms}"
            h.flag.visibility = if (row.isDir) View.VISIBLE else View.GONE
            h.flag.text = if (row.isLink) "链接" else "目录"
            h.itemView.setOnClickListener { showMenu(h.itemView, row) }
            h.more.setOnClickListener { showMenu(h.more, row) }
        }
    }
}
