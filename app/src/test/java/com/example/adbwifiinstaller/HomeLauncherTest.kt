package com.example.adbwifiinstaller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLauncherTest {
    @Test
    fun presetsOnlyKeepUngDungAndNguonTabs() {
        assertTrue(
            ShellPresetRepository.presets.all { it.category == "Ứng dụng" || it.category == "Nguồn" }
        )
        assertTrue(ShellPresetRepository.presets.any { it.category == "Ứng dụng" })
        assertTrue(ShellPresetRepository.presets.any { it.category == "Nguồn" })
    }

    @Test
    fun parsesBriefQueryActivitiesOutputAndDeduplicates() {
        val output = """
            2 activities found:
            com.android.launcher3/.Launcher
            com.example.tvlauncher/com.example.tvlauncher.MainActivity
            com.android.launcher3/.Launcher
        """.trimIndent()
        assertEquals(
            listOf(
                HomeLauncher("com.android.launcher3", "com.android.launcher3.Launcher"),
                HomeLauncher(
                    "com.example.tvlauncher",
                    "com.example.tvlauncher.MainActivity"
                )
            ),
            parseHomeLaunchers(output)
        )
    }

    @Test
    fun parsesFullQueryActivitiesAndComponentInfoLines() {
        val output = """
            Activity #0:
              packageName=com.android.launcher3 name=com.android.launcher3.Launcher
            Activity #1:
              ComponentInfo{com.example.tvlauncher/.HomeActivity}
        """.trimIndent()
        assertEquals(
            listOf(
                HomeLauncher("com.android.launcher3", "com.android.launcher3.Launcher"),
                HomeLauncher("com.example.tvlauncher", "com.example.tvlauncher.HomeActivity")
            ),
            parseHomeLaunchers(output)
        )
    }

    @Test
    fun parsesCurrentHomeFromResolveActivityBrief() {
        val output = """
            priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true
            com.android.launcher3/.Launcher
        """.trimIndent()
        assertEquals(
            HomeLauncher("com.android.launcher3", "com.android.launcher3.Launcher"),
            parseCurrentHome(output)
        )
        assertNull(parseCurrentHome("No activity found"))
    }

    @Test
    fun parsesRoleHolderPackage() {
        assertEquals("com.android.launcher3", parseHomeRoleHolder("com.android.launcher3\n"))
        assertNull(parseHomeRoleHolder(""))
        assertNull(parseHomeRoleHolder("garbage line"))
    }

    @Test
    fun parsesManualComponentInput() {
        assertEquals(
            HomeLauncher("com.example.launcher", "com.example.launcher.MainActivity"),
            parseHomeComponentInput("com.example.launcher/.MainActivity")
        )
        assertEquals(
            HomeLauncher("com.example.launcher", "com.example.launcher.MainActivity"),
            parseHomeComponentInput("com.example.launcher/MainActivity")
        )
        assertEquals(
            HomeLauncher("com.example.launcher", null),
            parseHomeComponentInput("com.example.launcher")
        )
    }

    @Test
    fun rejectsInvalidOrShellInjectingManualInput() {
        assertNull(parseHomeComponentInput(""))
        assertNull(parseHomeComponentInput("com.example.launcher; reboot"))
        assertNull(parseHomeComponentInput("com.example.launcher/.MainActivity && reboot"))
        assertNull(parseHomeComponentInput("not a package"))
        assertNull(parseHomeComponentInput("localhost"))
    }
}
