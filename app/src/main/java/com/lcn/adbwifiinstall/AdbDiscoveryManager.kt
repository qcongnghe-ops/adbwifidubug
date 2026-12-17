package com.lcn.adbwifiinstall

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket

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
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val multicastLock: WifiManager.MulticastLock =
        wifiManager.createMulticastLock("adbwifi-discovery").apply { setReferenceCounted(false) }
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning = _isScanning.asStateFlow()

    private val _scanMessage = MutableStateFlow<String?>(null)
    val scanMessage = _scanMessage.asStateFlow()

    private var connectListener: NsdManager.DiscoveryListener? = null
    private var pairingListener: NsdManager.DiscoveryListener? = null
    private var classicListener: NsdManager.DiscoveryListener? = null
    private var generation = 0
    private var stopScanningRunnable: Runnable? = null
    private var lanScanJob: Job? = null

    // NSD resolveService chỉ nên chạy tuần tự: giải quyết song song nhiều service
    // rất dễ bị rớt (resolve failed) trên nhiều bản Android.
    private data class PendingResolve(val info: NsdServiceInfo, val isPairing: Boolean)

    private val resolveQueue = ArrayDeque<PendingResolve>()
    private var isResolving = false

    fun startDiscovery() {
        stopDiscovery()
        generation++
        val gen = generation
        _scanMessage.value = if (wifiManager.isWifiEnabled) {
            null
        } else {
            "Wi-Fi đang tắt. Hãy bật Wi-Fi, kết nối cùng mạng với máy nhận rồi bấm Quét lại."
        }
        try {
            if (!multicastLock.isHeld) multicastLock.acquire()
        } catch (e: Exception) {
            _scanMessage.value = "Không giữ được MulticastLock cho quét mDNS: ${e.message}"
        }
        connectListener = createDiscoveryListener(isPairing = false, gen = gen)
        pairingListener = createDiscoveryListener(isPairing = true, gen = gen)
        classicListener = createDiscoveryListener(isPairing = false, gen = gen)
        try {
            // Android 11+ Wireless Debugging (TLS, cổng ngẫu nhiên)
            nsdManager.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, connectListener)
            nsdManager.discoverServices("_adb-tls-pairing._tcp", NsdManager.PROTOCOL_DNS_SD, pairingListener)
            // ADB qua Wi-Fi kiểu cũ (adb tcpip, thường cổng 5555) — nhiều Android TV/box quảng bá service này.
            nsdManager.discoverServices("_adb._tcp", NsdManager.PROTOCOL_DNS_SD, classicListener)
        } catch (e: Exception) {
            _scanMessage.value = "Không khởi động được quét thiết bị: ${e.message}"
            _isScanning.value = false
        }
        scheduleScanTimeout(gen)
    }

    /** Quét lại từ đầu: xóa danh sách cũ, chạy lại mDNS và quét LAN dự phòng cổng ADB 5555. */
    fun restartDiscovery() {
        _devices.value = emptyList()
        synchronized(resolveQueue) {
            resolveQueue.clear()
            isResolving = false
        }
        startDiscovery()
        lanScanJob?.cancel()
        lanScanJob = scope.launch { scanLanForAdb5555() }
    }

    fun stopDiscovery() {
        try {
            connectListener?.let { nsdManager.stopServiceDiscovery(it) }
            pairingListener?.let { nsdManager.stopServiceDiscovery(it) }
            classicListener?.let { nsdManager.stopServiceDiscovery(it) }
        } catch (_: Exception) {
        }
        connectListener = null
        pairingListener = null
        classicListener = null
        lanScanJob?.cancel()
        lanScanJob = null
        try {
            if (multicastLock.isHeld) multicastLock.release()
        } catch (_: Exception) {
        }
        stopScanningRunnable?.let { handler.removeCallbacks(it) }
        stopScanningRunnable = null
        _isScanning.value = false
    }

    private fun scheduleScanTimeout(gen: Int) {
        stopScanningRunnable?.let { handler.removeCallbacks(it) }
        val runnable = Runnable {
            if (gen == generation) _isScanning.value = false
        }
        stopScanningRunnable = runnable
        handler.postDelayed(runnable, SCAN_TIMEOUT_MS)
    }

    private fun createDiscoveryListener(isPairing: Boolean, gen: Int) = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(service: NsdServiceInfo) {
            if (gen != generation) return
            enqueueResolve(PendingResolve(service, isPairing), gen)
        }

        override fun onServiceLost(service: NsdServiceInfo) {
            if (gen != generation) return
            _devices.update { list ->
                list.filterNot { it.name == service.serviceName && it.isPairingMode == isPairing }
            }
        }

        override fun onDiscoveryStarted(serviceType: String) {
            if (gen == generation) _isScanning.value = true
        }

        override fun onDiscoveryStopped(serviceType: String) {
            if (gen == generation) _isScanning.value = false
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            if (gen != generation) return
            // ERROR_ALREADY_ACTIVE (3) nghĩa là vẫn đang quét, không phải lỗi.
            if (errorCode != 3) {
                _scanMessage.value = "Không khởi động được quét $serviceType (mã $errorCode). Hãy thử bấm Quét lại."
            }
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
    }

    private fun enqueueResolve(pending: PendingResolve, gen: Int) {
        synchronized(resolveQueue) {
            if (resolveQueue.none {
                    it.info.serviceName == pending.info.serviceName &&
                        it.info.serviceType == pending.info.serviceType
                }) {
                resolveQueue.addLast(pending)
            }
        }
        resolveNext(gen)
    }

    private fun resolveNext(gen: Int) {
        val next: PendingResolve
        synchronized(resolveQueue) {
            if (isResolving || gen != generation) return
            next = resolveQueue.removeFirstOrNull() ?: return
            isResolving = true
        }
        try {
            @Suppress("DEPRECATION")
            nsdManager.resolveService(next.info, object : NsdManager.ResolveListener {
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    if (gen == generation) {
                        val ip = pickIpAddress(resolved)
                        if (ip != null) {
                            val device = DiscoveredDevice(resolved.serviceName, ip, resolved.port, next.isPairing)
                            _devices.update { list ->
                                val filtered = list.filterNot {
                                    it.ip == ip && it.port == resolved.port && it.isPairingMode == next.isPairing
                                }
                                sortDevices(filtered + device)
                            }
                        }
                    }
                    finishResolve(gen)
                }

                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    finishResolve(gen)
                }
            })
        } catch (e: Exception) {
            finishResolve(gen)
        }
    }

    private fun finishResolve(gen: Int) {
        synchronized(resolveQueue) { isResolving = false }
        resolveNext(gen)
    }

    private fun sortDevices(list: List<DiscoveredDevice>): List<DiscoveredDevice> =
        list.sortedWith(compareBy<DiscoveredDevice> { it.isPairingMode }.thenBy { it.ip }.thenBy { it.port })

    private fun pickIpAddress(info: NsdServiceInfo): String? {
        val addresses: List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            info.hostAddresses.mapNotNull { it.hostAddress }
        } else {
            @Suppress("DEPRECATION")
            listOfNotNull(info.host?.hostAddress)
        }
        // Ưu tiên IPv4: kết nối ADB qua IPv6 link-local thường không dùng được.
        return addresses.firstOrNull { it.contains('.') } ?: addresses.firstOrNull()
    }

    /**
     * Quét dự phòng trong dải LAN của máy này: thử cổng 5555 và kiểm tra banner CNXN
     * của adbd. Hữu ích khi router chặn multicast mDNS nhưng kết nối trực tiếp vẫn được.
     */
    private suspend fun scanLanForAdb5555() {
        val hosts = localLanHostIps() ?: return
        val found = hosts.map { ip ->
            scope.async {
                if (isAdbOn5555(ip)) ip else null
            }
        }.awaitAll().filterNotNull()
        for (ip in found) {
            val device = DiscoveredDevice("Thiết bị ADB ($ip)", ip, 5555, isPairingMode = false)
            _devices.update { list ->
                if (list.any { it.ip == ip && it.port == 5555 && !it.isPairingMode }) list
                else sortDevices(list + device)
            }
        }
    }

    private fun localLanHostIps(): List<String>? {
        val network = connectivityManager.activeNetwork ?: return null
        val properties = connectivityManager.getLinkProperties(network) ?: return null
        val link = properties.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        val ownIp = (link.address as Inet4Address).hostAddress ?: return null
        val ownInt = ipv4ToInt(ownIp) ?: return null
        val prefix = link.prefixLength.coerceIn(8, 32)
        val sweepBase = if (prefix >= 24) {
            ownInt and maskForPrefix(prefix)
        } else {
            ownInt and 0xFFFFFF00.toInt()
        }
        val sweepBits = if (prefix >= 24) 32 - prefix else 8
        val count = (1 shl sweepBits) - 2
        if (count <= 0) return null
        val first = sweepBase + 1
        return (0 until count).mapNotNull { offset ->
            val candidate = intToIpv4(first + offset)
            candidate.takeIf { it != ownIp }
        }
    }

    private fun maskForPrefix(prefix: Int): Int =
        if (prefix == 0) 0 else (0xFFFFFFFFL shl (32 - prefix)).toInt()

    private fun ipv4ToInt(ip: String): Int? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        var result = 0
        for (part in parts) {
            val octet = part.toIntOrNull()?.takeIf { it in 0..255 } ?: return null
            result = (result shl 8) or octet
        }
        return result
    }

    private fun intToIpv4(value: Int): String =
        "${(value ushr 24) and 0xFF}.${(value ushr 16) and 0xFF}.${(value ushr 8) and 0xFF}.${value and 0xFF}"

    private fun isAdbOn5555(ip: String): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, 5555), 800)
            socket.soTimeout = 800
            val header = ByteArray(4)
            var read = 0
            val input = socket.getInputStream()
            while (read < header.size) {
                val n = input.read(header, read, header.size - read)
                if (n < 0) break
                read += n
            }
            read == 4 && header.contentEquals(byteArrayOf(0x43, 0x4E, 0x58, 0x4E)) // "CNXN"
        }
    } catch (e: Exception) {
        false
    }

    private companion object {
        const val SCAN_TIMEOUT_MS = 12_000L
    }
}
