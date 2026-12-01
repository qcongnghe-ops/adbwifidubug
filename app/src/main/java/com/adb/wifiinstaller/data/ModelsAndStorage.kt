package com.adb.wifiinstaller.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class StepStatus {
    PENDING, RUNNING, SUCCESS, ERROR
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

object ShellPresetRepository {
    val presets = listOf(
        QuickShellCommand("Thông tin máy", "getprop ro.product.model && getprop ro.build.version.release", "Hệ thống"),
        QuickShellCommand("Tình trạng Pin", "dumpsys battery", "Hệ thống"),
        QuickShellCommand("Bộ nhớ trống", "df -h /data", "Hệ thống"),
        QuickShellCommand("IP Wi-Fi", "ip addr show wlan0 | grep 'inet '", "Hệ thống"),
        QuickShellCommand("DS App người dùng", "pm list packages -3", "Ứng dụng"),
        QuickShellCommand("DS App hệ thống", "pm list packages -s", "Ứng dụng"),
        QuickShellCommand("DS App đang tắt", "pm list packages -d", "Ứng dụng"),
        QuickShellCommand("Độ phân giải", "wm size", "Màn hình"),
        QuickShellCommand("Mật độ DPI", "wm density", "Màn hình"),
        QuickShellCommand("Reset màn hình", "wm size reset && wm density reset", "Màn hình"),
        QuickShellCommand("Khởi động lại", "reboot", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Recovery", "reboot recovery", "Nguồn", isDangerous = true),
        QuickShellCommand("Vào Bootloader", "reboot bootloader", "Nguồn", isDangerous = true)
    )
}

private val Context.commandDataStore by preferencesDataStore(name = "adb_custom_commands")

data class CustomShellCommand(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val command: String,
    val category: String = "Tự tạo",
    val isDangerous: Boolean = false
)

class CustomCommandStorage(private val context: Context) {
    private val KEY_CUSTOM_COMMANDS = stringPreferencesKey("custom_commands_json")

    val customCommandsFlow: Flow<List<CustomShellCommand>> = context.commandDataStore.data
        .map { preferences ->
            val jsonString = preferences[KEY_CUSTOM_COMMANDS] ?: "[]"
            parseJsonToList(jsonString)
        }

    suspend fun addCommand(newCmd: CustomShellCommand) {
        context.commandDataStore.edit { preferences ->
            val currentList = parseJsonToList(preferences[KEY_CUSTOM_COMMANDS] ?: "[]").toMutableList()
            currentList.add(newCmd)
            preferences[KEY_CUSTOM_COMMANDS] = serializeListToJson(currentList)
        }
    }

    suspend fun deleteCommand(commandId: String) {
        context.commandDataStore.edit { preferences ->
            val currentList = parseJsonToList(preferences[KEY_CUSTOM_COMMANDS] ?: "[]").toMutableList()
            currentList.removeAll { it.id == commandId }
            preferences[KEY_CUSTOM_COMMANDS] = serializeListToJson(currentList)
        }
    }

    private fun parseJsonToList(jsonString: String): List<CustomShellCommand> {
        val result = mutableListOf<CustomShellCommand>()
        try {
            val array = JSONArray(jsonString)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                result.add(
                    CustomShellCommand(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        title = obj.getString("title"),
                        command = obj.getString("command"),
                        category = obj.optString("category", "Tự tạo"),
                        isDangerous = obj.optBoolean("isDangerous", false)
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return result
    }

    private fun serializeListToJson(list: List<CustomShellCommand>): String {
        val array = JSONArray()
        list.forEach { cmd ->
            val obj = JSONObject().apply {
                put("id", cmd.id)
                put("title", cmd.title)
                put("command", cmd.command)
                put("category", cmd.category)
                put("isDangerous", cmd.isDangerous)
            }
            array.put(obj)
        }
        return array.toString()
    }
}
