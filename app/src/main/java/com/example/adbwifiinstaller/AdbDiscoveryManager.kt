package com.example.adbwifiinstaller

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address

data class DiscoveredDevice(
    val name: String,
    val ip: String,
    val port: Int,
    val isPairingMode: Boolean
)

class AdbDiscoveryManager(context: Context) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices = _devices.asStateFlow()

    private var connectListener: NsdManager.DiscoveryListener? = null
    private var pairingListener: NsdManager.DiscoveryListener? = null
    private var tcpListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    // NsdManager.resolveService() chỉ cho phép một lần resolve tại một thời điểm
    // (từ Android 12 gọi chồng nhau sẽ fail và trước đây bị nuốt mất).
    // Hàng đợi resolve tuần tự, chạy tiếp khi resolve xong/thất bại.
    private val resolveLock = Any()
    private val pendingResolves = ArrayDeque<ResolvingService>()
    private var resolving = false

    fun startDiscovery() {
        stopDiscovery()
        // Không giữ MulticastLock thì nhiều máy điện thoại/TV bị rớt gói mDNS
        // quảng bá _adb-*. _tcp. Quyền CHANGE_WIFI_MULTICAST_STATE đã khai báo.
        try {
            multicastLock = wifiManager.createMulticastLock("adbwifi-mdns").apply {
                setReferenceCounted(false)
                if (!isHeld) acquire()
            }
        } catch (_: Exception) {
        }
        connectListener = createDiscoveryListener("_adb-tls-connect._tcp", isPairing = false)
        pairingListener = createDiscoveryListener("_adb-tls-pairing._tcp", isPairing = true)
        // Kênh TCP cũ (adb tcpip 5555 qua USB): không có thì TV bật
        // "USB debugging + adb tcpip 5555" không bao giờ hiện trong danh sách quét.
        tcpListener = createDiscoveryListener("_adb._tcp", isPairing = false)
        try {
            nsdManager.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, connectListener)
            nsdManager.discoverServices("_adb-tls-pairing._tcp", NsdManager.PROTOCOL_DNS_SD, pairingListener)
            nsdManager.discoverServices("_adb._tcp", NsdManager.PROTOCOL_DNS_SD, tcpListener)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stopDiscovery() {
        try {
            connectListener?.let { nsdManager.stopServiceDiscovery(it) }
            pairingListener?.let { nsdManager.stopServiceDiscovery(it) }
            tcpListener?.let { nsdManager.stopServiceDiscovery(it) }
        } catch (_: Exception) {
        }
        connectListener = null
        pairingListener = null
        tcpListener = null
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        multicastLock = null
        synchronized(resolveLock) {
            pendingResolves.clear()
            resolving = false
        }
    }

    private fun enqueueResolve(service: NsdServiceInfo, isPairing: Boolean) {
        val shouldStart: Boolean
        synchronized(resolveLock) {
            pendingResolves.addLast(ResolvingService(service, isPairing))
            shouldStart = !resolving
            if (shouldStart) resolving = true
        }
        if (shouldStart) resolveNext()
    }

    private fun resolveNext() {
        val next: ResolvingService?
        synchronized(resolveLock) {
            next = pendingResolves.removeFirstOrNull()
            if (next == null) resolving = false
        }
        if (next == null) return
        try {
            nsdManager.resolveService(next.info, object : NsdManager.ResolveListener {
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    try {
                        val ip = resolvedIp(resolved)
                        if (ip != null) {
                            val device = DiscoveredDevice(resolved.serviceName, ip, resolved.port, next.isPairing)
                            _devices.update { list ->
                                list.filterNot { it.ip == ip && it.port == resolved.port } + device
                            }
                        }
                    } catch (_: Throwable) {
                    }
                    finishResolve()
                }

                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    finishResolve()
                }
            })
        } catch (_: Exception) {
            finishResolve()
        }
    }

    private fun finishResolve() {
        synchronized(resolveLock) { resolving = false }
        resolveNext()
    }

    private fun resolvedIp(resolved: NsdServiceInfo): String? {
        // getHostAddresses() chỉ có từ API 34 (trước đó dùng getHost());
        // gọi sai cổng API trên máy Android 12 sẽ ném NoSuchMethodError.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                val addresses = resolved.hostAddresses
                addresses.firstOrNull { it is Inet4Address }?.hostAddress?.let { return it }
                addresses.firstOrNull()?.hostAddress?.let { return it }
            } catch (_: Throwable) {
            }
        }
        @Suppress("DEPRECATION")
        return resolved.host?.hostAddress
    }

    private data class ResolvingService(val info: NsdServiceInfo, val isPairing: Boolean)

    private fun createDiscoveryListener(serviceType: String, isPairing: Boolean) =
        object : NsdManager.DiscoveryListener {
            override fun onServiceFound(service: NsdServiceInfo) {
                enqueueResolve(service, isPairing)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                // Cùng một thiết bị quảng bá nhiều service (pairing/connect/tcp)
                // với serviceName khác nhau; chỉ xóa đúng loại service đã mất.
                if (service.serviceType != null && service.serviceType != serviceType) return
                _devices.update { list -> list.filterNot { it.name == service.serviceName } }
            }

            override fun onDiscoveryStarted(regType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
}
