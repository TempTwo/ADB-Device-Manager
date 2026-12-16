package com.xu.adbpad.ui

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util
import com.xu.adbpad.core.userMessage
import java.io.File

object Ui {

    fun ensureConnected(activity: Activity): Boolean {
        if (AdbManager.isConnected()) return true
        Toast.makeText(activity, "请先在“设置”页连接目标设备", Toast.LENGTH_SHORT).show()
        return false
    }

    fun err(activity: Activity, e: Throwable) {
        Toast.makeText(activity, e.userMessage(), Toast.LENGTH_LONG).show()
    }

    fun confirm(activity: Activity, title: String, msg: String, onOk: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("确定") { _, _ -> onOk() }
            .setNegativeButton("取消", null)
            .show()
    }

    fun input(activity: Activity, title: String, hint: String, prefill: String = "", onOk: (String) -> Unit) {
        val edit = android.widget.EditText(activity)
        edit.hint = hint
        edit.setText(prefill)
        edit.setSingleLine(true)
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(activity)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(edit)
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("确定") { _, _ -> onOk(edit.text.toString().trim()) }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 从 SAF Uri 安装/更新 APK(推送到目标设备 + pm install -r)。 */
    fun installApk(activity: AppCompatActivity, uri: Uri) {
        val dlg = AlertDialog.Builder(activity)
            .setTitle("正在安装")
            .setMessage("准备中…")
            .setCancelable(false)
            .create()
        dlg.show()
        Util.bg {
            try {
                val tmp = File(activity.cacheDir, "install_${System.currentTimeMillis()}.apk")
                activity.contentResolver.openInputStream(uri)?.use { ins ->
                    tmp.outputStream().use { ins.copyTo(it) }
                } ?: throw java.io.IOException("无法读取所选文件")
                var last = 0L
                val out = AdbManager.installApk(tmp) { d, t ->
                    if (d - last >= 262144 || d >= t) {
                        last = d
                        activity.runOnUiThread {
                            if (dlg.isShowing) dlg.setMessage("推送中 ${Util.humanSize(d)} / ${Util.humanSize(t)}")
                        }
                    }
                }
                tmp.delete()
                activity.runOnUiThread {
                    runCatching { dlg.dismiss() }
                    val ok = out.contains("Success", ignoreCase = true)
                    AlertDialog.Builder(activity)
                        .setTitle(if (ok) "安装成功" else "安装失败")
                        .setMessage(out.trim().ifEmpty { "设备无输出" })
                        .setPositiveButton("好的", null)
                        .show()
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    runCatching { dlg.dismiss() }
                    err(activity, e)
                }
            }
        }
    }
}
