package com.xu.adbpad.pairing

import android.content.Context
import android.util.Base64
import com.tananaev.adblib.AdbCrypto
import org.conscrypt.Conscrypt
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Calendar
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

/**
 * 安卓端 ADB over TLS 身份:
 * - 持久化 RSA-2048 adb 密钥(与经典 ADB 认证共用同一套文件,格式兼容)
 * - 用该密钥生成自签名 X.509 证书(TLS 客户端证书的公钥 = adb 公钥,
 *   被控设备据此把我们的公钥加入白名单)
 */
object AdbTlsIdentity {

    private fun keyFiles(context: Context) =
        Pair(File(context.filesDir, "adb_key_priv"), File(context.filesDir, "adb_key_pub"))

    /** 加载(或首次生成)持久化 adb RSA 密钥对。 */
    @Synchronized
    fun loadKeyPair(context: Context): KeyPair {
        val (priv, pub) = keyFiles(context)
        if (priv.exists() && pub.exists()) {
            try {
                val kf = KeyFactory.getInstance("RSA")
                return KeyPair(
                    kf.generatePublic(X509EncodedKeySpec(pub.readBytes())),
                    kf.generatePrivate(PKCS8EncodedKeySpec(priv.readBytes())),
                )
            } catch (_: Exception) {
            }
        }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()
        priv.writeBytes(kp.private.encoded)
        pub.writeBytes(kp.public.encoded)
        return kp
    }

    /** 用持久化密钥构造 AdbCrypto(经典 ADB 协议共用同一套文件)。 */
    fun adbCrypto(context: Context): AdbCrypto {
        val (priv, pub) = keyFiles(context)
        val b64 = object : com.tananaev.adblib.AdbBase64 {
            override fun encodeToString(data: ByteArray): String =
                Base64.encodeToString(data, Base64.NO_WRAP)
        }
        return if (priv.exists() && pub.exists()) {
            try {
                AdbCrypto.loadAdbKeyPair(b64, priv, pub)
            } catch (e: Exception) {
                AdbCrypto.generateAdbKeyPair(b64).also { it.saveAdbKeyPair(priv, pub) }
            }
        } else {
            AdbCrypto.generateAdbKeyPair(b64).also { it.saveAdbKeyPair(priv, pub) }
        }
    }

    /** ANDROID_PUBKEY 载荷(AOSP 格式),配对后写入被控设备的 adb_keys 白名单。 */
    fun adbPubKeyPayload(context: Context): ByteArray =
        adbCrypto(context).getAdbPublicKeyPayload()

    /** 自签名证书 PEM(TLS 客户端证书,公钥 = adb 公钥)。 */
    fun certPem(context: Context): String {
        val kp = loadKeyPair(context)
        val dir = File(context.filesDir, "pairing")
        val pem = File(dir, "adb_cert.pem")
        if (pem.exists()) return pem.readText()
        val der = generateCertDer(kp)
        val text = pemWrap("CERTIFICATE", der)
        dir.mkdirs()
        pem.writeText(text)
        return text
    }

    fun privateKeyPem(context: Context): String {
        val kp = loadKeyPair(context)
        return pemWrap("PRIVATE KEY", kp.private.encoded)
    }

    /** TLS 客户端 KeyManager(证书 = 自签名 adb 证书,私钥 = adb 私钥)。 */
    fun keyManagers(context: Context): Array<KeyManager> {
        val kp = loadKeyPair(context)
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(certPem(context).byteInputStream(Charsets.UTF_8)) as X509Certificate
        val chain = arrayOf<X509Certificate>(cert)
        return arrayOf(object : X509KeyManager {
            override fun chooseClientAlias(keyType: Array<String>, issuers: Array<java.security.Principal>?, socket: java.net.Socket?) = "adbkey"
            override fun chooseServerAlias(keyType: String, issuers: Array<java.security.Principal>?, socket: java.net.Socket?) = null
            override fun getCertificateChain(alias: String) = if (alias == "adbkey") chain else null
            override fun getPrivateKey(alias: String) = if (alias == "adbkey") kp.private else null
            override fun getClientAliases(keyType: String, issuers: Array<java.security.Principal>?) = arrayOf("adbkey")
            override fun getServerAliases(keyType: String, issuers: Array<java.security.Principal>?) = null
        })
    }

    fun trustAllManager(): TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    /** Conscrypt 提供的 SSLContext(TLS 1.3 + exportKeyingMaterial 支持)。 */
    fun tlsContext(): SSLContext = SSLContext.getInstance("TLS", Conscrypt.newProvider())

