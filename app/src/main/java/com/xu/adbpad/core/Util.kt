package com.xu.adbpad.core

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Future
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.Executors

object Util {

    val bgPool: ScheduledExecutorService = Executors.newScheduledThreadPool(16) { r ->
        Thread(r, "adbpad-bg").apply { isDaemon = true }
    }

    fun bg(block: () -> Unit): Future<*> = bgPool.submit { block() }

    fun toast(context: Context?, msg: String) {
        context ?: return
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    fun copyText(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("adbpad", text))
    }

    fun humanSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}

fun Throwable.userMessage(): String = when (this) {
    is IOException -> message ?: "IO 错误"
    is InterruptedException -> "操作已取消"
    else -> message ?: (javaClass.simpleName + (cause?.let { ": ${it.message}" } ?: ""))
}
