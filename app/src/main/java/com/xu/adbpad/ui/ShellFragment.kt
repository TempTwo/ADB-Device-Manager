package com.xu.adbpad.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.xu.adbpad.R
import com.xu.adbpad.core.AdbManager
import com.xu.adbpad.core.Util
import com.xu.adbpad.core.userMessage

/** 高级终端(底部导航 Tab):直接在设备上执行指令。 */
class ShellFragment : Fragment(R.layout.fragment_shell) {

    private val main = Handler(Looper.getMainLooper())
    private val buf = StringBuilder()
    private lateinit var textOut: TextView
    private lateinit var scroll: ScrollView
    private lateinit var editCmd: EditText

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        textOut = view.findViewById(R.id.textOut)
        scroll = view.findViewById(R.id.scroll)
        editCmd = view.findViewById(R.id.editCmd)

        view.findViewById<ImageButton>(R.id.btnSend).setOnClickListener {
            run(editCmd.text.toString().trim())
        }
        editCmd.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                run(editCmd.text.toString().trim())
                true
            } else {
                false
            }
        }

        val chips = listOf(
            "getprop", "ps -A", "top -n 1", "df -h", "dumpsys battery", "dumpsys meminfo",
            "ip addr", "logcat -d -t 200", "ls /sdcard", "pm list packages -3", "wm size", "id",
        )
        val row = view.findViewById<LinearLayout>(R.id.chipRow)
        for (c in chips) {
            val b = MaterialButton(requireContext())
            b.text = c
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
                editCmd.setText(c)
                run(c)
            }
            row.addView(b)
        }
    }

    override fun onResume() {
        super.onResume()
        if (AdbManager.isConnected() && buf.isEmpty()) textOut.text = "终端就绪(已连接 ${AdbManager.currentHost})。\n"
    }

    private fun run(cmd: String) {
        if (cmd.isEmpty()) return
        if (!AdbManager.isConnected()) {
            append("\n[未连接设备,请先到“设置”页连接]\n")
            return
        }
        append("\n\$ $cmd\n")
        editCmd.setText("")
        Util.bg {
            try {
                val out = AdbManager.shell(cmd, 120000)
                main.post { if (isAdded) append(if (out.isBlank()) "(无输出)\n" else out + "\n") }
            } catch (e: Exception) {
                main.post { if (isAdded) append("[错误] ${e.userMessage()}\n") }
            }
        }
    }

    private fun append(s: String) {
        buf.append(s)
        if (buf.length > 300000) buf.delete(0, buf.length - 200000)
        textOut.text = buf
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
}
