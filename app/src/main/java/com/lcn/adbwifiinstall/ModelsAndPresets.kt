package com.lcn.adbwifiinstall

import java.util.UUID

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

/** Metadata của một ứng dụng trên máy nhận: tên thật + icon (bytes PNG/WebP) nếu lấy được. */
data class AppMetadata(
    val packageName: String,
    val label: String? = null,
    val iconBytes: ByteArray? = null,
    val apkPath: String? = null,
    val iconPath: String? = null,
    val iconXmlPath: String? = null
)

data class HomeLauncher(val component: String) {
    val packageName: String get() = component.substringBefore("/")
    val activityName: String get() = component.substringAfter("/", "")
}

data class CustomShellCommand(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val command: String,
    val category: String = "Tự tạo",
    val isDangerous: Boolean = false
)

object ShellPresetRepository {
    // Chỉ còn 2 nhóm lệnh trong tab Điều khiển: Ứng dụng và Nguồn.
    // Nhóm Set Home nằm ở HomeLauncher/SetHomeSection, không dùng preset tĩnh.
    val presets = listOf(
        QuickShellCommand("DS App bên thứ 3", "pm list packages -f -3", "Ứng dụng"),
        QuickShellCommand("DS App hệ thống", "pm list packages -f -s", "Ứng dụng"),
        QuickShellCommand("DS App đang tắt", "pm list packages -f -d", "Ứng dụng"),

        QuickShellCommand("Khởi động lại", "reboot", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Recovery", "reboot recovery", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Bootloader", "reboot bootloader", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Safe Mode", "settings put global safe_mode 1 && reboot", "Nguồn", isDangerous = true)
    )
}
