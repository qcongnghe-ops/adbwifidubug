package com.example.adbwifiinstaller

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.commandDataStore by preferencesDataStore(name = "adb_custom_commands")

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
