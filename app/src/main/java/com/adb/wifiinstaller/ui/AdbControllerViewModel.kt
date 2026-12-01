package com.adb.wifiinstaller.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import com.adb.wifiinstaller.adb.MyAdbConnectionManager
import com.adb.wifiinstaller.data.StepStatus
import com.adb.wifiinstaller.data.TimelineStep
import io.github.muntashirakon.adb.AdbStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class AdbControllerViewModel : ViewModel() {

    private val _timelineSteps = MutableStateFlow<List<TimelineStep>>(emptyList())
    val timelineSteps = _timelineSteps.asStateFlow()

    private val _terminalLogs = MutableStateFlow<List<String>>(listOf("> Sẵn sàng kết nối ADB Wi-Fi..."))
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
            TimelineStep(1, "Kiểm tra kết nối ADB", "adb devices"),
            TimelineStep(2, "Tạo phiên cài đặt trên máy đích", "adb shell pm install-create"),
            TimelineStep(3, "Truyền tải dữ liệu tệp APK", "adb push $fileName -> pm install-write"),
            TimelineStep(4, "Hoàn tất & Xác nhận cài đặt", "adb shell pm install-commit")
        )
    }

    private fun updateStep(id: Int, status: StepStatus, log: String = "", newCmd: String? = null) {
        _timelineSteps.update { list ->
            list.map {
                if (it.id == id) it.copy(
                    status = status,
                    detailLog = log,
                    commandPreview = newCmd ?: it.commandPreview
                ) else it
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
                appendLog("-> Đã kết nối tới $ip:$port")
            } else {
                appendLog("-> Không thể kết nối tới $ip:$port")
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
            appendLog("-> Lỗi: Chưa kết nối thiết bị!")
            return@withContext
        }
        try {
            val cleanCmd = command.removePrefix("adb shell ").trim()
            appendLog("$ adb shell $cleanCmd ${description?.let { "($it)" } ?: ""}")
            val output = executeShell(cleanCmd)
            appendLog(if (output.isBlank()) "-> [OK]" else output.trim())
        } catch (e: Exception) {
            appendLog("-> Lỗi lệnh: ${e.message}")
        }
    }

    suspend fun installApk(context: Context, fileUri: Uri, fileName: String) = withContext(Dispatchers.IO) {
        _isInstalling.value = true
        resetTimeline(fileName)
        var currentStep = 1

        try {
            // Bước 1: Kiểm tra kết nối
            updateStep(1, StepStatus.RUNNING, "Đang kiểm tra trạng thái kết nối...")
            val manager = adbManager ?: throw Exception("ADB Manager chưa khởi tạo")
            if (!_isConnected.value) {
                throw Exception("Chưa kết nối tới thiết bị nhận! Vui lòng kết nối ở tab Thiết bị.")
            }
            updateStep(1, StepStatus.SUCCESS, "Đã sẵn sàng truyền tới ${_connectedTarget.value}")

            // Copy file ra cache
            val tempFile = File(context.cacheDir, fileName)
            context.contentResolver.openInputStream(fileUri)?.use { input ->
                FileOutputStream(tempFile).use { output -> input.copyTo(output) }
            }
            val fileSize = tempFile.length()

            // Bước 2: Tạo session cài đặt
            currentStep = 2
            updateStep(2, StepStatus.RUNNING, "Đang khởi tạo PackageInstaller session...")
            val createOut = executeShell("pm install-create -r -t -S $fileSize")
            val sessionId = Regex("\\[(\\d+)\\]").find(createOut)?.groupValues?.get(1)
                ?: throw Exception("Không tạo được session: $createOut")
            updateStep(2, StepStatus.SUCCESS, "Session ID: $sessionId", "adb shell pm install-create -S $fileSize")

            // Bước 3: Stream dữ liệu APK trực tiếp vào pm install-write
            currentStep = 3
            updateStep(
                3,
                StepStatus.RUNNING,
                "Đang đẩy ${fileSize / 1024} KB dữ liệu...",
                "adb shell pm install-write -S $fileSize $sessionId base.apk"
            )
            val writeStream: AdbStream = manager.openStream("shell:pm install-write -S $fileSize $sessionId base.apk")
            FileInputStream(tempFile).use { fis ->
                writeStream.openOutputStream().use { out ->
                    val buffer = ByteArray(16384)
                    var bytesRead: Int
                    while (fis.read(buffer).also { bytesRead = it } != -1) {
                        out.write(buffer, 0, bytesRead)
                    }
                    out.flush()
                }
            }
            val writeResult = writeStream.openInputStream().bufferedReader().use { it.readText() }
            writeStream.close()
            if (!writeResult.contains("Success", ignoreCase = true)) {
                throw Exception("Lỗi ghi dữ liệu: $writeResult")
            }
            updateStep(3, StepStatus.SUCCESS, "Đã truyền xong 100% dữ liệu APK")

            // Bước 4: Commit cài đặt
            currentStep = 4
            updateStep(4, StepStatus.RUNNING, "Đang xác nhận cài đặt trên máy đích...", "adb shell pm install-commit $sessionId")
            val commitOut = executeShell("pm install-commit $sessionId")
            if (commitOut.contains("Success", ignoreCase = true)) {
                updateStep(4, StepStatus.SUCCESS, "Cài đặt thành công ứng dụng $fileName!")
            } else {
                throw Exception("Cài đặt thất bại: $commitOut")
            }

            tempFile.delete()
        } catch (e: Exception) {
            updateStep(currentStep, StepStatus.ERROR, "Lỗi: ${e.message ?: "Không xác định"}")
        } finally {
            _isInstalling.value = false
        }
    }

    private fun executeShell(cmd: String): String {
        val stream = adbManager?.openStream("shell:$cmd") ?: throw Exception("Không mở được luồng shell")
        val output = stream.openInputStream().bufferedReader().use { it.readText() }
        stream.close()
        return output
    }

    private fun appendLog(line: String) {
        _terminalLogs.update { (it + line).takeLast(60) }
    }
}
