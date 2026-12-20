package app.kisscut.keys.backup

import org.junit.Test
import kotlin.test.assertEquals

class AutoBackupSettingsTest {
    @Test
    fun pickingAFolderFromTheSwitchTurnsBackupOn() {
        val picked = AutoBackupSettings().withFolder("tree:new", turnOn = true)
        assertEquals(AutoBackupSettings(enabled = true, folder = "tree:new"), picked)
    }

    @Test
    fun changingTheFolderKeepsTheSwitchAndClearsTheFailure() {
        val off = AutoBackupSettings(folder = "tree:old", lastFailed = true, lastAt = 5)
        assertEquals(off.copy(folder = "tree:new", lastFailed = false), off.withFolder("tree:new", turnOn = false))
        val on = off.copy(enabled = true)
        assertEquals(true, on.withFolder("tree:new", turnOn = false).enabled)
    }

    @Test
    fun anUnfinishedFileStaysMarkedSoItIsStillCleanedUp() {
        val settings = AutoBackupSettings(folder = "tree:a", pendingName = "kisscut-auto-2026-12-20-031000.stickerpack")
        assertEquals(settings.pendingName, settings.withFolder("tree:a", turnOn = false).pendingName)
    }
}
