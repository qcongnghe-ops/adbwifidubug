package com.lcn.adbwifiinstall

import org.junit.Assert.assertEquals
import org.junit.Test

class ShellPresetRepositoryTest {
    @Test
    fun appPresetTitlesAreRenamed() {
        val appPresets = ShellPresetRepository.presets.filter { it.category == "Ứng dụng" }
        assertEquals(
            listOf("Đã cài", "Hệ thống", "Đã tắt"),
            appPresets.map { it.title }
        )
    }
}
