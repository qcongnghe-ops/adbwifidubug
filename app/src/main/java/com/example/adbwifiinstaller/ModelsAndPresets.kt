package com.example.adbwifiinstaller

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

data class CustomShellCommand(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val command: String,
    val category: String = "Tự tạo",
    val isDangerous: Boolean = false
)

object ShellPresetRepository {
    val presets = listOf(
        QuickShellCommand("Thông tin máy", "getprop ro.product.model && getprop ro.build.version.release", "Hệ thống"),
        QuickShellCommand("Tình trạng Pin", "dumpsys battery", "Hệ thống"),
        QuickShellCommand("Dung lượng bộ nhớ", "df -h /data", "Hệ thống"),
        QuickShellCommand("Địa chỉ IP Wi-Fi", "ip addr show wlan0 | grep 'inet '", "Hệ thống"),
        QuickShellCommand("Kích hoạt Shizuku", "sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh", "Hệ thống"),

        QuickShellCommand("DS App bên thứ 3", "pm list packages -3", "Ứng dụng"),
        QuickShellCommand("DS App hệ thống", "pm list packages -s", "Ứng dụng"),
        QuickShellCommand("DS App đang tắt", "pm list packages -d", "Ứng dụng"),
        QuickShellCommand("Gỡ app (nhập tên gói)", "pm uninstall -k --user 0 ", "Ứng dụng", isDangerous = true),

        QuickShellCommand("Xem độ phân giải", "wm size", "Màn hình"),
        QuickShellCommand("Xem mật độ DPI", "wm density", "Màn hình"),
        QuickShellCommand("Reset màn hình gốc", "wm size reset && wm density reset", "Màn hình"),
        QuickShellCommand("Luôn sáng màn hình", "settings put system screen_off_timeout 2147483647", "Màn hình"),

        QuickShellCommand("Khởi động lại", "reboot", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Recovery", "reboot recovery", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Bootloader", "reboot bootloader", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Safe Mode", "settings put global safe_mode 1 && reboot", "Nguồn", isDangerous = true)
    )
}
