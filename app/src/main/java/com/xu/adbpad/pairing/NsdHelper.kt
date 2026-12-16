package com.xu.adbpad.pairing

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.concurrent.ConcurrentHashMap

/** mDNS(NSD)发现无线调试服务:_adb-tls-connect(连接端口)与 _adb-tls-pairing(配对端口)。 */
class NsdHelper(
    context: Context,
    private val onFound: (serviceType: String, name: String, host: String, port: Int) -> Unit,
    private val onLost: (serviceType: String, name: String) -> Unit = { _, _ -> },
) {
    companion object {
        const val TYPE_CONNECT = "_adb-tls-connect._tcp."
        const val TYPE_PAIRING = "_adb-tls-pairing._tcp."
    }

    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val listeners = ConcurrentHashMap<String, NsdManager.DiscoveryListener>()
    private val active = ConcurrentHashMap<String, Boolean>()

    fun start(vararg types: String) {
        for (type in types) startOne(type)
    }

    private fun startOne(type: String) {
        if (active.putIfAbsent(type, true) != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                nsd.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        onFound(type, info.serviceName, host, info.port)
                    }
                })
            }
            override fun onServiceLost(service: NsdServiceInfo) {
                onLost(type, service.serviceName)
            }
            override fun onDiscoveryStopped(serviceType: String) { active.remove(serviceType) }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { active.remove(serviceType) }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { active.remove(serviceType) }
        }
        try {
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
            listeners[type] = listener
        } catch (_: Exception) {
            active.remove(type)
        }
    }

    fun stop() {
        for ((type, listener) in listeners) {
            try {
                nsd.stopServiceDiscovery(listener)
            } catch (_: Exception) {
            }
        }
        listeners.clear()
        active.clear()
    }
}
