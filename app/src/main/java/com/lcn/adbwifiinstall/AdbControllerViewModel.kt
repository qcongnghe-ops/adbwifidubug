package com.lcn.adbwifiinstall

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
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
import java.io.IOException
import java.util.UUID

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
                appMetadataCache.clear()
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

    suspend fun runCustomCommand(command: String, description: String? = null) {
        try {
            runShellCommand(command, description)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            appendLog("-> Lỗi lệnh: ${e.message}")
        }
    }

    /**
     * Chạy một lệnh shell trên máy nhận và trả output (đã trim). Ném lỗi nếu chưa kết nối.
     * [logToTerminal] = false để lệnh chạy "âm thầm" (vd Set Home): không ghi vào Terminal,
     * kết quả chỉ hiển thị trong chính mục chức năng đó.
     */
    suspend fun runShellCommand(command: String, description: String? = null, logToTerminal: Boolean = true, overallTimeoutMs: Long = 25_000): String = withContext(Dispatchers.IO) {
        check(_isConnected.value) { "Chưa kết nối thiết bị đích!" }
        val cleanCmd = command.removePrefix("adb shell ").trim()
        if (logToTerminal) appendLog("$ adb shell $cleanCmd ${description?.let { "[$it]" } ?: ""}")

        val startedNs = System.nanoTime()
        val output = try {
            executeViaExec(cleanCmd, overallTimeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Thiết bị nào chặn exec service thì dự phòng bằng shell: đọc tới khi hết dữ liệu.
            executeViaShellIdle(cleanCmd, overallTimeoutMs)
        }
        val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000
        Log.i("AdbShellPerf", "$cleanCmd -> ${elapsedMs}ms, ${output.lineSequence().count()} lines")

        if (logToTerminal) appendLog(if (output.isBlank()) "-> [OK]" else output.trim())
        output.trim()
    }

    /**
     * Chạy lệnh một lần qua exec service (`sh -c` để giữ ngữ nghĩa shell như pipe/&&).
     *
     * Lưu ý: không đọc tới EOF kiểu readText() — AdbStream của libadb xử lý đóng
     * stream không tin cậy (treo ở wait() hoặc ném "Stream closed." thay vì trả -1
     * tùy thời điểm CLSE tới). Thay vào đó đọc dữ liệu sẵn có (available) và kết thúc
     * khi thấy dòng sentinel do chính lệnh echo ra sau khi chạy xong.
     */
    private fun executeViaExec(cleanCmd: String, overallTimeoutMs: Long): String {
        val marker = newCompletionMarker()
        val escaped = cleanCmd.replace("'", "'\\''")
        return executeStreamWithMarker("exec:sh -c '$escaped; echo $marker'", marker, overallTimeoutMs).replace(marker, "")
    }

    /** Dự phòng khi exec service không dùng được: chạy qua shell service với sentinel tương tự. */
    private fun executeViaShellIdle(cleanCmd: String, overallTimeoutMs: Long): String {
        val marker = newCompletionMarker()
        return executeStreamWithMarker("shell:$cleanCmd; echo $marker", marker, overallTimeoutMs).replace(marker, "")
    }

    private fun newCompletionMarker(): String =
        "__ADBDONE_" + UUID.randomUUID().toString().replace("-", "").take(12) + "__"

    private fun executeStreamWithMarker(service: String, marker: String, overallTimeoutMs: Long): String {
        val manager = checkNotNull(adbManager) { "ADB chưa được khởi tạo" }
        return manager.openStream(service).use { stream ->
            val input = stream.openInputStream()
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var tail = ByteArray(0)
            val startedMs = System.currentTimeMillis()
            var lastDataMs = startedMs
            var done = false
            while (!done) {
                val available = try {
                    input.available()
                } catch (e: IOException) {
                    break // "Stream đóng" ở libadb chính là tín hiệu hết dữ liệu
                }
                if (available > 0) {
                    val n = try {
                        input.read(buffer, 0, minOf(buffer.size, available))
                    } catch (e: IOException) {
                        break
                    }
                    if (n == -1) break
                    if (n > 0) {
                        out.write(buffer, 0, n)
                        lastDataMs = System.currentTimeMillis()
                        // Chỉ kiểm tra sentinel trên phần đuôi mới nhận để khỏi quét lại toàn bộ output lớn.
                        val combined = tail + buffer.copyOfRange(0, n)
                        tail = combined.takeLast(256).toByteArray()
                        if (String(tail, Charsets.UTF_8).contains(marker)) done = true
                    }
                } else {
                    val now = System.currentTimeMillis()
                    if (out.size() > 0 && now - lastDataMs > 600) break
                    if (now - startedMs > overallTimeoutMs) break
                    Thread.sleep(5)
                }
            }
            out.toString("UTF-8")
        }
    }

    /** Như [runShellCommand] nhưng không ghi vào Terminal (dùng cho Set Home/metadata). */
    private suspend fun runSilentShell(command: String, overallTimeoutMs: Long = 25_000): String =
        runShellCommand(command, logToTerminal = false, overallTimeoutMs = overallTimeoutMs)

    /** Component HOME hiện tại (vd: com.example.launcher/.MainActivity đã mở rộng), hoặc null. */
    suspend fun getCurrentHomeComponent(): String? {
        val output = withTimeout(30_000) {
            runSilentShell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
        }
        return parseHomeComponents(output).firstOrNull()?.let { expandHomeComponent(it.component) }
    }

    /** Danh sách launcher (HOME activity) cài trên máy nhận. */
    suspend fun getHomeLaunchers(): List<HomeLauncher> {
        val commands = listOf(
            "cmd package query-activities --components -a android.intent.action.MAIN -c android.intent.category.HOME",
            "cmd package query-intent-activities --components -a android.intent.action.MAIN -c android.intent.category.HOME",
            "cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.HOME",
            "pm query-activities --components -a android.intent.action.MAIN -c android.intent.category.HOME"
        )
        var lastError: String? = null
        for (command in commands) {
            try {
                val output = withTimeout(30_000) { runSilentShell(command) }
                val parsed = parseHomeComponents(output)
                if (parsed.isNotEmpty()) return parsed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e.message
            }
        }
        // Không liệt kê được mà vẫn biết launcher hiện tại thì trả chính nó để người dùng thấy trạng thái.
        getCurrentHomeComponent()?.let { return listOf(HomeLauncher(it)) }
        throw IllegalStateException("Không liệt kê được launcher trên máy nhận${lastError?.let { ": $it" } ?: ""}")
    }

    /**
     * Đặt [component] (dạng package/activity, hoặc chỉ package) làm launcher/HOME mặc định
     * trên máy nhận qua ADB shell. Thử lần lượt set-home-activity rồi HOME role,
     * xác minh lại bằng resolve-activity; trả component HOME sau khi đặt thành công.
     */
    suspend fun setDefaultHome(component: String): String {
        val clean = component.trim().removePrefix("adb shell ").trim()
        require(clean.isNotBlank()) { "Chưa nhập launcher (package/activity)." }
        val packageName = clean.substringBefore("/")
        val expanded = expandHomeComponent(clean)
        val attempts = mutableListOf<String>()

        suspend fun verifiedHome(): String? = try {
            getCurrentHomeComponent()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

        if (clean.contains("/")) {
            try {
                val out = withTimeout(30_000) { runSilentShell("cmd package set-home-activity $clean") }
                attempts += "cmd package set-home-activity $clean -> ${out.ifBlank { "[OK]" }}"
                val current = verifiedHome()
                if (current != null && (current == expanded || current.substringBefore("/") == packageName)) return current
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempts += "cmd package set-home-activity $clean -> Lỗi: ${e.message}"
            }
        }

        for (roleCommand in listOf(
            "cmd role add-role-holder android.app.role.HOME $packageName 0",
            "cmd role add-role-holder android.app.role.HOME $packageName"
        )) {
            try {
                val out = withTimeout(30_000) { runSilentShell(roleCommand) }
                attempts += "$roleCommand -> ${out.ifBlank { "[OK]" }}"
                val current = verifiedHome()
                if (current != null && current.substringBefore("/") == packageName) return current
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempts += "$roleCommand -> Lỗi: ${e.message}"
            }
        }

        if (clean.contains("/")) {
            try {
                val out = withTimeout(30_000) { runSilentShell("pm set-home-activity $clean") }
                attempts += "pm set-home-activity $clean -> ${out.ifBlank { "[OK]" }}"
                val current = verifiedHome()
                if (current != null && (current == expanded || current.substringBefore("/") == packageName)) return current
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempts += "pm set-home-activity $clean -> Lỗi: ${e.message}"
            }
        }

        throw IllegalStateException(
            "Không đặt được $clean làm launcher mặc định. Một số tivi/máy nhận chặn thay đổi HOME qua ADB shell.\n" +
                attempts.joinToString("\n")
        )
    }

    /**
     * Vô hiệu (disable) một gói launcher trên máy nhận, không ghi vào Terminal.
     * Thử lần lượt `pm disable-user --user 0` rồi `pm disable`, xác minh bằng
     * `pm list packages -d`. Trả tên gói đã vô hiệu; ném lỗi kèm các lần đã thử nếu thất bại.
     */
    suspend fun disablePackage(packageName: String): String {
        val clean = packageName.trim().substringBefore("/")
        require(clean.matches(Regex("""[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+"""))) {
            "Tên gói launcher không hợp lệ: $packageName"
        }
        val attempts = mutableListOf<String>()
        for (command in listOf(
            "pm disable-user --user 0 $clean",
            "pm disable $clean"
        )) {
            try {
                val out = withTimeout(30_000) { runSilentShell(command) }
                attempts += "$command -> ${out.ifBlank { "[OK]" }}"
                if (out.contains("new state: disabled", ignoreCase = true) || isPackageDisabled(clean)) {
                    return clean
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempts += "$command -> Lỗi: ${e.message}"
            }
        }
        throw IllegalStateException(
            "Không vô hiệu được $clean. Một số máy nhận chặn lệnh disable qua ADB shell.\n" +
                attempts.joinToString("\n")
        )
    }

    /** Gỡ ứng dụng khỏi user 0 trên máy nhận (`pm uninstall -k --user 0`, dự phòng không `-k`). */
    suspend fun uninstallPackage(packageName: String): String {
        val clean = packageName.trim().substringBefore("/")
        require(clean.matches(Regex("""[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+"""))) {
            "Tên gói ứng dụng không hợp lệ: $packageName"
        }
        val attempts = mutableListOf<String>()
        for (command in listOf(
            "pm uninstall -k --user 0 $clean",
            "pm uninstall --user 0 $clean"
        )) {
            try {
                val out = withTimeout(120_000) { runSilentShell(command, overallTimeoutMs = 90_000) }
                attempts += "$command -> ${out.ifBlank { "[trống]" }}"
                if (out.contains("Success", ignoreCase = true) && !isPackageInstalled(clean)) {
                    return clean
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempts += "$command -> Lỗi: ${e.message}"
            }
        }
        throw IllegalStateException(
            "Không gỡ được $clean (ứng dụng hệ thống có thể chỉ gỡ được trên một số máy).\n" +
                attempts.joinToString("\n")
        )
    }

    private suspend fun isPackageInstalled(packageName: String): Boolean = try {
        val out = withTimeout(30_000) { runSilentShell("pm list packages $packageName") }
        out.lineSequence().any { it.trim() == "package:$packageName" }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Cache metadata (tên + icon) theo bộ lọc để quay lại tab không phải load lại. */
    private val appMetadataCache = mutableMapOf<String, List<AppMetadata>>()

    /**
     * Tải tên thật + icon cho các ứng dụng theo bộ lọc pm (-3/-s/-d) ngay trên máy nhận.
     * Stage 1 gộp AndroidManifest.xml + resources.arsc của từng app vào một file trên máy nhận
     * rồi kéo về bằng ADB sync để giải mã tại máy điều khiển; stage 2 kéo file icon
     * (kể cả foreground của adaptive icon) cũng bằng sync.
     * Gọi [onProgress] ngay khi có metadata để UI cập nhật dần.
     * Kết quả được cache lại; [forceReload] = true để bỏ cache và tải lại từ máy nhận.
     */
    suspend fun loadAppsMetadata(filter: String, onProgress: (AppMetadata) -> Unit, forceReload: Boolean = false) {
        require(filter in setOf("-3", "-s", "-d")) { "Bộ lọc ứng dụng không hợp lệ: $filter" }
        if (!forceReload) {
            val cached = appMetadataCache[filter]
            if (cached != null) {
                cached.forEach(onProgress)
                return
            }
        }
        // Stage 1: gộp manifest+arsc của từng app vào một file nhị phân trên máy nhận
        // rồi kéo về bằng ADB sync (nhanh, nguyên vẹn) thay vì base64 qua text stream.
        val script1 = buildString {
            append("tmpd=/data/local/tmp/adbmeta_tmp\n")
            append("mkdir -p \$tmpd\n")
            append("rm -f /data/local/tmp/adbmeta.bin \$tmpd/m.bin \$tmpd/r.bin\n")
            append("for line in \$(pm list packages -f $filter); do\n")
            append("apk=\$(echo \"\$line\" | sed \"s/^package://; s/=[^=]*\$//\")\n")
            append("pkg=\$(echo \"\$line\" | sed \"s/.*=//\")\n")
            append("unzip -p \"\$apk\" AndroidManifest.xml > \$tmpd/m.bin 2>/dev/null\n")
            append("unzip -p \"\$apk\" resources.arsc > \$tmpd/r.bin 2>/dev/null\n")
            append("msize=\$(wc -c < \$tmpd/m.bin)\n")
            append("rsize=\$(wc -c < \$tmpd/r.bin)\n")
            append("{ echo \"APPBEGIN \$pkg \$apk\"; echo \"MANIFEST \$msize\"; cat \$tmpd/m.bin; echo; echo \"ARSC \$rsize\"; cat \$tmpd/r.bin; echo; echo \"APPEND\"; } >> /data/local/tmp/adbmeta.bin\n")
            append("done\n")
            append("rm -rf \$tmpd\n")
        }
        val metaBytes = buildAndPullMetaBin(script1, "/data/local/tmp/adbmeta.bin", overallTimeoutMs = 280_000)
        val raws = parseMetaBin(metaBytes)
        appMetadataCache[filter] = processRawMeta(raws, onProgress)
    }

    /** Tải tên + icon cho đúng các gói cụ thể (dùng cho tab Set Home). */
    suspend fun loadAppsMetadataForPackages(packages: Set<String>, onProgress: (AppMetadata) -> Unit) {
        val pkgRegex = Regex("""[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+""")
        val valid = packages.filter { it.matches(pkgRegex) }
        if (valid.isEmpty()) return
        val script1 = buildString {
            append("tmpd=/data/local/tmp/adbmeta_tmp\n")
            append("mkdir -p \$tmpd\n")
            append("rm -f /data/local/tmp/adbmeta.bin \$tmpd/m.bin \$tmpd/r.bin\n")
            for (pkg in valid) {
                append("apk=\$(pm path ").append(pkg).append(" | head -n 1 | sed 's/^package://')\n")
                append("if [ -n \"\$apk\" ]; then\n")
                append("unzip -p \"\$apk\" AndroidManifest.xml > \$tmpd/m.bin 2>/dev/null\n")
                append("unzip -p \"\$apk\" resources.arsc > \$tmpd/r.bin 2>/dev/null\n")
                append("msize=\$(wc -c < \$tmpd/m.bin)\n")
                append("rsize=\$(wc -c < \$tmpd/r.bin)\n")
                append("{ echo \"APPBEGIN ").append(pkg).append(" \$apk\"; echo \"MANIFEST \$msize\"; cat \$tmpd/m.bin; echo; echo \"ARSC \$rsize\"; cat \$tmpd/r.bin; echo; echo \"APPEND\"; } >> /data/local/tmp/adbmeta.bin\n")
                append("fi\n")
            }
            append("rm -rf \$tmpd\n")
        }
        val metaBytes = buildAndPullMetaBin(script1, "/data/local/tmp/adbmeta.bin", overallTimeoutMs = 280_000)
        processRawMeta(parseMetaBin(metaBytes), onProgress)
    }

    /** Giải mã manifest/arsc, kéo icon và trả về danh sách metadata cuối cùng của từng gói. */
    private suspend fun processRawMeta(raws: List<RawMetaApp>, onProgress: (AppMetadata) -> Unit): List<AppMetadata> {
        val merged = LinkedHashMap<String, AppMetadata>()
        fun emit(meta: AppMetadata) {
            val old = merged[meta.packageName]
            merged[meta.packageName] = if (old == null) meta else old.copy(
                label = meta.label ?: old.label,
                iconBytes = meta.iconBytes ?: old.iconBytes,
                apkPath = meta.apkPath ?: old.apkPath,
                iconPath = meta.iconPath ?: old.iconPath,
                iconXmlPath = meta.iconXmlPath ?: old.iconXmlPath
            )
            onProgress(meta)
        }

        val pendingIcons = mutableListOf<AppMetadata>()
        val arscByPkgForXmlIcons = mutableMapOf<String, ByteArray>()
        for (raw in raws) {
            var label: String? = null
            var iconPath: String? = null
            var iconXmlPath: String? = null
            try {
                val manifestBytes = raw.manifest
                val elements = AppMetadataParser.parseXmlElements(manifestBytes)
                val appElement = elements.firstOrNull { it.name == "application" }
                val labelValue = appElement?.attrs?.get("label")
                val iconValue = appElement?.attrs?.get("icon")
                if (labelValue is AppMetadataParser.TypedValue.Str) label = cleanAppLabel(labelValue.value)
                if (iconValue is AppMetadataParser.TypedValue.Str) iconPath = iconValue.value
                val wanted = mutableSetOf<Int>()
                (labelValue as? AppMetadataParser.TypedValue.Ref)?.let { wanted.add(it.resId) }
                (iconValue as? AppMetadataParser.TypedValue.Ref)?.let { wanted.add(it.resId) }
                if (wanted.isNotEmpty()) {
                    val arscBytes = raw.arsc
                    val resolved = AppMetadataParser.parseArscStrings(arscBytes, wanted)
                    if (label == null) {
                        val labelRef = (labelValue as? AppMetadataParser.TypedValue.Ref)?.resId
                        label = resolved[labelRef].orEmpty().firstNotNullOfOrNull { cleanAppLabel(it) }
                    }
                    val iconRef = (iconValue as? AppMetadataParser.TypedValue.Ref)?.resId
                    val iconCandidates = resolved[iconRef].orEmpty()
                    iconPath = pickRasterIconPath(iconCandidates) ?: iconPath
                    if (iconPath == null) {
                        iconXmlPath = iconCandidates.firstOrNull { it.endsWith(".xml", ignoreCase = true) }
                        if (iconXmlPath != null) arscByPkgForXmlIcons[raw.pkg] = arscBytes
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i("AdbShellPerf", "metadata ${raw.pkg} failed: ${e.message}")
            }
            val meta = AppMetadata(
                packageName = raw.pkg,
                label = label,
                apkPath = raw.apk,
                iconPath = iconPath,
                iconXmlPath = if (iconPath == null) iconXmlPath else null
            )
            if (meta.iconPath != null || meta.iconXmlPath != null) pendingIcons.add(meta)
            emit(meta)
        }

        // Stage 2: kéo file icon trực tiếp (PNG/WebP).
        val rasterIcons = pullIconFiles(pendingIcons.filter { it.iconPath != null }
            .map { Triple(it.packageName, it.apkPath.orEmpty(), it.iconPath!!) })
        for (meta in pendingIcons) {
            val iconBytes = rasterIcons[meta.packageName]
            if (iconBytes != null) emit(meta.copy(iconBytes = iconBytes))
        }

        // Stage 2b: icon dạng adaptive (XML) — kéo XML, lấy foreground drawable rồi kéo tiếp file đó.
        val xmlMetas = pendingIcons.filter { it.iconXmlPath != null }
        if (xmlMetas.isNotEmpty()) {
            val xmlFiles = pullIconFiles(xmlMetas.map { Triple(it.packageName, it.apkPath.orEmpty(), it.iconXmlPath!!) })
            val fgRequests = mutableListOf<Triple<String, String, String>>()
            val fgPathByPkg = mutableMapOf<String, String>()
            for (meta in xmlMetas) {
                try {
                    val xmlBytes = xmlFiles[meta.packageName] ?: continue
                    val adaptive = AppMetadataParser.parseXmlElements(xmlBytes)
                        .firstOrNull { it.name == "adaptive-icon" }
                    val fgRef = (adaptive?.attrs?.get("foreground") as? AppMetadataParser.TypedValue.Ref)?.resId
                        ?: (adaptive?.attrs?.get("background") as? AppMetadataParser.TypedValue.Ref)?.resId
                    val arscBytes = arscByPkgForXmlIcons[meta.packageName] ?: continue
                    if (fgRef != null) {
                        val fgPaths = AppMetadataParser.parseArscStrings(arscBytes, setOf(fgRef))[fgRef].orEmpty()
                        val fgPath = pickRasterIconPath(fgPaths)
                        if (fgPath != null) {
                            fgRequests.add(Triple(meta.packageName, meta.apkPath.orEmpty(), fgPath))
                            fgPathByPkg[meta.packageName] = fgPath
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.i("AdbShellPerf", "adaptive icon ${meta.packageName} failed: ${e.message}")
                }
            }
            val fgIcons = pullIconFiles(fgRequests)
            for ((pkg, iconBytes) in fgIcons) {
                emit(AppMetadata(packageName = pkg, iconBytes = iconBytes, iconPath = fgPathByPkg[pkg]))
            }
        }
        return merged.values.toList()
    }

    private fun cleanAppLabel(value: String): String? {
        val cleaned = value.trim().trimStart { it.code == 0x200F || it.code == 0x200E || it.code == 0xFEFF || it.isWhitespace() }.trim()
        return cleaned.takeIf { it.isNotEmpty() }
    }

    private fun pickRasterIconPath(paths: List<String>): String? {
        val raster = paths.filter {
            it.endsWith(".png", ignoreCase = true) || it.endsWith(".webp", ignoreCase = true)
        }
        if (raster.isEmpty()) return null
        fun densityScore(path: String): Int = when {
            path.contains("xxxhdpi") -> 60
            path.contains("xxhdpi") -> 50
            path.contains("tvdpi") -> 40
            path.contains("xhdpi") -> 30
            path.contains("hdpi") -> 20
            path.contains("mdpi") -> 10
            else -> 0
        }
        return raster.maxWithOrNull(
            compareBy<String> { densityScore(it) }
                .thenBy { if (it.contains("mipmap")) 1 else 0 }
                .thenBy { if (it.contains("foreground")) 0 else 1 }
        )
    }

    private data class RawMetaApp(
        val pkg: String,
        val apk: String,
        val manifest: ByteArray,
        val arsc: ByteArray
    )

    /** Chạy script tạo một file nhị phân gộp trên máy nhận rồi kéo file đó về bằng ADB sync. */
    private suspend fun buildAndPullMetaBin(buildScript: String, remotePath: String, overallTimeoutMs: Long): ByteArray {
        withTimeout(overallTimeoutMs + 30_000) { runSilentShell(buildScript, overallTimeoutMs = overallTimeoutMs) }
        val bytes = withContext(Dispatchers.IO) { syncReceiveFile(remotePath, overallTimeoutMs) }
        try {
            runSilentShell("rm -f $remotePath", overallTimeoutMs = 30_000)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Dọn dẹp thất bại không ảnh hưởng kết quả đã kéo.
        }
        return bytes
    }

    /** Kéo một file từ máy nhận bằng giao thức ADB sync (RECV/DATA/DONE). */
    private fun syncReceiveFile(remotePath: String, overallTimeoutMs: Long): ByteArray {
        val manager = checkNotNull(adbManager) { "ADB chưa được khởi tạo" }
        return manager.openStream("sync:").use { stream ->
            val outStream = stream.openOutputStream()
            val pathBytes = remotePath.toByteArray(Charsets.UTF_8)
            val header = ByteArray(8)
            "RECV".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
            header[4] = (pathBytes.size and 0xFF).toByte()
            header[5] = ((pathBytes.size shr 8) and 0xFF).toByte()
            header[6] = ((pathBytes.size shr 16) and 0xFF).toByte()
            header[7] = ((pathBytes.size shr 24) and 0xFF).toByte()
            outStream.write(header)
            outStream.write(pathBytes)
            outStream.flush()

            val input = stream.openInputStream()
            val result = java.io.ByteArrayOutputStream()
            val deadlineMs = System.currentTimeMillis() + overallTimeoutMs
            while (true) {
                val hdr = readExactlySync(input, 8, deadlineMs)
                    ?: throw IOException("Sync stream đóng sớm trước DONE")
                val id = String(hdr, 0, 4, Charsets.US_ASCII)
                val len = (hdr[4].toInt() and 0xFF) or ((hdr[5].toInt() and 0xFF) shl 8) or
                    ((hdr[6].toInt() and 0xFF) shl 16) or ((hdr[7].toInt() and 0xFF) shl 24)
                when (id) {
                    "DATA" -> {
                        val chunk = readExactlySync(input, len, deadlineMs)
                            ?: throw IOException("Sync stream đóng giữa DATA")
                        result.write(chunk)
                    }
                    "DONE" -> break
                    "FAIL" -> {
                        val msg = readExactlySync(input, len, deadlineMs)
                        throw IOException("Sync FAIL: ${msg?.let { String(it, Charsets.UTF_8) } ?: ""}")
                    }
                    else -> throw IOException("Sync packet lạ: $id")
                }
            }
            result.toByteArray()
        }
    }

    private fun readExactlySync(input: java.io.InputStream, size: Int, deadlineMs: Long): ByteArray? {
        if (size == 0) return ByteArray(0)
        val buf = ByteArray(size)
        var got = 0
        while (got < size) {
            val available = try {
                input.available()
            } catch (e: IOException) {
                return null
            }
            if (available > 0) {
                val n = try {
                    input.read(buf, got, minOf(size - got, available))
                } catch (e: IOException) {
                    return null
                }
                if (n == -1) return null
                got += n
            } else {
                if (System.currentTimeMillis() > deadlineMs) throw IOException("Sync timeout")
                Thread.sleep(3)
            }
        }
        return buf
    }

    private fun parseMetaBin(data: ByteArray): List<RawMetaApp> {
        val result = mutableListOf<RawMetaApp>()
        var pos = 0
        fun readLine(): String? {
            if (pos >= data.size) return null
            var end = pos
            while (end < data.size && data[end] != '\n'.code.toByte()) end++
            val line = String(data, pos, end - pos, Charsets.UTF_8).trim()
            pos = if (end < data.size) end + 1 else end
            return line
        }
        fun readBytes(len: Int): ByteArray {
            val n = minOf(len, data.size - pos)
            val bytes = data.copyOfRange(pos, pos + n)
            pos += n
            if (pos < data.size && data[pos] == '\n'.code.toByte()) pos++
            return bytes
        }
        while (true) {
            val header = readLine() ?: break
            if (!header.startsWith("APPBEGIN ")) continue
            val parts = header.removePrefix("APPBEGIN ").split(" ", limit = 2)
            val pkg = parts[0]
            val apk = parts.getOrElse(1) { "" }
            val manLine = readLine() ?: break
            if (!manLine.startsWith("MANIFEST ")) continue
            val manLen = manLine.removePrefix("MANIFEST ").trim().toIntOrNull() ?: continue
            val manifest = readBytes(manLen)
            val arscLine = readLine() ?: break
            if (!arscLine.startsWith("ARSC ")) continue
            val arscLen = arscLine.removePrefix("ARSC ").trim().toIntOrNull() ?: continue
            val arsc = readBytes(arscLen)
            readLine() // APPEND
            result.add(RawMetaApp(pkg, apk, manifest, arsc))
        }
        return result
    }

    private fun parseIconBin(data: ByteArray): Map<String, ByteArray> {
        val result = mutableMapOf<String, ByteArray>()
        var pos = 0
        fun readLine(): String? {
            if (pos >= data.size) return null
            var end = pos
            while (end < data.size && data[end] != '\n'.code.toByte()) end++
            val line = String(data, pos, end - pos, Charsets.UTF_8).trim()
            pos = if (end < data.size) end + 1 else end
            return line
        }
        while (true) {
            val header = readLine() ?: break
            if (!header.startsWith("ICON ")) continue
            val parts = header.removePrefix("ICON ").split(" ").filter { it.isNotEmpty() }
            if (parts.size < 2) continue
            val pkg = parts[0]
            val len = parts[1].toIntOrNull() ?: continue
            val n = minOf(len, data.size - pos)
            if (n > 0) result[pkg] = data.copyOfRange(pos, pos + n)
            pos += n
            if (pos < data.size && data[pos] == '\n'.code.toByte()) pos++
        }
        return result
    }

    /** Kéo loạt file icon trong APK (mỗi mục: pkg, apkPath, filePath) về dạng bytes. */
    private suspend fun pullIconFiles(requests: List<Triple<String, String, String>>): Map<String, ByteArray> {
        val safePath = Regex("""^[A-Za-z0-9_.\-/~+=]+$""")
        val valid = requests.filter {
            it.first.matches(Regex("""[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+""")) &&
                safePath.matches(it.second) && safePath.matches(it.third)
        }
        val result = mutableMapOf<String, ByteArray>()
        for (chunk in valid.chunked(40)) {
            val script = buildString {
                append("rm -f /data/local/tmp/adbicon.bin /data/local/tmp/adbicon_tmp.bin\n")
                append("icon() { unzip -p \"\$2\" \"\$3\" > /data/local/tmp/adbicon_tmp.bin 2>/dev/null; echo \"ICON \$1 \$(wc -c < /data/local/tmp/adbicon_tmp.bin)\" >> /data/local/tmp/adbicon.bin; cat /data/local/tmp/adbicon_tmp.bin >> /data/local/tmp/adbicon.bin; echo >> /data/local/tmp/adbicon.bin; }\n")
                for ((pkg, apk, file) in chunk) {
                    append("icon ").append(pkg).append(" ").append(apk).append(" \"").append(file).append("\"\n")
                }
            }
            val bytes = buildAndPullMetaBin(script, "/data/local/tmp/adbicon.bin", overallTimeoutMs = 180_000)
            result.putAll(parseIconBin(bytes))
        }
        return result
    }

    private suspend fun isPackageDisabled(packageName: String): Boolean = try {
        val out = withTimeout(30_000) { runSilentShell("pm list packages -d") }
        out.lineSequence().any { it.trim() == "package:$packageName" }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private fun expandHomeComponent(component: String): String {
        val activity = component.substringAfter("/", "")
        return if (activity.startsWith(".")) {
            val packageName = component.substringBefore("/")
            "$packageName/$packageName$activity"
        } else {
            component
        }
    }

    private fun parseHomeComponents(output: String): List<HomeLauncher> {
        val componentRegex = Regex("""[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+/[a-zA-Z0-9_.$]+""")
        val fromComponents = componentRegex.findAll(output)
            .map { expandHomeComponent(it.value) }
            .distinct()
            .map { HomeLauncher(it) }
            .toList()
        if (fromComponents.isNotEmpty()) return fromComponents

        // Dự phòng cho output verbose dạng packageName=... / name=...
        val packages = Regex("""packageName=([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+)""")
            .findAll(output).map { it.groupValues[1] }.toList()
        val names = Regex("""name=([a-zA-Z0-9_.$]+)""")
            .findAll(output).map { it.groupValues[1] }.toList()
        if (packages.isNotEmpty() && packages.size == names.size) {
            return packages.zip(names)
                .map { (pkg, name) -> HomeLauncher(expandHomeComponent("$pkg/${name.removePrefix(pkg)}")) }
                .distinct()
        }
        return emptyList()
    }

    suspend fun installApkViaStream(context: Context, fileUri: Uri, fileName: String, openAppAfterInstall: Boolean = false) = withContext(Dispatchers.IO) {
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

                if (openAppAfterInstall) {
                    // Mở app trên máy nhận nếu tick Open App. Lỗi ở bước này không
                    // làm hỏng kết quả cài đặt đã thành công.
                    try {
                        val installedPackage = parseApkPackageName(context, fileUri)
                            ?: throw IllegalStateException("Không đọc được tên gói trong tệp APK.")
                        val how = openAppOnTarget(installedPackage)
                        updateStep(4, StepStatus.SUCCESS, "Cài đặt thành công và đã mở $installedPackage ($how)!")
                        appendLog("-> Đã mở ứng dụng $installedPackage trên máy nhận ($how)")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        updateStep(4, StepStatus.SUCCESS, "Cài đặt thành công, nhưng mở app thất bại: ${e.message}")
                        appendLog("-> Không mở được ứng dụng sau cài đặt: ${e.message}")
                    }
                }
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

    /** Đọc tên gói trong APK bằng cách copy tạm ra cache rồi dùng PackageArchiveInfo (chỉ khi cần Open App). */
    private fun parseApkPackageName(context: Context, fileUri: Uri): String? {
        val tempFile = java.io.File(context.cacheDir, "open_app_parse.apk")
        try {
            context.contentResolver.openInputStream(fileUri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(tempFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(tempFile.absolutePath, 0)
            }
            return info?.packageName
        } finally {
            tempFile.delete()
        }
    }

    /**
     * Mở app trên máy nhận: tìm MAIN/LAUNCHER (rồi LEANBACK_LAUNCHER cho tivi) activity
     * của gói và `am start -W`, dự phòng bằng `monkey`. Trả mô tả cách mở thành công.
     */
    private suspend fun openAppOnTarget(packageName: String): String {
        val attempts = mutableListOf<String>()
        val categories = listOf(
            "android.intent.category.LAUNCHER",
            "android.intent.category.LEANBACK_LAUNCHER"
        )
        for (category in categories) {
            val resolveCommands = listOf(
                "cmd package resolve-activity --brief -a android.intent.action.MAIN -c $category $packageName",
                "cmd package resolve-activity --brief -a android.intent.action.MAIN -c $category -p $packageName"
            )
            for (resolveCommand in resolveCommands) {
                var component: String? = null
                try {
                    val out = withTimeout(30_000) { runShellCommand(resolveCommand) }
                    component = parseHomeComponents(out)
                        .firstOrNull { it.packageName == packageName }?.component
                    if (component == null) attempts += "$resolveCommand -> không thấy activity của $packageName"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    attempts += "$resolveCommand -> Lỗi: ${e.message}"
                }
                if (component != null) {
                    try {
                        val startOut = withTimeout(30_000) { runShellCommand("am start -W -n $component") }
                        if (startOut.contains("Status: ok", ignoreCase = true)) {
                            return "am start $component"
                        }
                        attempts += "am start -W -n $component -> ${startOut.lineSequence().firstOrNull() ?: "[trống]"}"
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        attempts += "am start -W -n $component -> Lỗi: ${e.message}"
                    }
                }
            }
        }
        for (category in categories) {
            val monkeyCommand = "monkey -p $packageName -c $category 1"
            try {
                val out = withTimeout(30_000) { runShellCommand(monkeyCommand) }
                if (out.contains("Events injected: 1", ignoreCase = true)) {
                    return "monkey $category"
                }
                attempts += "$monkeyCommand -> ${out.lineSequence().lastOrNull() ?: "[trống]"}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempts += "$monkeyCommand -> Lỗi: ${e.message}"
            }
        }
        throw IllegalStateException(
            "Không tìm được activity để mở $packageName (app có thể không có LAUNCHER/LEANBACK_LAUNCHER).\n" +
                attempts.joinToString("\n")
        )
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
