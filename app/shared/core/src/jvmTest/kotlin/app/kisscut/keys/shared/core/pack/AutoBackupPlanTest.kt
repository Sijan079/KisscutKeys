package app.kisscut.keys.shared.core.pack

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoBackupPlanTest {
    private val hour = 60L * 60 * 1000
    private val day = 24 * hour

    /** 2026-12-20 03:10 UTC. */
    private val at0310 = 1_797_736_200_000L

    @Test
    fun fileNameIsTheLocalDateAndTime() {
        assertEquals("kisscut-auto-2026-12-20-031000.stickerpack", AutoBackupPlan.fileName(at0310, 0))
        // Eight hours ahead of UTC: same moment, local time 11:10.
        assertEquals("kisscut-auto-2026-12-20-111000.stickerpack", AutoBackupPlan.fileName(at0310, 8 * hour))
        // Behind UTC across midnight: the day before.
        assertEquals("kisscut-auto-2026-12-19-221000.stickerpack", AutoBackupPlan.fileName(at0310, -5 * hour))
        assertEquals("kisscut-auto-1970-01-01-000000.stickerpack", AutoBackupPlan.fileName(0, 0))
        assertEquals("kisscut-auto-2026-12-20-031007.stickerpack", AutoBackupPlan.fileName(at0310 + 7_500, 0))
        assertEquals("kisscut-auto-2028-02-29-000000.stickerpack", AutoBackupPlan.fileName(21_243 * day, 0))
    }

    @Test
    fun onlyItsOwnFilesCountAsAutomatic() {
        assertTrue(AutoBackupPlan.isAutomatic("kisscut-auto-2026-12-20-031000.stickerpack"))
        assertFalse(AutoBackupPlan.isAutomatic("kisscut-backup-2026-12-20.stickerpack")) // a manual backup
        assertFalse(AutoBackupPlan.isAutomatic("kisscut-auto-2026-12-20-031000 (1).stickerpack"))
        assertFalse(AutoBackupPlan.isAutomatic("kisscut-auto-2026-12-20-0310.stickerpack")) // no seconds
        assertFalse(AutoBackupPlan.isAutomatic("holiday.stickerpack"))
        assertFalse(AutoBackupPlan.isAutomatic("kisscut-auto-2026-12-20-0310.zip"))
    }

    @Test
    fun dueWhenNeverDoneOrThePeriodIsUp() {
        assertTrue(AutoBackupPlan.isDue(null, at0310, BackupFrequency.DAILY))
        assertFalse(AutoBackupPlan.isDue(at0310, at0310 + 12 * hour, BackupFrequency.DAILY))
        // A job started a little early still runs.
        assertTrue(AutoBackupPlan.isDue(at0310, at0310 + 23 * hour, BackupFrequency.DAILY))
        assertFalse(AutoBackupPlan.isDue(at0310, at0310 + 3 * day, BackupFrequency.WEEKLY))
        assertTrue(AutoBackupPlan.isDue(at0310, at0310 + 7 * day, BackupFrequency.WEEKLY))
        // The clock was set back: back up rather than wait.
        assertTrue(AutoBackupPlan.isDue(at0310, at0310 - day, BackupFrequency.WEEKLY))
    }

    @Test
    fun keepsTheNewestTwoAndNeverTouchesOtherFiles() {
        val folder = listOf(
            "kisscut-auto-2026-12-17-030000.stickerpack",
            "kisscut-auto-2026-12-19-030000.stickerpack",
            "kisscut-auto-2026-12-18-030000.stickerpack",
            "kisscut-backup-2026-12-01.stickerpack",
            "notes.txt",
        )
        val written = "kisscut-auto-2026-12-20-031000.stickerpack"
        assertEquals(
            listOf("kisscut-auto-2026-12-18-030000.stickerpack", "kisscut-auto-2026-12-17-030000.stickerpack"),
            AutoBackupPlan.toDelete(folder + written, written),
        )
        // The folder listing may not show the new file yet; the result is the same.
        assertEquals(2, AutoBackupPlan.toDelete(folder, written).size)
    }

    @Test
    fun deletesNothingUntilThereAreMoreThanTwo() {
        val written = "kisscut-auto-2026-12-20-031000.stickerpack"
        assertEquals(emptyList(), AutoBackupPlan.toDelete(emptyList(), written))
        val one = listOf("kisscut-auto-2026-12-19-030000.stickerpack")
        assertEquals(emptyList(), AutoBackupPlan.toDelete(one, written))
    }

    @Test
    fun neverDeletesTheFileJustWrittenEvenIfItSortsOldest() {
        // The clock went back: the new file's name is older than the others.
        val written = "kisscut-auto-2026-01-01-000000.stickerpack"
        val folder = listOf("kisscut-auto-2026-12-19-030000.stickerpack", "kisscut-auto-2026-12-18-030000.stickerpack")
        assertEquals(listOf("kisscut-auto-2026-12-18-030000.stickerpack"), AutoBackupPlan.toDelete(folder, written))
    }

    @Test
    fun unknownFrequencyMeansDaily() {
        assertEquals(BackupFrequency.WEEKLY, BackupFrequency.of("weekly"))
        assertEquals(BackupFrequency.DAILY, BackupFrequency.of(null))
        assertEquals(BackupFrequency.DAILY, BackupFrequency.of("hourly"))
    }
}
