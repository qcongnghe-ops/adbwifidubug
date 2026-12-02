package com.example.adbwifiinstaller

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AdbControllerViewModel : ViewModel() {

    private val _timelineSteps = MutableStateFlow<List<TimelineStep>>(emptyList())
    val timelineSteps = _timelineSteps.asStateFlow()

    private val _terminalLogs = MutableStateFlow<List<String>>(listOf("> Sẵn sàng kết nối và nhận lệnh ADB Shell..."))
    val terminalLogs = _terminalLogs.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected = _isConnected.asStateFlow()

    private val _connectedTarget = MutableStateFlow("Chưa kết nối")
    val connectedTarget = _connectedTarget.asStateFlow()

    private val _connectionStatus = MutableStateFlow("Chưa kết nối. Hãy nhập địa chỉ và cổng trên tivi.")
    val connectionStatus = _connectionStatus.asStateFlow()

    private val _isConnecting = MutableStateFlow(false)
    val isConnecting = _isConnecting.asStateFlow()

    private val _isInstalling = MutableStateFlow(false)
    val isInstalling = _isInstalling.asStateFlow()

    private var adbManager: MyAdbConnectionManager? = null
    private val connectionMutex = Mutex()

    init {
        resetTimeline("app.apk")
    }

    fun initManager(context: Context) {
        if (adbManager == null) {
            adbManager = MyAdbConnectionManager(context.applicationContext)
        }
    }

    fun resetTimeline(fileName: String) {
        _timelineSteps.value = listOf(
            TimelineStep(1, "Kiểm tra kết nối ADB Wi-Fi", "adb devices"),
            TimelineStep(2, "Mở phiên cài đặt gói (Package Installer)", "adb shell pm install-create -S <size>"),
            TimelineStep(3, "Truyền tải dữ liệu APK sang máy nhận", "adb push $fileName -> pm install-write"),
            TimelineStep(4, "Xác nhận & Hoàn tất cài đặt", "adb shell pm install-commit <session_id>")
        )
    }

    private fun updateStep(id: Int, status: StepStatus, log: String = "", newCommand: String? = null) {
        _timelineSteps.update { list ->
            list.map {
                if (it.id == id) {
                    it.copy(
                        status = status,
                        detailLog = log,
                        commandPreview = newCommand ?: it.commandPreview
                    )
                } else it
            }
        }
    }

    suspend fun pairDevice(ip: String, pairingPort: Int, pairingCode: String) = connectionMutex.withLock {
        _isConnecting.value = true
        _connectionStatus.value = "Đang ghép nối với $ip:$pairingPort..."
        try {
            withContext(Dispatchers.IO) {
                val manager = checkNotNull(adbManager) { "ADB chưa được khởi tạo" }
                appendLog("$ adb pair $ip:$pairingPort")
                check(manager.pair(ip, pairingPort, pairingCode)) { "Ghép nối thất bại" }
                _connectionStatus.value = "Ghép nối thành công. Nhập cổng kết nối trên màn hình Gỡ lỗi Wi-Fi, rồi bấm Kết nối."
                appendLog("-> ${_connectionStatus.value}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _connectionStatus.value = "Lỗi ghép nối: ${e.message ?: e.javaClass.simpleName}"
            appendLog("-> ${_connectionStatus.value}")
        } finally {
            _isConnecting.value = false
        }
    }

    suspend fun connectDevice(ip: String, port: Int) = connectionMutex.withLock {
        _isConnecting.value = true
        _connectionStatus.value = "Đang kết nối $ip:$port. Nếu tivi hỏi quyền, hãy chọn Cho phép."
        try {
            withContext(Dispatchers.IO) {
                val manager = checkNotNull(adbManager) { "ADB chưa được khởi tạo" }
                val target = "$ip:$port"
                if (manager.isConnected && _connectedTarget.value == target) {
                    _isConnected.value = true
                    _connectionStatus.value = "Đã kết nối tới $target"
                    return@withContext
                }
                manager.disconnect()
                _isConnected.value = false
                _connectedTarget.value = "Chưa kết nối"
                appendLog("$ adb connect $target")
                if (!manager.connect(ip, port)) {
                    manager.disconnect()
                    error("Hết thời gian chờ. Kiểm tra cổng kết nối và xác nhận trên tivi.")
                }
                _isConnected.value = true
                _connectedTarget.value = target
                _connectionStatus.value = "Đã kết nối tới $target"
                appendLog("-> ${_connectionStatus.value}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _isConnected.value = false
            _connectedTarget.value = "Chưa kết nối"
            val detail = e.message ?: e.cause?.message ?: e.javaClass.simpleName
            _connectionStatus.value = "Lỗi kết nối: $detail"
            appendLog("-> ${_connectionStatus.value}")
        } finally {
            _isConnecting.value = false
        }
    }

    suspend fun sendKeyEvent(keyCode: Int, label: String) {
        runCustomCommand("input keyevent $keyCode", label)
    }

    suspend fun runCustomCommand(command: String, description: String? = null) = withContext(Dispatchers.IO) {
        if (!_isConnected.value) {
            appendLog("-> Lỗi: Chưa kết nối thiết bị đích!")
            return@withContext
        }
        try {
            val cleanCmd = command.removePrefix("adb shell ").trim()
            appendLog("$ adb shell $cleanCmd ${description?.let { "[$it]" } ?: ""}")

            val stream = adbManager?.openStream("shell:$cleanCmd")
            val output = stream?.openInputStream()?.bufferedReader()?.use { it.readText() } ?: ""
            stream?.close()

            appendLog(if (output.isBlank()) "-> [OK]" else output.trim())
        } catch (e: Exception) {
            appendLog("-> Lỗi lệnh: ${e.message}")
        }
    }

    suspend fun installApkViaStream(context: Context, fileUri: Uri, fileName: String) = withContext(Dispatchers.IO) {
        _isInstalling.value = true
        resetTimeline(fileName)
        var currentStep = 1
        var activeSessionId: String? = null

        try {
            updateStep(1, StepStatus.RUNNING, "Đang kiểm tra kênh giao tiếp ADB...")
            if (!_isConnected.value || adbManager == null) {
                throw Exception("Chưa kết nối tới máy nhận. Vui lòng kết nối ở tab Thiết bị trước.")
            }
            updateStep(1, StepStatus.SUCCESS, "Đã sẵn sàng truyền tải tới ${_connectedTarget.value}")

            currentStep = 2
            val fileSize = context.contentResolver.openAssetFileDescriptor(fileUri, "r")?.use { it.length } ?: -1L
            if (fileSize <= 0) throw Exception("Không đọc được kích thước tệp APK.")

            val createCmd = "pm install-create -r -t -S $fileSize"
            updateStep(2, StepStatus.RUNNING, "Đang khởi tạo phiên cài đặt (${fileSize / 1024} KB)...", "adb shell $createCmd")

            val createOut = executeInstallShell(createCmd)

            val sessionId = Regex("\\[(\\d+)\\]").find(createOut)?.groupValues?.get(1)
                ?: throw Exception("Không tạo được Session cài đặt: $createOut")
            activeSessionId = sessionId
            updateStep(2, StepStatus.SUCCESS, "Đã cấp mã phiên cài đặt: Session [$sessionId]")

            currentStep = 3
            val writeCmd = "cmd package install-write -S $fileSize $sessionId base.apk -"
            updateStep(3, StepStatus.RUNNING, "Đang bơm luồng dữ liệu APK qua Wi-Fi...", "adb exec $writeCmd")

            withTimeout(10 * 60 * 1000L) {
                runInterruptible(Dispatchers.IO) {
                    adbManager!!.openStream("exec:$writeCmd").use { writeStream ->
                        val input = context.contentResolver.openInputStream(fileUri)
                            ?: error("Không thể mở tệp APK.")
                        input.use {
                            var lastPercent = -1
                            ApkTransfer.send(it, writeStream.openOutputStream(), fileSize) { sent ->
                                val percent = (sent * 100 / fileSize).toInt()
                                if (percent != lastPercent) {
                                    updateStep(3, StepStatus.RUNNING, "Đã truyền $percent% ($sent/$fileSize byte)")
                                    lastPercent = percent
                                }
                            }
                        }
                        ApkTransfer.readResult(writeStream.openInputStream())
                    }
                }
            }
            updateStep(3, StepStatus.SUCCESS, "Đã truyền xong 100% dữ liệu ($fileName)")

            currentStep = 4
            val commitCmd = "pm install-commit $sessionId"
            updateStep(4, StepStatus.RUNNING, "Hệ thống đích đang xác minh chữ ký và cài đặt...", "adb shell $commitCmd")

            val commitOut = executeInstallShell(commitCmd)

            if (commitOut.startsWith("Success", ignoreCase = true)) {
                activeSessionId = null
                updateStep(4, StepStatus.SUCCESS, "Cài đặt thành công ứng dụng $fileName!")
                appendLog("-> Cài đặt thành công: $fileName")
            } else {
                throw Exception("Cài đặt thất bại: $commitOut")
            }
        } catch (e: TimeoutCancellationException) {
            updateStep(currentStep, StepStatus.ERROR, "Hết thời gian chờ tivi. Kiểm tra mạng và thử lại.")
            appendLog("-> Hết thời gian chờ tivi ở bước $currentStep.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updateStep(currentStep, StepStatus.ERROR, "Lỗi: ${e.message ?: "Không xác định"}")
            appendLog("-> Lỗi cài APK: ${e.message}")
        } finally {
            activeSessionId?.let { sessionId ->
                withContext(NonCancellable) {
                    try {
                        executeInstallShell("pm install-abandon $sessionId")
                    } catch (e: Exception) {
                        appendLog("-> Không thể hủy phiên cài đặt $sessionId: ${e.message ?: e.javaClass.simpleName}")
                    }
                }
            }
            _isInstalling.value = false
        }
    }

    private suspend fun executeInstallShell(command: String): String = withTimeout(3 * 60 * 1000L) {
        runInterruptible(Dispatchers.IO) {
            checkNotNull(adbManager) { "ADB chưa được khởi tạo" }.openStream("shell:$command").use { stream ->
                stream.openInputStream().bufferedReader().readLine()
                    ?: error("Tivi không trả về kết quả cho lệnh $command.")
            }
        }
    }

    private fun appendLog(line: String) {
        _terminalLogs.update { (it + line).takeLast(60) }
    }
}
