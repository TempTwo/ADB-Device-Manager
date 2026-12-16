package com.xu.adbpad.pairing

import android.content.Context
import android.util.Log
import com.xu.adbpad.pairing.Spake2Context
import com.xu.adbpad.pairing.Spake2Role
import org.conscrypt.Conscrypt
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Android 11+ 无线调试配对协议客户端(与 AOSP adb pair 逐字节兼容):
 *
 * 1. TLS 1.3 连接配对端口(客户端证书 = 内置 adb 密钥生成的自签名证书)
 * 2. TLS 导出 64 字节 keying material(label = "adb-label\0",注意 AOSP 用 sizeof 含 NUL)
 * 3. SPAKE2(密码 = 6 位配对码 + 导出密钥,角色 alice,身份串含结尾 NUL)
 * 4. AES-128-GCM(HKDF-SHA256 派生)加密交换 PeerInfo(type=0 + ANDROID_PUBKEY 载荷)
 * 5. 设备把该公钥写入白名单,后续通过 TLS 1.3 连接端口即可直接使用 ADB
 */
object PairingClient {

    private const val TAG = "PairingClient"
    private const val TYPE_SPAKE2_MSG: Byte = 0
    private const val TYPE_PEER_INFO: Byte = 1
    private const val PEER_INFO_SIZE = 8192
    private const val TYPE_ADB_RSA_PUB_KEY: Byte = 0
    private const val TYPE_ADB_DEVICE_GUID: Byte = 1
    private const val EXPORTED_KEY_SIZE = 64

    // AOSP tls_connection.cpp: kExportedKeyLabel = "adb-label",sizeof 含结尾 NUL,必须带上
    private const val EXPORTED_KEY_LABEL = "adb-label\u0000"

    data class Result(val ok: Boolean, val message: String)

    class PairingException(message: String) : Exception(message)

    /** 执行配对(阻塞,后台线程调用)。 */
    fun pair(context: Context, host: String, pairPort: Int, code: String): Result {
        val codeTrim = code.trim()
        if (codeTrim.length != 6) return Result(false, "请输入 6 位配对码")
        return try {
            pairOnce(context, host.trim(), pairPort, codeTrim)
        } catch (t: PairingException) {
            Result(false, t.message ?: "配对失败")
        } catch (t: Throwable) {
            Log.e(TAG, "pair failed", t)
            Result(false, "配对失败:" + (t.message ?: t.javaClass.simpleName))
        }
    }