    /** 允许任意对端证书(配对协议通过 SPAKE2 确认,不走证书链校验)。 */
    fun trustAllArray(): Array<TrustManager> = arrayOf(trustAllManager())

    fun secureRandom(): SecureRandom = SecureRandom()

    // ---------------- 最小化 X.509 v3 自签名证书(DER 手工编码) ----------------

    private fun der(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        if (len < 128) {
            out.write(len)
        } else {
            val bytes = ArrayList<Byte>()
            var v = len
            while (v > 0) {
                bytes.add((v and 0xff).toByte())
                v = v ushr 8
            }
            out.write(0x80 or bytes.size)
            for (i in bytes.indices.reversed()) out.write(bytes[i].toInt())
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun seq(vararg parts: ByteArray): ByteArray = der(0x30, concat(*parts))
    private fun setOf(vararg parts: ByteArray): ByteArray = der(0x31, concat(*parts))
    private fun bit(data: ByteArray): ByteArray = der(0x03, byteArrayOf(0) + data)
    private fun intOf(bi: BigInteger): ByteArray = der(0x02, minimalSigned(bi))
    private fun oid(bytes: ByteArray): ByteArray = der(0x06, bytes)
    private fun utf8(s: String): ByteArray = der(0x0C, s.toByteArray(Charsets.UTF_8))
    private fun utcTime(s: String): ByteArray = der(0x17, s.toByteArray(Charsets.US_ASCII))
    private fun nullBytes(): ByteArray = byteArrayOf(0x05, 0x00)

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in parts) out.write(p)
        return out.toByteArray()
    }

    private fun minimalSigned(bi: BigInteger): ByteArray {
        var b = bi.toByteArray()
        if (b.size > 1 && b[0] == 0.toByte() && (b[1].toInt() and 0x80) == 0) {
            b = b.copyOfRange(1, b.size)
        }
        return b
    }

    private val OID_SHA256_RSA = byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)
    private val OID_RSA = byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x01)
    private val OID_CN = byteArrayOf(0x55, 0x04, 0x03)

    private fun name(cn: String): ByteArray =
        seq(setOf(seq(oid(OID_CN), utf8(cn))))

    private fun validity(): ByteArray {
        val c = Calendar.getInstance()
        val fmt = { cal: Calendar ->
            String.format(
                "%02d%02d%02d000000Z",
                cal.get(Calendar.YEAR) % 100,
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
            )
        }
        val notBefore = fmt(c)
        c.add(Calendar.YEAR, 10)
        val notAfter = fmt(c)
        return seq(utcTime(notBefore), utcTime(notAfter))
    }

    private fun spki(keyPair: KeyPair): ByteArray {
        val pub = keyPair.public as RSAPublicKey
        val rsaPub = seq(intOf(pub.modulus), intOf(pub.publicExponent))
        return seq(seq(oid(OID_RSA), nullBytes()), bit(rsaPub))
    }

    /** 生成自签名证书 DER(SHA256withRSA,CN=adbpad,有效期 10 年)。 */
    fun generateCertDer(keyPair: KeyPair): ByteArray {
        val c = Calendar.getInstance()
        val fmt = { cal: Calendar ->
            String.format(
                "%02d%02d%02d000000Z",
                cal.get(Calendar.YEAR) % 100,
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
            )
        }
        val notBefore = fmt(c)
        c.add(Calendar.YEAR, 10)
        val notAfter = fmt(c)

        val sigAlg = seq(oid(OID_SHA256_RSA), nullBytes())
        val issuer = name("adbpad")
        val subject = name("adbpad")
        val tbs = seq(
            concat(byteArrayOf(0xA0.toByte(), 0x03), byteArrayOf(0x02, 0x01, 0x02)), // [0] v3
            intOf(BigInteger.valueOf(1)),
            sigAlg,
            issuer,
            seq(utcTime(notBefore), utcTime(notAfter)),
            subject,
            spki(keyPair),
        )
        val sig = Signature.getInstance("SHA256withRSA").apply { initSign(keyPair.private) }
        sig.update(tbs)
        return seq(tbs, sigAlg, bit(sig.sign()))
    }

    private fun pemWrap(type: String, der: ByteArray): String {
        val b64 = android.util.Base64.encodeToString(der, android.util.Base64.NO_WRAP)
        val sb = StringBuilder("-----BEGIN $type-----\n")
        var i = 0
        while (i < b64.length) {
            val e = minOf(i + 64, b64.length)
            sb.append(b64, i, e).append('\n')
            i = e
        }
        sb.append("-----END $type-----\n")
        return sb.toString()
    }
}
