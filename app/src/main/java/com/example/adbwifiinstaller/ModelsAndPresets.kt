package com.example.adbwifiinstaller

/** IP nhập tay phải đủ 4 octet (0-255); "192.168.1." như bản mặc định cũ bị coi là chưa hợp lệ. */
internal fun isValidIpv4OrLocalhost(value: String): Boolean {
    val v = value.trim()
    if (v.equals("localhost", ignoreCase = true)) return true
    val parts = v.split(".")
    if (parts.size != 4) return false
    return parts.all { part ->
        part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } && part.toInt() in 0..255
    }
}

enum class StepStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    ERROR
}

data class TimelineStep(
    val id: Int,
    val title: String,
    val commandPreview: String,
    val status: StepStatus = StepStatus.PENDING,
    val detailLog: String = ""
)

data class QuickShellCommand(
    val title: String,
    val command: String,
    val category: String,
    val isDangerous: Boolean = false
)

/**
 * Một ứng dụng có khả năng làm Home/Launcher (khai báo activity MAIN + HOME).
 * [activityName] đã chuẩn hoá thành tên đầy đủ (vd ".Launcher" -> "com.pkg.Launcher"),
 * null khi chỉ biết package (vd nhập tay mỗi package hoặc kết quả cmd role).
 */
data class HomeLauncher(
    val packageName: String,
    val activityName: String? = null
) {
    val component: String
        get() = if (activityName.isNullOrBlank()) packageName else "$packageName/$activityName"

    val simpleActivityName: String
        get() = activityName?.substringAfterLast('.')
            ?.takeIf { it.isNotBlank() }
            ?: packageName.substringAfterLast('.')
}

private val HOME_PACKAGE_REGEX = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
private val HOME_ACTIVITY_REGEX = Regex("[A-Za-z][\\w$]*(\\.[\\w$]+)*")

internal fun isValidHomePackage(packageName: String): Boolean =
    packageName.matches(HOME_PACKAGE_REGEX)

/** Chuẩn hoá package/activity; trả null nếu không hợp lệ (chặn luôn ký tự shell nguy hiểm). */
internal fun normalizeHomeLauncher(packageName: String, activityName: String?): HomeLauncher? {
    val pkg = packageName.trim()
    if (!pkg.matches(HOME_PACKAGE_REGEX)) return null
    val rawActivity = activityName?.trim().orEmpty()
    if (rawActivity.isEmpty()) return HomeLauncher(pkg, null)
    if (!rawActivity.matches(Regex("\\.?[A-Za-z][\\w$]*(\\.[\\w$]+)*"))) return null
    val fqActivity = when {
        rawActivity.startsWith(".") -> pkg + rawActivity
        '.' !in rawActivity -> "$pkg.$rawActivity"
        else -> rawActivity
    }
    if (!fqActivity.matches(HOME_ACTIVITY_REGEX)) return null
    return HomeLauncher(pkg, fqActivity)
}

/**
 * Parse output truy vấn HOME activity, chịu được các định dạng khác nhau theo bản Android:
 * - `--brief`: mỗi dòng một component `com.pkg/.Activity` / `com.pkg/com.pkg.Activity`
 * - đầy đủ: cặp `packageName=... name=...` (hoặc ngược thứ tự) trên cùng dòng
 * - `package=... activity=...`, hoặc `ComponentInfo{com.pkg/.Activity}`
 * Kết quả khử trùng, giữ thứ tự xuất hiện.
 */
internal fun parseHomeLaunchers(output: String): List<HomeLauncher> {
    val result = mutableListOf<HomeLauncher>()
    val seen = mutableSetOf<String>()

    fun add(pkg: String?, activity: String?) {
        val launcher = normalizeHomeLauncher(pkg.orEmpty(), activity) ?: return
        if (launcher.activityName == null) return
        if (seen.add(launcher.component)) result.add(launcher)
    }

    val packageNameRegex = Regex("""packageName=([A-Za-z][\w.]*)""")
    val nameRegex = Regex("""\bname=([A-Za-z][\w.$]*)""")
    val packageRegex = Regex("""\bpackage=([A-Za-z][\w.]*)""")
    val activityRegex = Regex("""\bactivity=([A-Za-z][\w.$]*)""")
    val componentInfoRegex = Regex("""ComponentInfo\{([^}]+)\}""")
    val componentRegex = Regex("""^([A-Za-z][\w.]*)/(\.?[A-Za-z][\w.$]*)$""")

    output.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        if (line.isEmpty()) return@forEach

        val namedPkg = packageNameRegex.find(line)?.groupValues?.get(1)
        val namedActivity = nameRegex.find(line)?.groupValues?.get(1)
        if (namedPkg != null && namedActivity != null) {
            add(namedPkg, namedActivity)
            return@forEach
        }
        val pkg2 = packageRegex.find(line)?.groupValues?.get(1)
        val act2 = activityRegex.find(line)?.groupValues?.get(1)
        if (pkg2 != null && act2 != null) {
            add(pkg2, act2)
            return@forEach
        }
        componentInfoRegex.find(line)?.groupValues?.get(1)?.let { inside ->
            val parts = inside.split("/", limit = 2)
            if (parts.size == 2) add(parts[0], parts[1])
            return@forEach
        }
        val componentMatch = componentRegex.find(line)
        if (componentMatch != null) {
            add(componentMatch.groupValues[1], componentMatch.groupValues[2])
        }
    }
    return result
}

/** HOME hiện tại từ output `resolve-activity --brief`: component đầu tiên phân tích được. */
internal fun parseCurrentHome(output: String): HomeLauncher? =
    parseHomeLaunchers(output).firstOrNull()

/** Package giữ role HOME từ `cmd role get-role-holders android.app.role.HOME` (mỗi dòng một package). */
internal fun parseHomeRoleHolder(output: String): String? =
    output.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.matches(HOME_PACKAGE_REGEX) }

/**
 * Parse ô nhập tay "package" hoặc "package/activity".
 * Trả null nếu rỗng/sai định dạng, kể cả chứa ký tự shell (;, &&, khoảng trắng...).
 */
internal fun parseHomeComponentInput(input: String): HomeLauncher? {
    val v = input.trim()
    if (v.isEmpty() || v.any { it.isWhitespace() }) return null
    val parts = v.split("/", limit = 2)
    return if (parts.size == 2) {
        normalizeHomeLauncher(parts[0], parts[1])
    } else {
        normalizeHomeLauncher(v, null)
    }
}

object ShellPresetRepository {
    // Trong Điều khiển chỉ còn 2 tab: Ứng dụng và Nguồn.
    val presets = listOf(
        QuickShellCommand("DS App bên thứ 3", "pm list packages -3", "Ứng dụng"),
        QuickShellCommand("DS App hệ thống", "pm list packages -s", "Ứng dụng"),
        QuickShellCommand("DS App đang tắt", "pm list packages -d", "Ứng dụng"),
        // Gỡ/vô hiệu hoá app dùng mục "Quản lý ứng dụng trên TV" (có xác nhận, tránh chạy nhầm lệnh thiếu tên gói).

        QuickShellCommand("Khởi động lại", "reboot", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Recovery", "reboot recovery", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Bootloader", "reboot bootloader", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Safe Mode", "settings put global safe_mode 1 && reboot", "Nguồn", isDangerous = true)
    )
}