    private fun pairOnce(context: Context, host: String, pairPort: Int, code: String): Result {
        val codeBytes = code.toByteArray(StandardCharsets.US_ASCII)

        // 1) TLS 1.3 连接配对端口(客户端证书)
        val raw = Socket()
        raw.connect(InetSocketAddress(host, pairPort), 4000)
        raw.soTimeout = 10000
        val sc = AdbTlsIdentity.tlsContext()
        sc.init(AdbTlsIdentity.keyManagers(context), AdbTlsIdentity.trustAllArray(), AdbTlsIdentity.secureRandom())
        val sock = sc.socketFactory.createSocket(raw, host, pairPort, true) as SSLSocket
        sock.useClientMode = true
        sock.setEnabledProtocols(arrayOf("TLSv1.3"))
        sock.soTimeout = 10000
        try {
            sock.startHandshake()
        } catch (t: Throwable) {
            runCatching { sock.close() }
            throw PairingException("TLS 握手失败(请确认“使用配对码配对设备”页面仍开着):" + shortMsg(t))
        }
        val input = DataInputStream(sock.getInputStream())
        val output = sock.getOutputStream()

        // 2) 导出 keying material(Conscrypt)
        val exported = Conscrypt.exportKeyingMaterial(sock, EXPORTED_KEY_LABEL, null, EXPORTED_KEY_SIZE)
        if (exported == null || exported.size != EXPORTED_KEY_SIZE) {
            runCatching { sock.close() }
            throw PairingException("TLS 导出密钥长度异常(${exported?.size ?: -1})")
        }

        // 3) SPAKE2(密码 = 配对码 + 导出密钥)
        val pswd = codeBytes + exported
        val spake = Spake2Context(Spake2Role.ALICE,
            "adb pair client\u0000".toByteArray(Charsets.US_ASCII),
            "adb pair server\u0000".toByteArray(Charsets.US_ASCII))
        val myMsg = spake.generateMessage(pswd)

        // 4) 交换 SPAKE2 消息
        writeFrame(output, TYPE_SPAKE2_MSG, myMsg)
        val theirMsg = readFrame(input) ?: run {
            runCatching { sock.close() }
            throw PairingException("配对超时:未收到对端消息")
        }
        val keyMaterial = try {
            spake.processMessage(theirMsg)
        } catch (t: Throwable) {
            runCatching { sock.close() }
            throw PairingException("SPAKE2 失败(配对码可能已过期或错误):" + shortMsg(t))
        }

        // 5) AES-128-GCM:HKDF-SHA256 派生密钥,序列号 nonce
        val aesKey = hkdfSha256(keyMaterial, "adb pairing_auth aes-128-gcm key".toByteArray(StandardCharsets.US_ASCII), 16)
        val enc = AesGcmBox(aesKey)
        val dec = AesGcmBox(aesKey)

        // 6) 加密 PeerInfo(type=0 + ANDROID_PUBKEY 载荷)
        val pubPayload = AdbTlsIdentity.adbPubKeyPayload(context)
        val peerInfo = ByteArray(PEER_INFO_SIZE)
        peerInfo[0] = TYPE_ADB_RSA_PUB_KEY
        System.arraycopy(pubPayload, 0, peerInfo, 1, minOf(pubPayload.size, PEER_INFO_SIZE - 2))
        writeFrame(output, TYPE_PEER_INFO, enc.encrypt(peerInfo))

        // 7) 读对端 PEER_INFO(设备 GUID)并解密
        val theirEnc = readFrame(input) ?: run {
            runCatching { sock.close() }
            throw PairingException("配对超时:未收到对端确认")
        }
        val theirInfo = try {
            dec.decrypt(theirEnc)
        } catch (t: Throwable) {
            runCatching { sock.close() }
            throw PairingException("解密失败:配对码错误或已过期")
        }
        runCatching { sock.close() }
        if (theirInfo == null || theirInfo.isEmpty() || theirInfo[0] != TYPE_ADB_DEVICE_GUID) {
            return Result(false, "配对失败:设备返回异常响应")
        }
        return Result(true, "配对成功!正在查找连接端口…")
    }

    // ---------------- 帧协议(AOSP PairingPacketHeader:version+type+payload BE,6 字节) ----------------

    private fun writeFrame(out: java.io.OutputStream, type: Byte, payload: ByteArray) {
        val hdr = byteArrayOf(1, type,
            (payload.size ushr 24).toByte(), (payload.size ushr 16).toByte(),
            (payload.size ushr 8).toByte(), payload.size.toByte())
        out.write(hdr)
        out.write(payload)
        out.flush()
    }

    private fun readFrame(input: DataInputStream): ByteArray? {
        val hdr = ByteArray(6)
        var off = 0
        while (off < 6) {
            val n = input.read(hdr, off, 6 - off)
            if (n < 0) return null
            off += n
        }
        if (hdr[0] != 1.toByte()) return null
        val len = ((hdr[2].toLong() and 0xff) shl 24) or ((hdr[3].toLong() and 0xff) shl 16) or
            ((hdr[4].toLong() and 0xff) shl 8) or (hdr[5].toLong() and 0xff)
        if (len <= 0 || len > 2L * PEER_INFO_SIZE) return null
        val payload = ByteArray(len.toInt())
        off = 0
        while (off < len) {
            val n = input.read(payload, off, (len - off).toInt())
            if (n < 0) return null
            off += n
        }
        return payload
    }

    // ---------------- AES-128-GCM(BoringSSL 兼容:零前缀 LE 序列号 nonce) ----------------

    private class AesGcmBox(private val key: ByteArray) {
        private var encSeq = 0L
        private var decSeq = 0L

        fun encrypt(data: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(encSeq++)))
            return c.doFinal(data)
        }

        fun decrypt(data: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(decSeq++)))
            return c.doFinal(data)
        }

        private fun nonce(seq: Long): ByteArray {
            val n = ByteArray(12)
            for (i in 0 until 8) n[i] = (seq ushr (8 * i)).toByte()
            return n
        }
    }

    /** HKDF-SHA256:extract(salt=zeros(32)) + expand(info, 0x01)。 */
    fun hkdfSha256(ikm: ByteArray, info: ByteArray, outLen: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        mac.update(info)
        mac.update(0x01)
        return Arrays.copyOf(mac.doFinal(), outLen)
    }

    private fun shortMsg(t: Throwable): String =
        t.message?.takeIf { it.isNotEmpty() } ?: t.javaClass.simpleName
}
