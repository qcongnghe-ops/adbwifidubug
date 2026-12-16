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
import io.github.muntashirakon.adb.AdbPairingRequiredException
import java.io.File
import java.io.FileOutputStream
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

    private val _packageList = MutableStateFlow<List<String>>(emptyList())
    val packageList = _packageList.asStateFlow()

    private val _disabledPackages = MutableStateFlow<Set<String>>(emptySet())
    val disabledPackages = _disabledPackages.asStateFlow()

    private val _isLoadingPackages = MutableStateFlow(false)
    val isLoadingPackages = _isLoadingPackages.asStateFlow()

    private val _homeLaunchers = MutableStateFlow<List<HomeLauncher>>(emptyList())
    val homeLaunchers = _homeLaunchers.asStateFlow()

    private val _currentHome = MutableStateFlow<HomeLauncher?>(null)
    val currentHome = _currentHome.asStateFlow()

    private val _isLoadingHome = MutableStateFlow(false)
    val isLoadingHome = _isLoadingHome.asStateFlow()

    /** Component/package đang được đặt làm Home, null khi rảnh. */
    private val _settingHomeTarget = MutableStateFlow<String?>(null)
    val settingHomeTarget = _settingHomeTarget.asStateFlow()

    private val _homeStatus = MutableStateFlow("")
    val homeStatus = _homeStatus.asStateFlow()

    private val _homeStatusIsError = MutableStateFlow(false)
    val homeStatusIsError = _homeStatusIsError.asStateFlow()

    private var lastIncludeSystem = false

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

    suspend fun pairDevice(ip: String, pairingPort: Int, pairingCode: String): Boolean =
        connectionMutex.withLock {
            _isConnecting.value = true
            _connectionStatus.value = "Đang ghép nối với $ip:$pairingPort..."
            try {
                withContext(Dispatchers.IO) {
                    val manager = checkNotNull(adbManager) { "ADB chưa được khởi tạo" }
                    appendLog("$ adb pair $ip:$pairingPort")
                    check(manager.pair(ip, pairingPort, pairingCode)) { "Ghép nối thất bại" }
                    _connectionStatus.value =
                        "Ghép nối thành công. Ứng dụng sẽ tự Kết nối bằng cổng Kết nối của thiết bị này; " +
                            "nếu không thấy, hãy bấm Kết nối trên thiết bị cùng IP trong danh sách quét."
                    appendLog("-> ${_connectionStatus.value}")
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _connectionStatus.value =
                    "Lỗi ghép nối: ${e.message ?: e.javaClass.simpleName}. " +
                        "Hãy chắc chắn đã nhập CỔNG GHÉP NỐI (không phải cổng Kết nối) và mã 6 số trên TV còn hạn."
                appendLog("-> ${_connectionStatus.value}")
                false
            } finally {
                _isConnecting.value = false
            }
        }

    suspend fun connectDevice(ip: String, port: Int) = connectionMutex.withLock {
        _isConnecting.value = true
        _connectionStatus.value = if (port == 5555) {
            "Đang kết nối ADB qua mạng tới $ip:$port. Hãy nhìn TV: nếu hiện " +
                "\"Cho phép gỡ lỗi USB?\" thì bấm Cho phép bằng remote trên TV " +
                "(hộp thoại này do TV hiện, ứng dụng không tự bấm thay được). " +
                "TV bản userdebug bỏ qua bước này nên sẽ không thấy hộp thoại."
        } else {
            "Đang kết nối $ip:$port bằng Gỡ lỗi Wi-Fi. " +
                "Nếu báo chưa ghép nối, hãy Ghép nối 6 số bằng cổng ghép nối trên TV trước."
        }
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
                    // connect() trả false khi: hết timeout chờ bắt tay TLS/TCP,
                    // hoặc adbd chưa nhận khóa này và đang chờ người dùng bấm
                    // "Cho phép" trên TV (ADB qua mạng kiểu cũ, cổng 5555).
                    _connectionStatus.value =
                        "Chưa kết nối được tới $target. " +
                            "Nếu TV hiện yêu cầu quyền gỡ lỗi, hãy bấm Cho phép trên TV. " +
                            "Nếu dùng Gỡ lỗi Wi-Fi (Android 11+): phải Ghép nối 6 số trước, " +
                            "rồi Kết nối bằng cổng ở màn hình chính Gỡ lỗi Wi-Fi " +
                            "(khác cổng ghép nối, thường không phải 5555)."
                    appendLog("-> ${_connectionStatus.value}")
                    return@withContext
                }
                _isConnected.value = true
                _connectedTarget.value = target
                _connectionStatus.value = "Đã kết nối tới $target"
                appendLog("-> ${_connectionStatus.value}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AdbPairingRequiredException) {
            _isConnected.value = false
            _connectedTarget.value = "Chưa kết nối"
            _connectionStatus.value =
                "Thiết bị chưa ghép nối với ứng dụng này. " +
                    "Trên TV vào Gỡ lỗi Wi-Fi > Ghép nối bằng mã, nhập IP + CỔNG GHÉP NỐI + mã 6 số ở đây, " +
                    "ghép nối xong mới Kết nối bằng cổng ở màn hình chính Gỡ lỗi Wi-Fi."
            appendLog("-> ${_connectionStatus.value}")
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

    /** Chạy một lệnh shell và trả toàn bộ output (khác runCustomCommand chỉ ghi log). */
    private suspend fun executeShellRaw(command: String): String = withContext(Dispatchers.IO) {
        check(_isConnected.value) { "Chưa kết nối thiết bị đích!" }
        val manager = checkNotNull(adbManager) { "ADB chưa được khởi tạo" }
        manager.openStream("shell:$command").use { stream ->
            ApkTransfer.readShellOutput(stream.openInputStream())
        }
    }

    private fun parsePackageList(output: String): List<String> =
        output.lineSequence()
            .map { it.trim().removePrefix("package:") }
            .filter { it.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")) }
            .distinct()
            .sorted()
            .toList()

    suspend fun refreshPackageList(includeSystem: Boolean) {
        if (!_isConnected.value) {
            appendLog("-> Lỗi: Chưa kết nối thiết bị đích!")
            return
        }
        _isLoadingPackages.value = true
        lastIncludeSystem = includeSystem
        try {
            val listCmd = if (includeSystem) "pm list packages" else "pm list packages -3"
            val disabledCmd = if (includeSystem) "pm list packages -d" else "pm list packages -d -3"
            val packages = parsePackageList(executeShellRaw(listCmd))
            val disabled = parsePackageList(
                runCatching { executeShellRaw(disabledCmd) }.getOrDefault("")
            ).toSet()
            _packageList.value = packages
            _disabledPackages.value = disabled
            appendLog("-> Tìm thấy ${packages.size} ứng dụng (${disabled.size} đang tắt).")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            appendLog("-> Lỗi tải danh sách ứng dụng: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            _isLoadingPackages.value = false
        }
    }

    suspend fun disablePackage(pkg: String) =
        runPackageAction(pkg, "pm disable-user --user 0 $pkg", "Vô hiệu hoá")

    suspend fun enablePackage(pkg: String) =
        runPackageAction(pkg, "pm enable --user 0 $pkg", "Bật lại")

    suspend fun uninstallPackage(pkg: String) =
        runPackageAction(pkg, "pm uninstall --user 0 $pkg", "Gỡ cài đặt")

    private suspend fun runPackageAction(pkg: String, command: String, label: String) {
        if (!_isConnected.value) {
            appendLog("-> Lỗi: Chưa kết nối thiết bị đích!")
            return
        }
        if (!pkg.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+"))) {
            appendLog("-> Tên gói không hợp lệ: $pkg")
            return
        }
        appendLog("$ adb shell $command")
        try {
            val output = executeShellRaw(command).trim()
            val result = output.ifBlank { "[OK]" }
            appendLog("-> $label $pkg: $result")
            // App vừa gỡ sẽ biến mất, app vừa tắt/bật có trạng thái mới.
            refreshPackageList(includeSystem = lastIncludeSystem)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            appendLog("-> Lỗi $label $pkg: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun setHomeStatus(message: String, isError: Boolean) {
        _homeStatus.value = message
        _homeStatusIsError.value = isError
    }

    /** HOME hiện tại: resolve-activity trước, `cmd role get-role-holders` làm dự phòng. */
    private suspend fun fetchCurrentHome(knownLaunchers: List<HomeLauncher>): HomeLauncher? {
        val resolveCmd =
            "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"
        val fromResolve = parseCurrentHome(
            runCatching { executeShellRaw(resolveCmd) }.getOrDefault("")
        )
        if (fromResolve != null) return fromResolve

        val roleCmd = "cmd role get-role-holders android.app.role.HOME"
        val holderPkg = parseHomeRoleHolder(
            runCatching { executeShellRaw(roleCmd) }.getOrDefault("")
        ) ?: return null
        return knownLaunchers.firstOrNull { it.packageName == holderPkg }
            ?: HomeLauncher(holderPkg, null)
    }

    private suspend fun fetchHomeData(): Pair<List<HomeLauncher>, HomeLauncher?> {
        val queryCommands = listOf(
            "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME",
            "pm query-activities -a android.intent.action.MAIN -c android.intent.category.HOME"
        )
        var launchers = emptyList<HomeLauncher>()
        for (cmd in queryCommands) {
            val parsed = parseHomeLaunchers(
                runCatching { executeShellRaw(cmd) }.getOrDefault("")
            )
            if (parsed.isNotEmpty()) {
                launchers = parsed
                break
            }
        }
        val current = fetchCurrentHome(launchers)
        if (current != null && launchers.none { it.packageName == current.packageName }) {
            launchers = launchers + current
        }
        return launchers to current
    }

    suspend fun refreshHomeLaunchers() {
        if (!_isConnected.value) {
            setHomeStatus("Chưa kết nối thiết bị đích!", true)
            appendLog("-> Lỗi: Chưa kết nối thiết bị đích!")
            return
        }
        _isLoadingHome.value = true
        try {
            val (launchers, current) = fetchHomeData()
            _homeLaunchers.value = launchers
            _currentHome.value = current
            if (launchers.isEmpty()) {
                setHomeStatus(
                    "Không tìm thấy Launcher nào trên TV. Hãy nhập tay package của launcher rồi bấm Set Home.",
                    true
                )
            } else {
                setHomeStatus(
                    "Tìm thấy ${launchers.size} launcher." +
                        if (current != null) " Đang mặc định: ${current.component}" else "",
                    false
                )
            }
            appendLog("-> ${launchers.size} launcher HOME, hiện tại: ${current?.component ?: "(chưa xác định)"}.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setHomeStatus("Lỗi tải danh sách launcher: ${e.message ?: e.javaClass.simpleName}", true)
            appendLog("-> Lỗi tải danh sách launcher: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            _isLoadingHome.value = false
        }
    }

    /**
     * Đặt [target] làm Home mặc định. Thử lần lượt các lệnh theo độ tương thích với
     * từng bản Android/TV rồi kiểm chứng bằng truy vấn HOME hiện tại, chỉ báo thành
     * công khi hệ thống đã nhìn thấy package được chọn làm HOME.
     */
    suspend fun setHomeLauncher(target: HomeLauncher) {
        if (!_isConnected.value) {
            setHomeStatus("Chưa kết nối thiết bị đích!", true)
            appendLog("-> Lỗi: Chưa kết nối thiết bị đích!")
            return
        }
        if (_settingHomeTarget.value != null) return
        val normalized = normalizeHomeLauncher(target.packageName, target.activityName)
        if (normalized == null) {
            setHomeStatus("Launcher không hợp lệ: ${target.component}", true)
            appendLog("-> Launcher không hợp lệ: ${target.component}")
            return
        }
        _settingHomeTarget.value = normalized.component
        setHomeStatus("Đang đặt ${normalized.component} làm Home mặc định...", false)
        try {
            val previous = runCatching { fetchCurrentHome(_homeLaunchers.value) }.getOrNull()
            val attempts = mutableListOf<String>()
            if (normalized.activityName != null) {
                attempts += "pm set-home-activity ${normalized.component}"
            }
            attempts += "cmd role add-role-holder android.app.role.HOME ${normalized.packageName} 0"
            if (normalized.activityName != null) {
                attempts += "cmd package set-home-activity ${normalized.component}"
            }

            var verified: HomeLauncher? = null
            for (cmd in attempts) {
                appendLog("$ adb shell $cmd")
                val output = runCatching { executeShellRaw(cmd) }
                    .onFailure { appendLog("-> Lỗi lệnh: ${it.message ?: it.javaClass.simpleName}") }
                    .getOrDefault("")
                if (output.isNotBlank()) appendLog("-> $cmd: ${output.trim()}")
                verified = runCatching { fetchCurrentHome(_homeLaunchers.value) }.getOrNull()
                if (verified?.packageName == normalized.packageName) break
            }

            if (verified?.packageName == normalized.packageName) {
                val (launchers, current) = fetchHomeData()
                _homeLaunchers.value = if (launchers.any { it.packageName == normalized.packageName }) {
                    launchers
                } else {
                    _homeLaunchers.value + normalized
                }
                _currentHome.value = current ?: normalized
                setHomeStatus("Đã đặt ${normalized.component} làm Home mặc định.", false)
                appendLog("-> Đã đặt ${normalized.component} làm Home mặc định.")
                val previousPkg = previous?.packageName
                if (previousPkg != null && previousPkg != normalized.packageName) {
                    val clearCmd = "cmd package clear-package-preferred-activities $previousPkg"
                    appendLog("$ adb shell $clearCmd")
                    runCatching { executeShellRaw(clearCmd) }
                        .onSuccess { out ->
                            if (out.isNotBlank()) appendLog("-> $clearCmd: ${out.trim()}")
                        }
                        .onFailure { appendLog("-> Không xoá được lựa chọn Home cũ (bỏ qua): ${it.message}") }
                }
            } else {
                setHomeStatus(
                    "Không đặt được ${normalized.component} làm Home mặc định. " +
                        "Một số TV bản user không cho ADB shell đổi Home (cần quyền hệ thống/root tuỳ máy). " +
                        "Xem các lệnh đã thử ở Terminal bên dưới.",
                    true
                )
                appendLog("-> Không đặt được ${normalized.component} làm Home mặc định.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setHomeStatus("Lỗi đặt Home mặc định: ${e.message ?: e.javaClass.simpleName}", true)
            appendLog("-> Lỗi đặt Home mặc định: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            _settingHomeTarget.value = null
        }
    }

    suspend fun installApkViaStream(context: Context, fileUri: Uri, fileName: String) = withContext(Dispatchers.IO) {
        _isInstalling.value = true
        resetTimeline(fileName)
        var currentStep = 1
        var activeSessionId: String? = null
        var installedTempFile: File? = null

        try {
            updateStep(1, StepStatus.RUNNING, "Đang kiểm tra kênh giao tiếp ADB...")
            if (!_isConnected.value || adbManager == null) {
                throw Exception("Chưa kết nối tới máy nhận. Vui lòng kết nối ở tab Thiết bị trước.")
            }
            updateStep(1, StepStatus.SUCCESS, "Đã sẵn sàng truyền tải tới ${_connectedTarget.value}")

            currentStep = 2
            updateStep(2, StepStatus.RUNNING, "Đang đọc tệp APK...")
            val afdLength = context.contentResolver.openAssetFileDescriptor(fileUri, "r")?.use { it.length } ?: -1L
            // Một số nhà cung cấp SAF (USB, app quản lý file của TV...) không báo
            // kích thước (-1/0): copy APK ra cache để lấy size thật, tránh tạo
            // session với -S sai/thiếu rồi lỗi ngay ở bước mở phiên.
            val tempApkFile: File? = if (afdLength <= 0) {
                val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "temp.apk" }
                val tempFile = File(context.cacheDir, safeName)
                val src = context.contentResolver.openInputStream(fileUri)
                    ?: throw Exception("Không mở được tệp APK đã chọn.")
                src.use { input -> FileOutputStream(tempFile).use { input.copyTo(it) } }
                tempFile
            } else {
                null
            }
            installedTempFile = tempApkFile
            val fileSize = tempApkFile?.length() ?: afdLength
            if (fileSize <= 0) throw Exception("Không đọc được kích thước tệp APK.")

            val createCmd = "pm install-create -r -t -S $fileSize"
            updateStep(2, StepStatus.RUNNING, "Đang khởi tạo phiên cài đặt (${fileSize / 1024} KB)...", "adb shell $createCmd")

            var createOut = executeInstallShell(createCmd)
            appendLog("$ adb shell $createCmd -> ${createOut.trim().ifBlank { "(trống)" }}")

            var sessionId = ApkTransfer.extractInstallSessionId(createOut)
            if (sessionId == null) {
                // Một số bản Android/OEM: pm không trả session id, thử cmd package.
                val altCmd = "cmd package install-create -r -t -S $fileSize"
                createOut = executeInstallShell(altCmd)
                appendLog("$ adb shell $altCmd -> ${createOut.trim().ifBlank { "(trống)" }}")
                sessionId = ApkTransfer.extractInstallSessionId(createOut)
            }
            if (sessionId == null) {
                throw Exception(
                    "Không tạo được Session cài đặt. Thiết bị đích trả lời: " +
                        "${createOut.trim().ifBlank { "(trống)" }} " +
                        "(kiểm tra dung lượng trống, quyền gỡ lỗi của thiết bị và thử lại)"
                )
            }
            activeSessionId = sessionId
            updateStep(2, StepStatus.SUCCESS, "Đã cấp mã phiên cài đặt: Session [$sessionId]")

            currentStep = 3
            val writeCmd = "cmd package install-write -S $fileSize $sessionId base.apk -"
            updateStep(3, StepStatus.RUNNING, "Đang bơm luồng dữ liệu APK qua Wi-Fi...", "adb exec $writeCmd")

            withTimeout(10 * 60 * 1000L) {
                runInterruptible(Dispatchers.IO) {
                    adbManager!!.openStream("exec:$writeCmd").use { writeStream ->
                        val input = installedTempFile?.inputStream()
                            ?: context.contentResolver.openInputStream(fileUri)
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
            appendLog("$ adb shell $commitCmd -> ${commitOut.trim().ifBlank { "(trống)" }}")

            if (commitOut.lineSequence().any { it.trim().startsWith("Success", ignoreCase = true) }) {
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
            installedTempFile?.delete()
            _isInstalling.value = false
        }
    }

    private suspend fun executeInstallShell(command: String): String = withTimeout(3 * 60 * 1000L) {
        runInterruptible(Dispatchers.IO) {
            checkNotNull(adbManager) { "ADB chưa được khởi tạo" }.openStream("shell:$command").use { stream ->
                // Đọc toàn bộ output rồi mới đóng stream: readLine() cũ mất mọi
                // dòng sau dòng đầu và treo tới timeout khi output không kết thúc bằng \n.
                val output = ApkTransfer.readShellOutput(stream.openInputStream()).trim()
                if (output.isEmpty()) error("Thiết bị không trả về kết quả cho lệnh $command.")
                output
            }
        }
    }

    private fun appendLog(line: String) {
        _terminalLogs.update { (it + line).takeLast(60) }
    }
}
