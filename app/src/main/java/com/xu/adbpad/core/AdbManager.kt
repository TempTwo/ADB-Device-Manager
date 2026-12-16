package com.xu.adbpad.core

import android.content.Context
import android.util.Base64
import com.tananaev.adblib.AdbBase64
import com.tananaev.adblib.AdbConnection
import com.tananaev.adblib.AdbCrypto
import com.tananaev.adblib.AdbStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * ADB over TCP 管理器:负责与目标设备建立 ADB 连接(RSA 认证),
 * 并提供 shell / exec / push / pull 等能力。全局单例,同一时间连接一台设备。
 */
object AdbManager {

    const val DEFAULT_PORT = 5555

    @Volatile private var socket: Socket? = null
    @Volatile private var connection: AdbConnection? = null
    @Volatile private var crypto: AdbCrypto? = null

    @Volatile
    var currentHost: String? = null
        private set

    private val b64 = object : AdbBase64 {
        override fun encodeToString(data: ByteArray): String =
            Base64.encodeToString(data, Base64.NO_WRAP)
    }

    fun isConnected(): Boolean {
        val c = connection ?: return false
        val alive = try {
            c.isConnectionAlive && socket?.isClosed == false
        } catch (e: Exception) {
            false
        }
        if (!alive) {
            // 连接已死亡(设备断开/流错误),同步清理本地状态,避免“假连接”
            disconnectInternal()
        }
        return alive
    }

    @Synchronized
    private fun obtainCrypto(context: Context): AdbCrypto {
        crypto?.let { return it }
        val priv = File(context.filesDir, "adb_key_priv")
        val pub = File(context.filesDir, "adb_key_pub")
        val pair = try {
            AdbCrypto.loadAdbKeyPair(b64, priv, pub)
        } catch (e: Exception) {
            val g = AdbCrypto.generateAdbKeyPair(b64)
            try {
                g.saveAdbKeyPair(priv, pub)
            } catch (_: Exception) {
            }
            g
        }
        crypto = pair
        return pair
    }

