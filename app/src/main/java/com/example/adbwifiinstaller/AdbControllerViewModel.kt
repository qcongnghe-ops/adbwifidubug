package com.example.adbwifiinstaller

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

class AdbControllerViewModel : ViewModel() {

    private val _timelineSteps = MutableStateFlow<List<TimelineStep>>(emptyList())
    val timelineSteps = _timelineSteps.asStateFlow()

    private val _terminalLogs = MutableStateFlow<List<String>>(listOf("> Sẵn sàng kết nối và nhận lệnh ADB Shell..."))
    val terminalLogs = _terminalLogs.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected = _isConnected.asStateFlow()

    private val _connectedTarget = MutableStateFlow("Chưa kết nối")
    val connectedTarget = _connectedTarget.asStateFlow()

    private val _isInstalling = MutableStateFlow(false)
    val isInstalling = _isInstalling.asStateFlow()

    private var adbManager: MyAdbConnectionManager? = null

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

    suspend fun pairDevice(ip: String, pairingPort: Int, pairingCode: String): Boolean = withContext(Dispatchers.IO) {
        try {
            appendLog("$ adb pair $ip:$pairingPort $pairingCode")
            val success = adbManager?.pair(ip, pairingPort, pairingCode) ?: false
            appendLog(if (success) "-> Ghép nối thành công! Hãy bấm Kết nối." else "-> Ghép nối thất bại.")
            success
        } catch (e: Exception) {
            appendLog("-> Lỗi ghép nối: ${e.message}")
            false
        }
    }

    suspend fun connectDevice(ip: String, port: Int) = withContext(Dispatchers.IO) {
        try {
            appendLog("$ adb connect $ip:$port")
            val connected = adbManager?.connect(ip, port) ?: false
            _isConnected.value = connected
            if (connected) {
                _connectedTarget.value = "$ip:$port"
                appendLog("-> Đã kết nối thành công tới $ip:$port")
            } else {
                appendLog("-> Không thể kết nối. Hãy kiểm tra popup trên máy nhận.")
            }
        } catch (e: Exception) {
            _isConnected.value = false
            appendLog("-> Lỗi kết nối: ${e.message}")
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

            val createStream = adbManager!!.openStream("shell:$createCmd")
            val createOut = createStream.openInputStream().bufferedReader().use { it.readText() }
            createStream.close()

            val sessionId = Regex("\\[(\\d+)\\]").find(createOut)?.groupValues?.get(1)
                ?: throw Exception("Không tạo được Session cài đặt: $createOut")
            updateStep(2, StepStatus.SUCCESS, "Đã cấp mã phiên cài đặt: Session [$sessionId]")

            currentStep = 3
            val writeCmd = "package:install-write -S $fileSize $sessionId base.apk -"
            updateStep(3, StepStatus.RUNNING, "Đang bơm luồng dữ liệu APK qua Wi-Fi...", "adb exec $writeCmd")

            val writeStream = adbManager!!.openStream("exec:cmd package install-write -S $fileSize $sessionId base.apk -")
            context.contentResolver.openInputStream(fileUri)?.use { input ->
                writeStream.openOutputStream().use { output ->
                    input.copyTo(output, bufferSize = 65536)
                    output.flush()
                }
            }
            val writeResult = writeStream.openInputStream().bufferedReader().use { it.readText() }
            writeStream.close()

            if (!writeResult.contains("Success", ignoreCase = true)) {
                throw Exception("Lỗi truyền dữ liệu: $writeResult")
            }
            updateStep(3, StepStatus.SUCCESS, "Đã truyền xong 100% dữ liệu ($fileName)")

            currentStep = 4
            val commitCmd = "pm install-commit $sessionId"
            updateStep(4, StepStatus.RUNNING, "Hệ thống đích đang xác minh chữ ký và cài đặt...", "adb shell $commitCmd")

            val commitStream = adbManager!!.openStream("shell:$commitCmd")
            val commitOut = commitStream.openInputStream().bufferedReader().use { it.readText() }
            commitStream.close()

            if (commitOut.contains("Success", ignoreCase = true)) {
                updateStep(4, StepStatus.SUCCESS, "Cài đặt thành công ứng dụng $fileName!")
                appendLog("-> Cài đặt thành công: $fileName")
            } else {
                throw Exception("Cài đặt thất bại: $commitOut")
            }
        } catch (e: Exception) {
            updateStep(currentStep, StepStatus.ERROR, "Lỗi: ${e.message ?: "Không xác định"}")
            appendLog("-> Lỗi cài APK: ${e.message}")
        } finally {
            _isInstalling.value = false
        }
    }

    private fun appendLog(line: String) {
        _terminalLogs.update { (it + line).takeLast(60) }
    }
}
