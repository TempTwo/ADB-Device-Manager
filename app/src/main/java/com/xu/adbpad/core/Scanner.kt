package com.xu.adbpad.core

import com.tananaev.adblib.AdbProtocol
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 局域网设备扫描:并发探测同网段 1-254 的 ADB 端口(默认 5555)。
 * 通过发送 ADB CNXN 握手包并校验响应(AUTH/CNXN)过滤误报。
 */
object AdbScanner {

    /** 取本机所在的 IPv4 局域网前缀,例如 "192.168.0.",失败返回 null。 */
    fun subnetPrefix(): String? {
        val nis = NetworkInterface.getNetworkInterfaces()?.toList() ?: return null
        for (ni in nis) {
            if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
            for (ia in ni.inetAddresses) {
                if (ia is Inet4Address && ia.isSiteLocalAddress && !ia.isAnyLocalAddress) {
                    return ia.hostAddress?.substringBeforeLast('.')?.plus(".")
                }
            }
        }
        return null
    }

    /**
     * 探测 host:port 是否为 ADB 服务:发送 CNXN,读取 24 字节协议头,
     * 校验命令字为 CNXN(免授权)或 AUTH(需授权)。
     */
    fun probeAdb(host: String, port: Int, timeoutMs: Int): Boolean {
        var socket: Socket? = null
        return try {
            val s = Socket()
            socket = s
            s.tcpNoDelay = true
            s.soTimeout = timeoutMs
            s.connect(InetSocketAddress(host, port), timeoutMs)
            val out = s.getOutputStream()
            out.write(AdbProtocol.generateConnect())
            out.flush()
            val header = ByteArray(24)
            val ins = s.getInputStream()
            var read = 0
            while (read < 24) {
                val n = ins.read(header, read, 24 - read)
                if (n < 0) break
                read += n
            }
            if (read < 24) {
                false
            } else {
                val cmd = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).int
                cmd == AdbProtocol.CMD_CNXN || cmd == AdbProtocol.CMD_AUTH
            }
        } catch (e: Exception) {
            false
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * 扫描 prefix(如 "192.168.0.")下 1-254 的 ADB 端口。
     * onProgress 在工作线程回调(done, total),仅节流通知。
     */
    fun scan(
        prefix: String,
        port: Int = AdbManager.DEFAULT_PORT,
        onProgress: ((Int, Int) -> Unit)? = null,
    ): List<String> {
        val ips = (1..254).map { "$prefix$it" }
        val found = Collections.synchronizedList(ArrayList<String>())
        val done = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(64) { r ->
            Thread(r, "adbpad-scan").apply { isDaemon = true }
        }
        try {
            val futures = ips.map { ip ->
                pool.submit {
                    try {
                        if (probeAdb(ip, port, 350)) {
                            found.add("$ip:$port")
                        }
                    } catch (e: Exception) {
                    }
                    val d = done.incrementAndGet()
                    if (onProgress != null && (d % 16 == 0 || d == ips.size)) {
                        onProgress(d, ips.size)
                    }
                }
            }
            futures.forEach { it.get() }
        } finally {
            pool.shutdown()
        }
        return found.sorted()
    }
}