    /**
     * 连接设备(阻塞,须在后台线程调用)。
     * 若目标设备未保存本机公钥,设备屏幕会弹出调试授权对话框,需人工确认。
     */
    @Synchronized
    @Throws(Exception::class)
    fun connectBlocking(context: Context, host: String, port: Int, timeoutMs: Long): String {
        disconnectInternal()
        val sock = Socket()
        try {
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, port), 8000)
        } catch (e: java.net.SocketTimeoutException) {
            try {
                sock.close()
            } catch (_: Exception) {
            }
            throw IOException(
                "连接超时:无法建立到 $host:$port 的连接。" +
                    "常见原因:① 部分老设备同一时间只允许一个调试客户端,请先断开其他电脑/工具与该设备的调试连接再重试;" +
                    "② 设备未开启网络调试;③ IP 或端口不对。",
            )
        } catch (e: Exception) {
            try {
                sock.close()
            } catch (_: Exception) {
            }
            throw IOException("无法连接 $host:$port(${e.message})")
        }
        val conn = AdbConnection.create(sock, obtainCrypto(context))
        val ok = try {
            conn.connect(timeoutMs, TimeUnit.MILLISECONDS, false)
        } catch (e: Exception) {
            try {
                sock.close()
            } catch (_: Exception) {
            }
            throw IOException("认证失败:${e.message}")
        }
        if (!ok) {
            try {
                sock.close()
            } catch (_: Exception) {
            }
            throw IOException("连接超时:请确认设备已开启网络 ADB(端口 $port),并在设备弹出的授权对话框中点击“允许”")
        }
        socket = sock
        connection = conn
        currentHost = "$host:$port"
        return currentHost!!
    }

    @Synchronized
    fun disconnect() = disconnectInternal()

    private fun disconnectInternal() {
        val c = connection
        connection = null
        currentHost = null
        val s = socket
        socket = null
        try {
            c?.close()
        } catch (_: Exception) {
        }
        try {
            s?.close()
        } catch (_: Exception) {
        }
    }

    private fun conn(): AdbConnection {
        if (!isConnected()) throw IOException("连接已断开,请到“设置”页重新连接")
        return connection ?: throw IOException("连接已断开,请到“设置”页重新连接")
    }

    private fun drain(stream: AdbStream, out: OutputStream, timeoutMs: Long, maxBytes: Int) {
        val wd = if (timeoutMs > 0) Util.bgPool.schedule({
            try {
                stream.close()
            } catch (_: Exception) {
            }
        }, timeoutMs, TimeUnit.MILLISECONDS) else null
        try {
            var total = 0
            while (true) {
                val data = try {
                    stream.read()
                } catch (e: Exception) {
                    break
                }
                out.write(data, 0, data.size)
                total += data.size
                if (total > maxBytes) break
            }
        } finally {
            wd?.cancel(false)
            try {
                stream.close()
            } catch (_: Exception) {
            }
        }
    }

    /** 执行 shell 命令并返回文本输出。 */
    @Throws(Exception::class)
    fun shell(cmd: String, timeoutMs: Long = 20000): String {
        val stream = conn().open("shell:$cmd")
        val out = ByteArrayOutputStream()
        drain(stream, out, timeoutMs, 32 * 1024 * 1024)
        return String(out.toByteArray(), Charsets.UTF_8).replace("\r\n", "\n")
    }

    /** 执行命令,返回原始二进制输出(exec 服务,二进制安全)。 */
    @Throws(Exception::class)
    fun execBytes(cmd: String, timeoutMs: Long = 60000, maxBytes: Int = 64 * 1024 * 1024): ByteArray {
        val stream = conn().open("exec:$cmd")
        val out = ByteArrayOutputStream()
        drain(stream, out, timeoutMs, maxBytes)
        return out.toByteArray()
    }

    /** 打开一个长驻 shell 流(如 logcat)。 */
    @Throws(Exception::class)
    fun openShellStream(cmd: String): AdbStream = conn().open("shell:$cmd")

    /** 将本地文件推送到设备远程路径。分块大小遵循设备上报的最大载荷(老 adbd 仅 4KB,超限会被设备断开)。 */
    @Throws(Exception::class)
    fun push(local: File, remote: String, progress: ((Long, Long) -> Unit)? = null) {
        val conn = conn()
        val total = local.length()
        val deviceMax = try {
            conn.maxData
        } catch (e: Exception) {
            4096
        }
        val chunk = if (deviceMax in 1 until (32 * 1024)) deviceMax else 32 * 1024
        val stream = conn.open("exec:cat > ${quote(remote)}")
        try {
            local.inputStream().use { src ->
                val buf = ByteArray(chunk)
                var done = 0L
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    stream.write(if (n == chunk) buf else buf.copyOf(n))
                    done += n
                    progress?.invoke(done, total)
                }
            }
        } finally {
            try {
                stream.close()
            } catch (_: Exception) {
            }
        }
    }

    /** 从设备拉取文件写入本地输出流。 */
    @Throws(Exception::class)
    fun pullToStream(remote: String, out: OutputStream, progress: ((Long) -> Unit)? = null) {
        val stream = conn().open("exec:cat ${quote(remote)}")
        var total = 0L
        try {
            while (true) {
                val data = try {
                    stream.read()
                } catch (e: Exception) {
                    break
                }
                out.write(data, 0, data.size)
                total += data.size
                progress?.invoke(total)
            }
        } finally {
            try {
                stream.close()
            } catch (_: Exception) {
            }
        }
    }

    /** 从设备拉取文件到本地文件。 */
    @Throws(Exception::class)
    fun pullToFile(remote: String, target: File, progress: ((Long) -> Unit)? = null) {
        FileOutputStream(target).use { pullToStream(remote, it, progress) }
    }

    /** 从设备拉取文件写入输出流,返回写入的总字节数。 */
    @Throws(Exception::class)
    fun pullToStreamSize(remote: String, out: OutputStream): Long {
        var total = 0L
        pullToStream(remote, out) { total = it }
        return total
    }

    /** 读取设备文件内容(字节)。 */
    @Throws(Exception::class)
    fun pullBytes(remote: String, timeoutMs: Long = 60000, maxBytes: Int = 64 * 1024 * 1024): ByteArray =
        execBytes("cat ${quote(remote)}", timeoutMs, maxBytes)

    /** 读取设备文件某路径大小,失败返回 -1。stat 不存在时(老设备)用 ls -l 兜底。 */
    fun remoteSize(remote: String): Long = try {
        val statOut = shell("stat -c %s ${quote(remote)} 2>/dev/null || echo -1", 10000).trim()
        val v = statOut.toLongOrNull()
        if (v != null && v >= 0) v else sizeViaLs(remote)
    } catch (e: Exception) {
        sizeViaLs(remote)
    }

    private fun sizeViaLs(remote: String): Long = try {
        val out = shell("ls -l ${quote(remote)} 2>&1", 10000)
        val tokens = out.trim().split(Regex("\\s+"))
        var size = -1L
        for (i in 1 until tokens.size) {
            if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(tokens[i]) && tokens[i - 1].toLongOrNull() != null) {
                size = tokens[i - 1].toLongOrNull() ?: -1L
                break
            }
        }
        size
    } catch (e: Exception) {
        -1L
    }

    /**
     * 安装/更新 APK:推送到 /data/local/tmp,校验大小后 pm install -r。
     * 返回 pm 输出(包含 Success 或 Failure 原因)。
     */
    @Throws(Exception::class)
    fun installApk(local: File, progress: ((Long, Long) -> Unit)? = null): String {
        if (!local.exists() || local.length() == 0L) throw IOException("APK 文件为空")
        val remote = "/data/local/tmp/.adbpad_install_${System.currentTimeMillis()}.apk"
        try {
            try {
                push(local, remote, progress)
            } catch (e: Exception) {
                throw IOException("APK 推送失败:${e.message}(若连接已断开,请到“设置”页重新连接后重试)", e)
            }
            val size = remoteSize(remote)
            if (size >= 0 && size != local.length()) {
                throw IOException("APK 推送校验失败(本地 ${local.length()} 字节,设备端 $size 字节)")
            }
            return shell("pm install -r -d ${quote(remote)}", 180000)
        } finally {
            try {
                shell("rm -f ${quote(remote)}", 10000)
            } catch (_: Exception) {
            }
        }
    }

    /** 卸载用户应用(删除数据)。 */
    @Throws(Exception::class)
    fun uninstall(pkg: String): String = shell("pm uninstall $pkg", 60000)

    /** 为用户 0 卸载(常用于停用系统应用,可保留数据用 -k)。 */
    @Throws(Exception::class)
    fun uninstallForUser(pkg: String, keepData: Boolean): String =
        shell("pm uninstall ${if (keepData) "-k " else ""}--user 0 $pkg", 60000)

    /**
     * TLS 1.3 连接(无线调试连接端口,配对后免 RSA 认证):
     * 先与被控设备完成 TLS 1.3 握手(客户端证书 = 配对时注册的 adb 证书),
     * 再在加密隧道内跑经典 ADB 协议(CNXN 直达,无 AUTH 挑战)。
     */
    @Synchronized
    @Throws(Exception::class)
    fun connectTlsBlocking(context: Context, host: String, port: Int, timeoutMs: Long): String {
        disconnectInternal()
        val raw = Socket()
        try {
            raw.tcpNoDelay = true
            raw.connect(InetSocketAddress(host, port), 10000)
        } catch (e: Exception) {
            try { raw.close() } catch (_: Exception) {}
            throw IOException("无法连接 $host:$port(${e.message})")
        }
        val identity = com.xu.adbpad.pairing.AdbTlsIdentity
        val sc = identity.tlsContext()
        sc.init(identity.keyManagers(context), identity.trustAllArray(), identity.secureRandom())
        val tls = sc.socketFactory.createSocket(raw, host, port, true) as javax.net.ssl.SSLSocket
        tls.useClientMode = true
        tls.setEnabledProtocols(arrayOf("TLSv1.3"))
        tls.startHandshake()
        val conn = AdbConnection.create(tls, obtainCrypto(context))
        val ok = try {
            conn.connect(timeoutMs, TimeUnit.MILLISECONDS, false)
        } catch (e: Exception) {
            try { tls.close() } catch (_: Exception) {}
            throw IOException("TLS 连接被设备拒绝:${e.message}")
        }
        if (!ok) {
            try { tls.close() } catch (_: Exception) {}
            throw IOException("TLS 连接超时")
        }
        socket = tls
        connection = conn
        currentHost = "$host:$port (TLS)"
        return currentHost!!
    }

    /** 获取(或生成)本机 ADB 密钥的 ANDROID_PUBKEY 公钥载荷。 */
    fun publicKeyPayload(context: Context): ByteArray =
        com.xu.adbpad.pairing.AdbTlsIdentity.adbPubKeyPayload(context)

    fun quote(path: String): String = "'" + path.replace("'", "'\\''") + "'"
}
