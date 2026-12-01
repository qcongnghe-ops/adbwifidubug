package com.example.adbwifiinstaller

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DiscoveredDevice(
    val name: String,
    val ip: String,
    val port: Int,
    val isPairingMode: Boolean
)

class AdbDiscoveryManager(context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices = _devices.asStateFlow()

    private var connectListener: NsdManager.DiscoveryListener? = null
    private var pairingListener: NsdManager.DiscoveryListener? = null

    fun startDiscovery() {
        stopDiscovery()
        connectListener = createDiscoveryListener(isPairing = false)
        pairingListener = createDiscoveryListener(isPairing = true)
        try {
            nsdManager.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, connectListener)
            nsdManager.discoverServices("_adb-tls-pairing._tcp", NsdManager.PROTOCOL_DNS_SD, pairingListener)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stopDiscovery() {
        try {
            connectListener?.let { nsdManager.stopServiceDiscovery(it) }
            pairingListener?.let { nsdManager.stopServiceDiscovery(it) }
        } catch (_: Exception) {
        }
        connectListener = null
        pairingListener = null
    }

    private fun createDiscoveryListener(isPairing: Boolean) = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(service: NsdServiceInfo) {
            @Suppress("DEPRECATION")
            nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    val ip = resolved.host?.hostAddress ?: return
                    val device = DiscoveredDevice(resolved.serviceName, ip, resolved.port, isPairing)
                    _devices.update { list ->
                        list.filterNot { it.ip == ip && it.port == resolved.port } + device
                    }
                }
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            })
        }

        override fun onServiceLost(service: NsdServiceInfo) {
            _devices.update { list -> list.filterNot { it.name == service.serviceName } }
        }

        override fun onDiscoveryStarted(regType: String) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
    }
}
